package com.im.pivot.service;

import com.im.common.result.PageResult;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;

/**
 * 群聊服务：群资料、成员、加入申请、群头像。
 */
public interface GroupService {
    /**
     * 获取用户加入的所有群聊（分页）
     */
    PageResult<Map<String, Object>> getMyGroups(String username, int page, int size, String keyword);

    /**
     * 获取用户管理的群聊（分页，参数同 {@link #getMyGroups}）
     */
    PageResult<Map<String, Object>> getManagedGroups(String username, int page, int size, String keyword);

    /**
     * 创建群聊
     */
    Map<String, Object> createGroup(String username, Map<String, Object> request);

    /**
     * 群头像上传：仅群主可操作。
     * 落库的是对象存储相对 key（group-avatars/xxx.png），对外访问统一走 /uploads/group-avatars/xxx.png。
     */
    Map<String, Object> uploadGroupAvatar(String username, Long groupId, MultipartFile file);

    /**
     * 更新群信息（目前开放群聊介绍，即 ql 表原有的 description 字段，仅群主可改）。
     */
    Map<String, Object> updateGroupInfo(String username, Long groupId, Map<String, Object> request);

    /**
     * 搜索群聊
     */
    PageResult<Map<String, Object>> searchGroups(String query, int page, int size);

    /**
     * 申请加入群聊
     */
    Map<String, Object> requestJoinGroup(String username, Long groupId);

    /**
     * 获取我的申请列表
     */
    List<Map<String, Object>> getMyRequests(String username);

    /**
     * 获取待处理的申请列表（我管理的群聊）
     */
    List<Map<String, Object>> getPendingRequests(String username);

    /**
     * 处理加入申请
     */
    Map<String, Object> handleJoinRequest(String username, Map<String, Object> request);

    /**
     * 取消加入申请
     */
    Map<String, Object> cancelJoinRequest(String username, Long requestId);

    /**
     * 获取群成员（分页）。
     *
     * <p>成员存在 ql.members 这个逗号分隔的字符串里，大群一次全量返回会把
     * 整串用户名 + 前端随之而来的 N 次头像请求全部打在打开弹窗这一瞬间，
     * 所以这里在内存里排好序后做窗口切片，只吐当前页。</p>
     */
    PageResult<Map<String, Object>> getGroupMembers(String username, Long groupId,
                                                          int page, int size, String keyword);

    /**
     * 踢出群成员
     */
    Map<String, Object> kickMember(String username, Long groupId, String targetUsername);

    /**
     * 退出群聊
     */
    Map<String, Object> leaveGroup(String username, Long groupId);
}
