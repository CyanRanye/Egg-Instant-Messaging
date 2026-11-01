package com.im.pivot.service;

import org.springframework.stereotype.Service;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 匹配服务
 * 两种匹配模式：
 * - 随机匹配：无地区期望，加入随机匹配池
 * - 定向匹配：用户指定期望属地（如广东用户想匹配广西），加入定向匹配池
 * 匹配采用双向条件：A、B 可匹配 ⟺ (A 的期望为空 或 = B 属地) 且 (B 的期望为空 或 = A 属地)。
 * 候选池 = 随机匹配池 + 定向匹配池，因此：
 * - 定向用户可从随机池中匹配到属地符合期望的用户（对方无期望，接受任意属地）
 * - 两个定向用户需互相满足对方的期望
 */
@Service
public class MatchService {
    /** 随机匹配池（无地区期望） */
    private final Set<String> matchingPool = ConcurrentHashMap.newKeySet();
    /** 定向匹配池：userId -> 期望属地 */
    private final Map<String, String> directedPool = new ConcurrentHashMap<>();
    /** 池内用户属地：userId -> 属地（来自握手 IP 解析） */
    private final Map<String, String> userRegions = new ConcurrentHashMap<>();
    private final Map<String, String> matchedPairs = new ConcurrentHashMap<>();
    private final Map<String, Timer> userTimers = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(1);

    /**
     * 构造匹配服务
     */
    public MatchService() {
        /**
         * 定期清理过期的匹配对
         */
        scheduler.scheduleAtFixedRate(this::cleanupExpiredPairs, 1, 1, TimeUnit.MINUTES);
    }

    /**
     * 加入匹配池并尝试匹配。
     *
     * @param userId       会话 ID
     * @param region       用户属地（握手 IP 解析，可能为 null）
     * @param expectRegion 期望匹配的属地；空表示随机匹配
     * @return 匹配到的用户 ID；未匹配到返回 null（已入池等待）
     */
    public synchronized String addToMatchingPool(String userId, String region, String expectRegion) {
        boolean directed = expectRegion != null && !expectRegion.isBlank();

        /**
         * 遍历随机匹配池（候选无期望，只需其属地满足本用户期望）
         */
        for (String candidate : matchingPool) {
            if (canMatch(expectRegion, region, null, userRegions.get(candidate))) {
                matchingPool.remove(candidate);
                userRegions.remove(candidate);
                createPair(userId, candidate);
                return candidate;
            }
        }
        /**
         * 遍历定向匹配池（双向条件）
         */
        for (Map.Entry<String, String> entry : directedPool.entrySet()) {
            String candidate = entry.getKey();
            if (canMatch(expectRegion, region, entry.getValue(), userRegions.get(candidate))) {
                directedPool.remove(candidate);
                userRegions.remove(candidate);
                createPair(userId, candidate);
                return candidate;
            }
        }
        /**
         * 未匹配到，入池等待
         */
        userRegions.put(userId, region);
        if (directed) {
            directedPool.put(userId, expectRegion);
        } else {
            matchingPool.add(userId);
        }
        return null;
    }

    /**
     * 双向匹配判断：期望为空表示不限属地；属地为 null 无法满足任何定向期望。
     */
    private boolean canMatch(String aExpect, String aRegion, String bExpect, String bRegion) {
        if (aExpect != null && !aExpect.isBlank() && !aExpect.equals(bRegion)) return false;
        if (bExpect != null && !bExpect.isBlank() && !bExpect.equals(aRegion)) return false;
        return true;
    }

    /**
     * 建立匹配关系
     */
    private void createPair(String userId, String matchedUser) {
        matchedPairs.put(userId, matchedUser);
        matchedPairs.put(matchedUser, userId);
        scheduleExpiration(userId);
        scheduleExpiration(matchedUser);
    }

    /**
     * 从匹配池移除用户
     */
    public void removeFromMatchingPool(String userId) {
        matchingPool.remove(userId);
        directedPool.remove(userId);
        userRegions.remove(userId);
    }

    /**
     * 查询当前匹配对象
     */
    public String getMatchedUser(String userId) {
        return matchedPairs.get(userId);
    }

    /**
     * 断开匹配并清理状态
     */
    public void disconnectUser(String userId) {
        String matchedUser = matchedPairs.get(userId);
        if (matchedUser != null) {
            matchedPairs.remove(userId);
            matchedPairs.remove(matchedUser);
            cancelTimer(userId);
            cancelTimer(matchedUser);
        }
    }

    /**
     * 安排匹配超时清理任务
     */
    private void scheduleExpiration(String userId) {
        Timer timer = new Timer();
        timer.schedule(new TimerTask() {
            /**
             * 匹配超时后自动断开双方的匹配关系
             */
            @Override
            public void run() {
                disconnectUser(userId);
            }
        }, 3 * 60 * 1000); /** 3分钟 */
        userTimers.put(userId, timer);
    }

    /**
     * 取消匹配超时清理任务
     */
    private void cancelTimer(String userId) {
        Timer timer = userTimers.get(userId);
        if (timer != null) {
            timer.cancel();
            userTimers.remove(userId);
        }
    }

    /**
     * 清理已超时的匹配关系
     */
    private void cleanupExpiredPairs() {
        /**
         * 清理无效的匹配对
         */
        matchedPairs.entrySet().removeIf(entry -> !matchedPairs.containsKey(entry.getValue()));
    }
}
