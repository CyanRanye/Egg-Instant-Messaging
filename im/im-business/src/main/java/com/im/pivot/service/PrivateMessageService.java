package com.im.pivot.service;

import com.im.pivot.entity.PrivateMessage;
import com.im.pivot.repository.PrivateMessageRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 私聊消息服务
 */
@Service
@RequiredArgsConstructor
public class PrivateMessageService {
    private final PrivateMessageRepository messageRepository;

    @Transactional
    public PrivateMessage saveMessage(PrivateMessage message) {
        return messageRepository.save(message);
    }

    @Transactional(readOnly = true)
    public long countUnreadMessages(Long receiverId) {
        return messageRepository.countByReceiverIdAndIsReadFalse(receiverId);
    }

    @Transactional
    public int deleteMessageByIdAndSenderId(Long messageId, Long senderId) {
        return messageRepository.deleteMessageByIdAndSenderId(messageId, senderId);
    }
}
