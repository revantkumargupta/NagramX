package org.telegram.messenger;

import java.net.SocketTimeoutException;
import java.util.concurrent.TimeUnit;

/** A stream may be notified between checking its downloaded range and going to sleep. */
final class StreamDataWaiter {
    static final long TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(20);
    private long generation;

    synchronized long snapshot() {
        return generation;
    }

    synchronized void signal() {
        generation++;
        notifyAll();
    }

    synchronized boolean awaitChange(long observed, long deadline) throws InterruptedException, SocketTimeoutException {
        long remaining = deadline - System.nanoTime();
        if (remaining <= 0) {
            throw new SocketTimeoutException("No data at the requested media offset");
        }
        if (observed == generation) {
            // A paused or replaced download may no longer send events to this reader.
            TimeUnit.NANOSECONDS.timedWait(this, Math.min(remaining, TimeUnit.SECONDS.toNanos(1)));
        }
        return observed != generation;
    }
}
