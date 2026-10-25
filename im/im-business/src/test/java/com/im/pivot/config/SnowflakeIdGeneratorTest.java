package com.im.pivot.config;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SnowflakeIdGeneratorTest {

    @Test
    void generatesStrictlyIncreasingUniqueIds() {
        NodeIdentity nodeIdentity = mock(NodeIdentity.class);
        when(nodeIdentity.getNodeId()).thenReturn("node-a");
        SnowflakeIdGenerator generator = new SnowflakeIdGenerator(nodeIdentity);

        Set<Long> ids = new HashSet<>();
        long previous = -1;
        for (int i = 0; i < 50_000; i++) {
            long id = generator.nextId();
            assertTrue(id > previous, "Snowflake ID 必须严格递增");
            assertTrue(id > 0, "Snowflake ID 必须为正数");
            ids.add(id);
            previous = id;
        }
        assertEquals(50_000, ids.size(), "Snowflake ID 不能重复");
    }
}
