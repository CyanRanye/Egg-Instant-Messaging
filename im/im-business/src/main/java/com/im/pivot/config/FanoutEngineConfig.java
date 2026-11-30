package com.im.pivot.config;

import com.im.pivot.fanout.WorldFanoutEngine;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * 扇出引擎实例配置。
 *
 * <p>按流量特征拆成三个独立实例，队列、分片与 worker 互不共享，避免直播弹幕洪峰
 * 挤占私聊投递，也让每类流量可以按自己的延迟/丢弃策略调参：</p>
 *
 * <ul>
 *   <li>{@code worldFanoutEngine}（核心，{@link Primary}）：世界频道、群聊、临时聊天室、远程控屏；</li>
 *   <li>{@code liveFanoutEngine}：直播聊天与弹幕，队列更浅、允许丢帧；</li>
 *   <li>{@code privateFanoutEngine}：私聊，1:1 投递、延迟敏感。</li>
 * </ul>
 *
 * <p>每个 WebSocket 连接只会注册在其中一个引擎里；新增端点时不要把一个 session
 * 同时注册到多个引擎，否则另一个引擎的 sink 无法回收。</p>
 */
@Configuration
public class FanoutEngineConfig {

    /** 核心引擎：世界频道 / 群聊 / 临时聊天室 / 远程控屏 */
    @Bean
    @Primary
    public WorldFanoutEngine worldFanoutEngine(
            @Value("${ws.world.outbound-queue-capacity:64}") int queueCapacity,
            @Value("${ws.world.max-drops-before-close:500}") int maxDropsBeforeClose,
            @Value("${ws.world.fanout-workers:128}") int workerCount,
            @Value("${ws.world.fanout-shards:16}") int shardCount) {
        return new WorldFanoutEngine(queueCapacity, maxDropsBeforeClose, workerCount, shardCount);
    }

    /** 直播引擎：弹幕与直播聊天，突发强、允许丢弃迟到帧 */
    @Bean
    public WorldFanoutEngine liveFanoutEngine(
            @Value("${ws.live.outbound-queue-capacity:8}") int queueCapacity,
            @Value("${ws.live.max-drops-before-close:200}") int maxDropsBeforeClose,
            @Value("${ws.live.fanout-workers:48}") int workerCount,
            @Value("${ws.live.fanout-shards:8}") int shardCount) {
        return new WorldFanoutEngine(queueCapacity, maxDropsBeforeClose, workerCount, shardCount);
    }

    /** 私聊引擎：1:1 投递，消息量大且延迟敏感 */
    @Bean
    public WorldFanoutEngine privateFanoutEngine(
            @Value("${ws.private.outbound-queue-capacity:64}") int queueCapacity,
            @Value("${ws.private.max-drops-before-close:500}") int maxDropsBeforeClose,
            @Value("${ws.private.fanout-workers:32}") int workerCount,
            @Value("${ws.private.fanout-shards:8}") int shardCount) {
        return new WorldFanoutEngine(queueCapacity, maxDropsBeforeClose, workerCount, shardCount);
    }
}
