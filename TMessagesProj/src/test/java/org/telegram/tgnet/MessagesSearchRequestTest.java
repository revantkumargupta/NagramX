package org.telegram.tgnet;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class MessagesSearchRequestTest {
    private static final long INBOX_ID = 8_123_456_789L;
    private static final long SUBSCRIBER_ID = 9_123_456_789L;

    private TLRPC.TL_messages_search request() {
        TLRPC.TL_messages_search request = new TLRPC.TL_messages_search();
        request.peer = new TLRPC.TL_inputPeerChannel();
        request.peer.channel_id = INBOX_ID;
        request.q = "नमस्ते";
        request.filter = new TLRPC.TL_inputMessagesFilterEmpty();
        request.limit = 21;
        return request;
    }

    private SerializedData serialize(TLRPC.TL_messages_search request, int expectedFlags) {
        SerializedData output = new SerializedData();
        request.serializeToStream(output);
        SerializedData input = new SerializedData(output.toByteArray());
        assertEquals(TLRPC.TL_messages_search.constructor, input.readInt32(true));
        assertEquals(expectedFlags, input.readInt32(true));
        assertEquals(TLRPC.TL_inputPeerChannel.constructor, input.readInt32(true));
        assertEquals(INBOX_ID, input.readInt64(true));
        assertEquals(request.peer.access_hash, input.readInt64(true));
        assertEquals(request.q, input.readString(true));
        return input;
    }

    @Test
    public void wholeInboxOmitsEmptyReactionFilter() {
        SerializedData input = serialize(request(), 0);
        assertEquals(TLRPC.TL_inputMessagesFilterEmpty.constructor, input.readInt32(true));
    }

    @Test
    public void subscriberUsesFullPeerIdWithoutForumMessageId() {
        TLRPC.TL_messages_search request = request();
        request.saved_peer_id = new TLRPC.TL_inputPeerUser();
        request.saved_peer_id.user_id = SUBSCRIBER_ID;
        SerializedData input = serialize(request, TLObject.FLAG_2);
        assertEquals(TLRPC.TL_inputPeerUser.constructor, input.readInt32(true));
        assertEquals(SUBSCRIBER_ID, input.readInt64(true));
        assertEquals(request.saved_peer_id.access_hash, input.readInt64(true));
        assertEquals(TLRPC.TL_inputMessagesFilterEmpty.constructor, input.readInt32(true));
    }

    @Test
    public void selectedReactionIsPreservedAndCanBeCleared() {
        TLRPC.TL_messages_search request = request();
        TLRPC.TL_reactionEmoji reaction = new TLRPC.TL_reactionEmoji();
        reaction.emoticon = "👍";
        request.saved_reaction.add(reaction);
        SerializedData input = serialize(request, TLObject.FLAG_3);
        assertEquals(Vector.constructor, input.readInt32(true));
        assertEquals(1, input.readInt32(true));
        assertEquals(TLRPC.TL_reactionEmoji.constructor, input.readInt32(true));
        assertEquals(reaction.emoticon, input.readString(true));
        request.saved_reaction.clear();
        serialize(request, 0);
    }
}
