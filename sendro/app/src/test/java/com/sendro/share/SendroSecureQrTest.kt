package com.sendro.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class SendroSecureQrTest {
    @Test fun parsesPrivateAddressAnd256BitPairingToken() {
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32) { it.toByte() })
        val parsed = SendroQrAddress.parseSecure("sendro://connect?host=192.168.1.25&port=43821&token=$token")
        assertNotNull(parsed)
        assertEquals("192.168.1.25", parsed!!.host)
        assertEquals(token, parsed.token)
    }

    @Test fun rejectsLegacyUnauthenticatedQr() {
        assertNull(SendroQrAddress.parseSecure("sendro://connect?host=192.168.1.25&port=43821"))
    }

    @Test fun rejectsPublicAddressAndMalformedToken() {
        assertNull(SendroQrAddress.parseSecure("sendro://connect?host=8.8.8.8&port=43821&token=" + "A".repeat(43)))
        assertNull(SendroQrAddress.parseSecure("sendro://connect?host=192.168.1.25&port=43821&token=short"))
    }

    @Test fun receiverVaultInstallsAndConsumesQrTokenExactlyOnce() {
        val issuer = PairingTokenVault()
        val receiver = PairingTokenVault()
        val token = issuer.issue()
        assertTrue(receiver.install(token))
        val bytes = Base64.getUrlDecoder().decode(token)
        assertTrue(receiver.consumeBytes(bytes))
        assertFalse(receiver.consumeBytes(bytes))
    }

    @Test fun rejectsMalformedInstalledToken() {
        val vault = PairingTokenVault()
        assertFalse(vault.install("invalid"))
    }
}
