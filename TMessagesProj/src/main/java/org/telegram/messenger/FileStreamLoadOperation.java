/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.messenger;


import static androidx.media3.common.util.Assertions.checkNotNull;
import static androidx.media3.common.util.Util.castNonNull;

import android.net.Uri;

import androidx.annotation.Nullable;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.PlaybackException;
import androidx.media3.datasource.DataSourceException;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.TransferListener;

import org.telegram.tgnet.TLRPC;

import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.RandomAccessFile;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.concurrent.ConcurrentHashMap;

@OptIn(markerClass = UnstableApi.class)
public class FileStreamLoadOperation implements DataSource, FileLoadOperationStream {

    public static final ConcurrentHashMap<Long, FileStreamLoadOperation> allStreams = new ConcurrentHashMap<>();

    private FileLoadOperation loadOperation;

    private Uri uri;
    private long bytesRemaining;
    private long availableUntil;
    private volatile boolean opened;
    private long currentOffset;
    private final StreamDataWaiter dataWaiter = new StreamDataWaiter();
    private RandomAccessFile file;
    private TLRPC.Document document;
    private Object parentObject;
    private int currentAccount;

    private static final ConcurrentHashMap<Long, Integer> priorityMap = new ConcurrentHashMap<>();

    public FileStreamLoadOperation() {
        this.isNetwork = true;
        this.listeners = new ArrayList<>(/* initialCapacity= */ 1);
    }

    @Deprecated
    public FileStreamLoadOperation(@Nullable TransferListener listener) {
        this();
        if (listener != null) {
            addTransferListener(listener);
        }
    }

    public static int getStreamPrioriy(TLRPC.Document document) {
        if (document == null) {
            return FileLoader.PRIORITY_HIGH;
        }
        Integer integer = priorityMap.get(document.id);
        if (integer == null) {
            return FileLoader.PRIORITY_HIGH;
        }
        return integer;
    }

    @Override
    public long open(DataSpec dataSpec) throws IOException {
        uri = dataSpec.uri;
        transferInitializing(dataSpec);
        currentAccount = Utilities.parseInt(uri.getQueryParameter("account"));
        parentObject = FileLoader.getInstance(currentAccount).getParentObject(Utilities.parseInt(uri.getQueryParameter("rid")));
        document = new TLRPC.TL_document();
        document.access_hash = Utilities.parseLong(uri.getQueryParameter("hash"));
        document.id = Utilities.parseLong(uri.getQueryParameter("id"));
        document.size = Utilities.parseLong(uri.getQueryParameter("size"));
        document.dc_id = Utilities.parseInt(uri.getQueryParameter("dc"));
        document.mime_type = uri.getQueryParameter("mime");
        String reference = uri.getQueryParameter("reference");
        document.file_reference = reference == null ? new byte[0] : Utilities.hexToBytes(reference);
        if (document.mime_type == null) {
            document.mime_type = "application/octet-stream";
        }
        TLRPC.TL_documentAttributeFilename filename = new TLRPC.TL_documentAttributeFilename();
        filename.file_name = uri.getQueryParameter("name");
        document.attributes.add(filename);
        if (document.mime_type.startsWith("video")) {
            document.attributes.add(new TLRPC.TL_documentAttributeVideo());
        } else if (document.mime_type.startsWith("audio")) {
            document.attributes.add(new TLRPC.TL_documentAttributeAudio());
        }
        currentOffset = dataSpec.position;
        availableUntil = currentOffset;
        bytesRemaining = document.size - currentOffset;
        if (bytesRemaining < 0) {
            throw new DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE);
        }
        if (dataSpec.length != C.LENGTH_UNSET) {
            bytesRemaining = Math.min(bytesRemaining, dataSpec.length);
        }
        loadOperation = requestStream();
        isNetwork = !loadOperation.isFinished();
        opened = true;
        allStreams.put(document.id, this);
        transferStarted(dataSpec);
        return bytesRemaining;
    }

    private FileLoadOperation requestStream() throws IOException {
        FileLoadOperation operation = FileLoader.getInstance(currentAccount).loadStreamFile(
                this, document, null, parentObject, currentOffset, false, getStreamPrioriy(document));
        if (operation == null) {
            throw new IOException("Could not start media download");
        }
        return operation;
    }

    @Override
    public int read(byte[] buffer, int offset, int readLength) throws IOException {
        if (readLength == 0) {
            return 0;
        }
        if (bytesRemaining == 0 || !opened) {
            return C.RESULT_END_OF_INPUT;
        }
        try {
            if (currentOffset >= availableUntil) {
                awaitReadableRange();
            }
            synchronized (this) {
                if (!opened) {
                    return C.RESULT_END_OF_INPUT;
                }
                if (file == null) {
                    file = openMediaFile(loadOperation);
                    file.seek(currentOffset);
                }
                // A downloaded range is contiguous. Reuse it across small extractor reads without
                // blocking on the shared stage queue for each sample.
                int length = (int) Math.min(readLength, availableUntil - currentOffset);
                int count = file.read(buffer, offset, length);
                if (count < 0) {
                    throw new EOFException("Media file ended before the downloaded range");
                }
                currentOffset += count;
                bytesRemaining -= count;
                bytesTransferred(count);
                return count;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Media read interrupted");
        }
    }

    private void awaitReadableRange() throws IOException, InterruptedException {
        final long deadline = System.nanoTime() + StreamDataWaiter.TIMEOUT_NANOS;
        boolean requested = false;
        while (opened) {
            long observed = dataWaiter.snapshot();
            FileLoadOperation operation = loadOperation;
            long available = operation.getDownloadedLengthFromOffset(currentOffset, bytesRemaining)[0];
            if (!opened) return;
            if (available > 0) {
                availableUntil = currentOffset + Math.min(bytesRemaining, available);
                return;
            }
            if (!requested || operation.isPaused()) {
                FileLoadOperation next = requestStream();
                requested = true;
                synchronized (this) {
                    if (!opened) {
                        next.removeStreamListener(this);
                        return;
                    }
                    if (operation != next) {
                        operation.removeStreamListener(this);
                        closeFile();
                        loadOperation = next;
                        continue;
                    }
                }
            }
            if (operation.hasFailed()) {
                throw new IOException("Media download stopped");
            }
            requested = dataWaiter.awaitChange(observed, deadline);
        }
    }

    private RandomAccessFile openMediaFile(FileLoadOperation operation) throws IOException {
        // A descriptor stays valid across rename. The name can change during the first open.
        File path = operation.getCurrentFileFast();
        if (path == null) throw new IOException("Missing media file");
        try {
            return new RandomAccessFile(path, "r");
        } catch (IOException e) {
            File finalPath = operation.getCacheFileFinal();
            if (!operation.isFinished() || finalPath == null || path.equals(finalPath)) throw e;
            return new RandomAccessFile(finalPath, "r");
        }
    }

    @Override
    public Uri getUri() {
        return uri;
    }

    private void closeFile() {
        if (file != null) {
            try {
                file.close();
            } catch (IOException e) {
                FileLog.e(e);
            }
            file = null;
        }
    }

    @Override
    public synchronized void close() {
        boolean wasOpen = opened;
        opened = false;
        dataWaiter.signal();
        if (loadOperation != null) {
            loadOperation.removeStreamListener(this);
        }
        closeFile();
        uri = null;
        if (document != null) {
            allStreams.remove(document.id, this);
        }
        if (wasOpen) {
            transferEnded();
        }
    }

    @Override
    public void newDataAvailable() {
        dataWaiter.signal();
    }

    public static void setPriorityForDocument(TLRPC.Document document, int priority) {
        if (document != null) {
            priorityMap.put(document.id, priority);
        }
    }

    @Nullable
    public static Uri prepareUri(int currentAccount, TLRPC.Document document, Object parent) {
        String attachFileName = FileLoader.getAttachFileName(document);
        File file = FileLoader.getInstance(currentAccount).getPathToAttach(document);

        if (file != null && file.isFile() && file.length() > 0) {
            return Uri.fromFile(file);
        }
        try {
            String params =
                "?account=" + currentAccount +
                "&id=" + document.id +
                "&hash=" + document.access_hash +
                "&dc=" + document.dc_id +
                "&size=" + document.size +
                "&mime=" + URLEncoder.encode(document.mime_type, "UTF-8") +
                "&rid=" + FileLoader.getInstance(currentAccount).getFileReference(parent) +
                "&name=" + URLEncoder.encode(FileLoader.getDocumentFileName(document), "UTF-8") +
                "&reference=" + Utilities.bytesToHex(document.file_reference != null ? document.file_reference : new byte[0]);
            return Uri.parse("tg://" + attachFileName + params);
        } catch (UnsupportedEncodingException e) {
            FileLog.e(e);
        }
        return null;
    }




    protected boolean isNetwork;
    private final ArrayList<TransferListener> listeners;

    private int listenerCount;
    @Nullable private DataSpec dataSpec;

    @Override
    public final void addTransferListener(TransferListener transferListener) {
        checkNotNull(transferListener);
        if (!listeners.contains(transferListener)) {
            listeners.add(transferListener);
            listenerCount++;
        }
    }

    /**
     * Notifies listeners that data transfer for the specified {@link DataSpec} is being initialized.
     *
     * @param dataSpec {@link DataSpec} describing the data for initializing transfer.
     */
    protected final void transferInitializing(DataSpec dataSpec) {
        for (int i = 0; i < listenerCount; i++) {
            listeners.get(i).onTransferInitializing(/* source= */ this, dataSpec, isNetwork);
        }
    }

    /**
     * Notifies listeners that data transfer for the specified {@link DataSpec} started.
     *
     * @param dataSpec {@link DataSpec} describing the data being transferred.
     */
    protected final void transferStarted(DataSpec dataSpec) {
        this.dataSpec = dataSpec;
        for (int i = 0; i < listenerCount; i++) {
            listeners.get(i).onTransferStart(/* source= */ this, dataSpec, isNetwork);
        }
    }

    /**
     * Notifies listeners that bytes were transferred.
     *
     * @param bytesTransferred The number of bytes transferred since the previous call to this method
     *     (or if the first call, since the transfer was started).
     */
    protected final void bytesTransferred(int bytesTransferred) {
        DataSpec dataSpec = castNonNull(this.dataSpec);
        for (int i = 0; i < listenerCount; i++) {
            listeners
                    .get(i)
                    .onBytesTransferred(/* source= */ this, dataSpec, isNetwork, bytesTransferred);
        }
    }

    /** Notifies listeners that a transfer ended. */
    protected final void transferEnded() {
        DataSpec dataSpec = castNonNull(this.dataSpec);
        for (int i = 0; i < listenerCount; i++) {
            listeners.get(i).onTransferEnd(/* source= */ this, dataSpec, isNetwork);
        }
        this.dataSpec = null;
    }
}
