package com.sendro.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SendroQrAddressTest {
    @Test fun acceptsPrivateLanAddresses() {
        assertEquals("192.168.1.25", SendroQrAddress.parse("sendro://connect?host=192.168.1.25&port=43821"))
        assertEquals("10.0.0.4", SendroQrAddress.parse("sendro://connect?host=10.0.0.4&port=43821"))
        assertEquals("172.20.10.2", SendroQrAddress.parse("sendro://connect?host=172.20.10.2&port=43821"))
        assertEquals("169.254.4.2", SendroQrAddress.parse("sendro://connect?host=169.254.4.2&port=43821"))
    }

    @Test fun rejectsUnexpectedUriComponents() {
        assertNull(SendroQrAddress.parse("sendro://connect/path?host=192.168.1.2&port=43821"))
        assertNull(SendroQrAddress.parse("sendro://user@connect?host=192.168.1.2&port=43821"))
        assertNull(SendroQrAddress.parse("sendro://connect:1234?host=192.168.1.2&port=43821"))
        assertNull(SendroQrAddress.parse("sendro://connect?host=192.168.1.2&port=43821#fragment"))
        assertNull(SendroQrAddress.parse("sendro://connect?host=&port=43821"))
        assertNull(SendroQrAddress.parse("sendro://connect?host=192.168.1.2"))
        assertNull(SendroQrAddress.parse("sendro://connect?host=192.168.1.2&port="))
        assertNull(SendroQrAddress.parse("sendro://connect?host=192.168.1.2&&port=43821"))
    }

    @Test fun rejectsExternalOrMalformedAddresses() {
        assertNull(SendroQrAddress.parse("sendro://connect?host=8.8.8.8&port=43821"))
        assertNull(SendroQrAddress.parse("sendro://connect?host=192.168.1.2&port=80"))
        assertNull(SendroQrAddress.parse("sendro://connect?host=localhost&port=43821"))
        assertNull(SendroQrAddress.parse("sendro://connect?host=192.168.1.999&port=43821"))
        assertNull(SendroQrAddress.parse("sendro://connect?host=+192.168.1.2&port=43821"))
        assertNull(SendroQrAddress.parse("sendro://connect?host=192.168.1.-2&port=43821"))
        assertNull(SendroQrAddress.parse("sendro://connect?host=192.168.001.2&port=43821"))
        assertNull(SendroQrAddress.parse("https://connect?host=192.168.1.2&port=43821"))
        assertNull(SendroQrAddress.parse("sendro://connect?host=192.168.1.2&host=10.0.0.2&port=43821"))
        assertNull(SendroQrAddress.parse("sendro://connect?host=192.168.1.2&port=43821&extra=1"))
    }
}
