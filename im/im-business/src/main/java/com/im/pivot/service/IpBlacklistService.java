package com.im.pivot.service;

import com.im.common.result.PageResult;
import com.im.pivot.entity.IpBlacklist;

/**
 * IP 黑名单服务
 * 数据链路：MySQL 持久化 + Redis 缓存（网关运行时仅校验 Redis）。
 * Redis 缓存键为 {@code ip:blacklist:{ip}}，无 TTL，直到进程重启或被主动删除。
 * 启动时把表内 IP 分批（每批 {@link #BATCH_SIZE} 条）写入 Redis，
 * 已存在的键跳过（不覆盖），实现幂等加载。
 */
public interface IpBlacklistService {
    /** Redis 缓存键统一前缀（网关过滤器同用此约定） */
    static final String KEY_PREFIX = "ip:blacklist:";

    /**
     * 管理端分页查询黑名单 IP（含超级管理员校验）
     */
    PageResult<IpBlacklist> page(String operator, int page, int size);

    /**
     * 管理端新增黑名单 IP（含超级管理员校验）
     */
    void add(String operator, IpBlacklist body);

    /**
     * 管理端删除黑名单 IP（含超级管理员校验）；返回是否原本存在
     */
    boolean delete(String operator, String ip);

    /**
     * 项目启动时，将表内全部 IP 分批写入 Redis。
     * 使用 setIfAbsent：若 Redis 已存在对应 IP 键则跳过加载，保证幂等。
     */
    void loadAllToRedisOnStartup();

    /**
     * 分页查询黑名单 IP
     */
    PageResult<IpBlacklist> page(int page, int size);

    /**
     * 新增黑名单 IP：写库 + 写入 Redis（已有则跳过）
     */
    void add(String ip, String remark);

    /**
     * 删除黑名单 IP：删库 + 删除 Redis 缓存键（即时失效）；返回是否原本存在
     */
    boolean delete(String ip);
}
