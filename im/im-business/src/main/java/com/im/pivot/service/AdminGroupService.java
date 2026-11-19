package com.im.pivot.service;

import com.im.common.result.PageResult;
import java.util.Map;

/**
 * 管理端群聊管理服务
 */
public interface AdminGroupService {

    /**
     * 管理端：全平台群聊分页列表（群名/群主模糊搜索），附机器人开关与成员数。
     */
    PageResult<Map<String, Object>> listGroupsForAdmin(String operator, int page, int size, String keyword);

    /**
     * 管理端：单个群聊详情（群名、群主、人数、是否开启机器人、创建时间、介绍）。
     */
    Map<String, Object> getGroupDetailForAdmin(String operator, Long groupId);

    /**
     * 管理端：分页查看某群全部聊天消息（纯查库，不接入 WSS）。
     */
    PageResult<Map<String, Object>> listGroupMessagesForAdmin(String operator, Long groupId, int page, int size);

    /**
     * 管理端：删除某群的一条消息。
     */
    void deleteGroupMessageForAdmin(String operator, Long groupId, Long messageId);

    /**
     * 管理端：清空某群的全部消息（分批删除，每批 500 条，直到删完）。
     *
     * @return 实际删除的消息总数
     */
    long clearGroupMessagesForAdmin(String operator, Long groupId);

    /**
     * 管理端：强制解散群聊。
     * <p>无论是否保留消息，都会删除全部成员关系、群主关系（群行本身）、
     * 入群申请与机器人绑定。keepMessages=false 时分批删除全部群消息（每批 500 条）。</p>
     *
     * @param keepMessages true=保留群聊消息；false=分批删除全部消息
     * @return 结果说明（含删除的消息数）
     */
    Map<String, Object> disbandGroupForAdmin(String operator, Long groupId, boolean keepMessages);
}
