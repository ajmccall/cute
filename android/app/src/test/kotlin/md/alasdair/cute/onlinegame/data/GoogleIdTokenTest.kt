package md.alasdair.cute.onlinegame.data

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GoogleIdTokenTest {
    private fun token(payload: String): String {
        fun part(json: String) = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(json.toByteArray(Charsets.UTF_8))
        return "${part("""{"alg":"RS256","typ":"JWT"}""")}.${part(payload)}.signature"
    }

    @Test
    fun `reads the top-level Google subject without verifying the token`() {
        val idToken = token(
            """{"iss":"https://accounts.google.com","sub":"109876543210987654321",""" +
                """"email":"ada@example.test","aud":"client"}"""
        )

        assertEquals("109876543210987654321", GoogleIdToken.subject(idToken))
    }

    @Test
    fun `ignores a nested claim named sub and keeps the top-level subject`() {
        val idToken = token(
            """{"profile":{"sub":"nested"},"list":[{"sub":"also-nested"}],""" +
                """"sub":"real-subject","exp":123}"""
        )

        assertEquals("real-subject", GoogleIdToken.subject(idToken))
    }

    @Test
    fun `a malformed token or blank subject has no Player key`() {
        assertNull(GoogleIdToken.subject("not-a-jwt"))
        assertNull(GoogleIdToken.subject("a.!!!.c"))
        assertNull(GoogleIdToken.subject(token("""{"iss":"issuer"}""")))
        assertNull(GoogleIdToken.subject(token("""{"sub":"  "}""")))
        assertNull(GoogleIdToken.subject("${token("""{"sub":"x"}""")}.extra"))
    }
}
