package org.telegram.ui.Components;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;

public class MediaQualityTest {
    private VideoPlayer.VideoUri track(String codec, int width) {
        VideoPlayer.VideoUri uri = new VideoPlayer.VideoUri();
        uri.codec = codec;
        uri.width = width;
        uri.height = width * 9 / 16;
        return uri;
    }

    @Test public void av1FailureDoesNotModifyOtherPlayersOrRemoveSoftwareAlternatives() {
        VideoPlayer.Quality mixed = new VideoPlayer.Quality(track("av01", 1280));
        VideoPlayer.VideoUri avc = track("h264", 1280);
        mixed.uris.add(avc);
        VideoPlayer.Quality unsupported = new VideoPlayer.Quality(track("AV1", 1920));
        VideoPlayer.Quality unknown = new VideoPlayer.Quality(track(null, 640));
        ArrayList<VideoPlayer.Quality> shared = new ArrayList<>(Arrays.asList(mixed, unsupported, unknown));
        ArrayList<VideoPlayer.Quality> alternatives = VideoPlayer.Quality.withoutAv1(shared);
        assertEquals(3, shared.size());
        assertEquals(2, mixed.uris.size());
        assertEquals(1, unsupported.uris.size());
        assertEquals(2, alternatives.size());
        assertNotSame(mixed, alternatives.get(0));
        assertEquals(1, alternatives.get(0).uris.size());
        assertSame(avc, alternatives.get(0).uris.get(0));
        assertSame(unknown, alternatives.get(1));
    }

    @Test public void noTracksToRetryWhenAv1IsTheOnlyCodec() {
        assertNull(VideoPlayer.Quality.withoutAv1(null));
        ArrayList<VideoPlayer.Quality> shared = new ArrayList<>();
        shared.add(new VideoPlayer.Quality(track("av1", 1920)));
        assertTrue(VideoPlayer.Quality.withoutAv1(shared).isEmpty());
        assertEquals(1, shared.get(0).uris.size());
    }
}
