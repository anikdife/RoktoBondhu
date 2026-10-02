package com.roktobondhu.app.push

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

data class MatchSyncEvent(
    val requestId: String,
    val event: String,
    val recipientRole: String,
    val revision: Long
)

/** In-process delivery for FCM refresh hints. The backend remains authoritative. */
object MatchSyncBus {
    private val listeners = CopyOnWriteArraySet<(MatchSyncEvent) -> Boolean>()
    private val latestRevisions = ConcurrentHashMap<String, Long>()

    fun subscribe(listener: (MatchSyncEvent) -> Boolean) { listeners += listener }
    fun unsubscribe(listener: (MatchSyncEvent) -> Boolean) { listeners -= listener }

    fun publish(event: MatchSyncEvent): Boolean {
        if (event.revision > 0) {
            val previous = latestRevisions[event.requestId] ?: -1L
            if (event.revision <= previous) return listeners.isNotEmpty()
            latestRevisions[event.requestId] = event.revision
        }
        return listeners.any { runCatching { it(event) }.getOrDefault(false) }
    }
}