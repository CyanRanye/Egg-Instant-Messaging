package com.im.pivot.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.AnonymousMatchProperties;
import com.im.pivot.config.NodeIdentity;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * 匿名匹配服务（全局跨节点）。
 *
 * <p>所有状态都在 Redis，多个业务节点共用同一份数据：</p>
 * <ul>
 *   <li>{@code im:anonymous:match:pool}：匹配池（Hash），只放当前参与匹配的用户；</li>
 *   <li>{@code im:anonymous:match:queue}：排队队列（ZSet，score 为全局入队序号）；</li>
 *   <li>{@code im:anonymous:match:queue:meta}：排队用户元数据；</li>
 *   <li>{@code im:anonymous:match:pair:* }：匹配关系，TTL 略长于 3 分钟聊天；</li>
 *   <li>{@code im:anonymous:match:alive:* }：连接存活标记，节点每 10 秒续期；</li>
 *   <li>{@code im:anonymous:match:state}：池人数、最近变化时间、最近扫描时间。</li>
 * </ul>
 *
 * <p>准入规则：新用户先进入排队队列，再由队列按 FIFO 补进匹配池，直到容量上限。
 * 池内匹配、池内超时、池人数连续 1 分钟不变都会触发扫描；排队队列进出不触发扫描。</p>
 */
@Slf4j
@Service
public class MatchService {

    private static final String POOL_KEY = "im:anonymous:match:pool";
    private static final String QUEUE_KEY = "im:anonymous:match:queue";
    private static final String QUEUE_META_KEY = "im:anonymous:match:queue:meta";
    private static final String QUEUE_SEQ_KEY = "im:anonymous:match:queue:seq";
    private static final String STATE_KEY = "im:anonymous:match:state";
    private static final String PAIR_KEY_PREFIX = "im:anonymous:match:pair:";
    private static final String ALIVE_KEY_PREFIX = "im:anonymous:match:alive:";
    private static final String SCAN_LOCK_KEY = "im:anonymous:match:scan-lock";
    private static final String EVICT_LOCK_KEY = "im:anonymous:match:evict-lock";

    private static final String STATE_LAST_POOL_SIZE = "lastPoolSize";
    private static final String STATE_LAST_CHANGE_AT = "lastChangeAt";
    private static final String STATE_LAST_SCAN_AT = "lastScanAt";

    /**
     * 入队：队列未满则按全局序号追加，返回 0 基排名；队列满返回 -1。
     * KEYS: queue, queueMeta, queueSeq
     * ARGV: userId, metaJson, queueCapacity, alivePrefix, aliveTtlMs
     */
    private static final DefaultRedisScript<Long> ENQUEUE_SCRIPT = new DefaultRedisScript<>("""
            local existing = redis.call('ZRANK', KEYS[1], ARGV[1])
            if existing then
                redis.call('SET', ARGV[4] .. ARGV[1], '1', 'PX', ARGV[5])
                return existing
            end
            if redis.call('ZCARD', KEYS[1]) >= tonumber(ARGV[3]) then
                return -1
            end
            local seq = redis.call('INCR', KEYS[3])
            redis.call('ZADD', KEYS[1], seq, ARGV[1])
            redis.call('HSET', KEYS[2], ARGV[1], ARGV[2])
            redis.call('SET', ARGV[4] .. ARGV[1], '1', 'PX', ARGV[5])
            return redis.call('ZRANK', KEYS[1], ARGV[1])
            """, Long.class);

    /**
     * 从队首补人进池，直到达到容量；跳过存活标记缺失的幽灵用户。
     * KEYS: pool, queue, queueMeta, state
     * ARGV: capacity, now, alivePrefix
     * 返回补进池的用户 ID JSON 数组。
     */
    private static final DefaultRedisScript<String> TOP_UP_SCRIPT = new DefaultRedisScript<>("""
            local promoted = {}
            while true do
                if redis.call('HLEN', KEYS[1]) >= tonumber(ARGV[1]) then
                    break
                end
                local item = redis.call('ZPOPMIN', KEYS[2])
                local userId = item[1]
                if not userId then
                    break
                end
                local meta = redis.call('HGET', KEYS[3], userId)
                if redis.call('EXISTS', ARGV[3] .. userId) == 0 or not meta then
                    redis.call('HDEL', KEYS[3], userId)
                else
                    redis.call('HDEL', KEYS[3], userId)
                    local entry = cjson.decode(meta)
                    entry.joinedAt = tonumber(ARGV[2])
                    redis.call('HSET', KEYS[1], userId, cjson.encode(entry))
                    table.insert(promoted, userId)
                end
            end
            if #promoted > 0 then
                redis.call('HSET', KEYS[4], 'lastPoolSize', redis.call('HLEN', KEYS[1]), 'lastChangeAt', ARGV[2])
                return cjson.encode(promoted)
            end
            return '[]'
            """, String.class);

    /**
     * 贪心配对扫描（O(N)）：按入池时间从早到晚遍历，用内存索引快速找到可匹配对象。
     *
     * <p>可匹配条件：A 期望为空或等于 B 属地，且 B 期望为空或等于 A 属地。</p>
     * <p>随机用户（无期望）之间任意匹配；定向用户按“期望属地 + 自身属地”索引。</p>
     * <p>扫描同时清理存活标记缺失的池用户与超过 5 分钟等待的用户。</p>
     *
     * KEYS: pool, state
     * ARGV: now, maxWaitMs, maxPairs, pairPrefix, pairTtlMs, alivePrefix
     * 返回 {pairs:[...], expired:[...]} JSON。
     */
    private static final DefaultRedisScript<String> SCAN_SCRIPT = new DefaultRedisScript<>("""
            local now = tonumber(ARGV[1])
            local maxWait = tonumber(ARGV[2])
            local maxPairs = tonumber(ARGV[3])
            local pairPrefix = ARGV[4]
            local pairTtl = tonumber(ARGV[5])
            local alivePrefix = ARGV[6]

            local raw = redis.call('HGETALL', KEYS[1])
            local info = {}
            local ids = {}
            local expired = {}
            local removed = 0
            local i = 1
            while i <= #raw do
                local id = raw[i]
                local value = raw[i + 1]
                i = i + 2
                local ok, entry = pcall(cjson.decode, value)
                if not ok then
                    redis.call('HDEL', KEYS[1], id)
                    removed = removed + 1
                elseif redis.call('EXISTS', alivePrefix .. id) == 0 then
                    redis.call('HDEL', KEYS[1], id)
                    removed = removed + 1
                else
                    local joinedAt = tonumber(entry.joinedAt or now)
                    if now - joinedAt > maxWait then
                        redis.call('HDEL', KEYS[1], id)
                        redis.call('DEL', alivePrefix .. id)
                        table.insert(expired, id)
                        removed = removed + 1
                    else
                        info[id] = {
                            region = entry.region or '',
                            expectRegion = entry.expectRegion or '',
                            nodeId = entry.nodeId or '',
                            joinedAt = joinedAt
                        }
                        table.insert(ids, id)
                    end
                end
            end
            table.sort(ids, function(a, b) return info[a].joinedAt < info[b].joinedAt end)

            local paired = {}
            local pairsList = {}
            local randomList = {}
            local randomByRegion = {}
            local directedByExpect = {}
            local directedBySignature = {}

            local function listFor(tbl, key)
                local list = tbl[key]
                if not list then
                    list = {}
                    tbl[key] = list
                end
                return list
            end

            local function popUnpaired(list)
                if not list then
                    return nil
                end
                while #list > 0 do
                    local candidate = table.remove(list)
                    if not paired[candidate] and info[candidate] then
                        return candidate
                    end
                end
                return nil
            end

            for _, id in ipairs(ids) do
                if #pairsList >= maxPairs then
                    break
                end
                if not paired[id] then
                    local self = info[id]
                    local other = nil
                    if self.expectRegion == '' then
                        -- 随机用户：先和随机用户配对，再和“期望本用户属地”的定向用户配对
                        other = popUnpaired(randomList)
                        if not other then
                            other = popUnpaired(directedByExpect[self.region])
                        end
                        if not other then
                            table.insert(randomList, id)
                            table.insert(listFor(randomByRegion, self.region), id)
                        end
                    else
                        -- 定向用户：找属地等于自己期望、且接受自己属地的随机/定向用户
                        other = popUnpaired(randomByRegion[self.expectRegion])
                        if not other then
                            other = popUnpaired(directedBySignature[self.region .. '|' .. self.expectRegion])
                        end
                        if not other then
                            table.insert(listFor(directedByExpect, self.expectRegion), id)
                            table.insert(listFor(directedBySignature, self.expectRegion .. '|' .. self.region), id)
                        end
                    end

                    if other then
                        local partner = info[other]
                        paired[id] = true
                        paired[other] = true
                        redis.call('HDEL', KEYS[1], id)
                        redis.call('HDEL', KEYS[1], other)
                        redis.call('SET', pairPrefix .. id,
                                cjson.encode({partnerId = other, partnerNodeId = partner.nodeId, region = partner.region}),
                                'PX', pairTtl)
                        redis.call('SET', pairPrefix .. other,
                                cjson.encode({partnerId = id, partnerNodeId = self.nodeId, region = self.region}),
                                'PX', pairTtl)
                        table.insert(pairsList, {
                            aId = id, aRegion = self.region, aNodeId = self.nodeId,
                            bId = other, bRegion = partner.region, bNodeId = partner.nodeId
                        })
                        removed = removed + 2
                    end
                end
            end

            redis.call('HSET', KEYS[2], 'lastScanAt', now, 'lastPoolSize', redis.call('HLEN', KEYS[1]))
            if removed > 0 then
                redis.call('HSET', KEYS[2], 'lastChangeAt', now)
            end
            local pairsJson = '[]'
            if #pairsList > 0 then
                pairsJson = cjson.encode(pairsList)
            end
            local expiredJson = '[]'
            if #expired > 0 then
                expiredJson = cjson.encode(expired)
            end
            return '{"pairs":' .. pairsJson .. ',"expired":' .. expiredJson .. '}'
            """, String.class);

    /**
     * 超时清理 + 僵尸队列清理。
     * KEYS: pool, state, queue, queueMeta
     * ARGV: now, maxWaitMs, alivePrefix
     * 返回 {expired:[...], poolRemoved:n, queueRemoved:n}
     */
    private static final DefaultRedisScript<String> EVICT_SCRIPT = new DefaultRedisScript<>("""
            local now = tonumber(ARGV[1])
            local maxWait = tonumber(ARGV[2])
            local alivePrefix = ARGV[3]
            local expired = {}
            local poolRemoved = 0

            local raw = redis.call('HGETALL', KEYS[1])
            local i = 1
            while i <= #raw do
                local id = raw[i]
                local value = raw[i + 1]
                i = i + 2
                local ok, entry = pcall(cjson.decode, value)
                local joinedAt = now
                if ok then
                    joinedAt = tonumber(entry.joinedAt or now)
                end
                if not ok or redis.call('EXISTS', alivePrefix .. id) == 0 then
                    redis.call('HDEL', KEYS[1], id)
                    poolRemoved = poolRemoved + 1
                elseif now - joinedAt > maxWait then
                    redis.call('HDEL', KEYS[1], id)
                    redis.call('DEL', alivePrefix .. id)
                    table.insert(expired, id)
                    poolRemoved = poolRemoved + 1
                end
            end

            local queueRemoved = 0
            local queueIds = redis.call('ZRANGE', KEYS[3], 0, -1)
            for _, id in ipairs(queueIds) do
                if redis.call('EXISTS', alivePrefix .. id) == 0 then
                    redis.call('ZREM', KEYS[3], id)
                    redis.call('HDEL', KEYS[4], id)
                    queueRemoved = queueRemoved + 1
                end
            end

            if poolRemoved > 0 then
                redis.call('HSET', KEYS[2], 'lastPoolSize', redis.call('HLEN', KEYS[1]), 'lastChangeAt', now)
            end
            local expiredJson = '[]'
            if #expired > 0 then
                expiredJson = cjson.encode(expired)
            end
            return '{"expired":' .. expiredJson .. ',"poolRemoved":' .. poolRemoved .. ',"queueRemoved":' .. queueRemoved .. '}'
            """, String.class);

    /**
     * 退出队列/匹配池（未建立匹配关系时调用）。
     * 返回 1 表示从匹配池移除（需要补位并扫描），0 表示只从队列移除或本来就不在。
     */
    private static final DefaultRedisScript<Long> LEAVE_SCRIPT = new DefaultRedisScript<>("""
            local poolRemoved = 0
            if redis.call('ZREM', KEYS[2], ARGV[1]) == 1 then
                redis.call('HDEL', KEYS[3], ARGV[1])
            end
            if redis.call('HDEL', KEYS[1], ARGV[1]) == 1 then
                poolRemoved = 1
                redis.call('HSET', KEYS[4], 'lastPoolSize', redis.call('HLEN', KEYS[1]), 'lastChangeAt', ARGV[2])
            end
            redis.call('DEL', ARGV[3] .. ARGV[1])
            return poolRemoved
            """, Long.class);

    /**
     * 状态查询：M=已匹配，P=池内，Q:rank=排队，A=不在任何状态。
     * KEYS: queue, pool；ARGV: userId, pairPrefix
     */
    private static final DefaultRedisScript<String> STATUS_SCRIPT = new DefaultRedisScript<>("""
            local pair = redis.call('GET', ARGV[2] .. ARGV[1])
            if pair then
                return 'M'
            end
            local rank = redis.call('ZRANK', KEYS[1], ARGV[1])
            if rank then
                return 'Q:' .. rank
            end
            if redis.call('HEXISTS', KEYS[2], ARGV[1]) == 1 then
                return 'P'
            end
            return 'A'
            """, String.class);

    /**
     * 本地匿名连接存活续期。
     * ARGV: alivePrefix, ttlMs, userId...
     */
    private static final DefaultRedisScript<Long> RENEW_SCRIPT = new DefaultRedisScript<>("""
            local prefix = ARGV[1]
            local ttl = ARGV[2]
            local count = 0
            for i = 3, #ARGV do
                redis.call('SET', prefix .. ARGV[i], '1', 'PX', ttl)
                count = count + 1
            end
            return count
            """, Long.class);

    /** Redis 分布式锁释放：只删除自己持有的锁 */
    private static final DefaultRedisScript<Long> RELEASE_LOCK_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                return redis.call('DEL', KEYS[1])
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final NodeIdentity nodeIdentity;
    private final AnonymousMatchProperties properties;

    /** 本节点持有的匿名连接；仅用于续期存活标记 */
    private final Set<String> localUsers = ConcurrentHashMap.newKeySet();
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2, r -> {
        Thread t = new Thread(r, "anonymous-match-scheduler");
        t.setDaemon(true);
        return t;
    });
    private final ExecutorService scanExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "anonymous-match-scan");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean scanPending = new AtomicBoolean(false);
    private volatile Consumer<ScanOutcome> scanResultConsumer;
    private volatile long lastEvictAt = 0L;

    /**
     * 构造匹配服务
     */
    public MatchService(StringRedisTemplate redisTemplate, ObjectMapper objectMapper,
                        NodeIdentity nodeIdentity, AnonymousMatchProperties properties) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.nodeIdentity = nodeIdentity;
        this.properties = properties;
    }

    /**
     * 启动后台任务。
     *
     * <p>匿名匹配相关 Redis 键的启动清理统一由 {@code RedisCacheCleaner} 控制，
     * 本服务不再单独清理，避免与全局缓存清理开关重复。</p>
     */
    @PostConstruct
    public void init() {
        scheduler.scheduleWithFixedDelay(this::renewLocalUsers, 10, 10, TimeUnit.SECONDS);
        scheduler.scheduleWithFixedDelay(this::maintenanceTick, 10, 10, TimeUnit.SECONDS);
        log.info("[匿名匹配] 匹配服务启动: node={}, poolCapacity={}, queueCapacity={}",
                nodeIdentity.getNodeId(),
                properties.effectivePoolCapacity(), properties.effectiveQueueCapacity());
    }

    /**
     * 扫描结果回调，由匿名聊天 Handler 注册，用于下发 MATCHED / MATCH_TIMEOUT。
     */
    public void setScanResultConsumer(Consumer<ScanOutcome> consumer) {
        this.scanResultConsumer = consumer;
    }

    /**
     * 登记本节点连接（用于存活续期）。
     */
    public void trackLocal(String userId) {
        if (userId != null) {
            localUsers.add(userId);
        }
    }

    /**
     * 注销本节点连接。
     */
    public void untrackLocal(String userId) {
        if (userId != null) {
            localUsers.remove(userId);
        }
    }

    /**
     * 删除存活标记，避免断开后短时间内仍被当成在线。
     */
    public void removeAlive(String userId) {
        if (userId == null || userId.isBlank()) {
            return;
        }
        try {
            redisTemplate.delete(ALIVE_KEY_PREFIX + userId);
        } catch (Exception e) {
            log.warn("[匿名匹配] 删除存活标记失败: userId={}, error={}", userId, e.getMessage());
        }
    }

    /**
     * 新用户准入：入队 → 队列补池 → 返回当前状态。
     * 队列满时返回 {@code queueFull=true}，不再做任何匹配动作。
     */
    public EnqueueResult enqueueAndStatus(String userId, String region, String expectRegion) {
        if (userId == null || userId.isBlank()) {
            return new EnqueueResult(false, new QueueStatus(QueueState.ABSENT, 0));
        }
        String meta = toJson(new QueueMeta(region == null ? "" : region,
                expectRegion == null ? "" : expectRegion, nodeIdentity.getNodeId()));
        try {
            Long rank = redisTemplate.execute(ENQUEUE_SCRIPT,
                    List.of(QUEUE_KEY, QUEUE_META_KEY, QUEUE_SEQ_KEY),
                    userId,
                    meta,
                    String.valueOf(properties.effectiveQueueCapacity()),
                    ALIVE_KEY_PREFIX,
                    String.valueOf(properties.effectiveAliveTtlSeconds() * 1000L));
            if (rank == null || rank < 0) {
                return new EnqueueResult(true, new QueueStatus(QueueState.ABSENT, 0));
            }
            List<String> promoted = promoteToPool();
            if (!promoted.isEmpty()) {
                // 队列补进匹配池 = 加入匹配池，触发一次惰性扫描
                triggerScan();
            }
            return new EnqueueResult(false, queueStatus(userId));
        } catch (Exception e) {
            log.warn("[匿名匹配] 入队失败: userId={}, error={}", userId, e.getMessage());
            return new EnqueueResult(true, new QueueStatus(QueueState.ABSENT, 0));
        }
    }

    /**
     * 池内用户退出/断开：移除池或队列；从池移除时补位并触发扫描。
     */
    public void leaveAndMaintain(String userId) {
        if (userId == null || userId.isBlank()) {
            return;
        }
        try {
            Long poolRemoved = redisTemplate.execute(LEAVE_SCRIPT,
                    List.of(POOL_KEY, QUEUE_KEY, QUEUE_META_KEY, STATE_KEY),
                    userId,
                    String.valueOf(System.currentTimeMillis()),
                    ALIVE_KEY_PREFIX);
            if (poolRemoved != null && poolRemoved > 0) {
                promoteToPool();
                triggerScan();
            }
        } catch (Exception e) {
            log.warn("[匿名匹配] 退出匹配失败: userId={}, error={}", userId, e.getMessage());
        }
    }

    /**
     * 查询当前状态。排队状态下 ahead 为 0 基排名（前方还有多少人）。
     * Redis 异常时返回 null，调用方不应据此判定用户已退出。
     */
    public QueueStatus queueStatus(String userId) {
        if (userId == null || userId.isBlank()) {
            return new QueueStatus(QueueState.ABSENT, 0);
        }
        try {
            String status = redisTemplate.execute(STATUS_SCRIPT,
                    List.of(QUEUE_KEY, POOL_KEY), userId, PAIR_KEY_PREFIX);
            if (status == null || status.isBlank()) {
                return new QueueStatus(QueueState.ABSENT, 0);
            }
            if (status.startsWith("Q:")) {
                return new QueueStatus(QueueState.QUEUED, Integer.parseInt(status.substring(2)));
            }
            if ("P".equals(status)) {
                return new QueueStatus(QueueState.POOL, 0);
            }
            if ("M".equals(status)) {
                return new QueueStatus(QueueState.MATCHED, 0);
            }
            return new QueueStatus(QueueState.ABSENT, 0);
        } catch (Exception e) {
            log.warn("[匿名匹配] 查询状态失败: userId={}, error={}", userId, e.getMessage());
            return null;
        }
    }

    /**
     * 查询当前匹配关系（跨节点读取 Redis）。
     */
    public PairEntry getPair(String userId) {
        if (userId == null || userId.isBlank()) {
            return null;
        }
        try {
            String json = redisTemplate.opsForValue().get(pairKey(userId));
            return json == null || json.isBlank() ? null : objectMapper.readValue(json, PairEntry.class);
        } catch (Exception e) {
            log.warn("[匿名匹配] 查询匹配关系失败: userId={}, error={}", userId, e.getMessage());
            return null;
        }
    }

    /**
     * 查询当前匹配对象 ID。
     */
    public String getMatchedUser(String userId) {
        PairEntry pair = getPair(userId);
        return pair == null ? null : pair.partnerId();
    }

    /**
     * 断开匹配并删除双方关系。
     */
    public void disconnectUser(String userId) {
        if (userId == null || userId.isBlank()) {
            return;
        }
        try {
            PairEntry pair = getPair(userId);
            redisTemplate.delete(pairKey(userId));
            if (pair != null && pair.partnerId() != null) {
                redisTemplate.delete(pairKey(pair.partnerId()));
            }
        } catch (Exception e) {
            log.warn("[匿名匹配] 清理匹配关系失败: userId={}, error={}", userId, e.getMessage());
        }
    }

    /**
     * 队列补池：从队首补到容量上限。任何补位都算“加入匹配池”，由调用方触发扫描。
     */
    private List<String> promoteToPool() {
        try {
            String json = redisTemplate.execute(TOP_UP_SCRIPT,
                    List.of(POOL_KEY, QUEUE_KEY, QUEUE_META_KEY, STATE_KEY),
                    String.valueOf(properties.effectivePoolCapacity()),
                    String.valueOf(System.currentTimeMillis()),
                    ALIVE_KEY_PREFIX);
            if (json == null || json.isBlank()) {
                return Collections.emptyList();
            }
            List<String> promoted = objectMapper.readValue(json, new TypeReference<List<String>>() {
            });
            if (!promoted.isEmpty()) {
                log.info("[匿名匹配] 队列补入匹配池: count={}", promoted.size());
            }
            return promoted;
        } catch (Exception e) {
            log.warn("[匿名匹配] 队列补池失败: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * 触发一次扫描。并发触发会合并，避免入池/退池密集时把 Redis 打满。
     */
    private void triggerScan() {
        if (!scanPending.compareAndSet(false, true)) {
            return;
        }
        try {
            scanExecutor.execute(() -> {
                scanPending.set(false);
                try {
                    runScanOnce();
                } catch (Exception e) {
                    log.warn("[匿名匹配] 扫描任务异常: {}", e.getMessage());
                }
            });
        } catch (RejectedExecutionException e) {
            scanPending.set(false);
            log.warn("[匿名匹配] 扫描任务被拒绝: {}", e.getMessage());
        }
    }

    /**
     * 执行一次贪心配对扫描；如果释放了池位则继续补池。
     */
    private void runScanOnce() {
        try {
            Long poolSize = redisTemplate.opsForHash().size(POOL_KEY);
            if (poolSize == null || poolSize <= 0) {
                return;
            }
            String json = redisTemplate.execute(SCAN_SCRIPT,
                    List.of(POOL_KEY, STATE_KEY),
                    String.valueOf(System.currentTimeMillis()),
                    String.valueOf(properties.effectivePoolMaxWaitSeconds() * 1000L),
                    String.valueOf(properties.effectiveScanMaxPairs()),
                    PAIR_KEY_PREFIX,
                    String.valueOf(properties.effectivePairTtlSeconds() * 1000L),
                    ALIVE_KEY_PREFIX);
            ScanOutcome outcome = parseScanOutcome(json);
            if (!outcome.pairs().isEmpty()) {
                log.info("[匿名匹配] 扫描配对完成: pairs={}", outcome.pairs().size());
            }
            if (!outcome.pairs().isEmpty() || !outcome.expired().isEmpty()) {
                dispatch(outcome);
            }
            // 扫描可能清掉僵尸用户并释放池位，始终尝试补池
            List<String> promoted = promoteToPool();
            if (!promoted.isEmpty()) {
                triggerScan();
            }
        } catch (Exception e) {
            log.warn("[匿名匹配] 扫描失败: {}", e.getMessage());
        }
    }

    /**
     * 后台巡检：补池、超时清理、僵尸队列清理、空闲主动扫描。
     */
    private void maintenanceTick() {
        try {
            List<String> promoted = promoteToPool();
            if (!promoted.isEmpty()) {
                triggerScan();
            }
            evictIfDue();
            idleScanIfNeeded();
        } catch (Exception e) {
            log.warn("[匿名匹配] 后台巡检异常: {}", e.getMessage());
        }
    }

    /**
     * 超时清理 + 僵尸队列清理，多节点通过 Redis 锁串行执行。
     */
    private void evictIfDue() {
        long now = System.currentTimeMillis();
        long intervalMs = properties.effectiveEvictIntervalSeconds() * 1000L;
        if (now - lastEvictAt < intervalMs) {
            return;
        }
        if (!tryLock(EVICT_LOCK_KEY, properties.effectiveEvictIntervalSeconds())) {
            return;
        }
        lastEvictAt = now;
        try {
            String json = redisTemplate.execute(EVICT_SCRIPT,
                    List.of(POOL_KEY, STATE_KEY, QUEUE_KEY, QUEUE_META_KEY),
                    String.valueOf(now),
                    String.valueOf(properties.effectivePoolMaxWaitSeconds() * 1000L),
                    ALIVE_KEY_PREFIX);
            EvictOutcome outcome = objectMapper.readValue(json, EvictOutcome.class);
            if (!outcome.expired().isEmpty()) {
                dispatch(new ScanOutcome(List.of(), outcome.expired()));
            }
            if (outcome.queueRemoved() > 0) {
                log.info("[匿名匹配] 清理排队幽灵用户: count={}", outcome.queueRemoved());
            }
            if (outcome.poolRemoved() > 0) {
                promoteToPool();
                triggerScan();
            }
        } catch (Exception e) {
            log.warn("[匿名匹配] 超时清理失败: {}", e.getMessage());
        }
        // 锁不主动释放，按 evict 间隔自然过期，避免其它节点在下一 tick 立即重复清理
    }

    /**
     * 池人数连续不变超过阈值时主动扫描一次；池空则完全不扫描。
     */
    private void idleScanIfNeeded() {
        Long poolSize = redisTemplate.opsForHash().size(POOL_KEY);
        if (poolSize == null || poolSize <= 0) {
            return;
        }
        long now = System.currentTimeMillis();
        long thresholdMs = properties.effectiveIdleScanSeconds() * 1000L;
        long lastChangeAt = readStateLong(STATE_LAST_CHANGE_AT);
        long lastScanAt = readStateLong(STATE_LAST_SCAN_AT);
        if (now - Math.max(lastChangeAt, lastScanAt) < thresholdMs) {
            return;
        }
        if (!tryLock(SCAN_LOCK_KEY, properties.effectiveScanLockSeconds())) {
            return;
        }
        try {
            scanExecutor.execute(() -> {
                try {
                    runScanOnce();
                } finally {
                    releaseLock(SCAN_LOCK_KEY);
                }
            });
        } catch (RejectedExecutionException e) {
            releaseLock(SCAN_LOCK_KEY);
            log.warn("[匿名匹配] 主动扫描任务被拒绝: {}", e.getMessage());
        }
    }

    /**
     * 本节点匿名连接存活续期。
     */
    private void renewLocalUsers() {
        if (localUsers.isEmpty()) {
            return;
        }
        try {
            List<String> users = new ArrayList<>(localUsers);
            Object[] args = new Object[users.size() + 2];
            args[0] = ALIVE_KEY_PREFIX;
            args[1] = String.valueOf(properties.effectiveAliveTtlSeconds() * 1000L);
            for (int i = 0; i < users.size(); i++) {
                args[i + 2] = users.get(i);
            }
            redisTemplate.execute(RENEW_SCRIPT, List.of(), args);
        } catch (Exception e) {
            log.warn("[匿名匹配] 续期存活标记失败: {}", e.getMessage());
        }
    }

    /**
     * 读取状态字段（毫秒时间戳）
     */
    private long readStateLong(String field) {
        Object value = redisTemplate.opsForHash().get(STATE_KEY, field);
        if (value == null) {
            return 0L;
        }
        try {
            return Long.parseLong(value.toString());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    /**
     * 提交扫描结果给 Handler；没有注册回调时依赖前端轮询恢复状态。
     */
    private void dispatch(ScanOutcome outcome) {
        Consumer<ScanOutcome> consumer = this.scanResultConsumer;
        if (consumer == null) {
            log.debug("[匿名匹配] 扫描结果暂无消费者: pairs={}, expired={}",
                    outcome.pairs().size(), outcome.expired().size());
            return;
        }
        try {
            consumer.accept(outcome);
        } catch (Exception e) {
            log.warn("[匿名匹配] 处理扫描结果失败: {}", e.getMessage());
        }
    }

    private ScanOutcome parseScanOutcome(String json) throws Exception {
        if (json == null || json.isBlank()) {
            return new ScanOutcome(List.of(), List.of());
        }
        return objectMapper.readValue(json, ScanOutcome.class);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("匿名匹配状态序列化失败", e);
        }
    }

    private String pairKey(String userId) {
        return PAIR_KEY_PREFIX + userId;
    }

    /**
     * 获取 Redis 锁
     */
    private boolean tryLock(String key, int ttlSeconds) {
        try {
            Boolean ok = redisTemplate.opsForValue().setIfAbsent(
                    key, nodeIdentity.getNodeId(), Duration.ofSeconds(ttlSeconds));
            return Boolean.TRUE.equals(ok);
        } catch (Exception e) {
            log.warn("[匿名匹配] 获取锁失败: key={}, error={}", key, e.getMessage());
            return false;
        }
    }

    /**
     * 释放 Redis 锁（只释放自己持有的）
     */
    private void releaseLock(String key) {
        try {
            redisTemplate.execute(RELEASE_LOCK_SCRIPT, List.of(key), nodeIdentity.getNodeId());
        } catch (Exception e) {
            log.warn("[匿名匹配] 释放锁失败: key={}, error={}", key, e.getMessage());
        }
    }

    /**
     * 关闭后台线程。
     */
    @PreDestroy
    public void shutdown() {
        scheduler.shutdownNow();
        scanExecutor.shutdownNow();
    }

    /** 入队元数据（Redis 中的 JSON） */
    private record QueueMeta(String region, String expectRegion, String nodeId) {
    }

    /** 清理结果（Redis 中的 JSON） */
    record EvictOutcome(List<String> expired, int poolRemoved, int queueRemoved) {
    }

    /** 匹配关系（Redis 中的 JSON） */
    public record PairEntry(String partnerId, String partnerNodeId, String region) {
    }

    /** 扫描出的匹配对 */
    public record ScanPair(String aId, String aRegion, String aNodeId,
                           String bId, String bRegion, String bNodeId) {
    }

    /** 扫描结果 */
    public record ScanOutcome(List<ScanPair> pairs, List<String> expired) {
    }

    /** 排队状态 */
    public enum QueueState {
        QUEUED, POOL, MATCHED, ABSENT
    }

    /** 状态查询结果；ahead 为排队时前方人数（0 基排名） */
    public record QueueStatus(QueueState state, int ahead) {
    }

    /** 入队结果 */
    public record EnqueueResult(boolean queueFull, QueueStatus status) {
    }
}
