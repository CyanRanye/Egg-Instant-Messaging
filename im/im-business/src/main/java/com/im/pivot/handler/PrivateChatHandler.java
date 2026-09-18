package com.im.pivot.handler;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.NodeIdentity;
import com.im.pivot.config.RocketMQConfig;
import com.im.pivot.monitor.WsChannelMonitor;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.entity.PrivateMessage;
import com.im.pivot.repository.PrivateMessageRepository;
import com.im.pivot.repository.UserContactRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.IpRegionService;
import com.im.pivot.service.PrivateMessageService;
import com.im.pivot.service.SensitiveWordService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.SendCallback;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 私聊 WebSocket 信令处理器
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PrivateChatHandler extends TextWebSocketHandler implements WsChannelMonitor {
    private final Map<String, WebSocketSession> activeSessions = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final PrivateMessageRepository messageRepository;
    private final UserRepository userRepository;
    private final PrivateMessageService privateMessageService;
    private final UserContactRepository userContactRepository;
    private final RocketMQTemplate rocketMQTemplate;
    private final NodeIdentity nodeIdentity;
    private final IpRegionService ipRegionService;
    private final SensitiveWordService sensitiveWordService;

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        SessionRegistry.get().register(channel(), session);
        String username = (String) session.getAttributes().get("username");
        if (username == null) {
            session.close(CloseStatus.NOT_ACCEPTABLE.withReason("未认证"));
            return;
        }

        activeSessions.put(username, session);

        // 发送未读消息计数 + 拉取离线消息：把未读消息逐条推给刚上线的用户
        userRepository.findByUsername(username).ifPresent(user -> {
            long unreadCount = messageRepository.countByReceiverIdAndIsReadFalse(user.getId());
            try {
                sendUnreadCount(session, unreadCount);
                pushOfflineMessages(session, user.getId());
            } catch (IOException e) {
                log.error("推送离线消息失败", e);
            }
        });
    }

    /**
     * 上线后拉取离线消息：把接收方尚未读的消息逐条以 message 格式推给客户端，
     * 让会话列表摘要、未读数和会话缓存在上线后立即被填充。
     */
    private void pushOfflineMessages(WebSocketSession session, Long receiverId) throws IOException {
        List<PrivateMessage> unread = messageRepository.findByReceiverIdAndIsReadFalse(receiverId);
        if (unread.isEmpty()) return;

        // 批量解析用户 id -> username
        Set<Long> userIds = new HashSet<>();
        for (PrivateMessage m : unread) {
            userIds.add(m.getSenderId());
            userIds.add(m.getReceiverId());
        }
        Map<Long, String> usernameCache = new HashMap<>();
        userRepository.findAllById(userIds)
                .forEach(u -> usernameCache.put(u.getId(), u.getUsername()));

        for (PrivateMessage m : unread) {
            Map<String, Object> msg = new HashMap<>();
            msg.put("type", "message");
            msg.put("id", m.getId());
            msg.put("senderId", m.getSenderId());
            msg.put("receiverId", m.getReceiverId());
            msg.put("sender", usernameCache.getOrDefault(m.getSenderId(), "未知用户"));
            msg.put("receiver", usernameCache.getOrDefault(m.getReceiverId(), "未知用户"));
            msg.put("content", m.getContent());
            msg.put("tp", m.getTp() != null ? m.getTp() : "");
            msg.put("time", m.getSentTime().toString());
            msg.put("isRead", m.isRead());
            // 历史消息显示发送者当前 IP 属地（与 history 接口保持一致）
            msg.put("ipRegion", ipRegionService.getByUsername(usernameCache.get(m.getSenderId())));
            session.sendMessage(new TextMessage(objectMapper.writeValueAsString(msg)));
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String sender = (String) session.getAttributes().get("username");
        if (sender == null) {
            session.close(CloseStatus.NOT_ACCEPTABLE.withReason("未认证"));
            return;
        }
        Map<String, Object> payload = objectMapper.readValue(
                message.getPayload(),
                new TypeReference<Map<String, Object>>() {}
        );

        try {
            if ("message".equals(payload.get("type"))) {
                handleMessage(session, sender, payload);
            } else if ("read_receipt".equals(payload.get("type"))) {
                handleReadReceipt(payload);
            } else if ("typing".equals(payload.get("type"))) {
                handleTyping(sender, payload);
            } else if ("recall".equals(payload.get("type"))) {
                handleRecall(sender, payload);
            }
        } catch (Exception e) {
            session.close(CloseStatus.SERVER_ERROR.withReason("处理消息时出错: " + e.getMessage()));
        }
    }

    private void handleMessage(WebSocketSession session, String sender, Map<String, Object> payload) throws Exception {
        String receiver = (String) payload.get("receiver");
        String content = (String) payload.get("content");
        // 敏感词过滤（打码后再落库/转发）
        if (content != null) {
            content = sensitiveWordService.filter(content);
        }
        String tp = (String) payload.get("tp");
        Long senderId = toLong(payload.get("senderId"));
        Long receiverId = toLong(payload.get("receiverId"));

        if (receiver == null || senderId == null || receiverId == null) {
            session.sendMessage(new TextMessage(objectMapper.writeValueAsString(Map.of(
                    "type", "error", "message", "缺少必要参数"
            ))));
            return;
        }

        // 验证是否是好友关系
        if (!isValidContact(sender, receiver)) {
            Map<String, Object> errorResponse = new HashMap<>();
            errorResponse.put("type", "error");
            errorResponse.put("message", "无法发送消息：不是好友关系或用户不存在");
            session.sendMessage(new TextMessage(objectMapper.writeValueAsString(errorResponse)));
            return;
        }

        // 保存消息到数据库（使用前端传的 ID，无需查表）
        PrivateMessage privateMessage = new PrivateMessage();
        privateMessage.setSenderId(senderId);
        privateMessage.setReceiverId(receiverId);
        privateMessage.setContent(content != null ? content : "");
        privateMessage.setTp(tp);
        privateMessage = privateMessageService.saveMessage(privateMessage);

        Map<String, Object> response = new HashMap<>();
        response.put("type", "message");
        response.put("id", privateMessage.getId());
        response.put("senderId", senderId);
        response.put("receiverId", receiverId);
        response.put("sender", sender);
        response.put("receiver", receiver);
        response.put("content", privateMessage.getContent());
        response.put("tp", privateMessage.getTp() != null ? privateMessage.getTp() : "");
        response.put("time", privateMessage.getSentTime().toString());
        response.put("isRead", privateMessage.isRead());
        // 发送者 IP 属地（握手时已把客户端 IP 存入 session attributes）
        response.put("ipRegion", ipRegionService.getByIp((String) session.getAttributes().get("ip")));

        // 转发消息给接收者（本地）
        String responseJson = objectMapper.writeValueAsString(response);
        WebSocketSession receiverSession = activeSessions.get(receiver);
        if (receiverSession != null && receiverSession.isOpen()) {
            receiverSession.sendMessage(new TextMessage(responseJson));
            long unreadCount = privateMessageService.countUnreadMessages(receiverId);
            sendUnreadCount(receiverSession, unreadCount);
        }
        // 发布到RocketMQ，其他节点如果持有该用户会话则代为转发
        sendPrivateChatToMQ(receiver, responseJson, RocketMQConfig.TAG_MSG);

        // 给发送方返回ACK确认，回传客户端临时ID以便精确匹配乐观消息
        Map<String, Object> ack = new HashMap<>();
        ack.put("type", "message_ack");
        ack.put("id", privateMessage.getId());
        ack.put("clientId", payload.get("tempId") != null ? payload.get("tempId") : payload.get("id"));
        ack.put("time", privateMessage.getSentTime().toString());
        ack.put("ipRegion", ipRegionService.getByIp((String) session.getAttributes().get("ip")));
        session.sendMessage(new TextMessage(objectMapper.writeValueAsString(ack)));
    }

    // 消息撤回方法
    private void handleRecall(String sender, Map<String, Object> payload) throws Exception {
        Object messageIdObj = payload.get("messageId");
        String receiver = (String) payload.get("receiver");
        Long senderId = toLong(payload.get("senderId"));

        if (messageIdObj == null || receiver == null || senderId == null) return;

        Long messageId;
        try {
            if (messageIdObj instanceof String) messageId = Long.parseLong((String) messageIdObj);
            else if (messageIdObj instanceof Integer) messageId = ((Integer) messageIdObj).longValue();
            else if (messageIdObj instanceof Long) messageId = (Long) messageIdObj;
            else throw new IllegalArgumentException("无效的消息ID类型");
        } catch (Exception e) {
            throw new IllegalArgumentException("无效的消息ID格式", e);
        }

        if (!isValidContact(sender, receiver)) return;

        int deleted = privateMessageService.deleteMessageByIdAndSenderId(messageId, senderId);

        if (deleted > 0) {
            Map<String, Object> recallMessage = new HashMap<>();
            recallMessage.put("type", "recall");
            recallMessage.put("messageId", messageId);
            recallMessage.put("sender", sender);
            String recallJson = objectMapper.writeValueAsString(recallMessage);

            WebSocketSession receiverSession = activeSessions.get(receiver);
            if (receiverSession != null && receiverSession.isOpen()) {
                receiverSession.sendMessage(new TextMessage(recallJson));
            }
            sendPrivateChatToMQ(receiver, recallJson, RocketMQConfig.TAG_RECALL);
        }
    }

    private void handleReadReceipt(Map<String, Object> payload) {
        Object messageIdObj = payload.get("messageId");
        if (messageIdObj != null) {
            Long messageId;
            if (messageIdObj instanceof Integer) messageId = ((Integer) messageIdObj).longValue();
            else if (messageIdObj instanceof Long) messageId = (Long) messageIdObj;
            else if (messageIdObj instanceof String) {
                try { messageId = Long.parseLong((String) messageIdObj); } catch (NumberFormatException e) { return; }
            } else return;

            messageRepository.findById(messageId).ifPresent(msg -> {
                msg.setRead(true);
                messageRepository.save(msg);
            });
        }
    }

    private void handleTyping(String sender, Map<String, Object> payload) throws IOException {
        String receiver = (String) payload.get("contact");
        String type = "typing".equals(payload.get("type")) ? "typing" : "typing_end";

        Map<String, Object> typingMessage = new HashMap<>();
        typingMessage.put("type", type);
        typingMessage.put("sender", sender);
        String typingJson = objectMapper.writeValueAsString(typingMessage);

        WebSocketSession receiverSession = activeSessions.get(receiver);
        if (receiverSession != null && receiverSession.isOpen()) {
            receiverSession.sendMessage(new TextMessage(typingJson));
        }
        sendPrivateChatToMQ(receiver, typingJson, RocketMQConfig.TAG_TYPING);
    }

    private boolean isValidContact(String user1, String user2) {
        return userRepository.existsByUsername(user1) &&
                userRepository.existsByUsername(user2) &&
                userContactRepository.existsByUsernameAndContactUsername(user1, user2);
    }

    private void sendUnreadCount(WebSocketSession session, long count) throws IOException {
        Map<String, Object> unreadMessage = new HashMap<>();
        unreadMessage.put("type", "unread_count");
        unreadMessage.put("count", count);
        session.sendMessage(new TextMessage(objectMapper.writeValueAsString(unreadMessage)));
    }

    private void sendPrivateChatToMQ(String targetUser, String payload, String tag) {
        try {
            Map<String, Object> mqMsg = new HashMap<>();
            mqMsg.put("targetUser", targetUser);
            mqMsg.put("payload", payload);
            mqMsg.put("senderNodeId", nodeIdentity.getNodeId());
            String mqBody = objectMapper.writeValueAsString(mqMsg);
            rocketMQTemplate.asyncSend(
                RocketMQConfig.PRIVATE_CHAT_TOPIC + ":" + tag,
                mqBody,
                new SendCallback() {
                    @Override
                    public void onSuccess(SendResult sendResult) {}
                    @Override
                    public void onException(Throwable e) {
                        log.error("发送私聊消息到RocketMQ失败, tag={}", tag, e);
                    }
                }
            );
        } catch (Exception e) {
            log.error("序列化MQ消息失败", e);
        }
    }

    public WebSocketSession getSession(String username) {
        return activeSessions.get(username);
    }

    @Override
    public String channel() {
        return "/wss/private-chat";
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
        SessionRegistry.get().unregister(channel(), session);
        String username = (String) session.getAttributes().get("username");
        if (username != null) {
            activeSessions.remove(username, session);
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) throws Exception {
        session.close(CloseStatus.SERVER_ERROR.withReason("传输错误: " + exception.getMessage()));
    }

    private Long toLong(Object value) {
        if (value == null) return null;
        if (value instanceof Number) return ((Number) value).longValue();
        try { return Long.valueOf(value.toString()); } catch (NumberFormatException e) { return null; }
    }
}
