package org.telegram.messenger;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ProxyRotationControllerTest {
    @Test
    public void preservesSupportedTimeouts() {
        for (int index = 0; index < ProxyRotationController.ROTATION_TIMEOUTS.size(); index++) {
            assertEquals(index, ProxyRotationController.validTimeoutIndex(index));
        }
    }

    @Test
    public void invalidSavedTimeoutCannotIndexOutsideTheSlider() {
        for (int index : new int[]{-1, ProxyRotationController.ROTATION_TIMEOUTS.size(), Integer.MAX_VALUE}) {
            assertEquals(ProxyRotationController.DEFAULT_TIMEOUT_INDEX, ProxyRotationController.validTimeoutIndex(index));
        }
    }
}
