package org.telegram.messenger;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;

public class VoiceFrameBufferTest {
    @Test public void shortMicReadsOnlyProduceAShortFrameAtTheEnd() {
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        ArrayList<Integer> sizes = new ArrayList<>();
        VoiceFrameBuffer frames = new VoiceFrameBuffer((samples, bytes) -> {
            assertTrue(samples.isDirect());
            assertEquals(bytes, samples.remaining());
            sizes.add(bytes);
            while (samples.hasRemaining()) encoded.write(samples.get());
            return true;
        });
        byte[] source = new byte[1280 + 122 + 4096 + 512];
        new Random(42).nextBytes(source);
        int start = 0;
        for (int size : new int[]{1280, 122, 4096, 512}) {
            ByteBuffer input = ByteBuffer.wrap(source, start, size);
            assertTrue(frames.append(input));
            assertEquals(start + size, input.limit());
            assertFalse(input.hasRemaining());
            start += size;
        }
        assertEquals(Arrays.asList(1920, 1920, 1920), sizes);
        assertTrue(frames.finish());
        assertEquals(Arrays.asList(1920, 1920, 1920, 250), sizes);
        assertArrayEquals(source, encoded.toByteArray());
    }

    @Test(timeout = 2000) public void failedWriteDoesNotLoopOrRetryOnTheNextRead() {
        AtomicInteger writes = new AtomicInteger();
        VoiceFrameBuffer frames = new VoiceFrameBuffer((data, bytes) -> {
            writes.incrementAndGet();
            return false;
        });
        assertFalse(frames.append(ByteBuffer.allocateDirect(8192)));
        assertFalse(frames.append(ByteBuffer.allocateDirect(2048)));
        assertFalse(frames.finish());
        assertEquals(1, writes.get());
    }

    @Test public void closingTwiceDoesNotDuplicateTheLastFrame() {
        ArrayList<Integer> sizes = new ArrayList<>();
        VoiceFrameBuffer frames = new VoiceFrameBuffer((samples, bytes) -> sizes.add(bytes));
        assertTrue(frames.append(ByteBuffer.allocate(1920)));
        assertTrue(frames.finish());
        assertTrue(frames.finish());
        assertFalse(frames.append(ByteBuffer.allocate(200)));
        assertEquals(Arrays.asList(1920), sizes);
    }

    @Test public void finalPartialWriteCanFail() {
        VoiceFrameBuffer frames = new VoiceFrameBuffer((samples, bytes) -> false);
        assertTrue(frames.append(ByteBuffer.allocate(130)));
        assertFalse(frames.finish());
        assertFalse(frames.finish());
    }
}
