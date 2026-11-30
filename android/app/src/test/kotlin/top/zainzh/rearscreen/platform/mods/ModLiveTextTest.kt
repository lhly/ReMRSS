package top.zainzh.rearscreen.platform.mods

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import top.zainzh.rearscreen.platform.SessionOwner
import top.zainzh.rearscreen.platform.SessionPrincipal

class ModLiveTextTest {
    private fun owner(id: String) = SessionOwner(123, "top.zainzh.rearscreen", "cert",
        SessionPrincipal.SignedMod("author", id, "install"))

    @Test fun composedInputStaysOnMainUntilCommitted() {
        val stream = ModLiveTextStream()
        stream.update(TextFieldValue("你好", TextRange(2)))
        stream.update(TextFieldValue("你好shijie", TextRange(8), TextRange(2, 8)))
        assertEquals(ModLiveTextFrame("你好", 2), stream.frame)
        stream.update(TextFieldValue("你好世界", TextRange(4)))
        assertEquals(ModLiveTextFrame("你好世界", 4), stream.frame)
        stream.update(TextFieldValue("你好界", TextRange(2)))
        assertEquals(ModLiveTextFrame("你好界", 2), stream.frame)
        stream.update(TextFieldValue("x".repeat(LIVE_TEXT_LIMIT + 1)))
        assertEquals(ModLiveTextFrame("你好界", 2), stream.frame)
    }

    @Test fun onlyExactRearLeaseCanReadAndOldCleanupCannotRemoveNewWriter() {
        val sessions = ModLiveTextSessions()
        val route = ModLiveTextRoute(owner("one"), "lease")
        val old = ModLiveTextStream()
        sessions.attach(route, old)
        assertSame(old, sessions.stream(route))
        assertNull(sessions.stream(route.copy(owner = owner("other"))))
        assertNull(sessions.stream(route.copy(sessionId = "other")))
        val next = ModLiveTextStream()
        var closed = 0
        sessions.attach(route, next) { closed++ }
        sessions.detach(route, old)
        assertSame(next, sessions.stream(route))
        sessions.close(route)
        assertNull(sessions.stream(route))
        sessions.close(route)
        assertEquals(1, closed)
    }
}
