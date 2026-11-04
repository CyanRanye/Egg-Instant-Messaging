package com.im.pivot.service;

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
public interface NicknameService {
    /** 本地缓存有效期（秒）：跨节点改名的最大延迟。 */
    static final long TTL_SECONDS = 60;

    /**
     * 取账户号对应的展示名（昵称，缺失时回退账户号）。
     * 用户不存在时同样回退账户号，调用方不会拿到 null。
     */
    String of(String username);

    /**
     * 取用户ID对应的展示名。用户不存在时返回 null，交由调用方决定兜底文案。
     */
    String ofUserId(Long userId);

    /**
     * 改名后失效本节点缓存，让用户立刻看到新昵称。
     */
    void invalidate(String username, Long userId);

    /**
     * 只刷新单个账户号的缓存（登录/注册等已知昵称的场景用，省一次回源）。
     */
    void put(String username, String nickname);
}
