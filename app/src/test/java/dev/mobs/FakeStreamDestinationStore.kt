package dev.mobs

import dev.mobs.storage.StreamConnection
import dev.mobs.storage.StreamDestinationStore
import dev.mobs.stream.StreamDestination
import kotlinx.coroutines.CompletableDeferred

class FakeStreamDestinationStore : StreamDestinationStore {
    val loaded = CompletableDeferred<List<StreamConnection>>()
    val saved = mutableListOf<List<StreamConnection>>()

    override suspend fun load() = saved.lastOrNull() ?: loaded.await()

    override suspend fun save(connections: List<StreamConnection>): Boolean {
        saved += connections
        return true
    }

    companion object {
        fun holding(destination: StreamDestination?) =
            FakeStreamDestinationStore().apply { loaded.complete(listOfNotNull(destination?.let(StreamConnection::legacy))) }
    }
}
