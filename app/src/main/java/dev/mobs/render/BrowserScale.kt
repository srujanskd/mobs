package dev.mobs.render

/** WebView reports output pixels per CSS pixel. A correctly sized bitmap can still
 * contain a zoomed page. Consume only the latest scale before the next capture. */
internal class BrowserScale {
    private var scale = 1f
    private var attempted = false

    fun changed(value: Float) {
        scale = value
        if (!enlarged()) attempted = false
    }

    fun viewportChanged() {
        attempted = false
    }

    // A page can enforce a minimum zoom. Never fight it on every frame.
    fun takeCorrection(): Float? {
        if (attempted || !enlarged()) return null
        attempted = true
        val factor = (1f / scale).coerceAtLeast(.01f)
        scale = 1f // Never reuse a consumed callback if another cut precedes confirmation.
        return factor
    }

    private fun enlarged() = scale.isFinite() && scale > 1.01f
}
