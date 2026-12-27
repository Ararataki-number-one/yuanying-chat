package local.pocketchat

import kotlinx.coroutines.*

fun main() = runBlocking {
    val owner = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    try {
        repeat(32) {
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val resumed = CompletableDeferred<Boolean>()
            val sheet = launch {
                resetSubscription(owner, {
                    started.complete(Unit)
                    release.await()
                }) { resumed.complete(true) }
            }
            withTimeout(5000) { started.await() }
            sheet.cancelAndJoin()
            check(!resumed.isCompleted)
            release.complete(Unit)
            check(withTimeout(5000) { resumed.await() })
        }
    } finally { owner.cancel() }

    val pending = SearchTicket("A", 1, 1)
    val late = CompletableDeferred<Unit>()
    val result = async {
        late.await()
        pending.current("A", 1, 3)
    }
    check(!pending.current("B", 1, 1) && !pending.current("A", 2, 1))
    late.complete(Unit)
    check(!result.await() && pending.current("A", 1, 1))

    var updates = 0
    val inbox = InboxSubscription { updates++ }
    inbox.changed()
    val queued = launch { inbox.changed() }
    inbox.dispose()
    queued.join()
    check(updates == 1)
    println("Wave6 Kotlin P2-03/07/11 PASS ABA, disposed inbox callback and 32 cancelled diagnostic waits")
}
