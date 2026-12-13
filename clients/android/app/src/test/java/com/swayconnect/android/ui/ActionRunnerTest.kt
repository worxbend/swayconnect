package com.swayconnect.android.ui

import com.swayconnect.android.ui.state.PairForm
import com.swayconnect.android.ui.state.Sheet
import com.swayconnect.android.ui.state.UiState
import com.swayconnect.protocol.RequestFailedException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ActionRunnerTest {
    private val start = UiState(pair = PairForm(deviceName = "phone"))
    private val state = MutableStateFlow(start)
    private val runner = ActionRunner(state, Background(CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined))

    @Test
    fun `forbidden with a scope name opens the Locked sheet for that scope`() {
        val failure = RequestFailedException("forbidden", "", buildJsonObject { put("scope", "audio") })

        assertEquals(Sheet.Locked("audio"), runner.refusal(start, failure).sheet)
    }

    @Test
    fun `limit_reached reads retry_after_ms from the detail`() {
        val failure = RequestFailedException("limit_reached", "", buildJsonObject { put("retry_after_ms", 90_000) })

        assertEquals("Available again in 2 min.", runner.refusal(start, failure).notice)
    }

    @Test
    fun `a detail member of the wrong type is read as absent`() {
        val failure = RequestFailedException("forbidden", "", buildJsonObject { put("scope", 7) })

        val refused = runner.refusal(start, failure)

        assertNull(refused.sheet)
        assertEquals("The computer refused this.", refused.notice)
    }

    @Test
    fun `with no session an action sends nothing and shows no spinner`() {
        var sent = false

        runner.act(targetId = 5) { sent = true }

        assertFalse(sent)
        assertEquals(start, state.value)
    }
}
