package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.im.pivot.entity.PrivateMessage;
import com.im.pivot.repository.PrivateMessageRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 私聊消息服务
 */
@Service
@RequiredArgsConstructor
public class PrivateMessageServiceImpl implements PrivateMessageService {
    private final PrivateMessageRepository messageRepository;

    @PersistenceContext
    private EntityManager entityManager;

    /** 持久化私聊消息（Snowflake 主键）。 */
    @Transactional
    @Override
    public PrivateMessage saveMessage(PrivateMessage message) {
        /**
         * Phase 2: 主键由 Snowflake 预生成，使用 persist 避免 merge 先 SELECT
         */
        entityManager.persist(message);
        return message;
    }

    /** 按消息 ID 与发送者删除消息。 */
    @Transactional
    @Override
    public int deleteMessageByIdAndSenderId(Long messageId, Long senderId) {
        return messageRepository.deleteMessageByIdAndSenderId(messageId, senderId);
    }
}
