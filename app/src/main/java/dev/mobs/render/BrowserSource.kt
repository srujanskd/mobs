package dev.mobs.render

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import dev.mobs.scene.isBrowserUrl
import java.util.concurrent.atomic.AtomicBoolean

/** Main-thread, vsync-paced WebView snapshots. Only one borrowed bitmap may be in flight.
 * Consumers must call complete after uploading/reading the bitmap and must not recycle it.
 */
internal class BrowserSource(
    context: Context,
    url: String,
    private var width: Int,
    private var height: Int,
    private val onError: () -> Unit = {},
    fps: Int = 30,
    private val onFrame: (Bitmap, () -> Unit) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val busy = AtomicBoolean(false)
    @Volatile private var closed = false
    private var web: WebView? = null
    private var display: VirtualDisplay? = null
    private val pageScale = BrowserScale()
    private var failed = false
    private var active = true
    private val choreographer by lazy { Choreographer.getInstance() }
    private var intervalNs = 1_000_000_000L / fps.also { require(it in 1..60) }
    private var nextFrameNs = 0L
    private var dirty = true
    private var lastCaptureNs = 0L
    private var lastChangeNs = 0L
    private var buffer: Bitmap? = null
    private val tick = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (closed || !active) return
            try {
                if (frameTimeNanos < nextFrameNs) return
                // Keep a fixed phase rather than adding capture/upload time to every interval.
                nextFrameNs = if (nextFrameNs == 0L || frameTimeNanos - nextFrameNs >= intervalNs)
                    frameTimeNanos + intervalNs else nextFrameNs + intervalNs
                val view = web ?: return
                if (dirty) lastChangeNs = frameTimeNanos
                // Reuse idle content, with a safety refresh for missed WebView invalidations.
                // A short grace period avoids gaps between asynchronous animation updates.
                if (!dirty && frameTimeNanos - lastChangeNs > ANIMATION_GRACE_NS &&
                    frameTimeNanos - lastCaptureNs < IDLE_REFRESH_NS) return
                if (!busy.compareAndSet(false, true)) return
                val bitmap = buffer?.takeIf { !it.isRecycled && it.width == width && it.height == height }
                    ?: androidx.core.graphics.createBitmap(width, height).also { replacement ->
                        buffer?.takeUnless { it.isRecycled }?.recycle()
                        buffer = replacement
                    }
                val returned = AtomicBoolean(false)
                val complete = {
                    if (returned.compareAndSet(false, true)) main.post {
                        if (closed || !active || bitmap.width != width || bitmap.height != height) {
                            if (buffer === bitmap) buffer = null
                            bitmap.recycle()
                        }
                        busy.set(false)
                    }
                    Unit
                }
                try {
                    dirty = false // Invalidations during layout/draw must survive for the next frame.
                    lastCaptureNs = frameTimeNanos
                    // A detached WebView has no parent to service requestLayout after DOM changes.
                    if (view.isLayoutRequested || view.width != width || view.height != height) {
                        layoutViewport(view)
                    }
                    pageScale.takeCorrection()?.let { factor ->
                        android.util.Log.i("MobsRender", "Web overlay ${width}x$height correcting zoom by $factor")
                        view.zoomBy(factor)
                        // Give Chromium one frame to apply zoom before uploading the page.
                        dirty = true
                        complete()
                        return
                    }
                    bitmap.eraseColor(Color.TRANSPARENT)
                    if (!failed) view.draw(Canvas(bitmap))
                    onFrame(bitmap, complete)
                } catch (_: RuntimeException) { dirty = true; complete() }
            } finally {
                if (!closed && active) {
                    // Do not wake on every display refresh on 120/165 Hz phones.
                    // Wake just before the next capture deadline and align to vsync.
                    val delayMs = ((nextFrameNs - System.nanoTime()) / 1_000_000L - 2).coerceAtLeast(0)
                    choreographer.postFrameCallbackDelayed(this, delayMs)
                }
            }
        }
    }

    private fun layoutViewport(view: WebView) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, width, height)
    }

    private fun discardIdleBuffer() {
        if (!busy.get()) {
            buffer?.recycle()
            buffer = null
        }
    }

    /** Chromium sizes CSS pixels from its context's display. A detached WebView built from the
     * app context inherits the phone density (often ~3x), so a widget lays out in a viewport a
     * third of the overlay's width and its text looks enormous. A private 160 dpi display gives
     * one CSS pixel per output pixel, matching OBS-style browser sources.
     */
    private fun outputDensityContext(context: Context): Context = try {
        context.getSystemService(DisplayManager::class.java)
            .createVirtualDisplay("Mobs web overlay", width.coerceAtLeast(1), height.coerceAtLeast(1),
                OUTPUT_DENSITY_DPI, null, DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY)
            ?.also { display = it }
            ?.let { context.createDisplayContext(it.display) } ?: context
    } catch (_: RuntimeException) { context }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(context: Context, url: String) {
        if (closed) return
        val webContext = outputDensityContext(context)
        web = object : WebView(webContext) {
            override fun invalidate() { dirty = true; super.invalidate() }
            @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
            override fun invalidate(dirtyRect: Rect?) { dirty = true; super.invalidate(dirtyRect) }
            @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
            override fun invalidate(l: Int, t: Int, r: Int, b: Int) { dirty = true; super.invalidate(l, t, r, b) }
        }.apply {
            setBackgroundColor(Color.TRANSPARENT)
            // The capture bitmap is in output pixels, even on the phone display fallback.
            setInitialScale(100)
            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            settings.textZoom = 100
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mediaPlaybackRequiresUserGesture = true
            webViewClient = object : WebViewClient() {
                override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                    // Android otherwise terminates the host app along with a failed
                    // widget renderer. Retire this source; an explicit refresh can retry.
                    val report = !closed
                    close()
                    if (report) onError()
                    return true
                }
                override fun onScaleChanged(view: WebView, oldScale: Float, newScale: Float) {
                    pageScale.changed(newScale)
                    dirty = true
                }
                override fun onPageFinished(view: WebView, url: String) { dirty = true }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    !isBrowserUrl(request.url.toString())
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                    if (!closed && request.isForMainFrame) { failed = true; onError() }
                }
                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: android.webkit.WebResourceResponse) {
                    if (!closed && request.isForMainFrame) { failed = true; onError() }
                }
            }
            // A widget may cache its viewport during startup, before the first capture.
            // Inside apply, unqualified width/height are the new WebView's (both zero).
            layoutViewport(this)
            loadUrl(url)
        }
        choreographer.postFrameCallback(tick)
    }

    init { main.post { try { create(context.applicationContext, url) } catch (_: RuntimeException) { onError(); close() } } }
    /** Keep the document and its live connections; only stop bitmap work while off scene. */
    fun setViewport(width: Int, height: Int, active: Boolean) {
        main.post {
            // Hiding a chat should not change its display or trigger a page reflow on return.
            val resized = active && (this.width != width || this.height != height)
            if (closed || (!resized && this.active == active)) return@post
            this.active = active
            if (active) pageScale.viewportChanged()
            if (resized) {
                this.width = width
                this.height = height
                try { display?.resize(width, height, OUTPUT_DENSITY_DPI) } catch (_: RuntimeException) {}
            }
            dirty = true
            choreographer.removeFrameCallback(tick)
            nextFrameNs = 0L
            if (!active || buffer?.let { it.width != width || it.height != height } == true) discardIdleBuffer()
            if (active) choreographer.postFrameCallback(tick)
        }
    }

    /** Main-thread pacing changes preserve the document and borrowed-buffer lifetime. */
    fun setFrameRate(fps: Int) {
        require(fps in 1..60)
        main.post {
            if (!closed) {
                intervalNs = 1_000_000_000L / fps
                nextFrameNs = 0L
                choreographer.removeFrameCallback(tick)
                if (active) choreographer.postFrameCallback(tick)
            }
        }
    }

    fun close() {
        closed = true
        main.post {
            choreographer.removeFrameCallback(tick)
            discardIdleBuffer()
            web?.stopLoading()
            web?.destroy()
            web = null
            display?.release()
            display = null
        }
    }

    private companion object {
        const val IDLE_REFRESH_NS = 1_000_000_000L
        const val ANIMATION_GRACE_NS = 250_000_000L
        const val OUTPUT_DENSITY_DPI = android.util.DisplayMetrics.DENSITY_MEDIUM
    }
}
