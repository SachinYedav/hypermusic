package com.hypermusic.feature.home

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Runs on the Home view model's dispatcher. A cache read waits behind any active refresh. */
internal class HomeDiscoveryWork(private val scope: CoroutineScope) {
    private var job: Job? = null
    private var revision = 0L
    private var pendingReselection: (suspend (() -> Boolean) -> Unit)? = null

    fun invalidate() {
        revision++
        pendingReselection = null
        job?.cancel()
        job = null
    }

    fun submit(cacheOnly: Boolean, work: suspend (isCurrent: () -> Boolean) -> Unit) {
        if (cacheOnly && job?.isActive == true) {
            pendingReselection = work
            return
        }

        invalidate()
        val request = revision
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                work { request == revision }
            } finally {
                if (request == revision) {
                    job = null
                    val next = pendingReselection
                    pendingReselection = null
                    if (next != null && isActive) submit(cacheOnly = true, work = next)
                }
            }
        }
        job?.start()
    }
}
