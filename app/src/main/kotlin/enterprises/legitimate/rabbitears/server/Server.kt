package enterprises.legitimate.rabbitears.server

import kotlinx.coroutines.flow.MutableStateFlow

enum class ServerState {
    STOPPED,
    STARTING,
    RUNNING,
    FAILED,
}

/** The server's state as ServerService runs it, for the screen to show. */
object Server {
    val state = MutableStateFlow(ServerState.STOPPED)
    val health = MutableStateFlow<Health?>(null)
    val log = LogBuffer()
}
