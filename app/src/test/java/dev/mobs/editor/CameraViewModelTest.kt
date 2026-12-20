package dev.mobs.editor

import dev.mobs.FakeStreamDestinationStore
import dev.mobs.FakeStreamEngine
import dev.mobs.render.LogoDecoder
import dev.mobs.render.OverlayAnchor
import dev.mobs.storage.StreamConnection
import dev.mobs.stream.CameraStatus
import dev.mobs.stream.DestinationProblem
import dev.mobs.stream.DestinationResult
import dev.mobs.stream.StreamDestination
import dev.mobs.stream.ThermalLevel
import dev.mobs.stream.ThermalState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CameraViewModelTest {
    @Before
    fun setup() { Dispatchers.setMain(StandardTestDispatcher()) }

    @After
    fun cleanup() { Dispatchers.resetMain() }

    @Test
    fun rapidMuteTogglesUseCurrentEngineStateBeforeCollectionRuns() = runTest {
        val engine = FakeStreamEngine()
        val viewModel = CameraViewModel(FakeStreamDestinationStore.holding(null), noLogo)
        viewModel.bind(engine, MutableStateFlow(ThermalState()))
        viewModel.toggleMicrophone()
        assertTrue(engine.state.value.microphoneMuted)
        viewModel.toggleMicrophone()
        assertFalse(engine.state.value.microphoneMuted)
        viewModel.switchCamera()
        assertEquals(1, engine.switches)
        runCurrent()
        assertFalse(viewModel.state.value!!.microphoneMuted)
        viewModel.unbind()
    }

    @Test
    fun rebindDropsOldEngineUpdatesWithoutEndingItsSession() = runTest {
        val oldEngine = FakeStreamEngine()
        val newEngine = FakeStreamEngine()
        val viewModel = CameraViewModel(FakeStreamDestinationStore.holding(null), noLogo)
        viewModel.bind(oldEngine, MutableStateFlow(ThermalState()))
        runCurrent()
        viewModel.bind(newEngine, MutableStateFlow(ThermalState()))
        oldEngine.state.value = oldEngine.state.value.copy(camera = CameraStatus.Error("old"))
        newEngine.state.value = newEngine.state.value.copy(camera = CameraStatus.Open)
        runCurrent()
        assertEquals(CameraStatus.Open, viewModel.state.value!!.camera)
        assertEquals(1, oldEngine.detached)
        assertEquals(0, oldEngine.stopped)
        assertEquals(0, oldEngine.released)
        viewModel.unbind()
        newEngine.state.value = newEngine.state.value.copy(camera = CameraStatus.Closed)
        runCurrent()
        assertNull(viewModel.state.value)
        assertEquals(0, newEngine.released)
    }

    private val noLogo = LogoDecoder { _, _, _ -> null }

    private val youtube = (StreamDestination.parse(StreamDestination.YOUTUBE_RTMPS_SERVER, "abcd-1234")
        as DestinationResult.Valid).destination

    @Test
    fun goLiveStreamsToTheSavedDestinationOnce() = runTest {
        val engine = FakeStreamEngine()
        val viewModel = CameraViewModel(FakeStreamDestinationStore.holding(youtube), noLogo)
        viewModel.bind(engine, MutableStateFlow(ThermalState()))
        runCurrent()
        assertEquals(listOf(StreamConnection.legacy(youtube)), viewModel.connections.value)
        viewModel.goLive()
        viewModel.goLive()
        assertEquals(listOf(youtube), engine.started)
        viewModel.stopStream()
        assertEquals(1, engine.stopped)
        assertFalse(engine.state.value.streamActive)
        viewModel.unbind()
    }

    @Test
    fun goLiveNeedsADestinationAndAnAcceptedProfile() = runTest {
        val engine = FakeStreamEngine()
        val viewModel = CameraViewModel(FakeStreamDestinationStore.holding(null), noLogo)
        viewModel.bind(engine, MutableStateFlow(ThermalState()))
        runCurrent()
        assertEquals(emptyList<StreamConnection>(), viewModel.connections.value)
        viewModel.goLive()
        assertTrue(engine.started.isEmpty())

        viewModel.saveConnection(null, "Studio", youtube.server, youtube.streamKey)
        engine.state.value = engine.state.value.copy(profileError = "rejected")
        viewModel.goLive()
        assertTrue(engine.started.isEmpty())
        viewModel.unbind()
    }

    @Test
    fun goLiveIsRefusedAtCriticalTemperatureAndAllowedOnceCooled() = runTest {
        val engine = FakeStreamEngine()
        val thermal = MutableStateFlow(ThermalState(level = ThermalLevel.CRITICAL))
        val viewModel = CameraViewModel(FakeStreamDestinationStore.holding(youtube), noLogo)
        viewModel.bind(engine, thermal)
        runCurrent()
        viewModel.goLive()
        assertTrue(engine.started.isEmpty())
        thermal.value = ThermalState(level = ThermalLevel.SEVERE)
        viewModel.goLive()
        assertEquals(listOf(youtube), engine.started)
        runCurrent()
        assertEquals(ThermalLevel.SEVERE, viewModel.thermal.value.level)
        viewModel.unbind()
    }

    @Test
    fun unreadableLogoIsReportedAndLeavesTheOutputUnchanged() = runTest {
        val engine = FakeStreamEngine()
        val viewModel = CameraViewModel(FakeStreamDestinationStore.holding(null), noLogo)
        viewModel.bind(engine, MutableStateFlow(ThermalState()))
        viewModel.pickLogo("content://media/picker/0/1")
        runCurrent()
        assertTrue(viewModel.logoFailed.value)
        assertNull(engine.state.value.logoOverlay)
        viewModel.dismissLogoFailure()
        assertFalse(viewModel.logoFailed.value)
        viewModel.unbind()
    }

    @Test
    fun invalidDestinationIsReportedAndNotPersisted() = runTest {
        val store = FakeStreamDestinationStore.holding(youtube)
        val viewModel = CameraViewModel(store, noLogo)
        runCurrent()
        assertEquals(DestinationProblem.KEY_BLANK, viewModel.saveConnection(null, "Studio", youtube.server, " "))
        runCurrent()
        assertEquals(listOf(StreamConnection.legacy(youtube)), viewModel.connections.value)
        assertTrue(store.saved.isEmpty())
    }

    @Test
    fun cannotOverwriteConnectionsWhileLoading() = runTest {
        val store = FakeStreamDestinationStore()
        val model = CameraViewModel(store, noLogo)
        runCurrent()
        assertNull(model.connections.value)
        assertEquals(DestinationProblem.LOADING, model.saveConnection(null, "Local", "rtmp://lan/live/irl", ""))
        store.loaded.complete(listOf(StreamConnection.legacy(youtube)))
        runCurrent()
        assertEquals(youtube, model.connections.value!!.single().destination)
        assertTrue(store.saved.isEmpty())
    }

    @Test
    fun manageConnectionsAndStreamToTheRestoredSelection() = runTest {
        val store = FakeStreamDestinationStore.holding(youtube)
        val model = CameraViewModel(store, noLogo)
        runCurrent()
        val url = "rtmp://192.168.1.5:1935/live/irl"
        assertNull(model.saveConnection(null, "Local", url, ""))
        val local = model.connections.value!!.first()
        assertEquals(url, local.destination.endpoint)
        assertEquals(DestinationProblem.NAME_TAKEN, model.saveConnection(null, " local ", url, ""))
        assertNull(model.saveConnection(local, "LAN", url, ""))
        runCurrent()
        assertEquals(listOf("LAN", "YouTube"), store.saved.last().map { it.name })

        val engine = FakeStreamEngine()
        val restored = CameraViewModel(store, noLogo)
        restored.bind(engine, MutableStateFlow(ThermalState()))
        runCurrent()
        val (lan, studio) = restored.connections.value!!
        restored.goLive()
        restored.deleteConnection(lan)
        assertEquals(lan, restored.connections.value!!.first())
        restored.stopStream()
        restored.selectConnection(studio)
        restored.goLive()
        assertEquals(listOf(url, youtube.endpoint), engine.started.map { it.endpoint })
        restored.stopStream()
        restored.deleteConnection(studio)
        assertEquals(listOf(lan), restored.connections.value)
        restored.deleteConnection(lan)
        runCurrent()
        assertTrue(store.saved.last().isEmpty())
        restored.unbind()
    }

    @Test
    fun textOverlayIsTrimmedRestyledInPlaceAndRemovedWhenBlank() = runTest {
        val engine = FakeStreamEngine()
        val viewModel = CameraViewModel(FakeStreamDestinationStore.holding(null), noLogo)
        viewModel.bind(engine, MutableStateFlow(ThermalState()))
        viewModel.setTextOverlay("  Hello Bengaluru  ", OverlayAnchor.TOP_LEFT)
        val first = engine.state.value.textOverlay!!
        assertEquals("Hello Bengaluru", first.text)
        assertEquals(OverlayAnchor.TOP_LEFT, first.anchor)

        viewModel.setTextOverlay("Day 2", OverlayAnchor.BOTTOM_CENTER)
        assertEquals(first.copy(text = "Day 2", anchor = OverlayAnchor.BOTTOM_CENTER), engine.state.value.textOverlay)

        viewModel.setTextOverlay("   ", OverlayAnchor.BOTTOM_CENTER)
        assertNull(engine.state.value.textOverlay)
        viewModel.unbind()
    }
}
