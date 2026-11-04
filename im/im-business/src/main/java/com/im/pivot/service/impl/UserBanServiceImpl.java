package com.im.pivot.service.impl;

import com.im.common.result.PageResult;
import com.im.pivot.entity.User;
import com.im.pivot.entity.UserBan;
import com.im.pivot.repository.UserBanRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.UserBanService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 用户封禁服务实现。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserBanServiceImpl implements UserBanService {

    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 100;

    private final UserBanRepository userBanRepository;
    private final UserRepository userRepository;

    @Override
    @Transactional
    public UserBan banUser(Long userId, String reason, LocalDateTime banExpireTime) {
        if (userId == null) {
            throw new IllegalArgumentException("封禁用户ID不能为空");
        }
        if (reason == null || reason.trim().isEmpty()) {
            throw new IllegalArgumentException("封禁必须填写封禁原因");
        }
        if (banExpireTime == null) {
            throw new IllegalArgumentException("请选择封禁到期时间");
        }
        if (!banExpireTime.isAfter(LocalDateTime.now())) {
            throw new IllegalArgumentException("封禁到期时间必须晚于当前时间");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("被封禁用户不存在"));

        user.setIsBanned(true);
        userRepository.save(user);

        UserBan ban = userBanRepository.findByUserId(userId).orElseGet(UserBan::new);
        ban.setUserId(userId);
        ban.setNickname(user.getDisplayName());
        ban.setBanReason(reason.trim());
        ban.setBanExpireTime(banExpireTime);
        UserBan saved = userBanRepository.save(ban);

        log.info("[封禁] 用户 {}（{}）到期时间 {}", user.getUsername(), userId, banExpireTime);
        return saved;
    }

    @Override
    @Transactional
    public boolean unbanUser(Long userId) {
        if (userId == null) {
            return false;
        }

        UserBan ban = userBanRepository.findByUserId(userId).orElse(null);
        User user = userRepository.findById(userId).orElse(null);
        boolean hadBanFlag = user != null && Boolean.TRUE.equals(user.getIsBanned());
        if (ban == null && !hadBanFlag) {
            return false;
        }

        if (ban != null) {
            userBanRepository.delete(ban);
        }
        if (hadBanFlag) {
            user.setIsBanned(false);
            userRepository.save(user);
        }

        log.info("[解封] 用户 {} 已解除封禁", userId);
        return true;
    }

    @Override
    public Optional<UserBan> findByUserId(Long userId) {
        return userBanRepository.findByUserId(userId);
    }

    @Override
    public PageResult<UserBan> getBans(Long userId, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = size <= 0 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);
        PageRequest pageable = PageRequest.of(safePage, safeSize);

        Page<UserBan> result = userId == null
                ? userBanRepository.findAllByOrderByCreatedAtDesc(pageable)
                : userBanRepository.findByUserIdOrderByCreatedAtDesc(userId, pageable);
        return new PageResult<>(result.getContent(), result.getTotalElements(),
                result.getNumber(), result.getSize(), result.getTotalPages());
    }

    @Override
    @Transactional
    public int releaseExpiredBans() {
        LocalDateTime now = LocalDateTime.now();
        List<UserBan> expired = userBanRepository.findByBanExpireTimeLessThanEqual(now);
        if (expired.isEmpty()) {
            return 0;
        }

        List<Long> userIds = expired.stream()
                .map(UserBan::getUserId)
                .distinct()
                .toList();
        int unbanned = userRepository.clearBanFlags(userIds);
        int deleted = userBanRepository.deleteExpired(now);

        log.info("[封禁到期] 共 {} 条封禁记录到期，解除 {} 个用户封禁，删除 {} 条记录",
                expired.size(), unbanned, deleted);
        return deleted;
    }
}
