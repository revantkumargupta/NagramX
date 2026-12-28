package org.telegram.messenger;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Random;

public class DownloadFileMoverTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private final byte[] data = new byte[131073];

    private File downloadedFile() throws IOException {
        File file = folder.newFile("file.temp");
        new Random(42).nextBytes(data);
        Files.write(file.toPath(), data);
        return file;
    }

    private File onDifferentVolume() throws IOException {
        return new File(downloadedFile().getPath()) {
            @Override public boolean renameTo(File dest) {
                return false;
            }
        };
    }

    @Test public void lastAttemptCopiesAcrossVolumesAndKeepsTheFinalFile() throws Exception {
        File source = onDifferentVolume();
        File target = new File(folder.getRoot(), "video.mp4");
        assertFalse(DownloadFileMover.finish(source, target, false, 0));
        assertFalse(DownloadFileMover.finish(source, target, false, 1));
        assertFalse(target.exists());
        assertTrue(source.exists());
        assertTrue(DownloadFileMover.finish(source, target, false, 2));
        assertFalse(source.exists());
        assertArrayEquals(data, Files.readAllBytes(target.toPath()));
        assertEquals(1, folder.getRoot().list().length);
    }

    @Test public void failedPublishRetainsTheOriginalAndCleansUp() throws Exception {
        File source = onDifferentVolume();
        File target = folder.newFolder("not-a-file");
        assertFalse(DownloadFileMover.finish(source, target, false, 2));
        assertTrue(target.isDirectory());
        assertArrayEquals(data, Files.readAllBytes(source.toPath()));
        assertEquals(2, folder.getRoot().list().length);
    }

    @Test public void failedCopyDoesNotTruncateAnExistingTarget() throws Exception {
        File target = downloadedFile();
        File missing = new File(folder.getRoot(), "missing");
        assertThrows(IOException.class, () -> DownloadFileMover.finish(missing, target, false, 2));
        assertArrayEquals(data, Files.readAllBytes(target.toPath()));
        assertEquals(1, folder.getRoot().list().length);
    }

    @Test public void themeCopiesPreserveTheSourceAndNormalMovesDoNot() throws Exception {
        File source = downloadedFile();
        File target = new File(folder.getRoot(), "theme.attheme");
        assertTrue(DownloadFileMover.finish(source, target, true, 0));
        assertArrayEquals(data, Files.readAllBytes(source.toPath()));
        assertArrayEquals(data, Files.readAllBytes(target.toPath()));
        File moved = new File(folder.getRoot(), "media.bin");
        assertTrue(DownloadFileMover.finish(source, moved, false, 0));
        assertFalse(source.exists());
        assertTrue(DownloadFileMover.finish(moved, moved, false, 0));
        assertArrayEquals(data, Files.readAllBytes(moved.toPath()));
    }

    @Test public void oversizedInputFailsRatherThanReportingATruncatedFileAsComplete() throws Exception {
        File target = folder.newFile();
        DownloadFileMover.copyLimited(new ByteArrayInputStream(data), target, data.length);
        assertEquals(data.length, target.length());
        assertThrows(IOException.class, () ->
                DownloadFileMover.copyLimited(new ByteArrayInputStream(data), target, data.length - 1));
        assertTrue(target.length() < data.length);
    }
}
