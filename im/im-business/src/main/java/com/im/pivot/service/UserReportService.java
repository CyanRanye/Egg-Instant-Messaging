package com.im.pivot.service;

import com.im.common.result.PageResult;
import com.im.pivot.entity.UserReport;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 用户举报服务
 */
public interface UserReportService {
    /** 提交举报：校验被举报人存在、证据图片已上传后落库 */
    UserReport submitReport(String reportedUsername, String reportReason,
                            String evidencePath, String reporterUsername);

    /**
     * 创建举报记录并校验必填项
     */
    UserReport createReport(UserReport report);

    /** 我提交的举报（回填双方昵称与账户号） */
    List<UserReport> getMyReports(String reporterUsername);

    /** 撤回举报；返回 false 表示举报不存在或已被处理 */
    boolean withdrawReport(Long id, String reporter);

    /**
     * 管理端举报分页查询。
     *
     * @param status  审批状态，空或 all 表示全部
     * @param keyword 账户号/昵称/举报原因关键词
     */
    PageResult<UserReport> getReports(String status, String keyword, int page, int size);

    /** 管理端处理举报；封禁时使用指定的封禁到期时间 */
    boolean processReport(Long id, String status, String approver, String reason,
                          LocalDateTime banExpireTime);
}
