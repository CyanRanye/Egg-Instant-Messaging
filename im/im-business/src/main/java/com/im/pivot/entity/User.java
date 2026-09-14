package com.im.pivot.entity;

import com.im.pivot.Listener.UserEntityListener;
import com.im.pivot.util.Gender;
import com.im.pivot.util.UserTitle;
import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 用户实体类
 */
@Data
@Entity
@EntityListeners(UserEntityListener.class)
@Table(name = "users")
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true, nullable = false, length = 50)
    private String username;

    @Column(nullable = false)
    private String password;

    @Column(length = 255)
    private String avatar = "default_avatar.png";

    private Integer age;

    @Column(length = 100)
    private String region;

    @Column(columnDefinition = "TEXT")
    private String bio;

    @Column(name = "join_date", nullable = false, updatable = false)
    private LocalDateTime joinDate = LocalDateTime.now();

    @Column(columnDefinition = "TEXT")
    private String works;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private Gender gender = Gender.SECRET;

    @Column(name = "level", nullable = false)
    private Integer level = 1;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private UserTitle title = UserTitle.LV1;

    @Column(name = "phone", length = 20)
    private String phone;

    @Column(name = "email", length = 100)
    private String email;

    @Column(columnDefinition = "TEXT")
    private String blacklist; // 黑名单字段，存储JSON格式的被拉黑用户

    @Column(name = "is_super_admin")
    private Boolean isSuperAdmin = null; // 默认为null

    @Column(name = "is_banned", nullable = false)
    private Boolean isBanned = false; // 是否被封禁
}
