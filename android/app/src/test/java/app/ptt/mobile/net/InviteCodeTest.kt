package app.ptt.mobile.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InviteCodeTest {
    @Test fun newFragmentLink() = assertEquals("AbCd1234_-xy", ApiClient.parseInviteCode("https://ptt-prototype.onrender.com/join#code=AbCd1234_-xy"))
    @Test fun oldQueryLink() = assertEquals("AbCd1234", ApiClient.parseInviteCode("https://x.example/join?code=AbCd1234"))
    @Test fun oldQueryWithMore() = assertEquals("AbCd1234", ApiClient.parseInviteCode("https://x.example/join?a=1&code=AbCd1234&b=2"))
    @Test fun rawCode() = assertEquals("AbCd1234", ApiClient.parseInviteCode("  AbCd1234 "))
    @Test fun tooShort() = assertNull(ApiClient.parseInviteCode("https://x.example/join#code=abc"))
    @Test fun garbage() = assertNull(ApiClient.parseInviteCode("hello world"))
    @Test fun injected() = assertNull(ApiClient.parseInviteCode("https://x.example/join#code=AbCd1234<script>"))
}
