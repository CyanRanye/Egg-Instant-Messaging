package com.im.pivot.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 语音房成员公开信息。
 *
 * <p>实名化改造后随 JOIN_SUCCESS / USER_JOIN / USER_LEAVE / MEMBERS_UPDATE 一起下发，
 * 前端据此渲染头像、昵称与 IP，不需要为每个成员单独拉资料接口。
 * 账户号 username 是唯一身份，来自 JWT 握手属性，不接受客户端自带。</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MemberInfo {
    /** 账户号（JWT 身份） */
    private String username;
    /** 展示昵称 */
    private String nickname;
    /** 头像文件名，前端拼 /uploads/ 前缀 */
    private String avatar;
    /** IP 属地（省级），仅此一项可对外展示，禁止下发原始 IP */
    private String ipRegion;
    /** 是否房主 */
    private boolean owner;
}
