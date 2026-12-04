package net.afanasev.otonfm.common.config

import com.google.firebase.installations.FirebaseInstallationsException
import com.google.firebase.installations.FirebaseInstallationsException.Status
import com.google.firebase.remoteconfig.FirebaseRemoteConfigClientException
import com.google.firebase.remoteconfig.FirebaseRemoteConfigException.Code
import com.google.firebase.remoteconfig.FirebaseRemoteConfigFetchThrottledException
import com.google.firebase.remoteconfig.FirebaseRemoteConfigServerException
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import java.io.IOException
import org.junit.Test

class RemoteConfigTest {

    @Test
    fun `parses a JSON array of strings`() {
        assertEquals(listOf("мразь", "ёбан"), parseStringList("""["мразь", "ёбан"]"""))
    }

    @Test
    fun `an unset parameter is an empty list`() {
        assertEquals(emptyList<String>(), parseStringList(""))
    }

    @Test
    fun `fails on anything else`() {
        assertThrows(SerializationException::class.java) { parseStringList("мразь, ёбан") }
        assertThrows(SerializationException::class.java) { parseStringList("""{"words": []}""") }
    }

    @Test
    fun `being offline or throttled is routine`() {
        assertTrue(isRoutineFailure(clientError(IOException("offline"))))
        assertTrue(isRoutineFailure(clientError(installationsError(Status.UNAVAILABLE))))
        assertTrue(isRoutineFailure(FirebaseRemoteConfigFetchThrottledException(0L)))
    }

    @Test
    fun `the listener failing to connect is routine`() {
        assertTrue(isRoutineFailure(FirebaseRemoteConfigClientException("no connection", Code.CONFIG_UPDATE_STREAM_ERROR)))
    }

    @Test
    fun `the listener's connection refused by the server is not routine`() {
        val refused = FirebaseRemoteConfigServerException(403, "forbidden", Code.CONFIG_UPDATE_STREAM_ERROR)
        assertFalse(isRoutineFailure(refused))
        assertEquals("http_403", failureCode(refused))
    }

    @Test
    fun `a listener error without an HTTP status reports its code`() {
        assertEquals(
            "CONFIG_UPDATE_UNAVAILABLE",
            failureCode(FirebaseRemoteConfigServerException("unavailable", Code.CONFIG_UPDATE_UNAVAILABLE)),
        )
    }

    @Test
    fun `a server error or bad config is not routine`() {
        assertFalse(isRoutineFailure(FirebaseRemoteConfigServerException(403, "forbidden")))
        assertFalse(isRoutineFailure(clientError(installationsError(Status.BAD_CONFIG))))
        assertFalse(isRoutineFailure(FirebaseRemoteConfigClientException("bad request body")))
        assertFalse(isRoutineFailure(IllegalStateException("not a Firebase error")))
    }

    @Test
    fun `a server error reports its HTTP status`() {
        assertEquals("http_403", failureCode(FirebaseRemoteConfigServerException(403, "forbidden")))
    }

    @Test
    fun `an installations error reports its status`() {
        assertEquals(
            "installations_BAD_CONFIG",
            failureCode(clientError(installationsError(Status.BAD_CONFIG))),
        )
    }

    @Test
    fun `other errors have no code`() {
        assertNull(failureCode(FirebaseRemoteConfigClientException("bad request body")))
        assertNull(failureCode(IllegalStateException("not a Firebase error")))
    }

    private fun clientError(cause: Throwable) =
        FirebaseRemoteConfigClientException("The client had an error while calling the backend!", cause)

    private fun installationsError(status: Status) = FirebaseInstallationsException("failed", status)
}
