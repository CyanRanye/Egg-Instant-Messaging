package com.im.pivot.service;

import com.im.pivot.util.IpRegionUtil;

import java.util.Collection;
import java.util.Map;

/**
 * IP 属地服务
 * - 消息实时场景：按 IP 直接查离线库（{@link IpRegionUtil}），零网络开销
 * - 用户资料/管理后台场景：登录或注册时将用户 IP 属地写入 Redis
 *   （key: user:ipregion:username），资料接口与后台列表从 Redis 读取，
 *   无需修改数据库表结构
 */
public interface IpRegionService {
    /** 按 IP 实时查询属地（消息场景） */
    String getByIp(String ip);

    /** 记录用户当前 IP 属地（登录/注册时调用） */
    void recordUserRegion(String username, String ip);

    /** 按用户名读取属地（资料页/管理后台单用户场景） */
    String getByUsername(String username);

    /**
     * 按用户名批量读取属地（历史消息/管理后台列表）。
     *
     * <p>内部一次 {@code MGET} 取回整批，调用次数与「用户名数量」无关；
     * 未命中的用户不出现在返回结果中（调用方按 {@code null} 处理），
     * Redis 异常时返回空 Map，保持与 {@link #getByUsername} 一致的降级语义。</p>
     */
    Map<String, String> batchGetByUsernames(Collection<String> usernames);
}
