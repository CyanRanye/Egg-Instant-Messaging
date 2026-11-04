package com.im.pivot.service;

import com.im.pivot.util.IpRegionUtil;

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

    /** 按用户名读取属地（资料页/历史消息/管理后台） */
    String getByUsername(String username);
}
