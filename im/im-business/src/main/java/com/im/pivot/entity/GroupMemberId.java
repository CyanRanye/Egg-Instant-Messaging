package com.im.pivot.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.io.Serializable;

/**
 * {@link GroupMember} 的复合主键：群 ID + 账户号。
 *
 * <p>与 {@code ql_members} 的 {@code PRIMARY KEY (group_id, username)} 对应，
 * 用 {@code @IdClass} 而非 {@code @EmbeddedId}，避免在实体里重复两套字段。</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class GroupMemberId implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long groupId;

    private String username;
}
