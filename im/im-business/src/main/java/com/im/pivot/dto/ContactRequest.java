package com.im.pivot.dto;

import lombok.Getter;

import javax.validation.constraints.Pattern;

/**
 * 联系人模块统一请求对象（好友申请 / 处理 / 搜索 / 拉黑等共用）。
 */
@Getter
public class ContactRequest {
    @Pattern(regexp = "^[\\u4e00-\\u9fa5a-zA-Z0-9_\\-]{3,20}$",
            message = "用户名支持中文、字母、数字、下划线和连字符，长度3-20")
    private String targetUsername;

    private Long requestId;
    private Boolean accept;

    @Pattern(regexp = "^[\\u4e00-\\u9fa5a-zA-Z0-9_\\-\\s]{1,50}$",
            message = "搜索词支持中文、字母、数字、空格和连字符")
    private String searchQuery;

    /** 搜索页码（从 1 开始），可选 */
    private Integer page;

    /** 每页条数，可选 */
    private Integer size;

    /** 联系人列表的关键字过滤（可选，传空表示不过滤） */
    private String keyword;

    public void setPage(Integer page) {
        this.page = page;
    }

    public void setSize(Integer size) {
        this.size = size;
    }

    public void setKeyword(String keyword) {
        this.keyword = sanitizeInput(keyword);
    }

    public void setTargetUsername(String targetUsername) {
        this.targetUsername = sanitizeInput(targetUsername);
    }

    public void setRequestId(Long requestId) {
        this.requestId = requestId;
    }

    public void setAccept(Boolean accept) {
        this.accept = accept;
    }

    public void setSearchQuery(String searchQuery) {
        this.searchQuery = sanitizeInput(searchQuery);
    }

    // 输入净化方法（保留中文）
    private String sanitizeInput(String input) {
        if (input == null) return null;
        // 仅移除危险字符（<>"'），保留中文和其他安全字符
        return input.replaceAll("[<>\"'\\\\]", "");
    }
}
