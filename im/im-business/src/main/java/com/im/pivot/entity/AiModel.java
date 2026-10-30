package com.im.pivot.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 模型配置。
 *
 * <p>把「模型标识 → 方舟接入点」的映射从代码搬到库里。原来这张表硬编码在
 * {@code ArkStreamClient.modelConfigMap}，换模型必须改代码 + 发版 + 重启；
 * 更麻烦的是新模型的 endpoint 只能靠运维改配置文件和重新打包。</p>
 *
 * <p>{@code modelKey} 是对外暴露的唯一标识（前端下拉、{@code ai_role.model_name}
 * 都引用它），{@code endpointId} 才是真正打到方舟的东西。两者分开的好处：
 * 换接入点（例如灰度新版本、endpoint 迁移）只改一行数据，前端与角色配置都不用动。</p>
 */
@Data
@Entity
@Table(name = "ai_model")
public class AiModel {

    /** 状态：启用 */
    public static final int STATUS_ENABLED = 1;
    /** 状态：停用 */
    public static final int STATUS_DISABLED = 0;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 业务唯一键，如 deepseek-4.1-flash；统一小写连字符写法 */
    @Column(name = "model_key", nullable = false, unique = true, length = 64)
    private String modelKey;

    /** 展示名，如 DeepSeek V4.1 Flash */
    @Column(name = "display_name", nullable = false, length = 64)
    private String displayName;

    /** 方舟推理接入点 ID（ep-xxxxxxxx），真正随请求发出去的是它 */
    @Column(name = "endpoint_id", nullable = false, length = 128)
    private String endpointId;

    /** 排序值，越小越靠前；同值按 id 升序 */
    @Column(name = "sort_order", nullable = false)
    private Integer sortOrder = 100;

    /** 1-启用 0-停用；停用后用户侧选不到，但已配置引用它的角色不受影响（调用时才校验） */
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
