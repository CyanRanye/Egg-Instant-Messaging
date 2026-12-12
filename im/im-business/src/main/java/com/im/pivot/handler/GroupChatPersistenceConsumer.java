package com.im.pivot.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.NodeIdentity;
import com.im.pivot.config.RocketMQConfig;
import com.im.pivot.entity.ChatGroupMessage;
import com.im.pivot.mq.MqBusyException;
import com.im.pivot.mq.MqChannel;
import com.im.pivot.mq.MqSendGate;
import com.im.pivot.repository.ChatGroupMessageRepository;
import com.im.pivot.util.GroupBotIdentity;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.client.producer.SendCallback;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.apache.rocketmq.common.message.MessageExt;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 群聊消息持久化消费者。
 *
 * <p>改用自建 {@link DefaultMQPushConsumer} 而不是 {@code @RocketMQMessageListener}：
 * 后者按单条分发，无法批量落库。一次消费最多 {@value #BATCH_SIZE} 条，
 * 整批放进 <b>一个事务</b>提交 —— 提交次数从"每条一次"降到"每批一次"，
 * 在 {@code flush_log_at_trx_commit=2} 下这笔账要差一两个数量级。</p>
 *
 * <p>落库本身走 JDBC 批量 INSERT：实体主键是 IDENTITY，Hibernate 无法把
 * {@code save()} 合并成多行 INSERT（IDENTITY 每行都要立刻取回自增 ID），
 * 只开 {@code hibernate.jdbc.batch_size} 仍然是 500 次往返。批量写完后按
 * clientId 一次 IN 查询回填自增 ID，供扩散帧使用。</p>
 *
 * <p>处理顺序：解析（毒丸丢弃）→ 批量幂等查重 → 单事务批量落库 → 提交后扩散。
 * 扩散放在提交之后，避免事务回滚却已经把消息广播出去。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GroupChatPersistenceConsumer {

    private static final int BATCH_SIZE = 500;

    /** 与私聊落库同款：走 rewriteBatchedStatements 合并成一条多行 INSERT */
    private static final String INSERT_SQL = """
            INSERT INTO chatql
                (sender_id, group_id, content, image_path, msg_type, voice_duration, msg_client_id, sent_time)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """;

    /** 以字符串绑定 DATETIME：JDBC URL 的 serverTimezone=UTC 会让 Timestamp 被换算，导致时间偏移 */
    private static final DateTimeFormatter DB_TIME_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    /**
     * 一条 GROUP_FANOUT 消息最多承载的扩散条目数。
     *
     * <p>落库是 500 条一批，如果逐条发扩散消息就是一个批次 500 次序列化 + 500 次 asyncSend；
     * 合并成 32 条一条消息后这两项各降 32 倍，消费端的回调次数也同步下降。
     * 取 32 而不是 500 是为了控制单条消息体积（32 × 约 400B ≈ 13KB）以及重投粒度。</p>
     */
    private static final int FANOUT_ITEMS_PER_MESSAGE = 32;

    private final ChatGroupMessageRepository messageRepository;
    private final MqSendGate mqSendGate;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final NodeIdentity nodeIdentity;
    private final JdbcTemplate jdbcTemplate;

    @Value("${rocketmq.name-server:}")
    private String nameServer;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile DefaultMQPushConsumer consumer;
    private ScheduledExecutorService starter;

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        starter = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "group-persist-starter");
            t.setDaemon(true);
            return t;
        });
        // 立即尝试启动；RocketMQ 未就绪时每 10 秒重试
        starter.scheduleWithFixedDelay(this::tryStart, 0, 10, TimeUnit.SECONDS);
    }

    private synchronized void tryStart() {
        if (!running.get() || consumer != null) {
            return;
        }
        DefaultMQPushConsumer next = null;
        try {
            next = new DefaultMQPushConsumer(RocketMQConfig.GROUP_MSG_CONSUMER_GROUP);
            next.setNamesrvAddr(nameServer);
            next.setInstanceName(RocketMQConfig.GROUP_MSG_CONSUMER_GROUP + "-" + nodeIdentity.getNodeId());
            next.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_LAST_OFFSET);
            // 两个都要设：pullBatchSize 决定单次拉取条数（默认 32），
            // 只设 consumeMessageBatchMaxSize 会被 pullBatchSize 卡住
            next.setPullBatchSize(BATCH_SIZE);
            next.setConsumeMessageBatchMaxSize(BATCH_SIZE);
            next.setConsumeThreadMin(8);
            next.setConsumeThreadMax(32);
            next.subscribe(RocketMQConfig.GROUP_CHAT_TOPIC, RocketMQConfig.TAG_MSG);
            next.registerMessageListener((MessageListenerConcurrently) (messages, context) -> {
                try {
                    handleBatch(messages);
                    return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
                } catch (Exception e) {
                    log.error("群聊批量落库失败，触发 MQ 重试: size={}", messages.size(), e);
                    return ConsumeConcurrentlyStatus.RECONSUME_LATER;
                }
            });
            next.start();
            consumer = next;
            log.info("群聊持久化消费者已启动: group={}, node={}, batchSize={}",
                    RocketMQConfig.GROUP_MSG_CONSUMER_GROUP, nodeIdentity.getNodeId(), BATCH_SIZE);
        } catch (Exception e) {
            log.error("群聊持久化消费者启动失败，10s 后重试: {}", e.getMessage());
            if (next != null) {
                try {
                    next.shutdown();
                } catch (Exception ignored) {
                    // 启动失败后的清理失败无需处理
                }
            }
        }
    }

    // ==================== 批量处理 ====================

    /** 一条待落库的群消息（解析结果 + 扩散所需的原始字段） */
    private record Pending(ChatGroupMessage entity, String sender, String senderNickname, String content,
                           String imagePath, String clientId, String ipRegion,
                           int msgType, Integer voiceDuration) {
    }

    void handleBatch(List<MessageExt> messages) {
        List<Pending> pendings = new ArrayList<>(messages.size());
        for (MessageExt raw : messages) {
            Pending parsed = parse(raw);
            if (parsed != null) {
                pendings.add(parsed);
            }
        }
        if (pendings.isEmpty()) {
            return;
        }

        // 一次查出本批次里已落库的 clientId，替换掉逐条 SELECT
        Map<String, ChatGroupMessage> existing = loadExisting(pendings);
        List<Pending> toInsert = new ArrayList<>(pendings.size());
        List<ChatGroupMessage> toRepublish = new ArrayList<>();
        List<Pending> republishPendings = new ArrayList<>();
        for (Pending pending : pendings) {
            ChatGroupMessage hit = existing.get(dedupKey(pending.entity().getGroupId(), pending.clientId()));
            if (hit != null) {
                // MQ 重试或并发重复消费：消息已在库里，直接扩散，不重复写库
                toRepublish.add(hit);
                republishPendings.add(pending);
            } else {
                toInsert.add(pending);
            }
        }
        if (!toRepublish.isEmpty()) {
            publishFanoutBatch(toRepublish, republishPendings);
        }
        if (toInsert.isEmpty()) {
            return;
        }

        // 整批一个事务：500 条消息合并成一次多行 INSERT，提交次数仍是一次
        transactionTemplate.executeWithoutResult(status -> insertBatch(toInsert));

        // 提交后一次 IN 查询回填自增 ID（扩散帧需要真实 id）
        List<ChatGroupMessage> saved = resolveSaved(toInsert);

        // 提交之后才扩散，避免回滚了却已经把消息广播出去
        publishFanoutBatch(saved, toInsert);
    }

    /**
     * 批量写入 chatql：一条多行 INSERT，往返次数与消息条数无关。
     *
     * <p>只有带 clientId 的行能批量写——写完后要按 clientId 回填自增 ID；
     * 无 clientId 的行（少数历史客户端）退回单条写入，直接从生成键取 ID。</p>
     */
    private void insertBatch(List<Pending> toInsert) {
        List<Pending> bulk = new ArrayList<>(toInsert.size());
        for (Pending pending : toInsert) {
            if (pending.clientId() == null || pending.clientId().isBlank()) {
                pending.entity().setId(insertOne(pending));
            } else {
                bulk.add(pending);
            }
        }
        if (bulk.isEmpty()) {
            return;
        }
        List<Object[]> args = new ArrayList<>(bulk.size());
        for (Pending pending : bulk) {
            args.add(insertArgs(pending.entity()));
        }
        try {
            jdbcTemplate.batchUpdate(INSERT_SQL, args);
        } catch (DuplicateKeyException e) {
            // 并发重复 clientId（唯一索引 msg_client_id + group_id）会让整批回滚，
            // 进而触发整批 500 条重投；这里退化为逐条写入，重复行跳过、其余行照常落库。
            log.warn("群聊消息批量写入命中重复键，退化为逐条写入: size={}", bulk.size());
            insertEachSkipDuplicate(bulk);
        }
    }

    /** 批量 INSERT 的单行参数；sent_time 以字符串绑定，避免 serverTimezone 换算 */
    private Object[] insertArgs(ChatGroupMessage entity) {
        return new Object[]{
                entity.getSenderId(),
                entity.getGroupId(),
                entity.getContent(),
                entity.getImagePath(),
                entity.getMsgType() == null ? ChatGroupMessage.TYPE_TEXT : entity.getMsgType(),
                entity.getVoiceDuration(),
                entity.getClientId(),
                entity.getSentTime().format(DB_TIME_FORMATTER)
        };
    }

    /**
     * 批量写入失败后的逐行兜底。
     *
     * <p>只吞掉重复键异常（说明该行已被并发写入），其余数据异常照常抛出，
     * 避免把脏数据静默跳过。</p>
     */
    private void insertEachSkipDuplicate(List<Pending> bulk) {
        for (Pending pending : bulk) {
            ChatGroupMessage entity = pending.entity();
            try {
                jdbcTemplate.update(INSERT_SQL, insertArgs(entity));
            } catch (DuplicateKeyException ignored) {
                // 已存在：ID 由 resolveSaved 按 clientId 回填后照常扩散
                log.debug("群聊消息已存在，跳过重复写入: groupId={}, clientId={}",
                        entity.getGroupId(), entity.getClientId());
            }
        }
    }

    /** 单条写入并取回自增 ID（仅用于无法按 clientId 定位的行） */
    private Long insertOne(Pending pending) {
        ChatGroupMessage entity = pending.entity();
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    INSERT_SQL, Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, entity.getSenderId());
            ps.setLong(2, entity.getGroupId());
            ps.setString(3, entity.getContent());
            ps.setString(4, entity.getImagePath());
            ps.setInt(5, entity.getMsgType() == null ? ChatGroupMessage.TYPE_TEXT : entity.getMsgType());
            if (entity.getVoiceDuration() == null) {
                ps.setNull(6, Types.SMALLINT);
            } else {
                ps.setInt(6, entity.getVoiceDuration());
            }
            ps.setString(7, entity.getClientId());
            ps.setString(8, entity.getSentTime().format(DB_TIME_FORMATTER));
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("群聊消息单条写入未返回自增ID, groupId=" + entity.getGroupId());
        }
        return key.longValue();
    }

    /**
     * 回填批量写入行的自增 ID：一次 IN 查询，按 (groupId, clientId) 对齐。
     *
     * <p>不依赖 JDBC 批量生成键：多行 INSERT 下驱动返回的键数量/顺序不在标准约束内，
     * 回填错 ID 会让扩散帧带上错误消息 ID，前端按 ID 去重时直接丢消息。</p>
     */
    private List<ChatGroupMessage> resolveSaved(List<Pending> toInsert) {
        Set<String> clientIds = new HashSet<>();
        for (Pending pending : toInsert) {
            if (pending.entity().getId() == null && pending.clientId() != null) {
                clientIds.add(pending.clientId());
            }
        }
        Map<String, Long> ids = new HashMap<>();
        if (!clientIds.isEmpty()) {
            for (ChatGroupMessage message : messageRepository.findByClientIdIn(clientIds)) {
                ids.put(dedupKey(message.getGroupId(), message.getClientId()), message.getId());
            }
        }
        List<ChatGroupMessage> saved = new ArrayList<>(toInsert.size());
        for (Pending pending : toInsert) {
            ChatGroupMessage entity = pending.entity();
            if (entity.getId() == null) {
                Long id = ids.get(dedupKey(entity.getGroupId(), pending.clientId()));
                if (id == null) {
                    // 查不到说明写入异常，抛出让 MQ 重投（重投时命中幂等查询、只补扩散）
                    throw new IllegalStateException("群聊消息批量写入后未回填到自增ID, groupId="
                            + entity.getGroupId() + ", clientId=" + pending.clientId());
                }
                entity.setId(id);
            }
            saved.add(entity);
        }
        return saved;
    }

    /** @return null 表示毒丸消息，直接丢弃不重试 */
    private Pending parse(MessageExt raw) {
        String body = new String(raw.getBody(), StandardCharsets.UTF_8);
        Map<String, Object> msgMap;
        try {
            msgMap = objectMapper.readValue(body, Map.class);
        } catch (Exception e) {
            log.error("解析群聊持久化消息失败，丢弃该消息: {}", body, e);
            return null;
        }

        Long groupId = toLong(msgMap.get("groupId"));
        Long senderId = toLong(msgMap.get("senderId"));
        if (groupId == null || senderId == null) {
            log.warn("群聊持久化消息缺少必要字段，丢弃该消息: {}", body);
            return null;
        }

        String clientId = msgMap.get("clientId") == null ? null : String.valueOf(msgMap.get("clientId"));
        String sender = msgMap.get("sender") == null ? null : String.valueOf(msgMap.get("sender"));
        // 载荷未带昵称时回退账户号，前端展示逻辑无需分支
        String senderNickname = msgMap.get("senderNickname") == null
                ? sender : String.valueOf(msgMap.get("senderNickname"));
        String content = msgMap.get("content") == null ? null : String.valueOf(msgMap.get("content"));
        String imagePath = msgMap.get("imagePath") == null ? null : String.valueOf(msgMap.get("imagePath"));
        String ipRegion = (String) msgMap.get("ipRegion");
        // 载荷未带 msgType 时：有媒体路径就是图片，否则文本
        int msgType = toInt(msgMap.get("msgType"), 0);
        if (msgType == 0) {
            msgType = (imagePath != null && !imagePath.isBlank())
                    ? ChatGroupMessage.TYPE_IMAGE : ChatGroupMessage.TYPE_TEXT;
        }
        Integer voiceDuration = msgType == ChatGroupMessage.TYPE_VOICE
                ? toInt(msgMap.get("voiceDuration"), 0) : null;
        if (voiceDuration != null && voiceDuration <= 0) {
            voiceDuration = 1;
        }

        ChatGroupMessage entity = new ChatGroupMessage();
        entity.setSenderId(senderId);
        entity.setGroupId(groupId);
        entity.setContent(content);
        entity.setImagePath(imagePath);
        entity.setMsgType(msgType);
        entity.setVoiceDuration(voiceDuration);
        entity.setClientId(clientId);
        // 用发送端时间落库：消费时刻会让积压后的消息时间整体漂移，并发消费时历史顺序也会错。
        // 载荷没带（积压中的旧消息）或格式坏掉时才回退到 now()，保证这类消息仍能落库。
        entity.setSentTime(parseSentTime(msgMap.get("sentTime")));

        return new Pending(entity, sender, senderNickname, content, imagePath, clientId, ipRegion, msgType, voiceDuration);
    }

    private Map<String, ChatGroupMessage> loadExisting(List<Pending> pendings) {
        Set<String> clientIds = new HashSet<>();
        for (Pending pending : pendings) {
            if (pending.clientId() != null && !pending.clientId().isBlank()) {
                clientIds.add(pending.clientId());
            }
        }
        if (clientIds.isEmpty()) {
            return Map.of();
        }
        Map<String, ChatGroupMessage> result = new HashMap<>();
        for (ChatGroupMessage message : messageRepository.findByClientIdIn(clientIds)) {
            result.put(dedupKey(message.getGroupId(), message.getClientId()), message);
        }
        return result;
    }

    private static String dedupKey(Long groupId, String clientId) {
        return groupId + "|" + clientId;
    }

    /**
     * 解析发送端时间（ISO-8601，毫秒精度，如 {@code 2026-12-13T10:00:00.123}）。
     *
     * <p>积压中的旧消息没有这个字段、或格式被写坏时回退到当前时间：宁可时间不准，也不能丢消息。</p>
     */
    private static LocalDateTime parseSentTime(Object raw) {
        if (raw == null) {
            return LocalDateTime.now();
        }
        try {
            return LocalDateTime.parse(String.valueOf(raw));
        } catch (Exception e) {
            log.warn("群聊消息 sentTime 解析失败，回退到当前时间: {}", raw);
            return LocalDateTime.now();
        }
    }

    // ==================== 扩散 ====================

    /**
     * 把整批落库结果按 {@value #FANOUT_ITEMS_PER_MESSAGE} 条一组发出扩散消息。
     *
     * <p>合并后一条 MQ 消息承载多条扩散请求，消费端解析后仍按群分组批量投递，
     * 对端到端延迟几乎没有影响（同一批本来就是同一时间窗口内的消息）。</p>
     */
    private void publishFanoutBatch(List<ChatGroupMessage> saved, List<Pending> pendings) {
        if (saved == null || saved.isEmpty()) {
            return;
        }
        List<Map<String, Object>> items = new ArrayList<>(FANOUT_ITEMS_PER_MESSAGE);
        for (int i = 0; i < saved.size(); i++) {
            Map<String, Object> item = buildFanoutItem(saved.get(i), pendings.get(i));
            if (item != null) {
                items.add(item);
            }
            if (items.size() >= FANOUT_ITEMS_PER_MESSAGE) {
                sendFanoutBatch(items);
                items = new ArrayList<>(FANOUT_ITEMS_PER_MESSAGE);
            }
        }
        if (!items.isEmpty()) {
            sendFanoutBatch(items);
        }
    }

    /** 构造单条扩散条目；序列化 payload 失败属于毒丸消息，返回 null 跳过 */
    private Map<String, Object> buildFanoutItem(ChatGroupMessage saved, Pending pending) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("type", "message");
        payload.put("id", saved.getId());
        payload.put("senderId", saved.getSenderId());
        payload.put("sender", pending.sender());
        payload.put("senderNickname", pending.senderNickname() == null
                ? pending.sender() : pending.senderNickname());
        /**
         * 发送者类型：小悠用保留 senderId=0 落库，这里透出 2 让前端渲染成机器人气泡。
         * 判断集中到 GroupBotIdentity，避免各处以「sender 字符串是否等于 xiaoyou」二次发明规则。
         */
        payload.put("senderType", GroupBotIdentity.senderTypeOf(saved.getSenderId()));
        payload.put("groupId", saved.getGroupId());
        payload.put("content", pending.content());
        payload.put("imagePath", pending.imagePath());
        // 扩散帧带上类型与时长：接收端凭这两个字段渲染语音气泡，
        // 按 resolveMsgType 下发类型，不靠路径后缀猜；缺字段的数据落到兜底分支
        payload.put("msgType", saved.resolveMsgType());
        if (saved.getVoiceDuration() != null) {
            payload.put("voiceDuration", saved.getVoiceDuration());
        }
        payload.put("sentTime", saved.getSentTime().toString());
        payload.put("clientId", pending.clientId());
        payload.put("ipRegion", pending.ipRegion());

        try {
            Map<String, Object> item = new HashMap<>();
            item.put("targetGroup", saved.getGroupId());
            // 与既有 fanout 消费者契约一致：payload 为 JSON 字符串，消费端解析出该串后直接推送
            item.put("payload", objectMapper.writeValueAsString(payload));
            return item;
        } catch (Exception e) {
            log.error("序列化群聊扩散条目失败, groupId={}, msgId={}", saved.getGroupId(), saved.getId(), e);
            return null;
        }
    }

    private void sendFanoutBatch(List<Map<String, Object>> items) {
        Map<String, Object> mqMsg = new HashMap<>();
        mqMsg.put("batch", true);
        mqMsg.put("items", items);

        String body;
        try {
            body = objectMapper.writeValueAsString(mqMsg);
        } catch (Exception e) {
            // 序列化失败重试也必然失败，只记录不重投
            log.error("序列化群聊扩散批量消息失败, items={}", items.size(), e);
            return;
        }

        try {
            mqSendGate.sendAsync(
                    MqChannel.GROUP_FANOUT,
                    RocketMQConfig.GROUP_FANOUT_TOPIC + ":" + RocketMQConfig.TAG_MSG,
                    body,
                    new SendCallback() {
                        @Override
                        public void onSuccess(SendResult sendResult) {
                        }
                        @Override
                        public void onException(Throwable e) {
                            log.error("发布群聊扩散消息到RocketMQ失败, items={}", items.size(), e);
                        }
                    }
            );
        } catch (MqBusyException e) {
            // 扇出通道打满：消息已落库但还没扩散出去，必须抛出让 MQ 重投（带退避），
            // 不能像其它通道那样直接丢弃，否则群成员永远收不到这条实时推送
            log.warn("群聊扇出通道繁忙, 触发MQ重试: items={}, inFlight={}/{}",
                    items.size(), e.getInFlight(), e.getPermits());
            throw e;
        } catch (Exception e) {
            log.error("发布群聊扩散消息失败, 触发MQ重试: items={}", items.size(), e);
            throw new RuntimeException("群聊扩散消息发布失败,触发MQ重试", e);
        }
    }

    /** Jackson 反序列化 JSON number 可能得到 Integer，统一转 Long */
    private Long toLong(Object value) {
        if (value == null) return null;
        if (value instanceof Number) return ((Number) value).longValue();
        try { return Long.valueOf(value.toString()); } catch (NumberFormatException e) { return null; }
    }

    /** 取整数，缺失或非法时返回默认值 */
    private int toInt(Object value, int defaultValue) {
        if (value == null) return defaultValue;
        if (value instanceof Number) return ((Number) value).intValue();
        try { return Integer.parseInt(value.toString().trim()); } catch (NumberFormatException e) { return defaultValue; }
    }

    @PreDestroy
    public synchronized void stop() {
        running.set(false);
        if (starter != null) {
            starter.shutdownNow();
            starter = null;
        }
        if (consumer != null) {
            try {
                consumer.shutdown();
            } catch (Exception e) {
                log.warn("关闭群聊持久化消费者失败: {}", e.getMessage());
            }
            consumer = null;
        }
    }
}
