package org.telegram.utils.proxy;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ProxySettingsTest {
    private static ProxySettings make(ProxySettings.Type type, int port) {
        return ProxySettings.builder().setType(type).setAddress("::1").setPort(port).build();
    }

    @Test
    public void acceptsBothEndsOfThePortRange() {
        for (ProxySettings.Type type : new ProxySettings.Type[]{ProxySettings.Type.SOCKS5, ProxySettings.Type.MTPROTO}) {
            assertTrue(make(type, 1).isValid());
            assertTrue(make(type, 65535).isValid());
        }
    }

    @Test
    public void rejectsPortsThatWouldWrapInNativeCode() {
        for (ProxySettings.Type type : new ProxySettings.Type[]{ProxySettings.Type.SOCKS5, ProxySettings.Type.MTPROTO}) {
            for (int port : new int[]{-1, 0, 65536, 65537, Integer.MAX_VALUE}) {
                assertFalse(make(type, port).isValid());
            }
        }
    }

    @Test
    public void missingServerIsInvalidEvenWithAValidPort() {
        assertFalse(ProxySettings.builder().setAddress(null).setPort(1080).build().isValid());
    }
}
