package org.telegram.messenger;

import java.nio.ByteBuffer;

/** Packs arbitrary mono PCM16 reads into 20 ms frames for the legacy Opus encoder. */
final class VoiceFrameBuffer {
    private static final int FRAME_BYTES = 960 * 2;

    interface Writer {
        boolean write(ByteBuffer samples, int bytes);
    }

    private final ByteBuffer frame = ByteBuffer.allocateDirect(FRAME_BYTES);
    private final Writer writer;
    private boolean failed;
    private boolean finished;

    VoiceFrameBuffer(Writer writer) {
        this.writer = writer;
    }

    boolean append(ByteBuffer samples) {
        if (finished || failed) return false;
        int limit = samples.limit();
        while (samples.hasRemaining()) {
            if (samples.remaining() > frame.remaining()) {
                samples.limit(samples.position() + frame.remaining());
            }
            frame.put(samples);
            samples.limit(limit);
            if (!frame.hasRemaining() && !writeFrame()) return false;
        }
        return true;
    }

    boolean finish() {
        if (finished || failed) return !failed;
        finished = true;
        // The native encoder treats a short frame as the end of the stream.
        return frame.position() == 0 || writeFrame();
    }

    private boolean writeFrame() {
        int bytes = frame.position();
        frame.flip();
        failed = !writer.write(frame, bytes);
        frame.clear();
        return !failed;
    }
}
