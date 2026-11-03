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
    void explicitVideoRowResolvesToVideo() {
        ChatGroupMessage msg = new ChatGroupMessage();
        msg.setMsgType(ChatGroupMessage.TYPE_VIDEO);
        msg.setImagePath("chat-mp4/video_1.mp4");
        assertEquals(ChatGroupMessage.TYPE_VIDEO, msg.resolveMsgType());
        assertTrue(msg.isVideoMessage());
        assertFalse(msg.isImageMessage());
    }

    @Test
    void legacyVideoRowWithoutMsgTypeStillResolvesToVideo() {
        ChatGroupMessage msg = new ChatGroupMessage();
        msg.setImagePath("chat-mp4/video_2.mp4");
        assertEquals(ChatGroupMessage.TYPE_VIDEO, msg.resolveMsgType());
    }

    @Test
    void videoPathDetection() {
        assertTrue(ChatGroupMessage.isVideoPath("chat-mp4/a.mp4"));
        assertTrue(ChatGroupMessage.isVideoPath("CHAT-MP4/A.MP4"));
        assertFalse(ChatGroupMessage.isVideoPath("chat-mp3/a.mp3"));
        assertFalse(ChatGroupMessage.isVideoPath("chat-images/a.jpg"));
        assertFalse(ChatGroupMessage.isVideoPath(null));
    }

    /** 群列表预览：媒体消息 content 为空串，必须给占位文案，否则第二行是一片空白 */
    @Test
    void previewTextUsesPlaceholderForMediaMessages() {
        ChatGroupMessage image = new ChatGroupMessage();
        image.setMsgType(ChatGroupMessage.TYPE_IMAGE);
        image.setImagePath("chat-images/a.jpg");
        assertEquals("[图片]", image.getPreviewText());

        ChatGroupMessage voice = new ChatGroupMessage();
        voice.setMsgType(ChatGroupMessage.TYPE_VOICE);
        voice.setImagePath("chat-mp3/a.mp3");
        assertEquals("[语音]", voice.getPreviewText());

        ChatGroupMessage video = new ChatGroupMessage();
        video.setMsgType(ChatGroupMessage.TYPE_VIDEO);
        video.setImagePath("chat-mp4/a.mp4");
        assertEquals("[视频]", video.getPreviewText());
    }

    @Test
    void previewTextKeepsPlainText() {
        ChatGroupMessage msg = new ChatGroupMessage();
        msg.setContent("今晚八点开会");
        assertEquals("今晚八点开会", msg.getPreviewText());

        ChatGroupMessage empty = new ChatGroupMessage();
        assertEquals("", empty.getPreviewText());
    }

    @Test
    void mediaUrlUsesUnifiedUploadsPrefix() {
        ChatGroupMessage msg = new ChatGroupMessage();
        msg.setMsgType(ChatGroupMessage.TYPE_VOICE);
        msg.setImagePath("chat-mp3/voice_3.mp3");
        assertEquals("https://host/uploads/chat-mp3/voice_3.mp3", msg.getMediaUrl("https://host"));
    }
}
