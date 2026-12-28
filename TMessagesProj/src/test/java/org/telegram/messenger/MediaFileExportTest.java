package org.telegram.messenger;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class MediaFileExportTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test public void duplicateNamesNeverOverwriteOlderDownloads() throws Exception {
        File requested = new File(folder.getRoot(), "clip.2026.mp4");
        ArrayList<File> saved = new ArrayList<>();
        for (int i = 0; i < 15; i++) {
            byte[] bytes = {(byte) i};
            saved.add(MediaFileExport.writeFile(requested, output -> {
                output.write(bytes);
                return true;
            }));
        }
        assertEquals("clip.2026(14).mp4", saved.get(14).getName());
        for (int i = 0; i < saved.size(); i++) {
            assertArrayEquals(new byte[]{(byte) i}, Files.readAllBytes(saved.get(i).toPath()));
        }
    }

    @Test public void partialReadsProduceACompleteCopyAndAccurateProgress() throws Exception {
        File requested = new File(folder.getRoot(), "voice.ogg");
        byte[] data = new byte[139875];
        new Random(44).nextBytes(data);
        ByteArrayInputStream input = new ByteArrayInputStream(data) {
            @Override public int read(byte[] bytes, int offset, int length) {
                return super.read(bytes, offset, Math.min(617, length));
            }
        };
        ArrayList<Integer> progress = new ArrayList<>();
        File result = MediaFileExport.writeFile(requested, output ->
                MediaFileExport.copy(input, output, data.length, () -> false, progress::add));
        assertArrayEquals(data, Files.readAllBytes(result.toPath()));
        assertEquals(100, (int) progress.get(progress.size() - 1));
        for (int i = 1; i < progress.size(); i++) assertTrue(progress.get(i) > progress.get(i - 1));
    }

    @Test public void cancellationFailureAndTruncationLeaveNoPartialFiles() throws Exception {
        File requested = new File(folder.getRoot(), "video");
        byte[] data = new byte[135678];
        AtomicBoolean cancel = new AtomicBoolean();
        assertNull(MediaFileExport.writeFile(requested, output ->
                MediaFileExport.copy(new ByteArrayInputStream(data), output, data.length, cancel::get, p -> cancel.set(true))));
        assertTrue(cancel.get());
        assertFalse(requested.exists());
        assertNull(MediaFileExport.writeFile(requested, output ->
                MediaFileExport.copy(new ByteArrayInputStream(data), output, data.length + 1, () -> false, null)));
        assertFalse(requested.exists());
        assertThrows(IOException.class, () -> MediaFileExport.writeFile(requested, output -> {
            output.write(1);
            throw new IOException("Write interrupted");
        }));
        assertEquals(0, folder.getRoot().list().length);
    }

    @Test(timeout = 2000) public void livePhotoWaitsForBothFilesAndIgnoresUnrelatedEvents() throws Exception {
        MediaFileExport.PendingFiles files = new MediaFileExport.PendingFiles();
        files.add("photo");
        files.add("video");
        files.complete("photo");
        files.complete("photo");
        assertFalse(files.progress("other"));
        assertTrue(files.progress("video"));
        files.complete("video");
        files.await();
        assertFalse(files.isCancelled());
    }

    @Test(timeout = 2000) public void cancellationUnblocksAnExportAndPreventsNewWaits() throws Exception {
        MediaFileExport.PendingFiles files = new MediaFileExport.PendingFiles();
        files.add("video");
        CountDownLatch entered = new CountDownLatch(1);
        Thread cancel = new Thread(() -> {
            try {
                entered.await(1, TimeUnit.SECONDS);
                files.cancel();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        cancel.start();
        synchronized (files) {
            entered.countDown();
            files.await();
        }
        cancel.join(1000);
        assertTrue(files.isCancelled());
        files.add("next");
        assertFalse(files.progress("next"));
        files.await();
    }
}
