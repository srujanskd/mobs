package dev.mobs.render

import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import dev.mobs.scene.CameraFocus
import org.junit.Assert.*
import org.junit.Test

class CameraFocusControlTest {
    private val video = CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
    private val picture = CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
    private val auto = CaptureRequest.CONTROL_AF_MODE_AUTO

    @Test fun chooseAdvertisedModesAndPreserveFixedLensDefaults() {
        val both = intArrayOf(auto, video, picture)
        assertEquals(video, cameraFocusMode(both, CameraFocus.SMOOTH))
        assertEquals(picture, cameraFocusMode(both, CameraFocus.RESPONSIVE))
        for (focus in CameraFocus.entries) {
            for (mode in listOf(video, picture, auto)) {
                assertEquals(mode, cameraFocusMode(intArrayOf(CaptureRequest.CONTROL_AF_MODE_OFF, mode), focus))
            }
            assertNull(cameraFocusMode(intArrayOf(CaptureRequest.CONTROL_AF_MODE_OFF), focus))
            assertNull(cameraFocusMode(null, focus))
        }
    }

    @Test fun continuousRecoveryIgnoresTransientMissesAndDoesNotLockOrSpam() {
        val control = CameraFocusControl()
        val miss = CaptureResult.CONTROL_AF_STATE_PASSIVE_UNFOCUSED
        assertNull(control.trigger(video, miss, false, 0))
        assertNull(control.trigger(video, CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN, false, 1000))
        assertNull(control.trigger(video, miss, false, 1600))
        assertEquals(CaptureRequest.CONTROL_AF_TRIGGER_CANCEL, control.trigger(video, miss, false, 3100))
        assertNull(control.trigger(video, miss, false, 3200))
        assertNull(control.trigger(video, miss, false, 5000))
        assertNull(control.trigger(video, CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED, true, 8000))
    }

    @Test fun singleShotLensStartsOnceThenWaitsForSceneChange() {
        val control = CameraFocusControl()
        val locked = CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED
        assertEquals(CaptureRequest.CONTROL_AF_TRIGGER_START,
            control.trigger(auto, CaptureResult.CONTROL_AF_STATE_INACTIVE, false, 0))
        assertNull(control.trigger(auto, CaptureResult.CONTROL_AF_STATE_INACTIVE, false, 33))
        assertNull(control.trigger(auto, locked, false, 4000))
        assertEquals(CaptureRequest.CONTROL_AF_TRIGGER_START, control.trigger(auto, locked, true, 4200))
    }

    @Test fun singleFrameSceneChangeDuringCooldownStartsOneScanWhenReady() {
        val control = CameraFocusControl()
        val locked = CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED
        assertEquals(CaptureRequest.CONTROL_AF_TRIGGER_START,
            control.trigger(auto, CaptureResult.CONTROL_AF_STATE_INACTIVE, false, 0))
        assertNull(control.trigger(auto, locked, true, 2000))
        assertNull(control.trigger(auto, locked, false, 2999))
        assertEquals(CaptureRequest.CONTROL_AF_TRIGGER_START, control.trigger(auto, locked, false, 3000))
        assertNull(control.trigger(auto, locked, false, 6000))
    }
}
