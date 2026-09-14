package com.im.pivot.dto;

import lombok.Data;

/**
 * 用户推荐请求 DTO
 * seed 首次请求不传（服务端生成返回），后续翻页请求回传相同 seed
 */
@Data
public class RecommendUsersRequest {
    private int page;
    private String currentUsername;
    private Long seed;
}