package com.im.pivot.service;

import com.im.common.result.PageResult;
import com.im.pivot.entity.IpBlacklist;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.handler.GlobalExceptionHandler.ConflictException;
import com.im.pivot.handler.GlobalExceptionHandler.ForbiddenException;
import com.im.pivot.repository.IpBlacklistRepository;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * IP 黑名单服务
 * 数据链路：MySQL 持久化 + Redis 缓存（网关运行时仅校验 Redis）。
 * Redis 缓存键为 {@code ip:blacklist:{ip}}，无 TTL，直到进程重启或被主动删除。
 * 启动时把表内 IP 分批（每批 {@link #BATCH_SIZE} 条）写入 Redis，
 * 已存在的键跳过（不覆盖），实现幂等加载。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IpBlacklistService {
    /** Redis 缓存键统一前缀（网关过滤器同用此约定） */
    public static final String KEY_PREFIX = "ip:blacklist:";
    /** 启动分批加载每批条数 */
    private static final int BATCH_SIZE = 200;

    private final IpBlacklistRepository repository;
    private final RedisTemplate<String, Object> redisTemplate;
    private final AdminUserService adminUserService;

    /**
     * 构造黑名单 IP 的 Redis 键
     */
    static String redisKey(String ip) {
        return KEY_PREFIX + ip;
    }

    /**
     * 管理端分页查询黑名单 IP（含超级管理员校验）
     */
    public PageResult<IpBlacklist> page(String operator, int page, int size) {
        requireSuperAdmin(operator);
        return page(page, size);
    }

    /**
     * 管理端新增黑名单 IP（含超级管理员校验）
     */
    @Transactional
    public void add(String operator, IpBlacklist body) {
        requireSuperAdmin(operator);
        add(body.getIp(), body.getRemark());
    }

    /**
     * 管理端删除黑名单 IP（含超级管理员校验）；返回是否原本存在
     */
    @Transactional
    public boolean delete(String operator, String ip) {
        requireSuperAdmin(operator);
        return delete(ip);
    }

    /**
     * 校验操作者必须具备超级管理员权限，否则抛出 403
     */
    private void requireSuperAdmin(String operator) {
        if (!adminUserService.isSuperAdmin(operator)) {
            throw new ForbiddenException("无权限访问");
        }
    }

    /**
     * 项目启动时，将表内全部 IP 分批写入 Redis。
     * 使用 setIfAbsent：若 Redis 已存在对应 IP 键则跳过加载，保证幂等。
     */
    @PostConstruct
    public void loadAllToRedisOnStartup() {
        try {
            Pageable pageable = PageRequest.of(0, BATCH_SIZE);
            Page<IpBlacklist> page;
            long total = 0;
            do {
                page = repository.findAll(pageable);
                for (IpBlacklist item : page.getContent()) {
                    if (Boolean.TRUE.equals(redisTemplate.opsForValue().setIfAbsent(redisKey(item.getIp()), "1"))) {
                        total++;
                    }
                }
                pageable = page.nextPageable();
            } while (page.hasNext());
            log.info("[IP黑名单] 启动加载完成，共写入 Redis {} 条（已存在的自动跳过）", total);
        } catch (Exception e) {
            log.error("[IP黑名单] 启动加载 Redis 失败，请检查 Redis/Database 连接", e);
        }
    }

    /**
     * 分页查询黑名单 IP
     */
    public PageResult<IpBlacklist> page(int page, int size) {
        Page<IpBlacklist> p = repository.findAll(PageRequest.of(page, size));
        return new PageResult<>(p.getContent(), p.getTotalElements(), p.getNumber(), p.getSize(), p.getTotalPages());
    }

    /**
     * 新增黑名单 IP：写库 + 写入 Redis（已有则跳过）
     */
    @Transactional
    public void add(String ip, String remark) {
        if (ip == null || ip.isBlank()) {
            throw new BusinessException("IP 不能为空");
        }
        ip = ip.trim();
        if (repository.existsByIp(ip)) {
            throw new ConflictException("该 IP 已在黑名单中");
        }
        IpBlacklist entity = new IpBlacklist();
        entity.setIp(ip);
        entity.setRemark(remark);
        repository.save(entity);
        redisTemplate.opsForValue().setIfAbsent(redisKey(ip), "1");
    }

    /**
     * 删除黑名单 IP：删库 + 删除 Redis 缓存键（即时失效）；返回是否原本存在
     */
    @Transactional
    public boolean delete(String ip) {
        if (ip == null || ip.isBlank()) {
            throw new BusinessException("IP 不能为空");
        }
        ip = ip.trim();
        boolean existed = repository.existsByIp(ip);
        repository.deleteByIp(ip);
        redisTemplate.delete(redisKey(ip));
        return existed;
    }
}