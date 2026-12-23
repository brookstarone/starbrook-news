package com.makrydensystems.news.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * Lane B Build 51: account traffic rides Cloudflare shelf-auth D1,
 * never the egress-restricted Supabase project. Pins the one base
 * URL every Lane B call site shares, and the legacy-session
 * detection that forces one fresh sign-in instead of a signed-in
 * shell whose every call 401s.
 */
class CloudflarePortalTest {

    private fun jwt(payloadJson: String): String {
        val enc = Base64.getUrlEncoder().withoutPadding()
        val head = enc.encodeToString("""{"alg":"HS256","typ":"JWT"}""".toByteArray())
        val body = enc.encodeToString(payloadJson.toByteArray())
        return "$head.$body.signature"
    }

    @Test
    fun portalApiBaseIsCloudflareNotSupabase() {
        assertEquals("https://makrydensystems.com/api/sb", PORTAL_API_BASE)
        assertFalse(PORTAL_API_BASE.contains("supabase"))
    }

    @Test
    fun cloudflareTokenIsNotLegacyAndCarriesUserId() {
        // Shape minted by the /api/sb handler: sub/email/role/aud,
        // no iss.
        val token = jwt(
            """{"sub":"user-123","email":"a@example.com",""" +
                """"role":"authenticated","aud":"authenticated","exp":9999999999}""",
        )
        assertFalse(PortalAuth.isLegacySupabaseToken(token))
        assertEquals("user-123", PortalAuth.userIdFromToken(token))
    }

    @Test
    fun supabaseTokenIsLegacy() {
        val token = jwt(
            """{"iss":"https://example.supabase.co/auth/v1",""" +
                """"sub":"user-123","aud":"authenticated"}""",
        )
        assertTrue(PortalAuth.isLegacySupabaseToken(token))
        assertEquals("user-123", PortalAuth.userIdFromToken(token))
    }

    @Test
    fun garbageTokenYieldsNoUserAndIsNotLegacy() {
        assertEquals("", PortalAuth.userIdFromToken(""))
        assertEquals("", PortalAuth.userIdFromToken("not-a-jwt"))
        assertFalse(PortalAuth.isLegacySupabaseToken("not-a-jwt"))
    }
}
