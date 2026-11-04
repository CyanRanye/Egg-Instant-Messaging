package com.im.pivot.task;

import com.im.pivot.service.UserBanService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 封禁到期定时任务。
 *
 * <p>每日触发 {@link UserBanService#releaseExpiredBans()}，由业务层完成
 * user_ban 记录删除与 users.is_banned 标记复位。</p>
 */
@Component
@RequiredArgsConstructor
public class UserBanExpiryTask {

    private final UserBanService userBanService;

    /**
     * 默认每天 00:00 执行，可通过 {@code user-ban.expire-cron} 覆盖。
     */
    @Scheduled(cron = "${user-ban.expire-cron:0 0 0 * * ?}")
    public void releaseExpiredBans() {
        userBanService.releaseExpiredBans();
    }
}
