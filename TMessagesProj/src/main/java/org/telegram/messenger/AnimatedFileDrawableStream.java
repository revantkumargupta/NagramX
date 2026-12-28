package org.telegram.messenger;

import org.telegram.tgnet.TLRPC;

import java.io.File;

public class AnimatedFileDrawableStream implements FileLoadOperationStream {

    private FileLoadOperation loadOperation;
    private final StreamDataWaiter dataWaiter = new StreamDataWaiter();
    private final int cacheType;
    private TLRPC.Document document;
    private ImageLocation location;
    private Object parentObject;
    private int currentAccount;
    private volatile boolean canceled;
    private final Object sync = new Object();
    private volatile boolean waitingForLoad;
    private boolean preview;
    private boolean finishedLoadingFile;
    private String finishedFilePath;
    private int loadingPriority;

    private int debugCanceledCount;
    private boolean debugReportSend;

    public AnimatedFileDrawableStream(TLRPC.Document d, ImageLocation l, Object p, int a, boolean prev, int loadingPriority, int cacheType) {
        document = d;
        location = l;
        parentObject = p;
        currentAccount = a;
        preview = prev;
        this.loadingPriority = loadingPriority;
        this.cacheType = cacheType;
        loadOperation = FileLoader.getInstance(currentAccount).loadStreamFile(this, document, location, parentObject, 0, preview, loadingPriority, cacheType);
    }

    public boolean isFinishedLoadingFile() {
        return finishedLoadingFile;
    }

    public String getFinishedFilePath() {
        return finishedFilePath;
    }

    public int read(int offset, int readLength) {
        synchronized (sync) {
            if (canceled) {
                debugCanceledCount++;
                if (!debugReportSend && debugCanceledCount > 200) {
                    debugReportSend = true;
                    FileLog.e(new RuntimeException("infinity stream reading!!!"));
                }
                return 0;
            }
        }
        if (readLength <= 0 || loadOperation == null) return 0;
        final long deadline = System.nanoTime() + StreamDataWaiter.TIMEOUT_NANOS;
        boolean requested = false;
        try {
            while (!canceled) {
                long observed = dataWaiter.snapshot();
                long[] result = loadOperation.getDownloadedLengthFromOffset(offset, readLength);
                if (canceled) return 0;
                if (!finishedLoadingFile && result[1] != 0) {
                    File path = loadOperation.getCurrentFileFast();
                    if (path != null && path.equals(loadOperation.getCacheFileFinal()) && path.isFile()) {
                        finishedFilePath = path.getAbsolutePath();
                        finishedLoadingFile = true;
                    }
                }
                if (result[0] > 0) return (int) result[0];
                if (!requested || loadOperation.isPaused()) {
                    FileLoadOperation next = FileLoader.getInstance(currentAccount).loadStreamFile(
                            this, document, location, parentObject, offset, preview, loadingPriority, cacheType);
                    if (next == null) return 0;
                    requested = true;
                    if (next != loadOperation) {
                        loadOperation.removeStreamListener(this);
                        loadOperation = next;
                        continue;
                    }
                }
                if (loadOperation.hasFailed() || canceled) return 0;
                if (!waitingForLoad && !preview) {
                    FileLoader.getInstance(currentAccount).setLoadingVideo(document, false, true);
                }
                waitingForLoad = true;
                requested = dataWaiter.awaitChange(observed, deadline);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            FileLog.e(e, false);
        } finally {
            if (waitingForLoad && !preview) {
                FileLoader.getInstance(currentAccount).removeLoadingVideo(document, false, true);
            }
            waitingForLoad = false;
        }
        return 0;
    }

    public void cancel() {
        cancel(true);
    }

    public void cancel(boolean removeLoading) {
        synchronized (sync) {
            if (canceled) return;
            canceled = true;
            dataWaiter.signal();
            if (parentObject instanceof MessageObject) {
                MessageObject messageObject = (MessageObject) parentObject;
                if (DownloadController.getInstance(messageObject.currentAccount).isDownloading(messageObject.getId()))  {
                    removeLoading = false;
                }
            }
            if (removeLoading) {
                cancelLoadingInternal();
            }
        }
    }

    private void cancelLoadingInternal() {
        FileLoader.getInstance(currentAccount).cancelLoadFile(document);
        if (location != null) {
            FileLoader.getInstance(currentAccount).cancelLoadFile(location.location, "mp4");
        }
    }

    public void reset() {
        synchronized (sync) {
            canceled = false;
        }
    }

    public TLRPC.Document getDocument() {
        return document;
    }

    public ImageLocation getLocation() {
        return location;
    }

    public Object getParentObject() {
        return parentObject;
    }

    public boolean isPreview() {
        return preview;
    }

    public int getCurrentAccount() {
        return currentAccount;
    }

    public boolean isWaitingForLoad() {
        return waitingForLoad;
    }

    @Override
    public void newDataAvailable() {
        dataWaiter.signal();
    }

    public boolean isCanceled() {
        return canceled;
    }
}
