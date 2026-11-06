package com.im.pivot.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.NodeIdentity;
import com.im.pivot.entity.ChatGroupMessage;
import com.im.pivot.handler.GroupChatPersistenceConsumer;
import com.im.pivot.mq.MqSendGate;
import com.im.pivot.repository.ChatGroupMessageRepository;
import com.im.pivot.repository.ConversationUnreadRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.ConversationUnreadService;
import com.im.pivot.service.impl.ConversationUnreadServiceImpl;
import org.apache.rocketmq.common.message.MessageExt;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P0-3 / P0-4 的真实 MySQL 集成验证（不使用 Spring 容器，一次性建表后直接跑 SQL）。
 *
 * <p>默认跳过，手动运行：
 * <pre>
 * P0_DB_IT=true BENCH_DB_PASSWORD=&lt;root密码&gt; mvn -pl im-business -am \
 *   -Dtest=P0DatabaseIT -Dsurefire.failIfNoSpecifiedTests=false test
 * </pre>
 * 依赖本地 MySQL(127.0.0.1:3306)，会创建并清理独立库 {@value #DATABASE}。</p>
 */
@EnabledIfEnvironmentVariable(named = "P0_DB_IT", matches = "true")
class P0DatabaseIT {

    private static final String DATABASE = "im_p0_it";
    private static final String BASE_URL = "jdbc:mysql://127.0.0.1:3306/?useSSL=false"
            + "&allowPublicKeyRetrieval=true&serverTimezone=UTC&characterEncoding=UTF-8";
    private static final String DB_URL = "jdbc:mysql://127.0.0.1:3306/" + DATABASE + "?useSSL=false"
            + "&allowPublicKeyRetrieval=true&serverTimezone=UTC&characterEncoding=UTF-8"
            + "&rewriteBatchedStatements=true";

    private static JdbcTemplate jdbcTemplate;
    private static TransactionTemplate transactionTemplate;

    @BeforeAll
    static void createSchema() throws Exception {
        String user = System.getenv().getOrDefault("BENCH_DB_USER", "root");
        String password = System.getenv().getOrDefault("BENCH_DB_PASSWORD", "");

        try (Connection connection = DriverManager.getConnection(BASE_URL, user, password);
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE IF NOT EXISTS " + DATABASE
                    + " CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
            statement.execute("DROP TABLE IF EXISTS " + DATABASE + ".chatql");
            statement.execute("CREATE TABLE " + DATABASE + ".chatql ("
                    + " id bigint(20) NOT NULL AUTO_INCREMENT,"
                    + " sender_id bigint(20) NOT NULL,"
                    + " group_id bigint(20) NOT NULL,"
                    + " content text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci,"
                    + " image_path varchar(255) DEFAULT NULL,"
                    + " msg_client_id varchar(64) DEFAULT NULL,"
                    + " sent_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " msg_type tinyint(3) UNSIGNED NOT NULL DEFAULT 1,"
                    + " voice_duration smallint(5) UNSIGNED DEFAULT NULL,"
                    + " PRIMARY KEY (id) USING BTREE,"
                    + " UNIQUE INDEX uk_msg_client_group (msg_client_id, group_id) USING BTREE"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci");
            statement.execute("DROP TABLE IF EXISTS " + DATABASE + ".conversation_unread");
            statement.execute("CREATE TABLE " + DATABASE + ".conversation_unread ("
                    + " receiver_id bigint(20) NOT NULL,"
                    + " sender_id bigint(20) NOT NULL,"
                    + " unread_count int(11) NOT NULL DEFAULT 0,"
                    + " PRIMARY KEY (receiver_id, sender_id) USING BTREE"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci");
        }

        DriverManagerDataSource dataSource = new DriverManagerDataSource(DB_URL, user, password);
        jdbcTemplate = new JdbcTemplate(dataSource);
        DataSourceTransactionManager transactionManager = new DataSourceTransactionManager(dataSource);
        transactionManager.afterPropertiesSet();
        transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @AfterAll
    static void dropSchema() {
        if (jdbcTemplate != null) {
            jdbcTemplate.execute("DROP DATABASE IF EXISTS " + DATABASE);
        }
    }

    @BeforeEach
    void cleanTables() {
        jdbcTemplate.execute("TRUNCATE TABLE chatql");
        jdbcTemplate.execute("TRUNCATE TABLE conversation_unread");
    }

    // ==================== P0-3 群聊批量落库 ====================

    @Test
    void batchWritesAllMessagesAndBackfillsIds() throws Exception {
        ChatGroupMessageRepository repository = mock(ChatGroupMessageRepository.class);
        stubRepository(repository, false);
        MqSendGate mqSendGate = mock(MqSendGate.class);

        consumer(repository, mqSendGate).handleBatch(List.of(
                messageExt("c1", 7L, 11L),
                messageExt("c2", 7L, 12L),
                messageExt("c3", 7L, 13L)));

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT id, msg_client_id, sender_id FROM chatql WHERE group_id = 7 ORDER BY id");
        assertEquals(3, rows.size(), "三条消息应一次批量写入");
        assertEquals("c1", rows.get(0).get("msg_client_id"));
        assertTrue(((Number) rows.get(0).get("id")).longValue() > 0, "自增 ID 必须回填成功");
        verify(mqSendGate, times(1)).sendAsync(any(), anyString(), any(), any());
    }

    @Test
    void replayedBatchDoesNotInsertDuplicates() throws Exception {
        ChatGroupMessageRepository repository = mock(ChatGroupMessageRepository.class);
        stubRepository(repository, false);
        MqSendGate mqSendGate = mock(MqSendGate.class);
        GroupChatPersistenceConsumer consumer = consumer(repository, mqSendGate);
        List<MessageExt> batch = List.of(
                messageExt("c1", 7L, 11L),
                messageExt("c2", 7L, 12L),
                messageExt("c3", 7L, 13L));

        consumer.handleBatch(batch);
        consumer.handleBatch(batch); // MQ 重投：应只扩散、不重复落库

        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM chatql WHERE group_id = 7", Integer.class);
        assertEquals(3, count, "重投批次不能产生重复行");
        verify(mqSendGate, times(2)).sendAsync(any(), anyString(), any(), any());
    }

    @Test
    void duplicateKeyFallsBackToRowByRowInsteadOfFailingWholeBatch() throws Exception {
        ChatGroupMessageRepository repository = mock(ChatGroupMessageRepository.class);
        // 第一次查重「看不到」已存在的那条（模拟并发窗口），让批量 INSERT 撞唯一键
        stubRepository(repository, true);
        MqSendGate mqSendGate = mock(MqSendGate.class);

        jdbcTemplate.update("INSERT INTO chatql (sender_id, group_id, content, msg_client_id, sent_time)"
                + " VALUES (?, ?, ?, ?, NOW())", 10L, 9L, "existing", "c-dup");

        consumer(repository, mqSendGate).handleBatch(List.of(
                messageExt("c-dup", 9L, 11L),
                messageExt("c-new", 9L, 12L)));

        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM chatql WHERE group_id = 9", Integer.class);
        assertEquals(2, count, "重复行跳过、新行照常落库");
        Integer newRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM chatql WHERE group_id = 9 AND msg_client_id = 'c-new'", Integer.class);
        assertEquals(1, newRows, "非重复行必须落库");
    }

    // ==================== P0-4 未读批量 UPSERT ====================

    @Test
    void unreadIncrementBatchUpsertsAndAccumulates() {
        ConversationUnreadServiceImpl service = new ConversationUnreadServiceImpl(
                mock(ConversationUnreadRepository.class), mock(UserRepository.class), jdbcTemplate);

        service.incrementBatch(List.of(
                new ConversationUnreadService.Delta(1L, 2L, 3),
                new ConversationUnreadService.Delta(1L, 3L, 1)));
        service.incrementBatch(List.of(
                new ConversationUnreadService.Delta(1L, 2L, 3),
                new ConversationUnreadService.Delta(1L, 3L, 1)));

        assertEquals(6, unreadCount(1L, 2L), "同一会话应累加而不是覆盖");
        assertEquals(2, unreadCount(1L, 3L), "不同会话各自独立");
        assertEquals(2, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM conversation_unread WHERE receiver_id = 1", Integer.class));
    }

    // ==================== 辅助 ====================

    private static GroupChatPersistenceConsumer consumer(ChatGroupMessageRepository repository,
                                                         MqSendGate mqSendGate) {
        return new GroupChatPersistenceConsumer(
                repository,
                mqSendGate,
                new ObjectMapper(),
                transactionTemplate,
                mock(NodeIdentity.class),
                jdbcTemplate);
    }

    /**
     * 让 mock 仓储读真实库：第一次是否返回空由 {@code hideExistingOnce} 决定，
     * 用于模拟「查重时不存在、写入时已存在」的并发窗口。
     */
    private static void stubRepository(ChatGroupMessageRepository repository, boolean hideExistingOnce) {
        int[] calls = {0};
        when(repository.findByClientIdIn(any())).thenAnswer(invocation -> {
            Collection<String> clientIds = invocation.getArgument(0);
            if (hideExistingOnce && calls[0]++ == 0) {
                return List.of();
            }
            return selectByClientIds(clientIds);
        });
    }

    private static List<ChatGroupMessage> selectByClientIds(Collection<String> clientIds) {
        String placeholders = String.join(",", java.util.Collections.nCopies(clientIds.size(), "?"));
        return jdbcTemplate.query(
                "SELECT id, group_id, msg_client_id, sender_id, content, image_path, msg_type,"
                        + " voice_duration, sent_time FROM chatql WHERE msg_client_id IN (" + placeholders + ")",
                (rs, rowNum) -> {
                    ChatGroupMessage message = new ChatGroupMessage();
                    message.setId(rs.getLong("id"));
                    message.setGroupId(rs.getLong("group_id"));
                    message.setClientId(rs.getString("msg_client_id"));
                    message.setSenderId(rs.getLong("sender_id"));
                    message.setContent(rs.getString("content"));
                    message.setImagePath(rs.getString("image_path"));
                    message.setMsgType((int) rs.getShort("msg_type"));
                    int voice = rs.getInt("voice_duration");
                    message.setVoiceDuration(rs.wasNull() ? null : voice);
                    message.setSentTime(rs.getTimestamp("sent_time").toLocalDateTime());
                    return message;
                },
                clientIds.toArray());
    }

    private static int unreadCount(Long receiverId, Long senderId) {
        Integer value = jdbcTemplate.queryForObject(
                "SELECT unread_count FROM conversation_unread WHERE receiver_id = ? AND sender_id = ?",
                Integer.class, receiverId, senderId);
        return value == null ? 0 : value;
    }

    private static MessageExt messageExt(String clientId, Long groupId, Long senderId) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("groupId", groupId);
        body.put("senderId", senderId);
        body.put("clientId", clientId);
        body.put("sender", "bench");
        body.put("senderNickname", "bench");
        body.put("content", "hello");
        body.put("msgType", ChatGroupMessage.TYPE_TEXT);

        MessageExt message = new MessageExt();
        message.setBody(new ObjectMapper().writeValueAsString(body).getBytes(StandardCharsets.UTF_8));
        return message;
    }
}
