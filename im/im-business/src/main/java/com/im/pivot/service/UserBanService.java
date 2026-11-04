package com.im.pivot.service;

import com.im.common.result.PageResult;
import com.im.pivot.entity.UserBan;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 用户封禁服务。
 *
 * <p>负责 user_ban 表的写入、解除与到期清理，以及 users.is_banned 标记的同步维护。</p>
 */
public interface UserBanService {

    /** 封禁用户到指定到期时间，写入/更新封禁记录并设置用户封禁标记。 */
    UserBan banUser(Long userId, String reason, LocalDateTime banExpireTime);

    /** 手动解除封禁：删除封禁记录并把用户封禁标记改回 false。 */
    boolean unbanUser(Long userId);

    /** 查询用户当前封禁记录。 */
    Optional<UserBan> findByUserId(Long userId);

    /** 分页查询封禁记录；userId 为空表示查询全部。 */
    PageResult<UserBan> getBans(Long userId, int page, int size);

    /** 清理已到期封禁，返回清理记录数。 */
    int releaseExpiredBans();
}
