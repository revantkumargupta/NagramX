package org.telegram.tgnet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.telegram.tgnet.ConnectionsManager.ResolvedDomain;

import java.util.Arrays;
import java.util.Collections;

public class ResolvedDomainTest {
    @Test
    public void failedLookupDoesNotCreateCacheEntry() {
        assertNull(ResolvedDomain.create(Collections.emptyList(), 100));
        assertNull(ResolvedDomain.create(Arrays.asList(null, "", "proxy.example.", "256.0.0.1"), 100));
    }

    @Test
    public void aliasesAreNeverReturnedInsteadOfAnAddress() {
        ResolvedDomain result = ResolvedDomain.create(Arrays.asList("alias.example.", "192.0.2.1"), 100);
        assertEquals("192.0.2.1", result.getAddress());
    }

    @Test
    public void acceptsCompressedAndMappedIpv6() {
        for (String address : new String[]{"::1", "2001:db8::a", "::ffff:192.0.2.1"}) {
            assertEquals(address, ResolvedDomain.create(Collections.singletonList(address), 100).getAddress());
        }
    }

    @Test
    public void successfulLookupExpiresAfterFiveMinutes() {
        ResolvedDomain result = ResolvedDomain.create(Collections.singletonList("192.0.2.1"), 100);
        assertTrue(result.isFresh(100));
        assertTrue(result.isFresh(300099));
        assertFalse(result.isFresh(300100));
    }
}
