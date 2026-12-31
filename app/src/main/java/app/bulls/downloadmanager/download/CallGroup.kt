package app.bulls.downloadmanager.download

import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.Call

/** The open connections of one download, so pausing can close all of them at once. */
class CallGroup {
    private val calls: MutableSet<Call> = Collections.newSetFromMap(ConcurrentHashMap<Call, Boolean>())

    fun add(call: Call) = calls.add(call)
    fun remove(call: Call) = calls.remove(call)

    /** A blocked network read ignores cancellation, so closing the calls is what makes pause instant. */
    fun closeOnCancel(scope: CoroutineScope): Job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            calls.forEach { it.cancel() }
        }
    }
}

/** Limits how many connections run at once. It shrinks when a site refuses parallel downloads. */
class ConnectionGate(max: Int) {
    private val limit = AtomicInteger(max.coerceAtLeast(1))
    private val active = AtomicInteger(0)
    val isSingle: Boolean get() = limit.get() == 1

    suspend fun enter() {
        while (true) {
            val now = active.get()
            if (now < limit.get() && active.compareAndSet(now, now + 1)) return
            delay(50)
        }
    }

    fun leave() {
        active.decrementAndGet()
    }

    fun useSingle() = limit.set(1)
}
