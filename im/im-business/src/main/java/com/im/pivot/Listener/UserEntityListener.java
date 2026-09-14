package com.im.pivot.Listener;

import com.im.pivot.entity.User;
import com.im.pivot.util.UserTitle;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * User 实体的 JPA 生命周期监听器
 * 等级/头衔计算逻辑集中于此:等级由注册时间(joinDate)推算,
 * 每3个月升一级(1-10),头衔与等级一一对应。
 */
public class UserEntityListener {

    /**
     * 持久化前(注册)与更新前(任何 save)自动重算等级与头衔
     */
    @PrePersist
    @PreUpdate
    public void calculateLevel(Object entity) {
        if (entity instanceof User user) {
            applyLevelAndTitle(user);
        }
    }

    /**
     * 按注册时间重算等级与头衔,供 JPA 回调与 UserService 登录刷新共用
     */
    public static void applyLevelAndTitle(User user) {
        if (user.getJoinDate() != null) {
            long months = ChronoUnit.MONTHS.between(user.getJoinDate(), LocalDateTime.now());
            int calculatedLevel = (int) (months / 3) + 1; // 每3个月升一级
            user.setLevel(Math.min(10, Math.max(1, calculatedLevel)));
        } else {
            user.setLevel(1);
        }
        user.setTitle(UserTitle.fromLevel(user.getLevel()));
    }
}
