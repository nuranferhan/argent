package com.argent.client.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SecureTransportTest {
    @Test
    fun cleartextIsLimitedToLocalAddresses() {
        listOf("localhost", "127.0.0.1", "10.0.2.2", "192.168.1.20", "172.31.0.5").forEach { assertTrue(isTransportAllowed("http", it), it) }
        listOf("example.com", "10.example.com", "8.8.8.8", "172.32.0.1").forEach { assertFalse(isTransportAllowed("http", it), it) }
        assertTrue(isTransportAllowed("wss", "example.com"))
        assertFalse(isTransportAllowed("ws", "example.com"))
    }
}
