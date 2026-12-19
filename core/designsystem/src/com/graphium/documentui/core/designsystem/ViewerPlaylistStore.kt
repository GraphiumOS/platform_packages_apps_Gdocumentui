package com.graphium.documentui.core.designsystem

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * In-memory handoff store for large category/folder sibling file lists opened in the Document Viewer,
 * avoiding Binder TransactionTooLargeException when a category contains thousands of files.
 */
object ViewerPlaylistStore {
    private val seq = AtomicLong(1L)
    private val sessions = ConcurrentHashMap<String, List<String>>()

    fun put(paths: List<String>): String? {
        if (paths.isEmpty()) return null
        // Keep map bounded to recent sessions
        if (sessions.size > 16) {
            sessions.clear()
        }
        val id = "pl_${seq.getAndIncrement()}"
        sessions[id] = paths.toList()
        return id
    }

    fun get(sessionId: String?): List<String> {
        if (sessionId.isNullOrBlank()) return emptyList()
        return sessions[sessionId].orEmpty()
    }
}
