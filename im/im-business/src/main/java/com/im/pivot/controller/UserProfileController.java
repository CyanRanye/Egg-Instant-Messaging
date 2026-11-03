package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.R;
import com.im.pivot.service.UserProfileService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

/**
 * 用户个人信息控制器
 */
@RestController
@RequestMapping("/api/profile")
@RequiredArgsConstructor
public class UserProfileController {
    private final UserProfileService userProfileService;

    /**
     * 根据用户名获取用户个人信息
     */
    @GetMapping("/by-username")
    @EncryptedApi
    public R<Map<String, Object>> getProfileByUsername(
            @RequestParam String username,
            @RequestHeader("X-Username") String currentUser) {
        return R.ok(userProfileService.getProfileByUsername(username));
    }

    /**
     * 获取当前用户个人信息
     */
    @GetMapping
    @EncryptedApi
    public R<Map<String, Object>> getProfile(@RequestHeader("X-Username") String username) {
        return R.ok(userProfileService.getProfile(username));
    }

    /**
     * 修改当前用户个人信息
     */
    @PostMapping("/update")
    @EncryptedApi
    public R<Map<String, Object>> updateProfile(
            @RequestHeader("X-Username") String username,
            @RequestBody Map<String, Object> updates) {
        return R.ok(userProfileService.updateProfile(username, updates));
    }

    /**
     * 修改用户昵称。
     */
    @PostMapping("/nickname")
    @EncryptedApi
    public R<Map<String, Object>> updateNickname(
            @RequestHeader("X-Username") String username,
            @RequestBody Map<String, String> request) {
        return R.ok(userProfileService.updateNickname(username, request));
    }

    /**
     * 头像上传
     */
    @PostMapping("/avatar")
    public R<Map<String, Object>> uploadAvatar(
            @RequestHeader("X-Username") String username,
            @RequestParam("file") MultipartFile file) {
        return R.ok(userProfileService.uploadAvatar(username, file));
    }

    /**
     * 作品上传
     */
    @PostMapping("/works")
    public R<Map<String, Object>> uploadWork(
            @RequestHeader("X-Username") String username,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "description", required = false) String description) {
        return R.ok(userProfileService.uploadWork(username, file, description));
    }

    /**
     * 删除作品
     */
    @PostMapping("/works/{workId}")
    @EncryptedApi
    public R<Map<String, Object>> deleteWork(
            @RequestHeader("X-Username") String username,
            @PathVariable String workId) {
        return R.ok(userProfileService.deleteWork(username, workId));
    }

    /**
     * 获取所有作品
     */
    @GetMapping("/works")
    @EncryptedApi
    public R<List<Map<String, String>>> getAllWorks(@RequestHeader("X-Username") String username) {
        return R.ok(userProfileService.getAllWorks(username));
    }
}
