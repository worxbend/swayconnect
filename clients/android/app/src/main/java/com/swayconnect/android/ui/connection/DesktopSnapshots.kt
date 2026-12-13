package com.swayconnect.android.ui.connection

import com.swayconnect.android.data.CachedDesktop
import com.swayconnect.android.data.DesktopCache
import com.swayconnect.protocol.Desktop
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest

/** The desktop cache of docs/UX.md 17.9: the newest live state is written 2 s after it stops changing. */
internal class DesktopSnapshots(private val cache: DesktopCache) {
    /** A live desktop state to write to the cache, with what decides its titles. */
    private class Snapshot(val fp: String, val desktop: Desktop, val seenAtMs: Long, val keepTitles: Boolean)

    private val newest = MutableStateFlow<Snapshot?>(null)

    fun offer(fp: String, desktop: Desktop, seenAtMs: Long, keepTitles: Boolean) {
        newest.value = Snapshot(fp, desktop, seenAtMs, keepTitles)
    }

    fun cached(fp: String): CachedDesktop? = cache.load(fp)

    /** Drops the snapshot that waits and deletes the file, which may hold window titles. */
    @Throws(IOException::class)
    fun clear() {
        newest.value = null
        // Under the lock of the writer: a snapshot write that is under way cannot bring the file back.
        synchronized(cache) { cache.clear() }
    }

    /** Writes snapshots until the caller is cancelled. */
    suspend fun run() {
        newest.collectLatest { snapshot ->
            if (snapshot == null) return@collectLatest
            delay(SNAPSHOT_DELAY_MS)
            try {
                synchronized(cache) {
                    // A forget since the delay ended replaced the snapshot with null.
                    if (newest.value === snapshot) {
                        cache.save(snapshot.fp, snapshot.desktop, snapshot.seenAtMs, snapshot.keepTitles)
                    }
                }
            } catch (e: IOException) {
                // Only the dimmed preview of the next start is lost; the live state is unaffected.
            }
        }
    }

    private companion object {
        const val SNAPSHOT_DELAY_MS = 2_000L
    }
}
