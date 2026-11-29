package net.afanasev.otonfm.auth.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileEditCooldownTest {

    @Test
    fun `a new profile has no cooldown`() {
        assertEquals(0L, profileEditCooldownRemainingMs(isEdit = false, lastUpdateAt = 1_000L, now = 1_000L))
    }

    @Test
    fun `an edit with no earlier edit has no cooldown`() {
        assertEquals(0L, profileEditCooldownRemainingMs(isEdit = true, lastUpdateAt = 0L, now = 10 * PROFILE_EDIT_COOLDOWN_MS))
    }

    @Test
    fun `an edit right after the last one waits the full hour`() {
        assertEquals(PROFILE_EDIT_COOLDOWN_MS, profileEditCooldownRemainingMs(isEdit = true, lastUpdateAt = 5_000L, now = 5_000L))
    }

    @Test
    fun `an edit partway through waits the rest`() {
        assertEquals(1_000L, profileEditCooldownRemainingMs(isEdit = true, lastUpdateAt = 0L, now = PROFILE_EDIT_COOLDOWN_MS - 1_000L))
    }

    @Test
    fun `an edit after the hour has no cooldown`() {
        assertEquals(0L, profileEditCooldownRemainingMs(isEdit = true, lastUpdateAt = 0L, now = PROFILE_EDIT_COOLDOWN_MS + 1L))
    }
}
