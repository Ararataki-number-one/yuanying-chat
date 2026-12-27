package local.pocketchat

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async

/** Only the wait belongs to the diagnostic sheet. Repair always belongs to the service scope. */
internal suspend fun resetSubscription(
    owner: CoroutineScope,
    disconnect: suspend () -> Unit,
    restore: () -> Unit,
) {
    owner.async {
        try {
            disconnect()
        } finally {
            restore()
        }
    }.await()
}

internal data class SearchTicket(val query: String, val scope: Int, val request: Long) {
    fun current(text: String, kind: Int, token: Long) =
        text == query && kind == scope && token == request
}

/** Callback delivery and disposal are serialized on the UI thread. */
internal class InboxSubscription(private val refresh: () -> Unit) {
    private var active = true
    fun changed() { if (active) refresh() }
    fun dispose() { active = false }
}
