package com.im.pivot.bench;

import com.alibaba.cloud.nacos.NacosConfigAutoConfiguration;
import com.alibaba.cloud.nacos.NacosServiceAutoConfiguration;
import com.alibaba.cloud.nacos.discovery.NacosDiscoveryAutoConfiguration;
import com.alibaba.cloud.nacos.registry.NacosServiceRegistryAutoConfiguration;
import com.im.pivot.entity.PrivateMessage;
import com.im.pivot.model.PrivateChatMqMessage;
import com.im.pivot.repository.PrivateMessageRepository;
import com.im.pivot.service.ContactRelationCache;
import com.im.pivot.service.PrivateChatPersistenceService;
import com.im.pivot.service.PrivateMessageService;
import com.im.pivot.service.UnreadCountService;
import org.apache.rocketmq.spring.autoconfigure.RocketMQAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.jpa.autoconfigure.DataJpaRepositoriesAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisReactiveAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisRepositoriesAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/**
 * 私聊消息 JPA 单条 INSERT 基准测试（手动运行，默认跳过）。
 *
 * 运行前准备一个独立库和表（不要指向生产/业务库），例如：
 *   CREATE DATABASE im_bench;
 *   CREATE TABLE im_bench.private_messages (... 与 im.private_messages 同结构 ...);
 *
 * 只测 INSERT：-Dbench.full=false（默认）
 * 测“缓存 + Redis 未读 + INSERT”整条 Phase 1 路径：-Dbench.full=true
 *   full 模式还需要最小 users / user_contacts 表，并插入 bench-a、bench-b 好友关系，
 *   否则好友缓存会 miss 并回源 DB，测出的不是缓存命中路径。
 *
 * 运行命令：
 *   BENCH_DB_PASSWORD=<root密码> mvn -pl im-business -am \
 *     -Dtest=PrivateMessageJpaInsertBenchTest \
 *     -Dbench.threads=4 -Dbench.seconds=5 -Dbench.full=false test
 */
@EnabledIfEnvironmentVariable(named = "BENCH_DB_PASSWORD", matches = ".+")
@SpringBootTest(
        classes = PrivateMessageJpaInsertBenchTest.BenchApplication.class,
        properties = {
                "spring.config.name=private-message-insert-bench",
                "spring.cloud.nacos.config.enabled=false",
                "spring.cloud.nacos.config.import-check.enabled=false",
                "spring.cloud.nacos.discovery.enabled=false",
                "spring.cloud.discovery.enabled=false",
                "spring.cloud.service-registry.auto-registration.enabled=false",
                "spring.data.redis.host=127.0.0.1",
                "spring.data.redis.port=6379",
                "spring.data.redis.password=",
                "spring.data.redis.timeout=2s",
                "spring.main.web-application-type=none",
                "spring.main.banner-mode=off",
                "spring.jpa.hibernate.ddl-auto=none",
                "spring.jpa.open-in-view=false",
                "spring.jpa.show-sql=false",
                "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.MySQLDialect",
                "spring.datasource.hikari.maximum-pool-size=32",
                "logging.level.root=WARN"
        }
)
class PrivateMessageJpaInsertBenchTest {

    private static final String DEFAULT_URL = "jdbc:mysql://127.0.0.1:3306/im_bench"
            + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
            + "&characterEncoding=UTF-8&rewriteBatchedStatements=true&cachePrepStmts=true&serverPrepStmts=true";

    private static final String CONTENT =
            "benchmark-message-012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789";

    private static final AtomicLong ID_SEQUENCE =
            new AtomicLong((System.currentTimeMillis() - 1704067200000L) << 22);

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> System.getenv().getOrDefault("BENCH_DB_URL", DEFAULT_URL));
        registry.add("spring.datasource.username",
                () -> System.getenv().getOrDefault("BENCH_DB_USER", "root"));
        registry.add("spring.datasource.password",
                () -> System.getenv().getOrDefault("BENCH_DB_PASSWORD", ""));
    }

    @Autowired
    private PrivateMessageService privateMessageService;

    @Autowired
    private ContactRelationCache contactRelationCache;

    @Autowired
    private UnreadCountService unreadCountService;

    @Autowired
    private PrivateChatPersistenceService persistenceService;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void benchmarkSingleRowInsert() throws Exception {
        int threads = Integer.getInteger("bench.threads", 4);
        int seconds = Integer.getInteger("bench.seconds", 5);
        boolean fullPath = Boolean.getBoolean("bench.full");
        boolean batchMode = Boolean.getBoolean("bench.batch");
        int batchSize = Integer.getInteger("bench.batch-size", 100);

        jdbcTemplate.execute("TRUNCATE TABLE private_messages");
        stringRedisTemplate.delete(List.of("im:unread:total:1", "im:unread:conv:1:2"));

        // 预热，避免首批连接建立影响结果
        for (int i = 0; i < 200; i++) {
            privateMessageService.saveMessage(newMessage());
        }
        if (fullPath) {
            // 预热好友关系缓存和未读计数
            contactRelationCache.isContact("bench-a", "bench-b");
            unreadCountService.getTotal(1L);
        }

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        LongAdder inserted = new LongAdder();
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);

        for (int t = 0; t < threads; t++) {
            pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    long n = 0;
                    while (System.nanoTime() < deadline) {
                        if (batchMode) {
                            List<PrivateChatMqMessage> batch = new ArrayList<>(batchSize);
                            for (int i = 0; i < batchSize; i++) {
                                batch.add(newMqMessage());
                            }
                            persistenceService.persistBatch(batch);
                            n += batchSize;
                        } else {
                            if (fullPath) {
                                contactRelationCache.isContact("bench-a", "bench-b");
                                unreadCountService.increment(1L, 2L);
                            }
                            privateMessageService.saveMessage(newMessage());
                            n++;
                        }
                    }
                    inserted.add(n);
                } catch (Exception e) {
                    System.err.println("insert benchmark thread failed: " + e.getMessage());
                } finally {
                    done.countDown();
                }
            });
        }

        ready.await();
        long begin = System.nanoTime();
        start.countDown();
        done.await();
        long elapsed = System.nanoTime() - begin;
        pool.shutdownNow();

        if (fullPath && !batchMode) {
            stringRedisTemplate.delete(List.of("im:unread:total:1", "im:unread:conv:1:2"));
        }

        double actualSeconds = elapsed / 1_000_000_000.0;
        long total = inserted.sum();
        String mode = batchMode ? "jdbc-batch-" + batchSize
                : (fullPath ? "cache+redis+insert" : "insert-only");
        System.out.printf("%n[JPA INSERT BENCH] mode=%s threads=%d duration=%.2fs rows=%d throughput=%.0f rows/s%n",
                mode, threads, actualSeconds, total, total / Math.max(0.001, actualSeconds));
    }

    private PrivateChatMqMessage newMqMessage() {
        long id = ID_SEQUENCE.incrementAndGet();
        return new PrivateChatMqMessage(
                id,
                UUID.randomUUID().toString(),
                (long) (1 + Math.random() * 100_000),
                (long) (1 + Math.random() * 100_000),
                "bench-sender",
                "bench-sender",
                "bench-receiver",
                CONTENT,
                null,
                LocalDateTime.now().toString(),
                System.currentTimeMillis(),
                null,
                1,
                null
        );
    }

    private PrivateMessage newMessage() {
        PrivateMessage message = new PrivateMessage();
        message.setId(ID_SEQUENCE.incrementAndGet());
        message.setSenderId((long) (1 + Math.random() * 100_000));
        message.setReceiverId((long) (1 + Math.random() * 100_000));
        message.setContent(CONTENT);
        return message;
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration(exclude = {
            DataJpaRepositoriesAutoConfiguration.class,
            DataRedisReactiveAutoConfiguration.class,
            DataRedisRepositoriesAutoConfiguration.class,
            RocketMQAutoConfiguration.class,
            NacosConfigAutoConfiguration.class,
            NacosDiscoveryAutoConfiguration.class,
            NacosServiceRegistryAutoConfiguration.class,
            NacosServiceAutoConfiguration.class
    })
    @EnableJpaRepositories(basePackageClasses = PrivateMessageRepository.class)
    @EntityScan("com.im.pivot.entity")
    @Import({PrivateMessageService.class, ContactRelationCache.class,
            UnreadCountService.class, PrivateChatPersistenceService.class})
    static class BenchApplication {
    }
}
