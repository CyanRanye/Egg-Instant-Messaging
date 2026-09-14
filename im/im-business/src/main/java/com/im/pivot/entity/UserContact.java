package com.im.pivot.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 用户联系人实体类
 */
@Data
@Entity
@Table(name = "user_contacts",  uniqueConstraints = @UniqueConstraint(columnNames = {"username", "contact_username"}))
public class UserContact {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "username", nullable = false, length = 50)
    private String username;

    @Column(name = "contact_username", nullable = false, length = 50)
    private String contactUsername;

    @Column(name = "created_at")
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "remark", length = 50)
    private String remark;

    @Column(name = "group_name", length = 50)
    private String groupName;
}