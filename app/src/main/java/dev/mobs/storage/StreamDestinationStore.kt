package dev.mobs.storage

import dev.mobs.stream.StreamDestination

data class StreamConnection(val name: String, val destination: StreamDestination) {
    companion object {
        fun legacy(destination: StreamDestination) = StreamConnection(
            if (destination.server == StreamDestination.YOUTUBE_RTMPS_SERVER) "YouTube" else "My stream",
            destination,
        )
    }
}

/** The selected connection comes first, followed by the other saved connections. */
interface StreamDestinationStore {
    suspend fun load(): List<StreamConnection>
    suspend fun save(connections: List<StreamConnection>): Boolean
}
