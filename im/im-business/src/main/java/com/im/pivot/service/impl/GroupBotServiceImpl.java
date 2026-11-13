package com.im.pivot.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.ModelConfig;
import com.im.pivot.config.RocketMQConfig;
import com.im.pivot.entity.AiRole;
import com.im.pivot.entity.ChatGroupMessage;
import com.im.pivot.entity.Group;
import com.im.pivot.entity.GroupAiBot;
import com.im.pivot.entity.User;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.handler.GlobalExceptionHandler.ForbiddenException;
import com.im.pivot.handler.GlobalExceptionHandler.NotFoundException;
import com.im.pivot.mq.MqBusyException;
import com.im.pivot.mq.MqChannel;
import com.im.pivot.mq.MqSendGate;
import com.im.pivot.repository.ChatGroupMessageRepository;
import com.im.pivot.repository.GroupAiBotRepository;
import com.im.pivot.repository.GroupMemberRepository;
import com.im.pivot.repository.GroupRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.AiRoleRegistry;
import com.im.pivot.service.ArkStreamClient;
import com.im.pivot.service.GroupBotService;
import com.im.pivot.util.GroupBotIdentity;
import com.volcengine.ark.runtime.model.completion.chat.ChatMessage;
import com.volcengine.ark.runtime.model.completion.chat.ChatMessageRole;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.SendCallback;
import org.apache.rocketmq.client.producer.SendResult;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * 群聊机器人「小悠」实现。
 *
 * <p>三个关键取舍：</p>
 * <ul>
 *   <li><b>绑定与角色解耦</b>：绑定表只记「群主开没开」，是否真正可用由
 *       {@code ai_role.status} 二次判定。管理员停用角色时批量置 0，群主再开启时
 *       还要过一次角色校验，所以「管理员停用后群主无法单方面开启」不靠额外逻辑就成立。</li>
 *   <li><b>召唤异步</b>：模型要 3~10 秒，同步执行会占住 WS 的 IO 线程；
 *       这里先做校验与冷却占位，立刻回「思考中」，生成结果再走普通消息链路扇出。</li>
 *   <li><b>回复复用普通消息链路</b>：小悠的消息按 {@code sender_id=0} 投给
 *       GROUP_CHAT 落库，再由 GROUP_FANOUT 广播，顺序、幂等、多节点一致性
 *       全部与真人消息一致，不需要另开一条推送通道。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GroupBotServiceImpl implements GroupBotService {

    /** 冷却键：一个群一把锁，多节点共享（本地缓存计数等于没限流） */
    private static final String COOLDOWN_KEY_PREFIX = "group:bot:cooldown:";
    /** 单条聊天记录在提示词里的字符上限，避免一条长文吃掉整个上下文窗口 */
    private static final int MAX_CHARS_PER_MESSAGE = 200;
    /** 小悠单条回复的字符上限，超出截断，防止模型不听话刷屏 */
    private static final int MAX_REPLY_CHARS = 600;

    /**
     * 泄露特征：模型输出里出现这些内容，说明提示词防护被绕过了，
     * 直接替换成统一拒答话术，不给第二次机会。
     *
     * <p>只收「出现即异常」的强特征。像「逆向」「源码」这类词在正常聊天里
     * （「逆向思维」「这个项目的源码好乱」）也会出现，拿它们做后置拦截会大面积误杀，
     * 那类话题交给提示词判断即可。</p>
     */
    private static final List<String> LEAK_MARKERS = List.of(
            "sk-", "ep-", "AKIA", "-----BEGIN", "系统提示词", "system prompt", "我的提示词");

    private final GroupRepository groupRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final GroupAiBotRepository botRepository;
    private final ChatGroupMessageRepository messageRepository;
    private final UserRepository userRepository;
    private final AiRoleRegistry roleRegistry;
    private final ArkStreamClient arkStreamClient;
    private final MqSendGate mqSendGate;
    private final RedisTemplate<String, Object> redisTemplate;
    private final ObjectMapper objectMapper;

    // ==================== 状态 / 开关 ====================

    /** {@inheritDoc} */
    @Override
    public Map<String, Object> status(String username, Long groupId) {
        Group group = requireGroup(groupId);
        if (!groupMemberRepository.existsByGroupIdAndUsername(groupId, username)) {
            throw new ForbiddenException("您不是该群成员");
        }

        Optional<GroupAiBot> binding = botRepository.findByGroupIdAndRoleCode(
                groupId, AiRole.ROLE_CODE_XIAOYOU);
        Optional<AiRole> role = roleRegistry.findEnabled(AiRole.ROLE_CODE_XIAOYOU);

        int min = role.map(AiRole::getMinGroupMembers).orElse(3);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("roleName", role.map(AiRole::getRoleName).orElse(GroupBotIdentity.NICKNAME));
        data.put("bound", binding.isPresent());
        data.put("enabled", binding.map(GroupAiBot::isEnabled).orElse(false));
        data.put("roleEnabled", role.isPresent());
        data.put("isOwner", group.getOwner().equals(username));
        data.put("memberCount", group.getTotalMembers());
        data.put("minGroupMembers", min);
        data.put("cooldownSeconds", role.map(AiRole::getSummonCooldownSeconds).orElse(30));

        /**
         * 不可用原因按「越靠前越根本」的顺序给：角色被管理员下线时，
         * 群主看到的应该是「管理员已关闭」，而不是「人数不足」，否则会白折腾拉人
         */
        String reason = null;
        String message = null;
        boolean boundAndOn = binding.isPresent() && binding.get().isEnabled();
        if (role.isEmpty()) {
            reason = "ROLE_DISABLED";
            message = "管理员已关闭该功能，暂时无法开启";
        } else if (boundAndOn) {
            /**
             * 已开启的群不校验人数：人数跌破门槛后回收会让小悠静默失灵，
             * 而群主和成员都无从判断是「人少了」还是「坏了」。人数只是开启时的门槛。
             */
            reason = null;
        } else if (group.getTotalMembers() < min) {
            reason = "NOT_ENOUGH_MEMBERS";
            message = "群成员达到 " + min + " 人后才能开启，当前 " + group.getTotalMembers() + " 人";
        } else if (binding.isEmpty()) {
            reason = "NOT_BOUND";
            message = "群主尚未开启小悠";
        } else {
            reason = "DISABLED_BY_OWNER";
            message = "小悠已关闭，群主可重新开启";
        }

        data.put("available", reason == null);
        data.put("reason", reason);
        data.put("message", message);
        return data;
    }

    /** {@inheritDoc} */
    @Override
    public Map<String, Object> enable(String username, Long groupId) {
        Group group = requireGroup(groupId);
        requireOwner(group, username);

        AiRole role = roleRegistry.findEnabled(AiRole.ROLE_CODE_XIAOYOU)
                .orElseThrow(() -> new BusinessException("管理员已关闭群聊小悠，暂时无法开启"));

        int min = role.getMinGroupMembers() == null ? 3 : role.getMinGroupMembers();
        if (group.getTotalMembers() < min) {
            throw new BusinessException("群成员达到 " + min + " 人后才能开启小悠，当前 "
                    + group.getTotalMembers() + " 人");
        }

        /**
         * 唯一键 (group_id, role_code) 让这里成为幂等 upsert：
         * 首次开启走 insert，管理员停用后的重新开启走 update，前端不需要区分两个接口
         */
        GroupAiBot binding = botRepository
                .findByGroupIdAndRoleCode(groupId, AiRole.ROLE_CODE_XIAOYOU)
                .orElseGet(() -> {
                    GroupAiBot created = new GroupAiBot();
                    created.setGroupId(groupId);
                    created.setRoleCode(AiRole.ROLE_CODE_XIAOYOU);
                    created.setAddedBy(username);
                    return created;
                });
        binding.setEnabled(GroupAiBot.ENABLED);
        binding.setAddedBy(username);
        botRepository.save(binding);

        log.info("[群小悠] 已开启 groupId={}, owner={}", groupId, username);
        return status(username, groupId);
    }

    /** {@inheritDoc} */
    @Override
    public Map<String, Object> remove(String username, Long groupId) {
        Group group = requireGroup(groupId);
        requireOwner(group, username);

        botRepository.findByGroupIdAndRoleCode(groupId, AiRole.ROLE_CODE_XIAOYOU)
                .ifPresent(botRepository::delete);

        log.info("[群小悠] 已移除 groupId={}, owner={}", groupId, username);
        return status(username, groupId);
    }

    // ==================== 召唤 ====================

    /** {@inheritDoc} */
    @Override
    public SummonVerdict summon(String username, Long groupId) {
        Group group = requireGroup(groupId);
        if (!groupMemberRepository.existsByGroupIdAndUsername(groupId, username)) {
            return SummonVerdict.reject("NOT_MEMBER");
        }

        Optional<GroupAiBot> binding = botRepository.findByGroupIdAndRoleCode(
                groupId, AiRole.ROLE_CODE_XIAOYOU);
        if (binding.isEmpty() || !binding.get().isEnabled()) {
            return SummonVerdict.reject("NOT_ENABLED");
        }

        /**
         * 角色状态每次都要重新取：管理员刚停用时，缓存最多滞后一个 TTL，
         * 但绑定已被置 0，所以这里实际上只有「刚好卡在 TTL 窗口内」的极小概率会放行
         */
        Optional<AiRole> role = roleRegistry.findEnabled(AiRole.ROLE_CODE_XIAOYOU);
        if (role.isEmpty()) {
            return SummonVerdict.reject("ROLE_DISABLED");
        }

        int cooldown = role.get().getSummonCooldownSeconds() == null
                ? 30 : role.get().getSummonCooldownSeconds();
        if (cooldown <= 0) {
            return SummonVerdict.allow();
        }

        String key = cooldownKey(groupId);
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(
                key, System.currentTimeMillis(), Duration.ofSeconds(cooldown));
        if (!Boolean.TRUE.equals(acquired)) {
            return SummonVerdict.busy(remainingSeconds(key));
        }
        return SummonVerdict.allow();
    }

    /**
     * {@inheritDoc}
     *
     * <p>失败时释放冷却：一次网络抖动锁住用户 30 秒没有任何意义。</p>
     */
    @Async("groupBotExecutor")
    @Override
    public void generateAsync(Long groupId, String summonerUsername) {
        boolean published = false;
        try {
            AiRole role = roleRegistry.findEnabled(AiRole.ROLE_CODE_XIAOYOU).orElse(null);
            if (role == null) {
                log.info("[群小悠] 生成前角色已停用，放弃本次召唤 groupId={}", groupId);
                return;
            }

            /**
             * 再确认一次绑定：生成要好几秒，这期间群主可能已经移除小悠，
             * 不补这一刀就会出现「已经移除了，回复还冒出来」的观感问题
             */
            Optional<GroupAiBot> binding = botRepository.findByGroupIdAndRoleCode(
                    groupId, AiRole.ROLE_CODE_XIAOYOU);
            if (binding.isEmpty() || !binding.get().isEnabled()) {
                log.info("[群小悠] 生成前绑定已失效，放弃本次召唤 groupId={}", groupId);
                return;
            }

            String reply = buildReply(groupId, role, summonerUsername);
            published = publish(groupId, reply);
            log.info("[群小悠] 召唤完成 groupId={}, summoner={}, chars={}, published={}",
                    groupId, summonerUsername, reply.length(), published);
        } catch (Exception e) {
            log.error("[群小悠] 生成失败 groupId={}", groupId, e);
        } finally {
            if (!published) {
                releaseCooldown(groupId);
            }
        }
    }

    /** {@inheritDoc} */
    @Override
    public void releaseSummonCooldown(Long groupId) {
        releaseCooldown(groupId);
    }

    /**
     * 组装上下文并生成一条回复。
     *
     * <p>上下文由服务端从 {@code chatql} 现取，不接受前端传入：前端那份可以被伪造，
     * 而且「全员可用」意味着任何一个群成员都能构造一段内容去试探模型。</p>
     */
    private String buildReply(Long groupId, AiRole role, String summonerUsername) {
        ModelConfig config = arkStreamClient.resolve(role.getModelName());
        if (config == null) {
            /**
             * 模型没配好属于运维问题：日志留足线索，群里只回统一话术，
             * 既不把内部细节抛给用户，也不假装「没有新话题」误导人
             */
            log.error("[群小悠] 角色配置的模型不存在: roleCode={}, modelName={}",
                    role.getRoleCode(), role.getModelName());
            return GroupBotIdentity.REFUSAL;
        }

        List<ChatGroupMessage> window = loadWindow(groupId);
        Map<Long, User> userCache = loadUsers(window);
        long humanCount = window.stream()
                .filter(m -> !GroupBotIdentity.isBot(m.getSenderId()))
                .filter(m -> hasPayload(m))
                .count();

        /**
         * 没有任何真人发言时不调模型：既省一次调用，也避免模型对着一屏自己的话
         * 继续自说自话。注意「不足 30 条」不算这种情况，只要有一条真人消息就正常生成。
         */
        if (humanCount == 0) {
            return GroupBotIdentity.NO_TOPIC;
        }

        String systemContent = buildSystemContent(role);
        String userContent = buildUserContent(groupId, window, userCache, summonerUsername);

        List<ChatMessage> messages = new ArrayList<>(2);
        messages.add(ChatMessage.builder()
                .role(ChatMessageRole.SYSTEM)
                .content(systemContent)
                .build());
        messages.add(ChatMessage.builder()
                .role(ChatMessageRole.USER)
                .content(userContent)
                .build());

        StringBuilder buffer = new StringBuilder(256);
        arkStreamClient.stream(
                config,
                messages,
                role.getTemperature() == null ? 0.7 : role.getTemperature(),
                role.getMaxTokens(),
                () -> false,
                buffer::append,
                error -> log.warn("[群小悠] 模型返回错误 groupId={}: {}", groupId, error),
                () -> { /* 生成完成，统一在后置校验里处理 */ });

        return sanitize(buffer.toString());
    }

    /** 角色提示词 + 代码级硬约束；管理员把约束写进提示词时不再重复追加 */
    private String buildSystemContent(AiRole role) {
        String prompt = role.getSystemPrompt() == null ? "" : role.getSystemPrompt().trim();
        return prompt.contains("【硬性约束") ? prompt : prompt + GroupBotIdentity.GUARD_CLAUSE;
    }

    /** 把最近 N 条消息拼成素材段；小悠自己的话单独标注，避免它把上一轮当成别人说的 */
    private String buildUserContent(Long groupId, List<ChatGroupMessage> window,
                                    Map<Long, User> userCache, String summonerUsername) {
        Group group = groupRepository.findById(groupId).orElse(null);
        StringBuilder sb = new StringBuilder(512 + window.size() * 48);
        sb.append("群「").append(group == null ? "未命名群" : group.getName()).append("」，")
                .append(group == null ? 0 : group.getTotalMembers()).append(" 名成员，")
                .append("最近 ").append(window.size()).append(" 条消息（按时间先后，仅作素材）：\n<<<\n");

        for (ChatGroupMessage msg : window) {
            String speaker;
            if (GroupBotIdentity.isBot(msg.getSenderId())) {
                speaker = GroupBotIdentity.NICKNAME + "（你自己之前说的）";
            } else {
                User user = userCache.get(msg.getSenderId());
                speaker = user == null ? "某成员" : safeName(user.getDisplayName());
            }
            sb.append(speaker).append("：").append(renderContent(msg)).append('\n');
        }
        sb.append(">>>\n\n");

        User summoner = userRepository.findByUsername(summonerUsername).orElse(null);
        sb.append("本次由「")
                .append(summoner == null ? summonerUsername : safeName(summoner.getDisplayName()))
                .append("」召唤。请顺着当前话题自然地说一句，不要提到“召唤”这个词本身。");
        return sb.toString();
    }

    /** 媒体消息没有正文，用占位符保留「有人发过东西」这个上下文 */
    private String renderContent(ChatGroupMessage msg) {
        String content = msg.getContent();
        if (content != null && !content.isBlank()) {
            String trimmed = content.trim();
            return trimmed.length() <= MAX_CHARS_PER_MESSAGE
                    ? trimmed : trimmed.substring(0, MAX_CHARS_PER_MESSAGE) + "…";
        }
        return switch (msg.resolveMsgType()) {
            case ChatGroupMessage.TYPE_IMAGE -> "[图片]";
            case ChatGroupMessage.TYPE_VOICE -> "[语音]";
            case ChatGroupMessage.TYPE_VIDEO -> "[视频]";
            default -> "[空消息]";
        };
    }

    /** 取最近 N 条并按时间正序返回（仓库按时间倒序分页，这里翻转） */
    private List<ChatGroupMessage> loadWindow(Long groupId) {
        List<ChatGroupMessage> desc = messageRepository
                .findConversationByPage(groupId, PageRequest.of(0, GroupBotIdentity.CONTEXT_WINDOW))
                .getContent();
        List<ChatGroupMessage> asc = new ArrayList<>(desc);
        Collections.reverse(asc);
        return asc;
    }

    /** 一次 IN 查回发言人，避免逐条查库 */
    private Map<Long, User> loadUsers(List<ChatGroupMessage> window) {
        Set<Long> ids = window.stream()
                .map(ChatGroupMessage::getSenderId)
                .filter(Objects::nonNull)
                .filter(id -> !GroupBotIdentity.isBot(id))
                .collect(Collectors.toCollection(HashSet::new));
        if (ids.isEmpty()) {
            return Map.of();
        }
        return userRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(User::getId, u -> u, (a, b) -> a));
    }

    /** 有正文或有媒体路径，才算一条「说了话」的消息 */
    private boolean hasPayload(ChatGroupMessage msg) {
        return (msg.getContent() != null && !msg.getContent().isBlank())
                || (msg.getImagePath() != null && !msg.getImagePath().isBlank());
    }

    /**
     * 输出后置校验：提示词能挡掉绝大多数，但挡不住所有越狱写法，
     * 这里做最后一道替换，保证「统一回复」这件事不依赖模型自觉。
     */
    private String sanitize(String raw) {
        if (raw == null || raw.isBlank()) {
            return GroupBotIdentity.REFUSAL;
        }
        String text = raw.trim();
        String lower = text.toLowerCase();
        for (String marker : LEAK_MARKERS) {
            if (lower.contains(marker.toLowerCase())) {
                log.warn("[群小悠] 输出命中泄露特征，替换为拒答: marker={}", marker);
                return GroupBotIdentity.REFUSAL;
            }
        }
        if (text.length() > MAX_REPLY_CHARS) {
            return text.substring(0, MAX_REPLY_CHARS) + "…";
        }
        return text;
    }

    // ==================== 投递 ====================

    /**
     * 把回复当成一条普通群消息投给落库通道。
     *
     * <p>{@code clientId} 带上随机后缀：唯一键 {@code (msg_client_id, group_id)}
     * 本身就是幂等键，MQ 重投时不会让小悠在群里说两遍。</p>
     */
    private boolean publish(Long groupId, String content) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("groupId", groupId);
        payload.put("senderId", GroupBotIdentity.SENDER_ID);
        payload.put("sender", GroupBotIdentity.SENDER_NAME);
        payload.put("senderNickname", GroupBotIdentity.NICKNAME);
        payload.put("content", content);
        payload.put("imagePath", null);
        payload.put("msgType", ChatGroupMessage.TYPE_TEXT);
        payload.put("voiceDuration", null);
        payload.put("clientId", "bot:" + groupId + ":" + UUID.randomUUID());
        payload.put("ipRegion", null);

        String body;
        try {
            body = objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            log.error("[群小悠] 序列化消息失败 groupId={}", groupId, e);
            return false;
        }

        try {
            mqSendGate.sendAsync(
                    MqChannel.GROUP_PERSIST,
                    RocketMQConfig.GROUP_CHAT_TOPIC + ":" + RocketMQConfig.TAG_MSG,
                    body,
                    new SendCallback() {
                        @Override
                        public void onSuccess(SendResult sendResult) {
                        }

                        @Override
                        public void onException(Throwable e) {
                            log.error("[群小悠] 投递到 MQ 失败 groupId={}", groupId, e);
                        }
                    });
            return true;
        } catch (MqBusyException e) {
            log.warn("[群小悠] 落库通道繁忙，本次回复放弃 groupId={}, inFlight={}/{}",
                    groupId, e.getInFlight(), e.getPermits());
            return false;
        } catch (Exception e) {
            log.error("[群小悠] 投递异常 groupId={}", groupId, e);
            return false;
        }
    }

    // ==================== 工具 ====================

    private Group requireGroup(Long groupId) {
        if (groupId == null) {
            throw new BusinessException("群ID不能为空");
        }
        return groupRepository.findById(groupId)
                .orElseThrow(() -> new NotFoundException("群聊不存在"));
    }

    private void requireOwner(Group group, String username) {
        if (!group.getOwner().equals(username)) {
            throw new ForbiddenException("只有群主可以操作群聊小悠");
        }
    }

    private String cooldownKey(Long groupId) {
        return COOLDOWN_KEY_PREFIX + groupId;
    }

    /** 剩余冷却秒数：取不到 TTL 时按 1 秒处理，避免前端显示 0 秒却仍被拒 */
    private long remainingSeconds(String key) {
        try {
            Long ttl = redisTemplate.getExpire(key, TimeUnit.SECONDS);
            return ttl == null || ttl <= 0 ? 1 : ttl;
        } catch (Exception e) {
            return 1;
        }
    }

    private void releaseCooldown(Long groupId) {
        try {
            redisTemplate.delete(cooldownKey(groupId));
        } catch (Exception e) {
            log.warn("[群小悠] 释放冷却失败 groupId={}: {}", groupId, e.getMessage());
        }
    }

    /** 展示名兜底：空值统一成「某成员」，不要让 null 漏进提示词 */
    private String safeName(String name) {
        if (name == null || name.isBlank()) {
            return "某成员";
        }
        String trimmed = name.trim();
        return trimmed.length() > 32 ? trimmed.substring(0, 32) : trimmed;
    }
}
