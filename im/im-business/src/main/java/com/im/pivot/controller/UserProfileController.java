package com.im.pivot.controller;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.common.crypto.EncryptedApi;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.entity.User;
import com.im.pivot.service.NicknameService;
import com.im.pivot.storage.ObjectStorageService;
import com.im.pivot.storage.StorageKeys;
import com.im.pivot.util.Gender;
import com.im.pivot.util.NicknameRules;
import com.im.pivot.util.UserTitle;
import com.im.pivot.service.IpRegionService;
import com.im.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 用户个人信息控制器
 */
@RestController
@RequestMapping("/api/profile")
@RequiredArgsConstructor
public class UserProfileController {
    private final UserRepository userRepository;
    private final IpRegionService ipRegionService;
    private final ObjectStorageService storage;
    private final NicknameService nicknameService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 根据用户名获取用户个人信息
     */
    @GetMapping("/by-username")
    @EncryptedApi
    public R<Map<String, Object>> getProfileByUsername(
            @RequestParam String username,
            @RequestHeader("X-Username") String currentUser) {

        Optional<User> userOpt = userRepository.findByUsername(username);
        if (!userOpt.isPresent()) {
            return R.notFound("用户不存在");
        }

        User user = userOpt.get();
        Map<String, Object> profile = new HashMap<>();
        profile.put("id", user.getId());
        profile.put("username", user.getUsername());
        profile.put("nickname", user.getDisplayName());
        profile.put("avatar", user.getAvatar());
        profile.put("age", user.getAge());
        profile.put("region", user.getRegion());
        profile.put("bio", user.getBio());
        profile.put("joinDate", user.getJoinDate());
        profile.put("gender", user.getGender());
        profile.put("level", user.getLevel());
        profile.put("title", user.getTitle());
        profile.put("titleName", user.getTitle() != null ? user.getTitle().getDisplayName() : UserTitle.fromLevel(user.getLevel() == null ? 1 : user.getLevel()).getDisplayName());
        profile.put("titleColor", user.getTitle() != null ? user.getTitle().getColor() : UserTitle.fromLevel(user.getLevel() == null ? 1 : user.getLevel()).getColor());
        // IP 属地（最近登录时记录在 Redis）
        profile.put("ipRegion", ipRegionService.getByUsername(username));

        try {
            List<Map<String, String>> works = user.getWorks() != null ?
                    objectMapper.readValue(user.getWorks(), new TypeReference<List<Map<String, String>>>() {}) :
                    new ArrayList<>();
            profile.put("works", works);
        } catch (IOException e) {
            profile.put("works", new ArrayList<>());
        }

        return R.ok(profile);
    }

    /**
     * 获取当前用户个人信息
     */
    @GetMapping
    @EncryptedApi
    public R<Map<String, Object>> getProfile(@RequestHeader("X-Username") String username) {
        Optional<User> userOpt = userRepository.findByUsername(username);

        if (!userOpt.isPresent()) {
            return R.notFound("用户不存在");
        }

        User user = userOpt.get();
        Map<String, Object> profile = new HashMap<>();
        profile.put("id", user.getId());
        profile.put("username", user.getUsername());
        profile.put("nickname", user.getDisplayName());
        profile.put("avatar", user.getAvatar());
        profile.put("age", user.getAge());
        profile.put("region", user.getRegion());
        profile.put("bio", user.getBio());
        profile.put("joinDate", user.getJoinDate());
        profile.put("gender", user.getGender());
        profile.put("level", user.getLevel());
        profile.put("title", user.getTitle());
        profile.put("titleName", user.getTitle() != null ? user.getTitle().getDisplayName() : UserTitle.fromLevel(user.getLevel() == null ? 1 : user.getLevel()).getDisplayName());
        profile.put("titleColor", user.getTitle() != null ? user.getTitle().getColor() : UserTitle.fromLevel(user.getLevel() == null ? 1 : user.getLevel()).getColor());
        profile.put("phone", user.getPhone());
        profile.put("email", user.getEmail());
        // IP 属地（最近登录时记录在 Redis）
        profile.put("ipRegion", ipRegionService.getByUsername(username));

        try {
            List<Map<String, String>> works = user.getWorks() != null ?
                    objectMapper.readValue(user.getWorks(), new TypeReference<List<Map<String, String>>>() {}) :
                    new ArrayList<>();
            profile.put("works", works);
        } catch (IOException e) {
            profile.put("works", new ArrayList<>());
        }

        return R.ok(profile);
    }

    /**
     * 更新当前用户个人信息
     */
    @PostMapping("/update")
    @EncryptedApi
    public R<Map<String, Object>> updateProfile(
            @RequestHeader("X-Username") String username,
            @RequestBody Map<String, Object> updates) {

        Optional<User> userOpt = userRepository.findByUsername(username);

        if (!userOpt.isPresent()) {
            return R.notFound("用户不存在");
        }

        User user = userOpt.get();

        if (updates.containsKey("age")) {
            user.setAge(updates.get("age") != null ? Integer.parseInt(updates.get("age").toString()) : null);
        }
        if (updates.containsKey("region")) {
            user.setRegion((String) updates.get("region"));
        }
        if (updates.containsKey("bio")) {
            user.setBio((String) updates.get("bio"));
        }
        if (updates.containsKey("gender")) {
            try {
                user.setGender(Gender.valueOf(((String) updates.get("gender")).toUpperCase()));
            } catch (IllegalArgumentException e) {
                // 保持原性别不变
            }
        }
        // 昵称：可随时修改，最多 36 个字符、不限语言；账户号 username 不在此处开放修改
        if (updates.containsKey("nickname")) {
            try {
                user.setNickname(NicknameRules.normalize((String) updates.get("nickname")));
            } catch (IllegalArgumentException e) {
                return R.badRequest(e.getMessage());
            }
        }
        if (updates.containsKey("phone")) {
            String phone = (String) updates.get("phone");
            if (phone == null || phone.isEmpty() || isValidPhone(phone)) {
                user.setPhone(phone);
            }
        }
        if (updates.containsKey("email")) {
            String email = (String) updates.get("email");
            if (email != null && !email.isEmpty() && isValidEmail(email)) {
                Optional<User> existingUser = userRepository.findByEmail(email);
                if (existingUser.isPresent() && !existingUser.get().getUsername().equals(username)) {
                    return R.badRequest("该邮箱已被其他账号绑定");
                }
                user.setEmail(email);
            } else if (email == null || email.isEmpty()) {
                user.setEmail(email);
            }
        }

        userRepository.save(user);
        // 本节点立即生效，其他节点最多 NicknameService.TTL_SECONDS 秒后跟上
        nicknameService.invalidate(user.getUsername(), user.getId());

        return R.ok(Collections.singletonMap("message", "个人资料更新成功"));
    }

    /**
     * 修改用户昵称。
     *
     * <p>只改展示名，不触碰账户号：Redis 在线键、好友关系、历史消息归属都仍以账户号为准，
     * 因此「改名」不再引起消息错乱。</p>
     */
    @PostMapping("/nickname")
    @EncryptedApi
    public R<Map<String, Object>> updateNickname(
            @RequestHeader("X-Username") String username,
            @RequestBody Map<String, String> request) {

        Optional<User> userOpt = userRepository.findByUsername(username);
        if (!userOpt.isPresent()) {
            return R.notFound("用户不存在");
        }

        String nickname;
        try {
            nickname = NicknameRules.normalize(request.get("nickname"));
        } catch (IllegalArgumentException e) {
            return R.badRequest(e.getMessage());
        }

        User user = userOpt.get();
        user.setNickname(nickname);
        userRepository.save(user);
        nicknameService.invalidate(user.getUsername(), user.getId());
        nicknameService.put(user.getUsername(), nickname);

        Map<String, Object> response = new HashMap<>();
        response.put("message", "昵称修改成功");
        // 账户号保持不变，前端用它继续做所有接口的定位
        response.put("username", user.getUsername());
        response.put("nickname", nickname);
        return R.ok(response);
    }

    private boolean isValidPhone(String phone) {
        return phone.matches("^1[3-9]\\d{9}$");
    }

    private boolean isValidEmail(String email) {
        return email.matches("^[\\w-.]+@([\\w-]+\\.)+[\\w-]{2,4}$");
    }

    /**
     * 头像上传
     */
    @PostMapping("/avatar")
    public R<Map<String, Object>> uploadAvatar(
            @RequestHeader("X-Username") String username,
            @RequestParam("file") MultipartFile file) {

        Optional<User> userOpt = userRepository.findByUsername(username);

        if (!userOpt.isPresent()) {
            return R.notFound("用户不存在");
        }

        try {
            String fileName = UUID.randomUUID().toString()
                    + "_" + StorageKeys.safeName(file.getOriginalFilename());
            storage.put(fileName, file);

            User user = userOpt.get();
            user.setAvatar(fileName);
            userRepository.save(user);

            Map<String, Object> response = new HashMap<>();
            response.put("message", "头像上传成功");
            response.put("avatar", fileName);
            return R.ok(response);

        } catch (IOException e) {
            return R.error("头像上传失败: " + e.getMessage());
        }
    }

    /**
     * 作品上传
     */
    @PostMapping("/works")
    public R<Map<String, Object>> uploadWork(
            @RequestHeader("X-Username") String username,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "description", required = false) String description) {

        Optional<User> userOpt = userRepository.findByUsername(username);

        if (!userOpt.isPresent()) {
            return R.notFound("用户不存在");
        }

        try {
            String fileName = "work_" + UUID.randomUUID().toString()
                    + "_" + StorageKeys.safeName(file.getOriginalFilename());
            storage.put(fileName, file);

            User user = userOpt.get();
            List<Map<String, String>> works = user.getWorks() != null ?
                    objectMapper.readValue(user.getWorks(), new TypeReference<List<Map<String, String>>>() {}) :
                    new ArrayList<>();

            Map<String, String> newWork = new HashMap<>();
            newWork.put("path", fileName);
            newWork.put("description", description != null ? description : "");
            newWork.put("uploadTime", LocalDateTime.now().toString());
            newWork.put("id", UUID.randomUUID().toString());

            works.add(newWork);
            user.setWorks(objectMapper.writeValueAsString(works));
            userRepository.save(user);

            Map<String, Object> response = new HashMap<>();
            response.put("message", "作品上传成功");
            response.put("work", newWork);
            return R.ok(response);

        } catch (IOException e) {
            return R.error("作品上传失败: " + e.getMessage());
        }
    }

    /**
     * 删除作品
     */
    @PostMapping("/works/{workId}")
    @EncryptedApi
    public R<Map<String, Object>> deleteWork(
            @RequestHeader("X-Username") String username,
            @PathVariable String workId) {

        Optional<User> userOpt = userRepository.findByUsername(username);

        if (!userOpt.isPresent()) {
            return R.notFound("用户不存在");
        }

        try {
            User user = userOpt.get();
            if (user.getWorks() == null) {
                return R.badRequest("没有可删除的作品");
            }

            List<Map<String, String>> works = objectMapper.readValue(
                    user.getWorks(), new TypeReference<List<Map<String, String>>>() {});

            Optional<Map<String, String>> workToDelete = works.stream()
                    .filter(work -> workId.equals(work.get("id")))
                    .findFirst();

            if (!workToDelete.isPresent()) {
                return R.badRequest("未找到指定作品");
            }

            String fileName = workToDelete.get().get("path");
            try {
                storage.delete(StorageKeys.toKey(fileName));
            } catch (IOException e) {
                System.err.println("删除文件失败: " + fileName + ", 错误: " + e.getMessage());
            }

            works.removeIf(work -> workId.equals(work.get("id")));

            user.setWorks(objectMapper.writeValueAsString(works));
            userRepository.save(user);

            return R.ok(Collections.singletonMap("message", "作品删除成功"));

        } catch (IOException e) {
            return R.error("删除作品失败: " + e.getMessage());
        }
    }

    /**
     * 获取所有作品
     */
    @GetMapping("/works")
    @EncryptedApi
    public R<List<Map<String, String>>> getAllWorks(
            @RequestHeader("X-Username") String username) {

        Optional<User> userOpt = userRepository.findByUsername(username);

        if (!userOpt.isPresent()) {
            return R.notFound("用户不存在");
        }

        try {
            User user = userOpt.get();
            List<Map<String, String>> works = user.getWorks() != null ?
                    objectMapper.readValue(user.getWorks(), new TypeReference<List<Map<String, String>>>() {}) :
                    new ArrayList<>();

            return R.ok(works);

        } catch (IOException e) {
            return R.error("获取作品失败");
        }
    }
}