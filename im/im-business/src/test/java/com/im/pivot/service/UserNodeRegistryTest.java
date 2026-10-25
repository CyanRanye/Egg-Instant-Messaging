package com.im.pivot.service;

import com.im.pivot.config.NodeIdentity;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserNodeRegistryTest {

    @SuppressWarnings("unchecked")
    private ValueOperations<String, String> valueOps(StringRedisTemplate redis) {
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        return ops;
    }

    @Test
    void registerWritesNodeIdWithTtl() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = valueOps(redis);
        NodeIdentity node = mock(NodeIdentity.class);
        when(node.getNodeId()).thenReturn("node-1");

        new UserNodeRegistry(redis, node).register("alice");

        verify(ops).set("im:private:user-node:alice", "node-1", Duration.ofSeconds(120));
    }

    @Test
    void lookupReturnsNodeId() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = valueOps(redis);
        when(ops.get("im:private:user-node:alice")).thenReturn("node-1");

        UserNodeRegistry registry = new UserNodeRegistry(redis, mock(NodeIdentity.class));

        assertEquals("node-1", registry.lookup("alice"));
    }

    @Test
    void refreshFallsBackToRegisterWhenKeyMissing() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = valueOps(redis);
        NodeIdentity node = mock(NodeIdentity.class);
        when(node.getNodeId()).thenReturn("node-1");
        when(redis.expire("im:private:user-node:alice", Duration.ofSeconds(120))).thenReturn(false);

        UserNodeRegistry registry = new UserNodeRegistry(redis, node);
        registry.refresh("alice");

        verify(ops).set("im:private:user-node:alice", "node-1", Duration.ofSeconds(120));
    }

    @Test
    void unregisterUsesCompareAndDelete() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        NodeIdentity node = mock(NodeIdentity.class);
        when(node.getNodeId()).thenReturn("node-1");

        new UserNodeRegistry(redis, node).unregister("alice");

        verify(redis).execute(any(RedisScript.class),
                eq(List.of("im:private:user-node:alice")), any());
    }
}
