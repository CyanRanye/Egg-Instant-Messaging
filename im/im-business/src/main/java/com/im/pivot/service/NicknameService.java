package com.im.pivot.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.im.pivot.entity.User;
import com.im.pivot.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * 昵称查询服务。
 *
 * <p>昵称只用于展示，但出现在每一帧聊天消息里，直接按账户号查库会成为热点。
 * 这里用一层短 TTL 的本地缓存兜住：命中率高、改昵称最多 {@value #TTL_SECONDS} 秒后全节点生效，
 * 本节点改名时立即失效，用户自己马上能看到新名字。</p>
 *
 * <p>账户号永远不变，所以以账户号/用户ID 作为缓存键是安全的；
 * 缓存值缺失时回退为账户号，前端无需再做空值判断。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NicknameService {

    /** 本地缓存有效期（秒）：跨节点改名的最大延迟。 */
    public static final long TTL_SECONDS = 60;

    private final UserRepository userRepository;

    private final Cache<String, String> byUsername = Caffeine.newBuilder()
            .maximumSize(20_000)
            .expireAfterWrite(Duration.ofSeconds(TTL_SECONDS))
            .build();

    private final Cache<Long, String> byUserId = Caffeine.newBuilder()
            .maximumSize(20_000)
            .expireAfterWrite(Duration.ofSeconds(TTL_SECONDS))
            .build();

    /**
     * 取账户号对应的展示名（昵称，缺失时回退账户号）。
     * 用户不存在时同样回退账户号，调用方不会拿到 null。
     */
    public String of(String username) {
        if (username == null || username.isBlank()) {
            return username;
        }
        String cached = byUsername.getIfPresent(username);
        if (cached != null) {
            return cached;
        }
        String displayName = userRepository.findByUsername(username)
                .map(User::getDisplayName)
                .orElse(username);
        byUsername.put(username, displayName);
        return displayName;
    }

    /**
     * 取用户ID对应的展示名。用户不存在时返回 null，交由调用方决定兜底文案。
     */
    public String ofUserId(Long userId) {
        if (userId == null) {
            return null;
        }
        String cached = byUserId.getIfPresent(userId);
        if (cached != null) {
            return cached;
        }
        return userRepository.findById(userId).map(user -> {
            String displayName = user.getDisplayName();
            byUserId.put(userId, displayName);
            byUsername.put(user.getUsername(), displayName);
            return displayName;
        }).orElse(null);
    }

    /**
     * 改名后失效本节点缓存，让用户立刻看到新昵称。
     */
    public void invalidate(String username, Long userId) {
        if (username != null && !username.isBlank()) {
            byUsername.invalidate(username);
        }
        if (userId != null) {
            byUserId.invalidate(userId);
        }
    }

    /**
     * 只刷新单个账户号的缓存（登录/注册等已知昵称的场景用，省一次回源）。
     */
    public void put(String username, String nickname) {
        if (username == null || username.isBlank()) {
            return;
        }
        byUsername.put(username, nickname == null || nickname.isBlank() ? username : nickname);
    }
}
