package org.telegram.messenger;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.net.SocketTimeoutException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class StreamDataWaiterTest {
    @Test(timeout = 800)
    public void dataArrivingBetweenCheckAndWaitIsNotLost() throws Exception {
        StreamDataWaiter waiter = new StreamDataWaiter();
        long observed = waiter.snapshot();
        waiter.signal();
        waiter.awaitChange(observed, System.nanoTime() + StreamDataWaiter.TIMEOUT_NANOS);
    }

    @Test
    public void cancellationWakesBlockedReader() throws Exception {
        StreamDataWaiter waiter = new StreamDataWaiter();
        CountDownLatch checking = new CountDownLatch(1);
        AtomicBoolean returned = new AtomicBoolean();
        Thread reader = new Thread(() -> {
            try {
                synchronized (waiter) {
                    long observed = waiter.snapshot();
                    checking.countDown();
                    waiter.awaitChange(observed, System.nanoTime() + StreamDataWaiter.TIMEOUT_NANOS);
                }
                returned.set(true);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
        reader.start();
        assertTrue(checking.await(2, TimeUnit.SECONDS));
        waiter.signal();
        reader.join(800);
        assertTrue(returned.get());
    }

    @Test
    public void irrelevantNotificationsCannotExtendTheDeadline() throws Exception {
        StreamDataWaiter waiter = new StreamDataWaiter();
        long observed = waiter.snapshot();
        waiter.signal();
        try {
            waiter.awaitChange(observed, System.nanoTime() - 1);
            fail("Expected a bounded wait for a missing range");
        } catch (SocketTimeoutException expected) {
            // Let the player retry or report the interrupted download.
        }
    }
}
