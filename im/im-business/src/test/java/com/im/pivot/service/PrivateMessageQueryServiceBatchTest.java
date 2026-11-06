package com.im.pivot.service;

import com.im.pivot.entity.PrivateMessage;
import com.im.pivot.entity.User;
import com.im.pivot.repository.PrivateMessageRepository;
import com.im.pivot.repository.UserContactRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.impl.PrivateMessageQueryServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P0-2：聊天历史里的 IP 属地应为「一页一次 MGET」，而不是「每条消息一次 GET」。
 */
class PrivateMessageQueryServiceBatchTest {

    @Test
    @SuppressWarnings("unchecked")
    void historyLoadsIpRegionsInOneBatchCall() {
        PrivateMessageRepository messageRepository = mock(PrivateMessageRepository.class);
        UserContactRepository contactRepository = mock(UserContactRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        IpRegionService ipRegionService = mock(IpRegionService.class);
        UnreadCountService unreadCountService = mock(UnreadCountService.class);

        User me = user(1L, "u1");
        User peer = user(2L, "u2");
        when(userRepository.findByUsername("u1")).thenReturn(Optional.of(me));
        when(messageRepository.findConversationByPage(eq(1L), eq(2L), any()))
                .thenReturn(new PageImpl<>(List.of(
                        message(1L, 1L, 2L),
                        message(2L, 2L, 1L),
                        message(3L, 1L, 2L))));
        when(userRepository.findAllById(any())).thenReturn(List.of(me, peer));
        when(ipRegionService.batchGetByUsernames(any()))
                .thenReturn(Map.of("u1", "广东", "u2", "北京"));

        PrivateMessageQueryServiceImpl service = new PrivateMessageQueryServiceImpl(
                messageRepository, contactRepository, userRepository, ipRegionService, unreadCountService);

        Map<String, Object> response = service.getChatHistory("u1", 2L, 0, 20);

        List<Map<String, Object>> content = (List<Map<String, Object>>) response.get("content");
        assertEquals(3, content.size());
        assertEquals("广东", content.get(0).get("ipRegion"));
        assertEquals("北京", content.get(1).get("ipRegion"));
        assertEquals("广东", content.get(2).get("ipRegion"));

        // 无论多少条消息、同一发送者出现几次，本页只发一次批量读取
        verify(ipRegionService, times(1)).batchGetByUsernames(any());
        verify(ipRegionService, never()).getByUsername(anyString());
    }

    private static User user(Long id, String username) {
        User user = new User();
        user.setId(id);
        user.setUsername(username);
        user.setNickname(username);
        return user;
    }

    private static PrivateMessage message(Long id, Long senderId, Long receiverId) {
        PrivateMessage message = new PrivateMessage();
        message.setId(id);
        message.setSenderId(senderId);
        message.setReceiverId(receiverId);
        message.setContent("hi");
        message.setMsgType(PrivateMessage.TYPE_TEXT);
        message.setSentTime(LocalDateTime.now());
        return message;
    }
}
