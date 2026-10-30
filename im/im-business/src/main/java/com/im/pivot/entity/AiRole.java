package com.im.pivot.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 角色配置。
 *
 * <p>把「提示词」从代码里搬到表里，改话术不用发版；模型也按角色区分，
 * 例如对话小助手用便宜的 flash 档、群聊助手用更强的档位。</p>
 *
 * <p><b>为什么用 {@code roleCode} 而不是 {@code roleType} 做定位键</b>：
 * 角色类型是「用途分类」（1 私聊 / 2 群聊），一个类型下迟早会有多个角色
 * （回复助手、翻译助手、破冰助手…）。若用类型当查询条件，
 * 新增第二个同类型角色时查询就只能靠「取第一条」，行为随即变得不可预测。</p>
 */
@Data
@Entity
@Table(name = "ai_role")
public class AiRole {

    /** 角色类型：私聊场景 */
    public static final int TYPE_PRIVATE = 1;
    /** 角色类型：群聊场景 */
    public static final int TYPE_GROUP = 2;

    /** 状态：启用 */
    public static final int STATUS_ENABLED = 1;
    /** 状态：停用 */
    public static final int STATUS_DISABLED = 0;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 业务唯一键，前端请求体里传的就是它，如 private_reply_helper */
    @Column(name = "role_code", nullable = false, unique = true, length = 64)
    private String roleCode;

    /** 角色类型：1-对话小助手 2-群聊助手 */
    @Column(name = "role_type", nullable = false)
    private Integer roleType;

    /** 角色展示名，管理端列表用 */
    @Column(name = "role_name", nullable = false, length = 64)
    private String roleName;

    /** 对应 ArkStreamClient 里的模型标识（归一化写法，如 deepseek-4.1-flash） */
    @Column(name = "model_name", nullable = false, length = 64)
    private String modelName;

    /** 角色提示词，作为 system message 下发 */
    @Column(name = "system_prompt", nullable = false, columnDefinition = "text")
    private String systemPrompt;

    /** 采样温度：给建议类场景建议 0.3~0.5，越低越稳 */
    @Column(nullable = false)
    private Double temperature = 0.40;

    /** 单次输出上限，同时是成本闸门 */
    @Column(name = "max_tokens", nullable = false)
    private Integer maxTokens = 800;

    /** 1-启用 0-停用；停用后保留配置但接口拒绝调用 */
    @Column(nullable = false)
    private Integer status = STATUS_ENABLED;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    void touch() {
        this.updatedAt = LocalDateTime.now();
    }
}
