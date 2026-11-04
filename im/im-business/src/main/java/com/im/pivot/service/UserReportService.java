package com.im.pivot.service;

import com.im.pivot.entity.UserReport;
import java.util.List;

/**
 * 用户举报服务
 */
public interface UserReportService {
    /** 提交举报：校验被举报人存在后落库 */
    UserReport submitReport(String reportedUsername, String reportReason, String reporterUsername);

    /**
     * 创建举报记录并校验必填项
     */
    UserReport createReport(UserReport report);

    /** 我提交的举报（回填双方昵称与账户号） */
    List<UserReport> getMyReports(String reporterUsername);

    /** 撤回举报；返回 false 表示举报不存在或已被处理 */
    boolean withdrawReport(Long id, String reporter);

    /** 管理端全部举报 */
    List<UserReport> getAllReports();

    /** 管理端待处理举报 */
    List<UserReport> getPendingReports();

    /** 管理端处理举报；返回 false 表示举报不存在或状态已变更 */
    boolean processReport(Long id, String status, String approver, String punishment, String reason);
}
