package dev.mobs.editor

import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.allViews
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.mobs.stream.HeatMode
import dev.mobs.stream.VideoProfile
import org.junit.Rule
import org.junit.Test

class PreviewSurfaceDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun fitShowsFullOutputAndRecoversResolutionAfterHeat() {
        val fill = mutableStateOf(false)
        val heat = mutableStateOf(HeatMode.NORMAL)
        compose.setContent {
            with(LocalDensity.current) {
                Box(Modifier.requiredSize(2400.toDp(), 1080.toDp())) {
                    EnginePreview(viewModel(factory = CameraViewModel.Factory),
                        VideoProfile.LANDSCAPE_1080P30, fill.value, heat.value)
                }
            }
        }
        val surface = compose.runOnIdle {
            compose.activity.window.decorView.allViews.filterIsInstance<SurfaceView>().single()
        }
        fun checkSize(width: Int, height: Int) {
            compose.waitUntil(3000) {
                compose.runOnUiThread {
                    val frame = surface.holder.surfaceFrame
                    frame.width() == width && frame.height() == height
                }
            }
        }
        checkSize(1920, 1080)
        heat.value = HeatMode.WARM
        checkSize(1280, 720)
        heat.value = HeatMode.NORMAL
        checkSize(1920, 1080)
        fill.value = true
        checkSize(1920, 864)
    }
}
