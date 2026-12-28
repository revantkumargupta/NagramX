package org.telegram.messenger;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashSet;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

final class MediaFileExport {
    private MediaFileExport() {}

    static final class Gallery {
        int photos;
        int videos;
        int livePhotos;
        int missing;
    }

    interface Writer {
        boolean write(OutputStream output) throws IOException;
    }

    static File writeFile(File requested, Writer writer) throws IOException {
        File target = reserve(requested);
        boolean complete = false;
        try {
            try (OutputStream output = new FileOutputStream(target)) {
                if (!writer.write(output)) return null;
            }
            complete = true;
            return target;
        } finally {
            if (!complete) target.delete();
        }
    }

    // Older Android releases require the app to choose its own destination name.
    static File reserve(File requested) throws IOException {
        if (requested.createNewFile()) return requested;
        String name = requested.getName();
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; ; i++) {
            File candidate = new File(requested.getParentFile(), stem + "(" + i + ")" + extension);
            if (candidate.createNewFile()) return candidate;
        }
    }

    static boolean copy(InputStream input, OutputStream output, long size,
                        BooleanSupplier cancelled, IntConsumer progress) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        long copied = 0;
        int lastPercent = -1;
        while (!cancelled.getAsBoolean()) {
            int count = input.read(buffer);
            if (count < 0) return copied == size && !cancelled.getAsBoolean();
            output.write(buffer, 0, count);
            copied += count;
            if (progress != null && size > 0) {
                int percent = (int) Math.min(100, copied * 100 / size);
                if (percent != lastPercent) {
                    progress.accept(percent);
                    lastPercent = percent;
                }
            }
        }
        return false;
    }

    /** One export may need both the picture and the video of a live photo. */
    static final class PendingFiles {
        private final HashSet<String> names = new HashSet<>();
        private volatile boolean cancelled;
        private long lastProgress;

        synchronized void add(String name) {
            if (cancelled || name == null || name.isEmpty()) return;
            names.add(name);
            lastProgress = System.nanoTime();
        }

        synchronized boolean progress(String name) {
            if (!names.contains(name)) return false;
            lastProgress = System.nanoTime();
            return true;
        }

        synchronized void complete(String name) {
            if (names.remove(name)) {
                lastProgress = System.nanoTime();
                notifyAll();
            }
        }

        synchronized void cancel() {
            cancelled = true;
            names.clear();
            notifyAll();
        }

        boolean isCancelled() {
            return cancelled;
        }

        synchronized void await() throws InterruptedException {
            while (!names.isEmpty()) {
                long remaining = TimeUnit.MINUTES.toNanos(5) - (System.nanoTime() - lastProgress);
                if (remaining <= 0) {
                    // A removed or replaced download can stop delivering callbacks.
                    names.clear();
                    return;
                }
                TimeUnit.NANOSECONDS.timedWait(this, remaining);
            }
        }
    }
}
