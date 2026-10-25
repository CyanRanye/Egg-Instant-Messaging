-- ============================================================
-- Phase 2 私聊异步持久化迁移（MySQL 8.0）
-- 执行一次即可；执行前请备份 private_messages。
-- ============================================================

-- 1. 主键改为由服务端 Snowflake 生成，不再依赖 AUTO_INCREMENT
ALTER TABLE `private_messages`
    MODIFY COLUMN `id` bigint(20) NOT NULL;

-- 2. 客户端消息ID，用于幂等去重（INSERT IGNORE + 唯一索引）
ALTER TABLE `private_messages`
    ADD COLUMN `client_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci
    DEFAULT NULL COMMENT '客户端消息ID，用于幂等去重';

-- 3. 同一发送者的同一 client_id 只允许落库一次；NULL 不受唯一索引限制
ALTER TABLE `private_messages`
    ADD UNIQUE INDEX `uk_private_sender_client` (`sender_id`, `client_id`) USING BTREE;
