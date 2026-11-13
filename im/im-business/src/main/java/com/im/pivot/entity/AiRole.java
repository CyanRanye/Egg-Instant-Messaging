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
 * 角色类型是「用途分类」（1 私聊助手 / 2 群聊助手 / 3 群聊机器人），一个类型下迟早会有多个角色
 * （回复助手、翻译助手、破冰助手…）。若用类型当查询条件，
 * 新增第二个同类型角色时查询就只能靠「取第一条」，行为随即变得不可预测。</p>
 */
@Data
@Entity
@Table(name = "ai_role")
public class AiRole {

    /** 角色类型：私聊场景 */
    public static final int TYPE_PRIVATE = 1;
    /** 角色类型：群聊场景（一次性出建议/摘要，不进入群聊） */
    public static final int TYPE_GROUP = 2;
    /**
     * 角色类型：群聊机器人（可被群主开启、被群成员召唤）。
     *
     * <p>与 {@link #TYPE_GROUP} 分开是有必要的：类型 2 是「用户点一下、AI 出一段建议」
     * 的旁路能力，不进群、不发消息；类型 3 会以成员身份常驻在群里。
     * 两者混用同一个 type 时，管理端无法表达差异，{@code AiAssistService} 的
     * 角色下拉也会把「小悠」错误地暴露成「群聊助手」。</p>
     */
    public static final int TYPE_GROUP_BOT = 3;

    /** 状态：启用 */
    public static final int STATUS_ENABLED = 1;
    /** 状态：停用 */
    public static final int STATUS_DISABLED = 0;

    /**
     * 内置群机器人角色标识。
     *
     * <p>群绑定表 {@code ql_ai_bot.role_code} 存的就是它，代码也按它定位角色，
     * 因此这个值一旦被改，所有已开启的群都会瞬间找不到角色。管理端对内置角色
     * 禁改 roleCode / roleType、禁删除，只允许改提示词、模型、参数与状态。</p>
     */
    public static final String ROLE_CODE_XIAOYOU = "group_xiaoyou";

    /** 内置私聊小助手标识：前端调用点写死了这个业务键，删除会让弹窗直接不可用 */
    public static final String ROLE_CODE_PRIVATE_HELPER = "private_reply_helper";

    /** 是否内置角色（不允许删除、不允许改标识） */
    public static boolean isBuiltin(String roleCode) {
        return ROLE_CODE_XIAOYOU.equals(roleCode) || ROLE_CODE_PRIVATE_HELPER.equals(roleCode);
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 业务唯一键，前端请求体里传的就是它，如 private_reply_helper */
    @Column(name = "role_code", nullable = false, unique = true, length = 64)
    private String roleCode;

    /** 角色类型：1-对话小助手 2-群聊助手 3-群聊机器人 */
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

    /**
     * 可添加该群机器人的最小群人数，仅 {@link #ROLE_CODE_XIAOYOU} 生效。
     * 放在角色行上而不是独立配置表：这是「这个小悠」的准入条件，
     * 和它的提示词、模型同属一份配置，管理员在一个页面里改完即可生效。
     */
    @Column(name = "min_group_members", nullable = false)
    private Integer minGroupMembers = 3;

    /**
     * 同一群两次召唤的最小间隔（秒），仅群机器人角色生效。
     * 限流必须由配置驱动：不同规模的群能承受的调用量差得很远。
     */
    @Column(name = "summon_cooldown_seconds", nullable = false)
    private Integer summonCooldownSeconds = 30;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    void touch() {
        this.updatedAt = LocalDateTime.now();
    }
}
