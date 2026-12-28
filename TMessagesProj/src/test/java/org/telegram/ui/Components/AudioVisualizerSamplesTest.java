package org.telegram.ui.Components;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public class AudioVisualizerSamplesTest {
    @Test
    public void partialThenFullDecoderBufferCannotOverflow() {
        AudioVisualizerSamples window = new AudioVisualizerSamples(1024);
        float[] samples = new float[1024];
        ByteBuffer prefix = ByteBuffer.allocateDirect(512).order(ByteOrder.nativeOrder());
        prefix.putShort(0, Short.MIN_VALUE);
        assertFalse(window.collect(prefix, samples));
        ByteBuffer next = ByteBuffer.allocateDirect(8192).order(ByteOrder.nativeOrder());
        next.putShort(0, (short) 16384);
        assertTrue(window.collect(next.asReadOnlyBuffer(), samples));
        assertEquals(-1f, samples[0], 0f);
        assertEquals(0.5f, samples[256], 0f);
        assertEquals(0, prefix.position());
        assertEquals(0, next.position());
    }

    @Test
    public void honorsBufferBoundsAndDropsPartialWindowOnSeek() {
        AudioVisualizerSamples window = new AudioVisualizerSamples(2);
        float[] samples = new float[2];
        ByteBuffer buffer = ByteBuffer.allocate(32).order(ByteOrder.nativeOrder());
        buffer.putShort(10, (short) 8192);
        buffer.putShort(12, (short) -16384);
        buffer.position(10).limit(12);
        assertFalse(window.collect(buffer, samples));
        window.reset();
        buffer.limit(14).position(12);
        assertFalse(window.collect(buffer, samples));
        buffer.position(10).limit(12);
        assertTrue(window.collect(buffer, samples));
        assertEquals(-0.5f, samples[0], 0f);
        assertEquals(0.25f, samples[1], 0f);
        assertEquals(10, buffer.position());
        assertEquals(12, buffer.limit());
    }
}
