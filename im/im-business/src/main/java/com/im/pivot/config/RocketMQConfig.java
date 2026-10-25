package com.im.pivot.config;

/**
 * RocketMQ 配置常量
 * 定义 Topic 和 Consumer Group 名称，供生产者和消费者使用
 */
public final class RocketMQConfig {

    private RocketMQConfig() {}

    // ==================== Topic 定义 ====================

    /** 私聊消息 Topic：包含私聊消息、撤回、正在输入等 */
    public static final String PRIVATE_CHAT_TOPIC = "PRIVATE_CHAT";

    /** 私聊消息异步持久化 Topic（Phase 2） */
    public static final String PRIVATE_CHAT_PERSIST_TOPIC = "PRIVATE_CHAT_PERSIST";

    /** 群聊消息持久化 Topic：仅用于将群聊消息写入数据库 */
    public static final String GROUP_CHAT_TOPIC = "GROUP_CHAT";

    /** 群聊消息扩散 Topic：将已持久化的消息广播给所有群成员 */
    public static final String GROUP_FANOUT_TOPIC = "GROUP_FANOUT";

    // ==================== Tag 定义 ====================

    /** 私聊消息 Tag */
    public static final String TAG_MSG = "MSG";

    /** 撤回消息 Tag */
    public static final String TAG_RECALL = "RECALL";

    /** 正在输入 Tag */
    public static final String TAG_TYPING = "TYPING";

    /** 群聊系统消息 Tag */
    public static final String TAG_SYSTEM = "SYSTEM";

    // ==================== Producer Group ====================

    /** 默认生产者组 */
    public static final String PRODUCER_GROUP = "im-chat-producer";

    // ==================== Consumer Group ====================

    /** 私聊消息消费者组 */
    public static final String PRIVATE_CHAT_CONSUMER_GROUP = "private-chat-consumer";

    /** 私聊异步持久化消费者组（Phase 2） */
    public static final String PRIVATE_CHAT_PERSIST_CONSUMER_GROUP = "private-chat-persist-consumer";

    /** 群聊消息持久化消费者组 */
    public static final String GROUP_MSG_CONSUMER_GROUP = "group-msg-consumer";

    /** 群聊消息扩散消费者组 */
    public static final String GROUP_FANOUT_CONSUMER_GROUP = "group-fanout-consumer";
}