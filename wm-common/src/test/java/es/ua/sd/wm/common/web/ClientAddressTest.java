package es.ua.sd.wm.common.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ClientAddressTest {

    @Test
    void behindRailwayTheRealIpHeaderWins() {
        assertEquals("88.1.2.3", ClientAddress.of("88.1.2.3", "10.0.0.1", "100.64.0.2"));
    }

    @Test
    void withoutRealIpTheFirstForwardedAddressIsUsed() {
        assertEquals("88.1.2.3", ClientAddress.of(null, "88.1.2.3, 10.0.0.1", "100.64.0.2"));
    }

    @Test
    void withoutProxyTheConnectionAddressIsUsed() {
        assertEquals("192.168.1.20", ClientAddress.of(null, " ", "192.168.1.20"));
    }
}
