package dev.mobs.storage

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import dev.mobs.stream.DestinationResult
import dev.mobs.stream.StreamDestination
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionStoreDeviceTest {
    @Test
    fun encryptedConnectionsKeepSelectionAndSupportDeletion() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = app.getSharedPreferences("test_connections", Context.MODE_PRIVATE)
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) = prefs
        }
        val local = StreamConnection("LAN", (StreamDestination.parse("rtmp://192.168.1.5/live/irl", "")
            as DestinationResult.Valid).destination)
        val youtube = StreamConnection("YouTube", (StreamDestination.parse(StreamDestination.YOUTUBE_RTMPS_SERVER, "test-stream-key")
            as DestinationResult.Valid).destination)
        val store = KeystoreStreamDestinationStore(context)
        try {
            assertTrue(store.save(listOf(local, youtube)))
            assertFalse(prefs.all.toString().contains("test-stream-key"))
            assertFalse(prefs.all.toString().contains(local.destination.server))
            assertEquals(listOf(local, youtube), KeystoreStreamDestinationStore(context).load())
            assertTrue(store.save(listOf(youtube, local)))
            assertEquals(listOf(youtube, local), KeystoreStreamDestinationStore(context).load())
            assertTrue(store.save(emptyList()))
            assertTrue(KeystoreStreamDestinationStore(context).load().isEmpty())
        } finally {
            app.deleteSharedPreferences("test_connections")
        }
    }
}
