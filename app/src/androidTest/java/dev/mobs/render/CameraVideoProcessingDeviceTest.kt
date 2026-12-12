package dev.mobs.render

import android.Manifest
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import dev.mobs.scene.CameraColorProfile
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Checks real request builders against each camera's advertised modes, including fixed-focus cameras. */
class CameraVideoProcessingDeviceTest {
    @Test fun automaticVideoProcessingUsesSupportedModesAndPreservesUnsupportedDefaults() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.CAMERA)
        val manager = context.getSystemService(CameraManager::class.java)
        assumeTrue("No cameras advertised", manager.cameraIdList.isNotEmpty())
        ActivityScenario.launch<ComponentActivity>(Intent(context, ComponentActivity::class.java)).use {
            manager.cameraIdList.forEach { id ->
                val opened = CompletableFuture<CameraDevice>()
                val closed = CountDownLatch(1)
                manager.openCamera(id, object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) { if (!opened.complete(camera)) camera.close() }
                    override fun onDisconnected(camera: CameraDevice) {
                        camera.close()
                        opened.completeExceptionally(IllegalStateException("Camera $id disconnected"))
                    }
                    override fun onError(camera: CameraDevice, error: Int) {
                        camera.close()
                        opened.completeExceptionally(IllegalStateException("Camera $id error $error"))
                    }
                    override fun onClosed(camera: CameraDevice) { closed.countDown() }
                }, Handler(Looper.getMainLooper()))
                val camera = try { opened.get(10, TimeUnit.SECONDS) } catch (failure: Exception) {
                    opened.cancel(false)
                    throw failure
                }
                try {
                    val info = manager.getCameraCharacteristics(id)
                    val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
                    val defaults = request.build()
                    request.configureVideoProcessing(info)
                    val actual = request.build()
                    fun verify(key: CaptureRequest.Key<Int>, modes: IntArray?, expected: Int, result: CaptureRequest = actual) {
                        assertEquals("Camera $id, ${key.name}",
                            if (modes?.contains(expected) == true) expected else defaults.get(key), result.get(key))
                    }
                    verify(CaptureRequest.CONTROL_MODE, info.get(CameraCharacteristics.CONTROL_AVAILABLE_MODES), CaptureRequest.CONTROL_MODE_AUTO)
                    verify(CaptureRequest.CONTROL_AE_MODE, info.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES), CaptureRequest.CONTROL_AE_MODE_ON)
                    verify(CaptureRequest.CONTROL_AWB_MODE, info.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES), CaptureRequest.CONTROL_AWB_MODE_AUTO)
                    val exposure = CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION
                    assertEquals("Natural preserves camera metering", defaults.get(exposure), actual.get(exposure))
                    val vivid = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                        configureVideoProcessing(info, colorProfile = CameraColorProfile.VIVID)
                    }.build()
                    val range = info.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
                    val step = info.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat()
                    if (range != null && range.lower < 0 && step != null && step > 0f && step <= .5f) {
                        val steps = requireNotNull(vivid.get(exposure))
                        assertTrue("Vivid should protect highlights on camera $id", steps < 0 && range.contains(steps))
                        assertTrue(steps * step >= -.5f)
                    } else assertEquals(defaults.get(exposure), vivid.get(exposure))
                    val focusModes = info.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
                    for (focus in dev.mobs.scene.CameraFocus.entries) {
                        val configured = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                            configureVideoProcessing(info, focus = focus)
                        }.build()
                        assertEquals(cameraFocusMode(focusModes, focus) ?: defaults.get(CaptureRequest.CONTROL_AF_MODE),
                            configured.get(CaptureRequest.CONTROL_AF_MODE))
                    }
                    verify(CaptureRequest.NOISE_REDUCTION_MODE, info.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES), CaptureRequest.NOISE_REDUCTION_MODE_FAST)
                    verify(CaptureRequest.EDGE_MODE, info.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES), CaptureRequest.EDGE_MODE_FAST)
                    verify(CaptureRequest.TONEMAP_MODE, info.get(CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES), CaptureRequest.TONEMAP_MODE_FAST)
                    verify(CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE, info.get(CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES), CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE_FAST)
                    // Inset levels: the first advertised choice wins, otherwise the template default stays.
                    fun verifyLevel(level: VideoProcessing, key: CaptureRequest.Key<Int>, modes: IntArray?, vararg choices: Int) {
                        val inset = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply { configureVideoProcessing(info, level) }.build()
                        assertEquals("Camera $id, $level, ${key.name}",
                            choices.firstOrNull { modes?.contains(it) == true } ?: defaults.get(key), inset.get(key))
                    }
                    val noise = info.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)
                    val edge = info.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES)
                    val stabilization = info.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
                    val optical = info.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
                    val hasZoomRatio = Build.VERSION.SDK_INT >= 30 && info.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) != null
                    val mainMode = videoStabilizationMode(hasZoomRatio, stabilization)
                    verify(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, stabilization, mainMode)
                    verify(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, optical,
                        if (mainMode == CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF) CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
                        else CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF)
                    val disabled = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                        configureVideoProcessing(info, stabilizationEnabled = false)
                    }.build()
                    verify(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, stabilization, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF, disabled)
                    verify(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, optical, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF, disabled)
                    for (level in listOf(VideoProcessing.LIGHT, VideoProcessing.MINIMAL)) {
                        verifyLevel(level, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, stabilization, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
                        verifyLevel(level, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, optical, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF)
                    }
                    verifyLevel(VideoProcessing.LIGHT, CaptureRequest.NOISE_REDUCTION_MODE, noise, CaptureRequest.NOISE_REDUCTION_MODE_FAST)
                    verifyLevel(VideoProcessing.LIGHT, CaptureRequest.EDGE_MODE, edge, CaptureRequest.EDGE_MODE_OFF, CaptureRequest.EDGE_MODE_FAST)
                    verifyLevel(VideoProcessing.MINIMAL, CaptureRequest.NOISE_REDUCTION_MODE, noise, CaptureRequest.NOISE_REDUCTION_MODE_OFF, CaptureRequest.NOISE_REDUCTION_MODE_FAST)
                    verifyLevel(VideoProcessing.MINIMAL, CaptureRequest.EDGE_MODE, edge, CaptureRequest.EDGE_MODE_OFF, CaptureRequest.EDGE_MODE_FAST)
                } finally {
                    camera.close()
                    assertTrue("Camera $id failed to close", closed.await(5, TimeUnit.SECONDS))
                }
            }
        }
    }
}
