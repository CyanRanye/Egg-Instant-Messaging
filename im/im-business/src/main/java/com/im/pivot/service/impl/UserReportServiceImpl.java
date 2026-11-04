package com.im.pivot.service.impl;

import com.im.common.result.PageResult;
import com.im.pivot.service.*;

import com.im.pivot.entity.AdminAccount;
import com.im.pivot.entity.User;
import com.im.pivot.entity.UserBan;
import com.im.pivot.entity.UserReport;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.repository.AdminAccountMenuRepository;
import com.im.pivot.repository.AdminAccountRepository;
import com.im.pivot.repository.UserReportRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.storage.StorageKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 用户举报服务
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserReportServiceImpl implements UserReportService {
    /** 举报证据图片必须落在这个对象存储前缀下（对外 /uploads/report/...） */
    private static final String REPORT_EVIDENCE_PREFIX = "report/";
    /** 管理端举报分页默认/最大每页条数 */
    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 100;

    private final UserReportRepository userReportRepository;
    private final UserRepository userRepository;
    private final UserBanService userBanService;
    private final AdminAccountRepository adminAccountRepository;
    private final AdminAccountMenuRepository adminAccountMenuRepository;
    private final NicknameService nicknameService;

    /** 提交举报：校验被举报人存在、证据图片合法后落库。 */
    @Override
    public UserReport submitReport(String reportedUsername, String reportReason,
                                   String evidencePath, String reporterUsername) {
        if (reportedUsername == null || reportedUsername.trim().isEmpty()) {
            throw new BusinessException("被举报账户号不能为空");
        }
        if (reporterUsername != null && reporterUsername.equals(reportedUsername.trim())) {
            throw new BusinessException("不能举报自己");
        }

        Optional<User> userOpt = userRepository.findByUsername(reportedUsername.trim());
        if (userOpt.isEmpty()) {
            throw new BusinessException("被举报账户不存在");
        }

        UserReport report = new UserReport();
        report.setReportedUserId(userOpt.get().getId());
        report.setReportedUsername(userOpt.get().getUsername());
        report.setReporterUsername(reporterUsername);
        report.setReportReason(reportReason);
        report.setEvidencePath(evidencePath);
        report.setReportTime(LocalDateTime.now());
        report.setApprovalStatus("处理中");
        return createReport(report);
    }

    /** 创建举报记录并校验必填项。 */
    @Override
    public UserReport createReport(UserReport report) {
        if (report.getReportedUserId() == null) {
            throw new IllegalArgumentException("被举报用户ID不能为空");
        }
        if (report.getReportedUsername() == null || report.getReportedUsername().trim().isEmpty()) {
            throw new IllegalArgumentException("被举报账户号不能为空");
        }
        if (report.getReportReason() == null || report.getReportReason().trim().isEmpty()) {
            throw new IllegalArgumentException("举报理由不能为空");
        }
        validateEvidencePath(report.getEvidencePath());

        report.setReportTime(LocalDateTime.now());
        report.setApprovalStatus("处理中");
        return userReportRepository.save(report);
    }

    /** 我提交的举报（回填双方昵称与账户号）。 */
    @Override
    public List<UserReport> getMyReports(String reporterUsername) {
        return fillNickname(userReportRepository.findByReporterUsername(reporterUsername));
    }

    /** 撤回举报；返回 false 表示举报不存在或已被处理。 */
    @Override
    public boolean withdrawReport(Long id, String reporter) {
        return userReportRepository.withdrawReport(id, reporter) > 0;
    }

    /** 管理端举报分页查询：状态/关键词为空表示不过滤。 */
    @Override
    public PageResult<UserReport> getReports(String status, String keyword, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = size <= 0 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);

        String normalizedStatus = status == null ? null : status.trim();
        if (normalizedStatus == null || normalizedStatus.isEmpty() || "all".equals(normalizedStatus)) {
            normalizedStatus = null;
        }
        String normalizedKeyword = keyword == null ? null : keyword.trim().toLowerCase();
        if (normalizedKeyword == null || normalizedKeyword.isEmpty()) {
            normalizedKeyword = null;
        }

        Page<UserReport> result = userReportRepository.findAdminReports(
                normalizedStatus, normalizedKeyword, PageRequest.of(safePage, safeSize));
        fillNickname(result.getContent());
        return new PageResult<>(result.getContent(), result.getTotalElements(),
                result.getNumber(), result.getSize(), result.getTotalPages());
    }

    /** 管理端处理举报；返回 false 表示举报不存在或状态已变更。 */
    @Transactional
    @Override
    public boolean processReport(Long id, String status, String approver, String reason,
                                 LocalDateTime banExpireTime) {
        return process(id, status, approver, reason, banExpireTime);
    }

    /**
     * 处理举报：更新状态；封禁时写入封禁表、设置用户封禁标记，
     * 若被举报人是管理员则同时移除其管理员身份。
     */
    private boolean process(Long id, String status, String approver, String reason,
                            LocalDateTime banExpireTime) {
        if (!"已处理".equals(status) && !"已驳回".equals(status)) {
            throw new IllegalArgumentException("无效的处理状态");
        }

        if (reason == null || reason.trim().isEmpty()) {
            throw new IllegalArgumentException("已驳回".equals(status)
                    ? "驳回举报必须填写原因"
                    : "封禁必须填写封禁原因");
        }

        /**
         * 已处理：处罚情况存封禁原因；已驳回：驳回原因单独落库
         */
        int updated = userReportRepository.processReport(
                id, status, approver,
                "已处理".equals(status) ? reason.trim() : null,
                "已处理".equals(status) ? banExpireTime : null,
                "已驳回".equals(status) ? reason.trim() : null);

        if (updated > 0 && "已处理".equals(status)) {
            UserReport report = userReportRepository.findById(id)
                    .orElseThrow(() -> new IllegalArgumentException("举报记录不存在"));
            banUser(report.getReportedUserId(), reason.trim(), banExpireTime);
        }

        return updated > 0;
    }

    /** 校验举报证据图片路径：必须是上传接口产出的 report/ 前缀相对路径。 */
    private void validateEvidencePath(String evidencePath) {
        if (evidencePath == null || evidencePath.isBlank()) {
            throw new IllegalArgumentException("请上传举报证据图片");
        }
        String path = evidencePath.trim();
        if (!path.startsWith(REPORT_EVIDENCE_PREFIX)
                || !StorageKeys.isValidKey(path)
                || !path.equals(StorageKeys.toKey(path))) {
            throw new IllegalArgumentException("举报证据图片路径无效");
        }
    }

    /**
     * 封禁用户：交由 UserBanService 维护封禁表与用户封禁标记；
     * 若被封禁用户是管理员，再移除其管理员身份与菜单授权。
     */
    private void banUser(Long userId, String reason, LocalDateTime banExpireTime) {
        userBanService.banUser(userId, reason, banExpireTime);

        adminAccountRepository.findByUserId(userId).ifPresent(this::removeAdmin);
    }

    /** 删除管理员数据（菜单授权 + admin_user 记录）。 */
    private void removeAdmin(AdminAccount account) {
        adminAccountMenuRepository.deleteByAdminUserId(account.getId());
        adminAccountRepository.delete(account);
        log.info("[举报封禁] 用户 {} 的管理员身份已自动移除", account.getUserId());
    }

    /**
     * 回填举报人/被举报人昵称（不落库）。
     * reported_username 已在创建时落库；仅在历史脏数据缺失时按 userId 反查兜底。
     */
    private List<UserReport> fillNickname(List<UserReport> reports) {
        if (reports == null) {
            return null;
        }
        Map<Long, UserBan> banCache = new HashMap<>();
        for (UserReport report : reports) {
            if (report == null) {
                continue;
            }
            report.setReporterNickname(nicknameService.of(report.getReporterUsername()));
            String reportedNickname = nicknameService.ofUserId(report.getReportedUserId());
            report.setReportedNickname(reportedNickname != null ? reportedNickname : "");
            if ((report.getReportedUsername() == null || report.getReportedUsername().isBlank())
                    && report.getReportedUserId() != null) {
                report.setReportedUsername(userRepository.findById(report.getReportedUserId())
                        .map(User::getUsername).orElse(""));
            }
            /**
             * 历史举报没有封禁时间快照时，用当前封禁记录兜底展示
             */
            if ("已处理".equals(report.getApprovalStatus())
                    && report.getBanExpireTime() == null
                    && report.getReportedUserId() != null) {
                UserBan ban = banCache.computeIfAbsent(report.getReportedUserId(),
                        userId -> userBanService.findByUserId(userId).orElse(null));
                if (ban != null) {
                    report.setBanExpireTime(ban.getBanExpireTime());
                }
            }
        }
        return reports;
    }
}
