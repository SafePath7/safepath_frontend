package com.example.safepath_test1

import com.example.safepath_test1.api.retryUnauthorized
import com.example.safepath_test1.friends.parseGuardianInvite
import com.example.safepath_test1.model.GeoPoint
import com.example.safepath_test1.session.parseCapturedAt
import com.example.safepath_test1.ui.home.JourneyTrail
import com.example.safepath_test1.wear.WearSosConfirm
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidHardeningTest {
    @Test
    fun parseGuardianInviteHandlesExtraAndReorderedQueryParams() {
        val code = "12.34." + "A".repeat(43)
        assertEquals(code, parseGuardianInvite("https://safepath.site/guardian-invite?code=$code"))
        assertEquals(code, parseGuardianInvite("https://safepath.site/guardian-invite?code=$code&utm_source=kakao"))
        assertEquals(code, parseGuardianInvite("https://safepath.site/guardian-invite?ref=share&code=$code&x=1"))
        assertNull(parseGuardianInvite("https://evil.example/guardian-invite?code=$code"))
        assertNull(parseGuardianInvite("https://safepath.site/guardian-invite?code=$code#frag"))
    }

    @Test
    fun journeyTrailAllowsNormalJoggingAndTransitWithoutWipingHistory() {
        val trail = JourneyTrail()
        // Moving ~20m every 5s (4 m/s jogging) should never freeze.
        assertTrue(trail.append(GeoPoint(37.50000, 127.00000), 1_000L))
        assertTrue(trail.append(GeoPoint(37.50018, 127.00000), 6_000L))
        assertTrue(trail.append(GeoPoint(37.50036, 127.00000), 11_000L))
        assertEquals(3, trail.snapshot().size)

        // Single huge 10km GPS glitch should be rejected while keeping existing trail.
        assertFalse(trail.append(GeoPoint(37.60000, 127.00000), 16_000L))
        assertEquals(3, trail.snapshot().size)

        // Confirmed relocation keeps prior trail points intact instead of clearing them.
        assertTrue(trail.append(GeoPoint(37.60010, 127.00000), 21_000L))
        assertTrue(trail.snapshot().size >= 4)
    }

    @Test
    fun parseCapturedAtAcceptsZAndUtcZeroOffset() {
        assertEquals(123L, parseCapturedAt("1970-01-01T00:00:00.123Z"))
        assertEquals(123L, parseCapturedAt("1970-01-01T00:00:00.123+00:00"))
        assertNull(parseCapturedAt("1970-01-01T00:00:00+09:00"))
    }

    @Test
    fun retryUnauthorizedDoesNotDoubleRetryWhenAlreadyForced() = runBlocking {
        val calls = mutableListOf<Boolean>()
        val error = retrofit2.HttpException(
            retrofit2.Response.error<Unit>(401, okhttp3.ResponseBody.create(null, ""))
        )
        try {
            retryUnauthorized<Unit>(forceRefresh = true) {
                calls.add(it)
                throw error
            }
        } catch (actual: retrofit2.HttpException) {
            assertEquals(401, actual.code())
        }
        assertEquals(listOf(true), calls)
    }

    @Test
    fun wearSosConfirmDeduplicatesSendRequestsById() {
        WearSosConfirm.reset()
        assertTrue(WearSosConfirm.claimSendRequest(1001L))
        assertFalse(WearSosConfirm.claimSendRequest(1001L))
        assertTrue(WearSosConfirm.claimSendRequest(1002L))
        WearSosConfirm.reset()
    }
}
