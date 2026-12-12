package dev.mobs.render

import android.graphics.PixelFormat
import android.media.ImageReader
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.mobs.scene.Scene
import dev.mobs.scene.SceneSource
import dev.mobs.scene.SourceBounds
import dev.mobs.scene.SourceKind
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** Real EGL composition and pixel tests. These run on an emulator too, without a camera. */
@RunWith(AndroidJUnit4::class)
class SceneRendererDeviceTest {
    @Test fun missingInitialImageKeepsTheOutputClockRunningAndCanRecover() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val errors = CopyOnWriteArrayList<String>()
        val frames = java.util.concurrent.atomic.AtomicInteger()
        val consumer = android.os.HandlerThread("SourceFailureConsumer").apply { start() }
        val reader = ImageReader.newInstance(320, 180, PixelFormat.RGBA_8888, 3)
        reader.setOnImageAvailableListener({ it.acquireLatestImage()?.use { frames.incrementAndGet() } }, android.os.Handler(consumer.looper))
        val renderer = SceneRenderer(context, context.cacheDir, 320, 180, 30, error = errors::add)
        try {
            renderer.start(reader.surface, Scene(name = "Missing image", sources = listOf(
                SceneSource(name = "Missing", kind = SourceKind.IMAGE, media = "missing-${java.util.UUID.randomUUID()}.png"),
            )))
            Thread.sleep(1500)
            assertTrue("The source failure must be reported", errors.isNotEmpty())
            assertTrue("A failed source must not leave output frozen", frames.get() >= 25)
            renderer.update(Scene(name = "Recovered", sources = emptyList()))
            Thread.sleep(200)
            val before = frames.get()
            Thread.sleep(1000)
            assertTrue("Applying a valid scene must retain output cadence", frames.get() - before >= 24)
        } finally { renderer.stop(); reader.close(); consumer.quitSafely(); consumer.join(2000) }
    }

    @Test fun hiddenBrowserKeepsItsDocumentWithoutSnapshotsAcrossLongAndWarmSceneCuts() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val errors = CopyOnWriteArrayList<String>()
        val loads = java.util.concurrent.atomic.AtomicInteger()
        val reader = ImageReader.newInstance(320, 180, PixelFormat.RGBA_8888, 3)
        val snapshots = java.util.concurrent.atomic.AtomicInteger()
        val consumer = android.os.HandlerThread("BrowserRetentionConsumer").apply { start() }
        reader.setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, android.os.Handler(consumer.looper))
        val renderer = SceneRenderer(context, context.cacheDir, 320, 180, 30, error = errors::add,
            browserFactory = { ctx, _, w, h, failed, frame ->
                loads.incrementAndGet()
                BrowserSource(ctx, "data:text/html,<html></html>", w, h, failed) { bitmap, complete ->
                    snapshots.incrementAndGet()
                    frame(bitmap, complete)
                }
            })
        val scene = Scene(name = "Chat", sources = listOf(
            SceneSource(name = "Chat", kind = SourceKind.BROWSER, url = "https://chat.example/widget"),
        ))
        fun awaitLoads(count: Int) {
            val deadline = System.nanoTime() + 3_000_000_000L
            while (loads.get() < count && System.nanoTime() < deadline) Thread.sleep(30)
            assertEquals("Expected document creation count", count, loads.get())
        }
        try {
            renderer.start(reader.surface, scene)
            awaitLoads(1)
            renderer.update(scene.duplicate())
            Thread.sleep(6000)
            assertEquals("A visible URL shared across scenes must stay loaded", 1, loads.get())
            val hidden = scene.update(scene.sources.single().copy(visible = false))
            renderer.update(hidden)
            Thread.sleep(300)
            val hiddenSnapshots = snapshots.get()
            repeat(7) { Thread.sleep(1000); renderer.update(hidden) }
            assertEquals("Hidden widgets must not capture frames", hiddenSnapshots, snapshots.get())
            renderer.update(scene)
            Thread.sleep(300)
            awaitLoads(1)
            renderer.setHeatMode(dev.mobs.stream.HeatMode.WARM)
            renderer.update(hidden)
            Thread.sleep(300)
            renderer.update(scene)
            Thread.sleep(300)
            awaitLoads(1)
            renderer.refresh(scene)
            awaitLoads(2)
            assertTrue(errors.toString(), errors.isEmpty())
        } finally { renderer.stop(); reader.close(); consumer.quitSafely(); consumer.join(2000) }
    }

    @Test fun normalSceneLimitsAnimatedBrowserUploadsWithoutSlowingOutput() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val errors = CopyOnWriteArrayList<String>()
        val uploads = java.util.concurrent.atomic.AtomicInteger()
        val frames = java.util.concurrent.atomic.AtomicInteger()
        val ready = java.util.concurrent.CountDownLatch(1)
        val consumer = android.os.HandlerThread("BrowserBudgetConsumer").apply { start() }
        val reader = ImageReader.newInstance(320, 180, PixelFormat.RGBA_8888, 3)
        reader.setOnImageAvailableListener({ it.acquireLatestImage()?.use { frames.incrementAndGet() } }, android.os.Handler(consumer.looper))
        val renderer = SceneRenderer(context, context.cacheDir, 320, 180, 30, error = errors::add,
            browserFactory = { ctx, _, w, h, failed, frame ->
                val html = """<html><body style="margin:0;background:#00ff00"><script>let n=0;setInterval(()=>document.body.style.background='rgb('+(++n%200)+',255,0)',16)</script></body></html>"""
                BrowserSource(ctx, "data:text/html," + java.net.URLEncoder.encode(html, "UTF-8").replace("+", "%20"), w, h, failed) { bitmap, complete ->
                    uploads.incrementAndGet()
                    if (android.graphics.Color.green(bitmap.getPixel(40, 40)) > 240) ready.countDown()
                    frame(bitmap, complete)
                }
            })
        try {
            renderer.start(reader.surface, Scene(name = "Animated chat", sources = listOf(
                SceneSource(name = "Chat", kind = SourceKind.BROWSER, url = "https://chat.example/widget"),
            )))
            assertTrue(ready.await(8, java.util.concurrent.TimeUnit.SECONDS))
            Thread.sleep(300)
            val uploadsBefore = uploads.get()
            val framesBefore = frames.get()
            Thread.sleep(2000)
            val captured = uploads.get() - uploadsBefore
            val output = frames.get() - framesBefore
            android.util.Log.i("BrowserBudgetTest", "Normal scene: $captured uploads, $output output frames in 2s")
            assertTrue("Chat must update at up to 15 fps: $captured uploads", captured in 20..32)
            assertTrue("Output must keep its 30 fps cadence: $output frames", output >= 50)
            assertTrue(errors.toString(), errors.isEmpty())
        } finally { renderer.stop(); reader.close(); consumer.quitSafely(); consumer.join(2000) }
    }

    @Test fun thermalPacingReducesCompositionAndRecoversOnTheSameSurface() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val errors = CopyOnWriteArrayList<String>()
        val frames = java.util.concurrent.atomic.AtomicInteger()
        val ready = java.util.concurrent.CountDownLatch(1)
        val consumer = android.os.HandlerThread("ThermalTestConsumer").apply { start() }
        val reader = ImageReader.newInstance(320, 180, PixelFormat.RGBA_8888, 3)
        reader.setOnImageAvailableListener({ r -> r.acquireLatestImage()?.use {
            frames.incrementAndGet()
            ready.countDown()
        } }, android.os.Handler(consumer.looper))
        val renderer = SceneRenderer(context, context.cacheDir, 320, 180, 30, error = errors::add)
        try {
            renderer.setHeatMode(dev.mobs.stream.HeatMode.HOT)
            renderer.start(reader.surface, Scene(name = "Thermal", sources = listOf(
                SceneSource(name = "Color", kind = SourceKind.COLOR, color = 0xFF00FF00.toInt()),
            )))
            assertTrue(ready.await(8, java.util.concurrent.TimeUnit.SECONDS))
            Thread.sleep(300)
            val hotStart = frames.get()
            Thread.sleep(2000)
            val hotFrames = frames.get() - hotStart
            assertTrue("Severe heat must limit composition to <=15 fps: $hotFrames frames", hotFrames in 20..32)
            renderer.setHeatMode(dev.mobs.stream.HeatMode.NORMAL)
            Thread.sleep(300)
            val coolStart = frames.get()
            Thread.sleep(2000)
            val coolFrames = frames.get() - coolStart
            assertTrue("Cooling must restore normal cadence: $coolFrames frames", coolFrames >= 50)
            assertTrue(errors.toString(), errors.isEmpty())
        } finally { renderer.stop(); reader.close(); consumer.quitSafely(); consumer.join(2000) }
    }

    @Test fun sourcePlacementOrderOpacityAndSceneCutsReachTheOutputSurface() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val errors = CopyOnWriteArrayList<String>()
        val reader = ImageReader.newInstance(320, 180, PixelFormat.RGBA_8888, 3)
        val renderer = SceneRenderer(context, File(context.filesDir, "scene-media"), 320, 180, 30, error = errors::add)
        val red = SceneSource(name = "Red", kind = SourceKind.COLOR, color = 0xFFFF0000.toInt())
        val blue = SceneSource(name = "Blue", kind = SourceKind.COLOR, bounds = SourceBounds(0.5f, 0f, 0.5f, 1f), color = 0xFF0000FF.toInt())
        val first = Scene(name = "First", sources = listOf(red, blue))
        try {
            renderer.start(reader.surface, first)
            awaitPixel(reader, 40, 90, 255, 0, 0)
            awaitPixel(reader, 280, 90, 0, 0, 255)
            renderer.update(first.update(blue.copy(opacity = 0.5f)))
            awaitPixel(reader, 280, 90, 128, 0, 128)
            renderer.update(first.copy(sources = listOf(blue, red)))
            awaitPixel(reader, 280, 90, 255, 0, 0)
            renderer.update(first.copy(sources = listOf(blue.copy(bounds = SourceBounds()), red.copy(bounds = SourceBounds(0f, 0f, 1f, 0.5f)))))
            awaitPixel(reader, 160, 20, 255, 0, 0)
            awaitPixel(reader, 160, 160, 0, 0, 255)
            renderer.update(Scene(name = "Empty", sources = emptyList()))
            awaitPixel(reader, 40, 90, 0, 0, 0)
            assertTrue(errors.toString(), errors.isEmpty())
        } finally { renderer.stop(); reader.close() }
    }

    @Test fun chatKeepsPixelSizeAcrossSceneCuts() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val errors = CopyOnWriteArrayList<String>()
        val reader = ImageReader.newInstance(640, 360, PixelFormat.RGBA_8888, 3)
        val html = """<meta name="viewport" content="width=device-width,initial-scale=1">
            <body style="margin:0"><div style="width:100px;height:100vh;background:lime"></div></body>"""
        val holdWideFrames = java.util.concurrent.atomic.AtomicBoolean(true)
        val delayNarrowFrame = java.util.concurrent.atomic.AtomicBoolean(false)
        val pending = java.util.concurrent.CompletableFuture<() -> Unit>()
        val renderer = SceneRenderer(context, context.cacheDir, 640, 360, 30, error = errors::add,
            browserFactory = { ctx, _, w, h, failed, frame ->
                val url = "data:text/html," + java.net.URLEncoder.encode(html, "UTF-8").replace("+", "%20")
                BrowserSource(ctx, url, w, h, failed) { bitmap, complete ->
                    // Simulate a busy WebView between the cut and its first new-size snapshot.
                    when {
                        bitmap.width == 640 && holdWideFrames.get() -> complete()
                        bitmap.width == 320 && delayNarrowFrame.compareAndSet(true, false) ->
                            pending.complete { frame(bitmap, complete) }
                        else -> frame(bitmap, complete)
                    }
                }
            })
        val chat = SceneSource(name = "Chat", kind = SourceKind.BROWSER, url = "https://chat.example/widget")
        val narrow = Scene(name = "Inset", sources = listOf(chat.copy(bounds = SourceBounds(width = .5f))))
        val blue = SceneSource(name = "Background", kind = SourceKind.COLOR, color = android.graphics.Color.BLUE)
        val wide = Scene(name = "Full", sources = listOf(blue, chat))
        val away = Scene(name = "Away", sources = emptyList())
        try {
            renderer.start(reader.surface, narrow)
            awaitPixel(reader, 95, 90, 0, 255, 0)
            renderer.update(away)
            awaitPixel(reader, 95, 90, 0, 0, 0)
            renderer.update(narrow)
            awaitPixel(reader, 95, 90, 0, 255, 0)
            awaitPixel(reader, 105, 90, 0, 0, 0)
            delayNarrowFrame.set(true)
            val lateUpload = pending.get(5, java.util.concurrent.TimeUnit.SECONDS)
            renderer.update(wide)
            awaitPixel(reader, 500, 90, 0, 0, 255)
            awaitPixel(reader, 105, 90, 0, 0, 255)
            lateUpload()
            // Wait for a new output frame after the late upload was processed.
            renderer.update(wide.update(blue.copy(color = android.graphics.Color.RED)))
            awaitPixel(reader, 500, 90, 255, 0, 0)
            // The 100 CSS pixel bar must never stretch to 200 pixels.
            awaitPixel(reader, 105, 90, 255, 0, 0)
            holdWideFrames.set(false)
            awaitPixel(reader, 95, 90, 0, 255, 0)
            awaitPixel(reader, 105, 90, 255, 0, 0)
            renderer.update(narrow)
            awaitPixel(reader, 500, 90, 0, 0, 0)
            awaitPixel(reader, 95, 90, 0, 255, 0)
            awaitPixel(reader, 105, 90, 0, 0, 0)
            assertTrue(errors.toString(), errors.isEmpty())
        } finally { renderer.stop(); reader.close() }
    }

    @Test fun browserStateSurvivesSceneCutsAndDifferentSourceIds() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val errors = CopyOnWriteArrayList<String>()
        val loads = java.util.concurrent.atomic.AtomicInteger()
        val reader = ImageReader.newInstance(320, 180, PixelFormat.RGBA_8888, 3)
        val renderer = SceneRenderer(context, context.cacheDir, 320, 180, 30, error = errors::add,
            browserFactory = { ctx, _, w, h, failed, frame ->
                assertTrue("Browser width must match full or half output bounds", w == 320 || w == 160)
                assertEquals("Browser pixels must match the output height", 180, h)
                val color = if (loads.incrementAndGet() == 1) "#00ff00" else "#ff0000"
                val html = "<html><body style='margin:0'><div style='position:absolute;left:0;top:0;width:4000px;height:4000px;background:$color'></div></body></html>"
                BrowserSource(ctx, "data:text/html," + java.net.URLEncoder.encode(html, "UTF-8").replace("+", "%20"), w, h, failed, onFrame = frame)
            })
        val chat = SceneSource(name = "Chat", kind = SourceKind.BROWSER, url = "https://chat.example/widget")
        val first = Scene(name = "Chat", sources = listOf(chat))
        val away = Scene(name = "Away", sources = emptyList())
        try {
            renderer.start(reader.surface, first)
            awaitPixel(reader, 160, 90, 0, 255, 0)
            renderer.update(away)
            awaitPixel(reader, 160, 90, 0, 0, 0)
            renderer.update(first)
            awaitPixel(reader, 160, 90, 0, 255, 0)
            val duplicate = first.duplicate().let { scene -> scene.copy(sources = scene.sources.map {
                it.copy(bounds = SourceBounds(0f, 0f, .5f, 1f))
            }) }
            renderer.update(duplicate)
            awaitPixel(reader, 280, 90, 0, 0, 0)
            awaitPixel(reader, 40, 90, 0, 255, 0)
            renderer.update(first.update(chat.copy(visible = false)))
            awaitPixel(reader, 40, 90, 0, 0, 0)
            renderer.update(first)
            awaitPixel(reader, 160, 90, 0, 255, 0)
            assertEquals("Changing scenes must not reload the chat document", 1, loads.get())
            renderer.refresh(first)
            awaitPixel(reader, 160, 90, 255, 0, 0)
            assertEquals("Explicit refresh must still reload the document", 2, loads.get())
            assertTrue(errors.toString(), errors.isEmpty())
        } finally { renderer.stop(); reader.close() }
    }

    @Test fun refreshReloadsImageContentsEvenWhenTheSourceAndFileNameHaveNotChanged() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "refresh-test-media").apply { mkdirs() }
        val file = File(directory, "image.png")
        fun image(color: Int) {
            android.graphics.Bitmap.createBitmap(16, 16, android.graphics.Bitmap.Config.ARGB_8888).apply {
                eraseColor(color)
                file.outputStream().use { compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                recycle()
            }
        }
        val errors = CopyOnWriteArrayList<String>()
        val reader = ImageReader.newInstance(320, 180, PixelFormat.RGBA_8888, 3)
        val renderer = SceneRenderer(context, directory, 320, 180, 30, error = errors::add)
        val scene = Scene(name = "Refresh", sources = listOf(SceneSource(name = "Image", kind = SourceKind.IMAGE, media = file.name)))
        try {
            image(android.graphics.Color.RED)
            renderer.start(reader.surface, scene)
            awaitPixel(reader, 160, 90, 255, 0, 0)
            image(android.graphics.Color.BLUE)
            renderer.update(scene)
            awaitPixel(reader, 160, 90, 255, 0, 0)
            renderer.refresh(scene)
            awaitPixel(reader, 160, 90, 0, 0, 255)
            assertTrue(errors.toString(), errors.isEmpty())
        } finally { renderer.stop(); reader.close(); directory.deleteRecursively() }
    }

    @Test fun repeatedSceneCutsAndRendererRestartsReleaseTheirThreads() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val errors = CopyOnWriteArrayList<String>()
        repeat(8) {
            val reader = ImageReader.newInstance(320, 180, PixelFormat.RGBA_8888, 3)
            val renderer = SceneRenderer(context, File(context.filesDir, "scene-media"), 320, 180, 30, error = errors::add)
            val source = SceneSource(name = "Color", kind = SourceKind.COLOR, color = 0xFF00FF00.toInt())
            val scene = Scene(name = "Soak", sources = listOf(source))
            try {
                renderer.start(reader.surface, scene)
                awaitPixel(reader, 160, 90, 0, 255, 0)
                repeat(40) { index -> renderer.update(scene.update(source.copy(color = if (index % 2 == 0) 0xFFFF0000.toInt() else 0xFF00FF00.toInt()))) }
                renderer.update(scene.update(source.copy(color = 0xFF0000FF.toInt())))
                awaitPixel(reader, 160, 90, 0, 0, 255)
            } finally { renderer.stop(); reader.close() }
        }
        Thread.sleep(300)
        assertTrue(errors.toString(), errors.isEmpty())
        assertFalse(Thread.getAllStackTraces().keys.any { it.isAlive && it.name == "SceneCompositor" })
    }

    private fun awaitPixel(reader: ImageReader, x: Int, y: Int, red: Int, green: Int, blue: Int) {
        val deadline = System.nanoTime() + 8_000_000_000L
        var actual = "no image"
        while (System.nanoTime() < deadline) {
            reader.acquireLatestImage()?.use { image ->
                val plane = image.planes[0]
                val offset = y * plane.rowStride + x * plane.pixelStride
                val r = plane.buffer.get(offset).toInt() and 255
                val g = plane.buffer.get(offset + 1).toInt() and 255
                val b = plane.buffer.get(offset + 2).toInt() and 255
                actual = "$r,$g,$b"
                if (kotlin.math.abs(r - red) <= 3 && kotlin.math.abs(g - green) <= 3 && kotlin.math.abs(b - blue) <= 3) return
            }
            Thread.sleep(30)
        }
        fail("Expected $red,$green,$blue at $x,$y, got $actual")
    }
}
