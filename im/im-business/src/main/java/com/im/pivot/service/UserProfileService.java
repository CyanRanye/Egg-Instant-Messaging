package com.im.pivot.service;

import org.springframework.web.multipart.MultipartFile;
import java.util.*;

/**
 * 个人资料服务：资料查询、资料更新、昵称、头像与作品。
 */
public interface UserProfileService {
    /**
     * 根据用户名获取用户个人信息
     */
    Map<String, Object> getProfileByUsername(String username);

    /**
     * 获取当前用户个人信息（额外带手机号与邮箱）
     */
    Map<String, Object> getProfile(String username);

    /**
     * 更新当前用户个人信息
     */
    Map<String, Object> updateProfile(String username, Map<String, Object> updates);

    /**
     * 修改用户昵称。
     *
     * <p>只改展示名，不触碰账户号：Redis 在线键、好友关系、历史消息归属都仍以账户号为准。</p>
     */
    Map<String, Object> updateNickname(String username, Map<String, String> request);

    /**
     * 头像上传
     */
    Map<String, Object> uploadAvatar(String username, MultipartFile file);

    /**
     * 作品上传
     */
    Map<String, Object> uploadWork(String username, MultipartFile file, String description);

    /**
     * 删除作品
     */
    Map<String, Object> deleteWork(String username, String workId);

    /**
     * 获取所有作品
     */
    List<Map<String, String>> getAllWorks(String username);
}
