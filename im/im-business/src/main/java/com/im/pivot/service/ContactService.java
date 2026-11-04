package com.im.pivot.service;

import com.im.common.result.PageResult;
import com.im.pivot.dto.ContactRequest;
import java.util.*;

/**
 * 联系人服务：好友列表、好友申请、搜索、拉黑/解除拉黑。
 */
public interface ContactService {
    /**
     * 获取联系人列表（分页）
     *
     * 请求体 { page?, size?, keyword? }，三项都可省略：
     * 省略时不传 body 也可（RemoteControl 等调用方直接 POST 无 body）。
     *
     * 分页落在 user_contact 表上并按主键排序，保证翻页顺序稳定；
     * 命中当前页的姓名只在本页内回查 user 表，避免一次拉全量用户行。
     */
    PageResult<Map<String, Object>> getContactList(String username, ContactRequest request);

    /**
     * 获取好友请求列表
     */
    List<Map<String, Object>> getFriendRequestList(String username);

    /**
     * 发送好友请求(黑名单检测)
     */
    String sendFriendRequest(String fromUsername, ContactRequest request);

    /**
     * 处理好友请求
     */
    Map<String, Object> handleFriendRequest(String username, ContactRequest request);

    /**
     * 删除联系人
     */
    String deleteContact(String username, ContactRequest request);

    /**
     * 搜索用户
     *
     * 语义：按账户号或昵称模糊搜索全部用户，包含已是好友的人。
     * 是否可添加由响应里的标记交给前端判断（已好友/已申请/待你确认），
     * 后端不把他们从结果里剔除——搜一个人却搜不到，比看到「已是好友」更让人困惑。
     */
    PageResult<Map<String, Object>> searchUsers(String currentUser, ContactRequest request);

    /**
     * 拉黑用户
     */
    String blockUser(String currentUser, ContactRequest request);

    /**
     * 解除拉黑
     */
    String unblockUser(String currentUser, ContactRequest request);

    /**
     * 获取黑名单列表
     */
    List<Map<String, Object>> getBlacklist(String currentUser);
}
