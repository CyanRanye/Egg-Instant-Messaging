package com.im.pivot.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 消息类型判定：加 msg_type 列后，存量行（msg_type 恒为 1）必须仍能按 tp 识别出图片，
 * 否则历史图片消息会被前端当成空文本渲染。
 */
class PrivateMessageTest {

    @Test
    void legacyImageRowResolvesToImage() {
        PrivateMessage msg = new PrivateMessage();
        msg.setTp("chat-images/img_1.jpg");
        // 存量行没有 msg_type，DB 默认值 1
        assertEquals(1, msg.getMsgType());
        assertEquals(PrivateMessage.TYPE_IMAGE, msg.resolveMsgType());
        assertTrue(msg.isImageMessage());
        assertFalse(msg.isVoiceMessage());
    }

    @Test
    void textRowResolvesToText() {
        PrivateMessage msg = new PrivateMessage();
        msg.setContent("hello");
        assertEquals(PrivateMessage.TYPE_TEXT, msg.resolveMsgType());
        assertTrue(msg.isTextMessage());
    }

    @Test
    void explicitVoiceRowResolvesToVoice() {
        PrivateMessage msg = new PrivateMessage();
        msg.setMsgType(PrivateMessage.TYPE_VOICE);
        msg.setTp("chat-mp3/voice_1.mp3");
        msg.setVoiceDuration(12);
        assertEquals(PrivateMessage.TYPE_VOICE, msg.resolveMsgType());
        assertTrue(msg.isVoiceMessage());
        assertFalse(msg.isImageMessage());
    }

    @Test
    void legacyVoiceRowWithoutMsgTypeStillResolvesToVoice() {
        PrivateMessage msg = new PrivateMessage();
        msg.setTp("chat-mp3/voice_2.mp3");
        assertEquals(PrivateMessage.TYPE_VOICE, msg.resolveMsgType());
    }

    @Test
    void voicePathDetection() {
        assertTrue(PrivateMessage.isVoicePath("chat-mp3/a.mp3"));
        assertTrue(PrivateMessage.isVoicePath("CHAT-MP3/A.MP3"));
        assertFalse(PrivateMessage.isVoicePath("chat-images/a.jpg"));
        assertFalse(PrivateMessage.isVoicePath(null));
        assertFalse(PrivateMessage.isVoicePath(""));
    }

    @Test
    void explicitVideoRowResolvesToVideo() {
        PrivateMessage msg = new PrivateMessage();
        msg.setMsgType(PrivateMessage.TYPE_VIDEO);
        msg.setTp("chat-mp4/video_1.mp4");
        assertEquals(PrivateMessage.TYPE_VIDEO, msg.resolveMsgType());
        assertTrue(msg.isVideoMessage());
        assertFalse(msg.isImageMessage());
        assertFalse(msg.isVoiceMessage());
    }

    @Test
    void legacyVideoRowWithoutMsgTypeStillResolvesToVideo() {
        PrivateMessage msg = new PrivateMessage();
        msg.setTp("chat-mp4/video_2.mp4");
        assertEquals(PrivateMessage.TYPE_VIDEO, msg.resolveMsgType());
    }

    @Test
    void videoPathDetection() {
        assertTrue(PrivateMessage.isVideoPath("chat-mp4/a.mp4"));
        assertTrue(PrivateMessage.isVideoPath("CHAT-MP4/A.MP4"));
        assertFalse(PrivateMessage.isVideoPath("chat-mp3/a.mp3"));
        assertFalse(PrivateMessage.isVideoPath("chat-images/a.jpg"));
        assertFalse(PrivateMessage.isVideoPath(null));
    }

    @Test
    void mediaUrlUsesUnifiedUploadsPrefix() {
        PrivateMessage msg = new PrivateMessage();
        msg.setMsgType(PrivateMessage.TYPE_VOICE);
        msg.setTp("chat-mp3/voice_3.mp3");
        assertEquals("https://host/uploads/chat-mp3/voice_3.mp3",
                msg.getMediaUrl("https://host"));
        // 图片语义下才给 imageUrl
        assertEquals(null, msg.getImageUrl("https://host"));
    }
}
