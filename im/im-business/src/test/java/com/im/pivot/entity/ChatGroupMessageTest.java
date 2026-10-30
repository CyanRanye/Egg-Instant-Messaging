package com.im.pivot.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 群聊消息类型判定：加 msg_type 后，存量行（msg_type 恒为 1）必须仍能按 image_path 识别出图片，
 * 否则历史群聊图片会被当成空文本渲染。
 */
class ChatGroupMessageTest {

    @Test
    void legacyImageRowResolvesToImage() {
        ChatGroupMessage msg = new ChatGroupMessage();
        msg.setImagePath("chat-images/img_1.jpg");
        assertEquals(1, msg.getMsgType());
        assertEquals(ChatGroupMessage.TYPE_IMAGE, msg.resolveMsgType());
    }

    @Test
    void textRowResolvesToText() {
        ChatGroupMessage msg = new ChatGroupMessage();
        msg.setContent("hello group");
        assertEquals(ChatGroupMessage.TYPE_TEXT, msg.resolveMsgType());
    }

    @Test
    void voiceRowResolvesToVoice() {
        ChatGroupMessage msg = new ChatGroupMessage();
        msg.setMsgType(ChatGroupMessage.TYPE_VOICE);
        msg.setImagePath("chat-mp3/voice_1.mp3");
        msg.setVoiceDuration(23);
        assertEquals(ChatGroupMessage.TYPE_VOICE, msg.resolveMsgType());
        assertTrue(msg.isVoiceMessage());
    }

    @Test
    void legacyVoiceRowWithoutMsgTypeStillResolvesToVoice() {
        ChatGroupMessage msg = new ChatGroupMessage();
        msg.setImagePath("chat-mp3/voice_2.mp3");
        assertEquals(ChatGroupMessage.TYPE_VOICE, msg.resolveMsgType());
    }

    @Test
    void voicePathDetection() {
        assertTrue(ChatGroupMessage.isVoicePath("chat-mp3/a.mp3"));
        assertFalse(ChatGroupMessage.isVoicePath("chat-images/a.jpg"));
        assertFalse(ChatGroupMessage.isVoicePath(null));
    }

    @Test
    void mediaUrlUsesUnifiedUploadsPrefix() {
        ChatGroupMessage msg = new ChatGroupMessage();
        msg.setMsgType(ChatGroupMessage.TYPE_VOICE);
        msg.setImagePath("chat-mp3/voice_3.mp3");
        assertEquals("https://host/uploads/chat-mp3/voice_3.mp3", msg.getMediaUrl("https://host"));
    }
}
