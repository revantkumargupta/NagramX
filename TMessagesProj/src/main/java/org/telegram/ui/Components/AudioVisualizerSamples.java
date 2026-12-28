package org.telegram.ui.Components;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Collects one PCM window without changing the buffer owned by the audio sink. */
final class AudioVisualizerSamples {
    private final ByteBuffer window;

    AudioVisualizerSamples(int sampleCount) {
        window = ByteBuffer.allocate(sampleCount * Short.BYTES).order(ByteOrder.nativeOrder());
    }

    void reset() {
        window.clear();
    }

    boolean collect(ByteBuffer input, float[] output) {
        ByteBuffer part = input.duplicate();
        part.limit(part.position() + Math.min(part.remaining(), window.remaining()));
        window.put(part);
        if (window.hasRemaining()) return false;
        window.flip();
        for (int i = 0; i < output.length; i++) {
            output[i] = window.getShort() / 32768f;
        }
        window.clear();
        return true;
    }
}
