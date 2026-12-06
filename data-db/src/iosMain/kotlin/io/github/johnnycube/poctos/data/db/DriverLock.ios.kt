package io.github.johnnycube.poctos.data.db

import platform.Foundation.NSRecursiveLock

internal actual class DriverLock {
    private val lock = NSRecursiveLock()

    actual fun <T> withLock(block: () -> T): T {
        lock.lock()
        try {
            return block()
        } finally {
            lock.unlock()
        }
    }
}
