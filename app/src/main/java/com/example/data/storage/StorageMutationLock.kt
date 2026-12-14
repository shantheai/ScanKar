package com.example.data.storage

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * SEC-06: Process-wide coroutine mutex serializing mutating document storage operations
 * (imports, appends, deletes, backup restores, and orphan pruning) so an in-flight import
 * can never race with orphan directory cleanup.
 *
 * Note: Kotlin [Mutex] is non-reentrant; internal helper methods called while holding the lock
 * must never re-acquire it.
 */
@Singleton
class StorageMutationLock @Inject constructor() {
    private val mutex = Mutex()

    suspend inline fun <T> withLock(owner: Any? = null, action: () -> T): T {
        return rawMutex().withLock(owner, action)
    }

    @PublishedApi
    internal fun rawMutex(): Mutex = mutex
}
