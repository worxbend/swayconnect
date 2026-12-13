package com.swayconnect.android.ui

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Starts work on the I/O dispatcher for the life of [scope]. Everything that touches a socket, a file or the
 * Keystore runs there; closing a TLS socket on the main thread is not allowed on Android.
 */
internal class Background(private val scope: CoroutineScope, private val io: CoroutineDispatcher) {
    fun launch(block: suspend CoroutineScope.() -> Unit): Job = scope.launch(io, block = block)
}
