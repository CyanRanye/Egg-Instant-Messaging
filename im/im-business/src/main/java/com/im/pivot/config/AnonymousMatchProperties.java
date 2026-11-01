package com.im.pivot.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.stereotype.Component;

/**
 * 匿名匹配配置（Nacos / im.anonymous.match）。
 *
 * <p>使用 {@link RefreshScope} 保证 Nacos 配置变更后重新绑定；匹配服务每次执行都会读取当前字段，
 * 因此容量、队列上限、扫描周期可以热更新。</p>
 */
@Data
@Component
@RefreshScope
@ConfigurationProperties("im.anonymous.match")
public class AnonymousMatchProperties {

    /** 全局匹配池容量 */
    private int poolCapacity = 3000;

    /** 全局排队队列上限；超过后拒绝新用户 */
    private int queueCapacity = 200;

    /** 池内最长等待时间（秒），超时直接退出匹配 */
    private int poolMaxWaitSeconds = 300;

    /** 池人数连续不变多久后主动扫描（秒） */
    private int idleScanSeconds = 60;

    /** 单次主动扫描最多配对多少对 */
    private int scanMaxPairs = 500;

    /** 匹配关系 TTL（秒），略长于前端 3 分钟聊天时长 */
    private int pairTtlSeconds = 240;

    /** 匿名连接存活标记 TTL（秒） */
    private int aliveTtlSeconds = 90;

    /** 超时清理/僵尸队列清理的执行间隔（秒） */
    private int evictIntervalSeconds = 10;

    /** 主动扫描锁 TTL（秒） */
    private int scanLockSeconds = 15;

    /** 池容量下限保护 */
    public int effectivePoolCapacity() {
        return Math.max(1, poolCapacity);
    }

    /** 队列容量下限保护；0 表示禁止新用户排队 */
    public int effectiveQueueCapacity() {
        return Math.max(0, queueCapacity);
    }

    /** 池等待时间下限保护 */
    public int effectivePoolMaxWaitSeconds() {
        return Math.max(1, poolMaxWaitSeconds);
    }

    /** 空闲扫描间隔下限保护 */
    public int effectiveIdleScanSeconds() {
        return Math.max(1, idleScanSeconds);
    }

    /** 单次扫描配对数下限保护 */
    public int effectiveScanMaxPairs() {
        return Math.max(1, scanMaxPairs);
    }

    /** 配对关系 TTL 下限保护：不得短于前端 3 分钟聊天 */
    public int effectivePairTtlSeconds() {
        return Math.max(180, pairTtlSeconds);
    }

    /** 存活标记 TTL 下限保护 */
    public int effectiveAliveTtlSeconds() {
        return Math.max(30, aliveTtlSeconds);
    }

    /** 清理间隔下限保护 */
    public int effectiveEvictIntervalSeconds() {
        return Math.max(5, evictIntervalSeconds);
    }

    /** 扫描锁 TTL 下限保护 */
    public int effectiveScanLockSeconds() {
        return Math.max(5, scanLockSeconds);
    }
}
