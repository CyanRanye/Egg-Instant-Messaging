SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

-- ----------------------------
-- Table structure for chatql
-- ----------------------------
DROP TABLE IF EXISTS `chatql`;
CREATE TABLE `chatql`  (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `sender_id` bigint(20) NOT NULL COMMENT '发送者用户ID',
  `group_id` bigint(20) NOT NULL COMMENT '群聊ID',
  `content` text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci COMMENT '消息内容',
  `image_path` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '媒体附件路径（图片 chat-images/…、语音 chat-mp3/…、视频 chat-mp4/…），对外 /uploads/{image_path}',
  `msg_client_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '前端消息临时ID(群聊幂等去重键)',
  `sent_time` datetime(0) NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发送时间',
  `msg_type` tinyint(3) UNSIGNED NOT NULL DEFAULT 1 COMMENT '消息类型：1-文本 2-图片 3-语音 4-视频',
  `voice_duration` smallint(5) UNSIGNED DEFAULT NULL COMMENT '语音时长（秒），仅 msg_type=3 有效，上限 60',
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE INDEX `uk_msg_client_group`(`msg_client_id`, `group_id`) USING BTREE,
  INDEX `idx_sender_id`(`sender_id`) USING BTREE,
  INDEX `idx_group_sent_time`(`group_id`, `sent_time`, `id`) USING BTREE
) ENGINE = InnoDB AUTO_INCREMENT = 1 CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '群聊消息表' ROW_FORMAT = Dynamic;

-- ----------------------------
-- Table structure for friend_requests
-- ----------------------------
DROP TABLE IF EXISTS `friend_requests`;
CREATE TABLE `friend_requests`  (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `from_user` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `to_user` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `status` enum('PENDING','ACCEPTED','REJECTED') CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT 'PENDING',
  `created_at` timestamp(0) DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE INDEX `uk_from_to`(`from_user`, `to_user`) USING BTREE,
  INDEX `idx_to_user_status`(`to_user`, `status`) USING BTREE
) ENGINE = InnoDB AUTO_INCREMENT = 1 CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci ROW_FORMAT = Dynamic;

-- ----------------------------
-- Table structure for hy_file_transfer
-- ----------------------------
DROP TABLE IF EXISTS `hy_file_transfer`;
CREATE TABLE `hy_file_transfer`  (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `file_name` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `file_path` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `file_size` bigint(20) NOT NULL,
  `receiver_username` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `sender_username` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `sent_time` datetime(6) NOT NULL,
  PRIMARY KEY (`id`) USING BTREE,
  INDEX `idx_sender_username`(`sender_username`) USING BTREE,
  INDEX `idx_receiver_username`(`receiver_username`) USING BTREE
) ENGINE = InnoDB AUTO_INCREMENT = 1 CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci ROW_FORMAT = Dynamic;

-- ----------------------------
-- Table structure for private_messages
-- ----------------------------
DROP TABLE IF EXISTS `private_messages`;
-- 按周 RANGE 分区（超过 7 天的消息自然冷却，写入热分区恒定小表性能）。
-- 消费端幂等由 Redis done 标记承担
-- 滚动维护：sp_private_ensure_partitions + 每日事件自动补足未来分区，无需人工干预。
CREATE TABLE `private_messages`  (
  `id` bigint(20) NOT NULL,
  `sender_id` bigint(20) NOT NULL COMMENT '发送者用户ID',
  `receiver_id` bigint(20) NOT NULL COMMENT '接收者用户ID',
  `content` text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `sent_time` datetime(0) NOT NULL,
  `tp` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '媒体附件路径',
  `client_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '客户端消息ID，服务端消费后以 Redis done 标记做幂等',
  `msg_type` tinyint(3) UNSIGNED NOT NULL DEFAULT 1 COMMENT '消息类型：1-文本 2-图片 3-语音 4-视频',
  `voice_duration` smallint(5) UNSIGNED DEFAULT NULL COMMENT '语音时长（秒），仅 msg_type=3 有效，上限 60',
  PRIMARY KEY (`id`, `sent_time`) USING BTREE,
  INDEX `idx_sender_receiver_sent`(`sender_id`, `receiver_id`, `sent_time`) USING BTREE,
  INDEX `idx_receiver_sender_sent`(`receiver_id`, `sender_id`, `sent_time`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci ROW_FORMAT = Dynamic
PARTITION BY RANGE COLUMNS (sent_time) (
    PARTITION p20261012 VALUES LESS THAN ('2026-10-19 00:00:00'),
    PARTITION p20261019 VALUES LESS THAN ('2026-10-26 00:00:00'),
    PARTITION p20261026 VALUES LESS THAN ('2026-11-02 00:00:00'),
    PARTITION p20261102 VALUES LESS THAN ('2026-11-09 00:00:00'),
    PARTITION p20261109 VALUES LESS THAN ('2026-11-16 00:00:00'),
    PARTITION p20261116 VALUES LESS THAN ('2026-11-23 00:00:00'),
    PARTITION pmax    VALUES LESS THAN (MAXVALUE)
);

-- ----------------------------
-- 私聊消息表按周分区的滚动维护（自动）
-- 每天凌晨检查一次：pmax 前最后一个分区边界不足「今天 + 14 天」时自动补周分区。
-- 过程幂等，缺才补；事件每天执行，无需人工干预。
-- ----------------------------
DROP PROCEDURE IF EXISTS `sp_private_ensure_partitions`;
DELIMITER $$
CREATE PROCEDURE sp_private_ensure_partitions()
BEGIN
    DECLARE max_boundary DATE;

    SELECT MAX(CAST(PARTITION_DESCRIPTION AS DATE)) INTO max_boundary
    FROM information_schema.PARTITIONS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'private_messages'
      AND PARTITION_NAME <> 'pmax';

    -- pmax 前最后一个分区边界至少要覆盖到「今天 + 14 天」，不足则每周补一个
    WHILE max_boundary < DATE_ADD(CURDATE(), INTERVAL 14 DAY) DO
        SET @next_boundary = DATE_ADD(max_boundary, INTERVAL 7 DAY);
        SET @ddl = CONCAT(
            'ALTER TABLE private_messages REORGANIZE PARTITION pmax INTO (',
            'PARTITION p', DATE_FORMAT(@next_boundary, '%Y%m%d'),
            ' VALUES LESS THAN (''', @next_boundary, '''),',
            'PARTITION pmax VALUES LESS THAN (MAXVALUE))');
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
        SET max_boundary = @next_boundary;
    END WHILE;
END$$
DELIMITER ;

DROP EVENT IF EXISTS `ev_private_weekly_partitions`;
CREATE EVENT `ev_private_weekly_partitions`
    ON SCHEDULE EVERY 1 DAY
    STARTS (TIMESTAMP(CURRENT_DATE) + INTERVAL 3 HOUR)
    DO CALL sp_private_ensure_partitions();

-- ----------------------------
-- Table structure for conversation_unread
-- ----------------------------
DROP TABLE IF EXISTS `conversation_unread`;
CREATE TABLE `conversation_unread`  (
  `receiver_id` bigint(20) NOT NULL COMMENT '接收者用户ID',
  `sender_id` bigint(20) NOT NULL COMMENT '发送者用户ID',
  `unread_count` int(11) NOT NULL DEFAULT 0 COMMENT '该会话未读数',
  PRIMARY KEY (`receiver_id`, `sender_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '私聊会话未读计数';

-- ----------------------------
-- Table structure for plaza_comments
-- ----------------------------
DROP TABLE IF EXISTS `plaza_comments`;
CREATE TABLE `plaza_comments`  (
  `id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '留言ID',
  `post_id` bigint(20) NOT NULL COMMENT '所属广场帖子ID',
  `user_id` bigint(20) NOT NULL COMMENT '留言用户ID',
  `username` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '留言账户号（定位键）',
  `nickname` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '留言时昵称快照',
  `avatar` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '留言时头像快照',
  `content` text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '留言内容',
  `ip_region` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '留言时IP属地',
  `created_at` datetime(0) NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '留言时间',
  PRIMARY KEY (`id`) USING BTREE,
  INDEX `idx_post_id_created_at`(`post_id`, `created_at`) USING BTREE,
  INDEX `idx_username`(`username`) USING BTREE,
  INDEX `idx_user_id`(`user_id`) USING BTREE
) ENGINE = InnoDB AUTO_INCREMENT = 1 CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci ROW_FORMAT = Dynamic COMMENT = '广场帖子留言表';

-- ----------------------------
-- Table structure for plaza_posts
-- ----------------------------
DROP TABLE IF EXISTS `plaza_posts`;
CREATE TABLE `plaza_posts`  (
  `id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '帖子ID',
  `user_id` bigint(20) NOT NULL COMMENT '发帖用户ID',
  `username` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '发帖账户号（定位键）',
  `nickname` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '发帖时昵称快照',
  `avatar` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '发帖时头像快照',
  `content` text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci COMMENT '正文',
  `images` text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci COMMENT '图片对象key，逗号分隔，最多9张',
  `voice` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '语音对象key，仅1条，与图片互斥',
  `voice_duration` int(11) NOT NULL DEFAULT 0 COMMENT '语音时长（秒）',
  `visibility` tinyint(4) NOT NULL DEFAULT 1 COMMENT '可见范围：1-公开 2-仅限好友 3-私密',
  `ip_region` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '发布时IP属地',
  `comment_count` int(11) NOT NULL DEFAULT 0 COMMENT '留言数（冗余计数，避免列表逐条统计）',
  `created_at` datetime(0) NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发布时间',
  `updated_at` datetime(0) DEFAULT NULL COMMENT '编辑时间',
  PRIMARY KEY (`id`) USING BTREE,
  INDEX `idx_visibility_created_at`(`visibility`, `created_at`) USING BTREE,
  INDEX `idx_username_created_at`(`username`, `created_at`) USING BTREE,
  INDEX `idx_user_id`(`user_id`) USING BTREE
) ENGINE = InnoDB AUTO_INCREMENT = 1 CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci ROW_FORMAT = Dynamic COMMENT = '广场帖子表';


-- ----------------------------
-- Table structure for ql
-- ----------------------------
DROP TABLE IF EXISTS `ql`;
CREATE TABLE `ql`  (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `owner` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `total_members` int(11) NOT NULL DEFAULT 1,
  `members` text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `created_at` datetime(0) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `description` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `avatar` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '群头像，对象存储相对路径（对外 /uploads/{avatar}），仅群主可上传',
  PRIMARY KEY (`id`) USING BTREE,
  INDEX `idx_owner`(`owner`) USING BTREE,
  INDEX `idx_name`(`name`) USING BTREE,
  INDEX `idx_created_at`(`created_at`) USING BTREE
) ENGINE = InnoDB AUTO_INCREMENT = 1 CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci ROW_FORMAT = Dynamic;

-- ----------------------------
-- Table structure for ql_members
-- ----------------------------
DROP TABLE IF EXISTS `ql_members`;
CREATE TABLE `ql_members`  (
  `group_id`  bigint(20)  NOT NULL COMMENT 'ql.id',
  `username`  varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '群成员账户号',
  `joined_at` datetime(0) NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '入群时间',
  PRIMARY KEY (`group_id`, `username`) USING BTREE,
  INDEX `idx_ql_members_username`(`username`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '群成员关联表' ROW_FORMAT = Dynamic;

-- ----------------------------
-- Table structure for sq
-- ----------------------------
DROP TABLE IF EXISTS `sq`;
CREATE TABLE `sq`  (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `applicant` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `group_id` bigint(20) NOT NULL,
  `group_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `group_owner` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `status` enum('ACCEPTED','PENDING','REJECTED') CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  PRIMARY KEY (`id`) USING BTREE,
  INDEX `idx_applicant`(`applicant`) USING BTREE,
  INDEX `idx_group_owner`(`group_owner`) USING BTREE,
  INDEX `idx_group_status`(`group_id`, `status`) USING BTREE,
  INDEX `idx_group_applicant`(`group_id`, `applicant`) USING BTREE,
  INDEX `idx_created_at`(`created_at`) USING BTREE
) ENGINE = InnoDB AUTO_INCREMENT = 1 CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci ROW_FORMAT = Dynamic;

-- ----------------------------
-- Table structure for user_contacts
-- ----------------------------
DROP TABLE IF EXISTS `user_contacts`;
CREATE TABLE `user_contacts`  (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `contact_username` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `group_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `remark` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `username` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE INDEX `uk_username_contact`(`username`, `contact_username`) USING BTREE
) ENGINE = InnoDB AUTO_INCREMENT = 1 CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci ROW_FORMAT = Dynamic;



-- ----------------------------
-- Table structure for user_report
-- ----------------------------
DROP TABLE IF EXISTS `user_report`;
CREATE TABLE `user_report`  (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `approval_status` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `approver` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `punishment` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `ban_expire_time` datetime(6) DEFAULT NULL COMMENT '该举报处理时的封禁到期时间快照',
  `rejection_reason` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `report_reason` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `evidence_path` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '举报证据图片路径（对象存储 key，如 report/img_xxx.jpg）',
  `report_time` datetime(6) NOT NULL,
  `reported_username` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `reporter_username` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `reported_user_id` bigint(20) DEFAULT NULL COMMENT '被举报用户ID',
  PRIMARY KEY (`id`) USING BTREE,
  INDEX `idx_reporter_username`(`reporter_username`) USING BTREE,
  INDEX `idx_reported_user_id`(`reported_user_id`) USING BTREE,
  INDEX `idx_approval_status_time`(`approval_status`, `report_time`) USING BTREE,
  INDEX `idx_report_time`(`report_time`) USING BTREE
) ENGINE = InnoDB AUTO_INCREMENT = 1 CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci ROW_FORMAT = Dynamic;

-- ----------------------------
-- Table structure for user_ban
-- ----------------------------
DROP TABLE IF EXISTS `user_ban`;
CREATE TABLE `user_ban`  (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `user_id` bigint(20) NOT NULL COMMENT '被封禁用户ID',
  `nickname` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '用户昵称',
  `ban_reason` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '封禁原因',
  `ban_expire_time` datetime(6) NOT NULL COMMENT '封禁到期时间',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '封禁时间',
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE INDEX `uk_user_ban_user`(`user_id`) USING BTREE,
  INDEX `idx_ban_expire_time`(`ban_expire_time`) USING BTREE
) ENGINE = InnoDB AUTO_INCREMENT = 1 CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '用户封禁表' ROW_FORMAT = Dynamic;

-- ----------------------------
-- Table structure for users
-- ----------------------------
DROP TABLE IF EXISTS `users`;
CREATE TABLE `users`  (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `username` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '账户号',
  `nickname` varchar(36) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '用户昵称',
  `password` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `created_at` timestamp(0) DEFAULT CURRENT_TIMESTAMP,
  `avatar` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT 'default_avatar.png',
  `age` int(11) DEFAULT NULL,
  `region` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `bio` text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci,
  `join_date` timestamp(0) DEFAULT CURRENT_TIMESTAMP,
  `works` text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci,
  `email` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `gender` enum('FEMALE','MALE','SECRET') CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `level` int(11) NOT NULL,
  `title` enum('LV1','LV2','LV3','LV4','LV5','LV6','LV7','LV8','LV9','LV10') CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT 'LV1' COMMENT '头衔称号',
  `phone` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `blacklist` text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci,
  `is_banned` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否被封禁',
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE INDEX `uk_username`(`username`) USING BTREE,
  INDEX `idx_users_nickname`(`nickname`) USING BTREE,
  INDEX `idx_phone`(`phone`) USING BTREE,
  INDEX `idx_email`(`email`) USING BTREE
) ENGINE = InnoDB AUTO_INCREMENT = 1 CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci ROW_FORMAT = Dynamic;

-- ----------------------------
-- Table structure for ip_blacklist
-- ----------------------------
DROP TABLE IF EXISTS `ip_blacklist`;
CREATE TABLE `ip_blacklist`  (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `ip` varchar(45) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `remark` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '拉黑原因/备注',
  `created_at` timestamp(0) DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE INDEX `uk_ip`(`ip`) USING BTREE
) ENGINE = InnoDB AUTO_INCREMENT = 1 CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci ROW_FORMAT = Dynamic;

-- ----------------------------
-- Table structure for sensitive_words
-- ----------------------------
DROP TABLE IF EXISTS `sensitive_words`;
CREATE TABLE `sensitive_words`  (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `word` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '敏感词',
  `enabled` tinyint(1) NOT NULL DEFAULT 1 COMMENT '是否启用(1启用/0停用)',
  `remark` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '备注',
  `created_at` timestamp(0) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` timestamp(0) NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE INDEX `uk_word`(`word`) USING BTREE,
  INDEX `idx_enabled`(`enabled`) USING BTREE
) ENGINE = InnoDB AUTO_INCREMENT = 1 CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci ROW_FORMAT = Dynamic;

-- 初始词表(与原有内置词保持一致)
INSERT INTO `sensitive_words` (`word`, `enabled`, `remark`) VALUES
  ('赌博', 1, '初始内置词'),
  ('毒品', 1, '初始内置词'),
  ('诈骗', 1, '初始内置词'),
  ('裸聊', 1, '初始内置词'),
  ('刷单', 1, '初始内置词');

SET FOREIGN_KEY_CHECKS = 1;

-- ----------------------------
-- Table structure for ai_model
-- ----------------------------
DROP TABLE IF EXISTS `ai_model`;
CREATE TABLE `ai_model`  (
  `id`           bigint(20)   NOT NULL AUTO_INCREMENT,
  `model_key`    varchar(64)  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '业务唯一键，前端与 ai_role.model_name 引用它，如 deepseek-4.1-flash',
  `display_name` varchar(64)  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '展示名，如 DeepSeek V4.1 Flash',
  `endpoint_id`  varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '方舟推理接入点 ID（ep-xxxxxxxx）',
  `sort_order`   int(11)      NOT NULL DEFAULT 100 COMMENT '升序，数字小的排在前面',
  `status`       tinyint(3) UNSIGNED NOT NULL DEFAULT 1 COMMENT '1-启用 0-停用',
  `created_at`   datetime(0)  NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`   datetime(0)  NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE INDEX `uk_model_key`(`model_key`) USING BTREE,
  INDEX `idx_status_sort`(`status`, `sort_order`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'AI 模型配置' ROW_FORMAT = Dynamic;

-- ----------------------------
-- Table structure for ai_role
-- ----------------------------
DROP TABLE IF EXISTS `ai_role`;
CREATE TABLE `ai_role`  (
  `id`            bigint(20)   NOT NULL AUTO_INCREMENT,
  `role_code`     varchar(64)  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '业务唯一键，接口传参用，如 private_reply_helper',
  `role_type`     tinyint(3) UNSIGNED NOT NULL DEFAULT 1 COMMENT '1-对话小助手 2-群聊助手 3-群聊机器人',
  `role_name`     varchar(64)  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '展示名',
  `model_name`    varchar(64)  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT 'ArkStreamClient 模型标识，如 deepseek-4.1-flash',
  `system_prompt` text         CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '角色提示词，作为 system message 下发',
  `temperature`   decimal(3, 2) NOT NULL DEFAULT 0.40 COMMENT '采样温度，建议类场景建议 0.30~0.50',
  `max_tokens`    int(11)      NOT NULL DEFAULT 800 COMMENT '单次输出上限，同时作为成本闸门',
  `status`        tinyint(3) UNSIGNED NOT NULL DEFAULT 1 COMMENT '1-启用 0-停用',
  `min_group_members`       int(11) NOT NULL DEFAULT 3 COMMENT '可添加该群机器人的最小群人数，仅 role_code=group_xiaoyou 生效',
  `summon_cooldown_seconds` int(11) NOT NULL DEFAULT 30 COMMENT '同一群两次召唤的最小间隔（秒），仅 role_code=group_xiaoyou 生效',
  `created_at`    datetime(0)  NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`    datetime(0)  NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE INDEX `uk_role_code`(`role_code`) USING BTREE,
  INDEX `idx_type_status`(`role_type`, `status`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'AI 角色配置' ROW_FORMAT = Dynamic;

-- ----------------------------
-- Table structure for ql_ai_bot
-- ----------------------------
DROP TABLE IF EXISTS `ql_ai_bot`;
CREATE TABLE `ql_ai_bot`  (
  `id`         bigint(20)   NOT NULL AUTO_INCREMENT,
  `group_id`   bigint(20)   NOT NULL COMMENT 'ql.id',
  `role_code`  varchar(64)  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL DEFAULT 'group_xiaoyou' COMMENT '绑定的 ai_role.role_code',
  `enabled`    tinyint(3) UNSIGNED NOT NULL DEFAULT 1 COMMENT '1-群主已开启 0-未开启（管理员停用角色时批量置 0，需群主重新开启）',
  `added_by`   varchar(50)  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '添加人（群主）',
  `added_at`   datetime(0)  NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime(0)  NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE INDEX `uk_group_role`(`group_id`, `role_code`) USING BTREE,
  INDEX `idx_role_enabled`(`role_code`, `enabled`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '群已开启的 AI 机器人' ROW_FORMAT = Dynamic;

-- ----------------------------
-- Table structure for platform_announcement
-- ----------------------------
DROP TABLE IF EXISTS `platform_announcement`;
CREATE TABLE `platform_announcement`  (
  `id`           bigint(20)   NOT NULL AUTO_INCREMENT,
  `tag`          varchar(64)  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '公告标签',
  `title`        varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '公告名称',
  `content`      text         CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '公告内容',
  `publish_time` datetime(0)  NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发布时间',
  `publisher`    varchar(64)  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '发布人（管理员账户号）',
  `updated_at`   datetime(0)  DEFAULT NULL COMMENT '最后修改时间',
  PRIMARY KEY (`id`) USING BTREE,
  INDEX `idx_publish_time`(`publish_time`) USING BTREE,
  INDEX `idx_tag`(`tag`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '平台公告' ROW_FORMAT = Dynamic;

-- ----------------------------
-- Table structure for admin_user
-- ----------------------------
DROP TABLE IF EXISTS `admin_user`;
CREATE TABLE `admin_user`  (
  `id`         bigint(20)   NOT NULL AUTO_INCREMENT,
  `user_id`    bigint(20)   NOT NULL COMMENT '关联 users.id',
  `is_super`   tinyint(1)   NOT NULL DEFAULT 0 COMMENT '1-超级管理员，拥有全部菜单且不受授权表约束',
  `status`     tinyint(1)   NOT NULL DEFAULT 1 COMMENT '1-启用 0-停用',
  `remark`     varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `created_by` bigint(20)   DEFAULT NULL COMMENT '创建人 admin_user.id',
  `created_at` datetime(0)  NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime(0)  NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE INDEX `uk_admin_user`(`user_id`) USING BTREE,
  INDEX `idx_super_status`(`is_super`, `status`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '控制台管理员' ROW_FORMAT = Dynamic;

-- ----------------------------
-- Table structure for admin_menu
-- ----------------------------
DROP TABLE IF EXISTS `admin_menu`;
CREATE TABLE `admin_menu`  (
  `id`         bigint(20)   NOT NULL AUTO_INCREMENT,
  `menu_code`  varchar(64)  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '前端组件标识，对应 navItems.key',
  `menu_name`  varchar(64)  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '菜单名',
  `perm_code`  varchar(64)  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '接口鉴权码，如 admin:user',
  `icon`       varchar(64)  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT 'FontAwesome 类名',
  `sort`       int(11)      NOT NULL DEFAULT 0,
  `status`     tinyint(1)   NOT NULL DEFAULT 1 COMMENT '1-启用（在侧边栏显示）0-停用（不显示）',
  `super_only` tinyint(1)   NOT NULL DEFAULT 0 COMMENT '1-仅超管可见，不参与授权',
  `created_at` datetime(0)  NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime(0)  NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE INDEX `uk_menu_code`(`menu_code`) USING BTREE,
  UNIQUE INDEX `uk_perm_code`(`perm_code`) USING BTREE,
  INDEX `idx_sort`(`sort`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '控制台菜单/权限' ROW_FORMAT = Dynamic;

-- ----------------------------
-- Table structure for admin_user_menu
-- ----------------------------
DROP TABLE IF EXISTS `admin_user_menu`;
CREATE TABLE `admin_user_menu`  (
  `id`              bigint(20)  NOT NULL AUTO_INCREMENT,
  `admin_user_id`   bigint(20)  NOT NULL COMMENT 'admin_user.id',
  `menu_id`         bigint(20)  NOT NULL COMMENT 'admin_menu.id',
  `created_at`      datetime(0) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE INDEX `uk_admin_menu`(`admin_user_id`, `menu_id`) USING BTREE,
  INDEX `idx_menu_id`(`menu_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '管理员菜单授权' ROW_FORMAT = Dynamic;

-- ----------------------------
-- Table structure for client_package
-- ----------------------------
DROP TABLE IF EXISTS `client_package`;
CREATE TABLE `client_package`  (
  `id`         bigint       NOT NULL AUTO_INCREMENT,
  `channel`    varchar(8)   CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT 'PC / APP',
  `version`    varchar(32)  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '版本号',
  `file_name`  varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '展示文件名',
  `object_key` varchar(512) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '对象存储 key：exe/... 或 apk/...',
  `file_size`  bigint       NOT NULL DEFAULT 0,
  `notes`      varchar(512) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '版本说明',
  `created_at` datetime(0)  NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE INDEX `uk_channel_version`(`channel`, `version`) USING BTREE,
  INDEX `idx_channel_created`(`channel`, `created_at`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '客户端安装包' ROW_FORMAT = Dynamic;

-- ----------------------------
-- 控制台菜单初始化数据
-- ----------------------------
INSERT INTO `admin_menu` (`menu_code`, `menu_name`, `perm_code`, `icon`, `sort`, `status`, `super_only`) VALUES
('admin-account',     '管理员管理',   'admin:admin-account',   'fas fa-user-shield',            1, 1, 1),
('menu-management',   '菜单管理',     'admin:menu',            'fas fa-sitemap',                2, 1, 1),
('admin-permission',  '权限配置',     'admin:permission',      'fas fa-key',                    3, 1, 1),
('server-monitor',    '服务监控',     'admin:monitor',         'fas fa-heartbeat',              4, 1, 0),
('server-log',        '日志查询',     'admin:log',             'fas fa-file-lines',             5, 1, 0),
('dashboard',         '数据统计',     'admin:dashboard',       'fas fa-chart-line',             6, 1, 0),
('employee-management','用户管理',    'admin:user',            'fas fa-users',                  7, 1, 0),
('admin-jb',          '举报处理',     'admin:report',          'fas fa-exclamation-triangle',   8, 1, 0),
('ip-blacklist',      'IP黑名单',     'admin:ip-blacklist',    'fas fa-ban',                    9, 1, 0),
('sensitive-words',   '敏感词管理',   'admin:sensitive-word',  'fas fa-filter',                10, 1, 0),
('ai-roles',          'AI 角色管理',  'admin:ai-role',         'fas fa-wand-magic-sparkles',   11, 1, 0),
('ai-models',         'AI 模型管理',  'admin:ai-model',        'fas fa-microchip',             12, 1, 0),
('oss-files',         'OSS 文件管理', 'admin:oss',             'fas fa-folder-open',           13, 1, 0),
('group-management',  '群聊管理',     'admin:group',           'fas fa-comments',              14, 1, 0),
('plaza-management',  '广场管理',     'admin:plaza',           'fas fa-globe',                 15, 1, 0),
('announcement-management', '公告管理', 'admin:announcement',  'fas fa-bullhorn',              16, 1, 0),
('client-package',    '安装包管理',   'admin:client-package',  'fas fa-box-open',              17, 1, 0);