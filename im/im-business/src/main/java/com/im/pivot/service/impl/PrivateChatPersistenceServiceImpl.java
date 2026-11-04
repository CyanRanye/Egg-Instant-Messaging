package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.im.pivot.entity.PrivateMessage;
import com.im.pivot.model.PrivateChatMqMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 私聊消息批量落库。
 *
 * INSERT IGNORE + 主键 Snowflake + (sender_id, client_id) 唯一索引，保证 MQ 重试/重复发送幂等。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PrivateChatPersistenceServiceImpl implements PrivateChatPersistenceService {

    private static final DateTimeFormatter DB_TIME_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final String INSERT_IGNORE_SQL = """
            INSERT IGNORE INTO private_messages
                (id, sender_id, receiver_id, content, sent_time, tp, client_id, msg_type, voice_duration)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;

    /** 批量持久化私聊消息。 */
    @Transactional
    @Override
    public int[] persistBatch(List<PrivateChatMqMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return new int[0];
        }

        List<Object[]> args = new ArrayList<>(messages.size());
        for (PrivateChatMqMessage message : messages) {
            Integer msgType = message.getMsgType();
            if (msgType == null) {
                /**
                 * 缺少 msgType 的载荷按 tp 推导
                 */
                msgType = (message.getTp() != null && !message.getTp().isBlank())
                        ? PrivateMessage.TYPE_IMAGE : PrivateMessage.TYPE_TEXT;
            }
            args.add(new Object[]{
                    message.getId(),
                    message.getSenderId(),
                    message.getReceiverId(),
                    message.getContent() == null ? "" : message.getContent(),
                    toDbTime(message.getSentTime()),
                    blankToNull(message.getTp()),
                    blankToNull(message.getClientId()),
                    msgType,
                    msgType == PrivateMessage.TYPE_VOICE ? message.getVoiceDuration() : null
            });
        }
        return jdbcTemplate.batchUpdate(INSERT_IGNORE_SQL, args);
    }

    /** 按消息 ID 删除持久化消息。 */
    @Override
    public int deleteById(long messageId) {
        return jdbcTemplate.update("DELETE FROM private_messages WHERE id = ?", messageId);
    }

    /**
     * 以字符串形式绑定 DATETIME，避免时区换算。
     * JDBC URL 配置了 serverTimezone=UTC：走 java.sql.Timestamp 时驱动会按 JVM 时区
     * 把本地时间换算成 UTC 再写入，而 JPA/Hibernate 读取 LocalDateTime 不做换算，
     * 导致私聊历史时间整体偏移 8 小时（群聊走 JPA save，没有这个问题）。
     */
    private String toDbTime(String sentTime) {
        try {
            return LocalDateTime.parse(sentTime).format(DB_TIME_FORMATTER);
        } catch (Exception e) {
            return LocalDateTime.now().format(DB_TIME_FORMATTER);
        }
    }

    /**
     * 空串归一化为 null
     */
    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
