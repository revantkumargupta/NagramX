package org.telegram.messenger;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

final class DownloadFileMover {
    static final int MAX_ATTEMPTS = 3;

    private DownloadFileMover() {}

    static void copyLimited(InputStream source, File target, int maxSize) throws IOException {
        try (FileOutputStream out = new FileOutputStream(target)) {
            byte[] buffer = new byte[8192];
            int len;
            long total = 0;
            while ((len = source.read(buffer)) != -1) {
                total += len;
                if (maxSize > 0 && total > maxSize) {
                    throw new IOException("Uncompressed file exceeds size limit");
                }
                out.write(buffer, 0, len);
            }
            out.getFD().sync();
        }
    }

    static boolean finish(File source, File target, boolean keepSource, int failedAttempts) throws IOException {
        if (target.isDirectory()) return false;
        if (source.equals(target)) return source.isFile();
        if (!keepSource) {
            if (source.renameTo(target)) return true;
            if (failedAttempts + 1 < MAX_ATTEMPTS) return false;
        }

        // The cache and the downloads folder can be on different volumes. Only publish
        // a complete file, and keep the source available if either operation fails.
        File staged = File.createTempFile(".download-", ".part", target.getAbsoluteFile().getParentFile());
        try {
            Files.copy(source.toPath(), staged.toPath(), StandardCopyOption.REPLACE_EXISTING);
            if (staged.length() != source.length() || !staged.renameTo(target)) return false;
        } finally {
            staged.delete();
        }
        if (!keepSource) source.delete();
        return true;
    }
}
