package dev.mobs.render

import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import dev.mobs.scene.CameraFocus

/** Keep fixed-focus and unrecognized devices on their record template defaults. */
internal fun cameraFocusMode(modes: IntArray?, focus: CameraFocus): Int? {
    val video = CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
    val picture = CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
    val preferred = if (focus == CameraFocus.RESPONSIVE) picture else video
    return listOf(preferred, video, picture, CaptureRequest.CONTROL_AF_MODE_AUTO)
        .firstOrNull { modes?.contains(it) == true }
}

/** Per open lens. A trigger belongs on one capture only, never on the repeating request. */
internal class CameraFocusControl {
    private var failedSince: Long? = null
    private var nextAttempt = 0L
    private var refocusPending = false

    fun trigger(mode: Int?, state: Int?, sceneChanged: Boolean, nowMs: Long): Int? {
        val continuous = mode == CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO ||
            mode == CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
        val failed = continuous && state == CaptureResult.CONTROL_AF_STATE_PASSIVE_UNFOCUSED
        if (!failed) failedSince = null
        // Camera2 reports a scene change for a single frame, even during the cooldown.
        val locked = mode == CaptureRequest.CONTROL_AF_MODE_AUTO && state == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED
        refocusPending = locked && (refocusPending || sceneChanged)
        if (nowMs < nextAttempt) return null
        val action = when {
            // AUTO needs an explicit scan. Leave a good lock alone until the subject changes.
            mode == CaptureRequest.CONTROL_AF_MODE_AUTO &&
                (state == CaptureResult.CONTROL_AF_STATE_INACTIVE ||
                    state == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED ||
                    refocusPending) ->
                CaptureRequest.CONTROL_AF_TRIGGER_START
            failed -> {
                val start = failedSince ?: nowMs.also { failedSince = it }
                if (nowMs - start < 1500) return null
                // CANCEL restarts passive AF without locking focus as START would.
                CaptureRequest.CONTROL_AF_TRIGGER_CANCEL
            }
            else -> return null
        }
        failedSince = null
        refocusPending = false
        nextAttempt = nowMs + 3000
        return action
    }
}
