package com.im.pivot.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.Data;

/**
 * 私聊会话未读计数实体。
 */
@Data
@Entity
@Table(name = "conversation_unread")
@IdClass(ConversationUnreadId.class)
public class ConversationUnread {

    /** 接收者用户ID */
    @Id
    @Column(name = "receiver_id", nullable = false)
    private Long receiverId;

    /** 发送者用户ID */
    @Id
    @Column(name = "sender_id", nullable = false)
    private Long senderId;

    /** 该会话未读数 */
    @Column(name = "unread_count", nullable = false)
    private int unreadCount;

    public ConversationUnread() {
    }

    public ConversationUnread(Long receiverId, Long senderId, int unreadCount) {
        this.receiverId = receiverId;
        this.senderId = senderId;
        this.unreadCount = unreadCount;
    }
}
