package com.im.pivot.config;

import com.im.pivot.handler.PrivateChatNodeSubscriber;
import com.im.pivot.handler.SecretChatNodeSubscriber;
import com.im.pivot.service.PrivateChatDeliveryPublisher;
import com.im.pivot.service.SecretChatDeliveryPublisher;
import com.im.pivot.service.RedisMessageSubscriber;
import com.im.pivot.service.SensitiveWordRefreshPublisher;
import com.im.pivot.service.SensitiveWordRefreshSubscriber;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;

/**
 * Redis配置类
 */
@Configuration
public class RedisConfig {
    private static final String CROSS_NODE_CHANNEL_PATTERN = "websocket:cross-node:*";
    @Value("${spring.data.redis.host}")
    private String host;
    @Value("${spring.data.redis.port}")
    private int port;
    @Value("${spring.data.redis.password}")
    private String password;
    @Value("${spring.data.redis.database}")
    private int database;

    /**
     * Redis连接工厂
     */
    @Bean
    public RedisConnectionFactory redisConnectionFactory() {
        RedisStandaloneConfiguration config = new RedisStandaloneConfiguration(host, port);
        if (password != null && !password.isEmpty()) {
            config.setPassword(password);
        }
        config.setDatabase(database);
        return new LettuceConnectionFactory(config);
    }

    /**
     * Redis模板
     */
    @Bean
    public RedisTemplate<String, Object> redisTemplate() {
        RedisTemplate<String, Object> template = new RedisTemplate<>();
        template.setConnectionFactory(redisConnectionFactory());
        template.setKeySerializer(new StringRedisSerializer());
        template.setValueSerializer(RedisSerializer.json());
        template.setHashKeySerializer(new StringRedisSerializer());
        template.setHashValueSerializer(RedisSerializer.json());
        return template;
    }

    /**
     * Redis消息监听容器
     */
    @Bean
    public RedisMessageListenerContainer redisMessageListenerContainer(
            RedisConnectionFactory connectionFactory,
            RedisMessageSubscriber subscriber,
            PrivateChatNodeSubscriber privateChatNodeSubscriber,
            SecretChatNodeSubscriber secretChatNodeSubscriber,
            SensitiveWordRefreshSubscriber sensitiveWordRefreshSubscriber,
            NodeIdentity nodeIdentity) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(subscriber, new PatternTopic(CROSS_NODE_CHANNEL_PATTERN));
        // Phase 2: 每个节点只订阅属于自己的私聊投递频道
        container.addMessageListener(privateChatNodeSubscriber,
                new ChannelTopic(PrivateChatDeliveryPublisher.NODE_CHANNEL_PREFIX + nodeIdentity.getNodeId()));
        // 密聊：独立频道，每个节点只处理属于自己的密聊投递
        container.addMessageListener(secretChatNodeSubscriber,
                new ChannelTopic(SecretChatDeliveryPublisher.NODE_CHANNEL_PREFIX + nodeIdentity.getNodeId()));
        // 敏感词词表变更：任意节点写入后广播，各节点重建本地自动机
        container.addMessageListener(sensitiveWordRefreshSubscriber,
                new ChannelTopic(SensitiveWordRefreshPublisher.CHANNEL));
        return container;
    }
}