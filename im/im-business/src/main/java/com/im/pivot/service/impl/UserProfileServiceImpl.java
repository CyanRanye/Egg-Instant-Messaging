package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.entity.User;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.handler.GlobalExceptionHandler.NotFoundException;
import com.im.pivot.handler.GlobalExceptionHandler.ServerErrorException;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.storage.ObjectStorageService;
import com.im.pivot.storage.StorageKeys;
import com.im.pivot.util.Gender;
import com.im.pivot.util.NicknameRules;
import com.im.pivot.util.UserTitle;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 个人资料服务：资料查询、资料更新、昵称、头像与作品。
 */
@Service
@RequiredArgsConstructor
public class UserProfileServiceImpl implements UserProfileService {
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final UserRepository userRepository;
    private final IpRegionService ipRegionService;
    private final ObjectStorageService storage;
    private final NicknameService nicknameService;

    /** 根据用户名获取用户个人信息。 */
    @Override
    public Map<String, Object> getProfileByUsername(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new NotFoundException("用户不存在"));
        Map<String, Object> profile = baseProfile(user);
        // 与 Web 端查看他人资料的数据源 /users/search/{username} 保持一致：
        // 详细资料卡要展示手机号与邮箱（后者可能为空，前端按空值隐藏）
        profile.put("phone", user.getPhone());
        profile.put("email", user.getEmail());
        return profile;
    }

    /** 获取当前用户个人信息（额外带手机号与邮箱）。 */
    @Override
    public Map<String, Object> getProfile(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new NotFoundException("用户不存在"));

        Map<String, Object> profile = baseProfile(user);
        profile.put("phone", user.getPhone());
        profile.put("email", user.getEmail());
        return profile;
    }

    /** 更新当前用户个人信息。 */
    @Override
    public Map<String, Object> updateProfile(String username, Map<String, Object> updates) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new NotFoundException("用户不存在"));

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
                /**
                 * 保持原性别不变
                 */
            }
        }
        /**
         * 昵称：可随时修改，最多 36 个字符、不限语言；账户号 username 不在此处开放修改
         */
        if (updates.containsKey("nickname")) {
            try {
                user.setNickname(NicknameRules.normalize((String) updates.get("nickname")));
            } catch (IllegalArgumentException e) {
                throw new BusinessException(e.getMessage());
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
                // email 字段在库里是非唯一索引（idx_email），存量数据存在多个账号共用
                // 同一邮箱的情况；findByEmail 返回 Optional 在命中重复数据时会抛
                // "Query did not return a unique result: 2 results were returned"。
                //
                // 这里只拦「当前账号原本没在用、却被别的账号占用」的情况：
                // 用户把自己已有的邮箱原样再提交一次（含存量重复数据）应当允许保存，
                // 否则 Profile 页每次点保存都会 500。
                boolean usedBySelf = email.equals(user.getEmail());
                if (!usedBySelf && userRepository.existsByEmailAndUsernameNot(email, username)) {
                    throw new BusinessException("该邮箱已被其他账号绑定");
                }
                user.setEmail(email);
            } else if (email == null || email.isEmpty()) {
                user.setEmail(email);
            }
        }

        userRepository.save(user);
        /**
         * 本节点立即生效，其他节点最多 NicknameService.TTL_SECONDS 秒后跟上
         */
        nicknameService.invalidate(user.getUsername(), user.getId());

        return Collections.singletonMap("message", "个人资料更新成功");
    }

    /** 修改用户昵称。 */
    @Override
    public Map<String, Object> updateNickname(String username, Map<String, String> request) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new NotFoundException("用户不存在"));

        String nickname;
        try {
            nickname = NicknameRules.normalize(request.get("nickname"));
        } catch (IllegalArgumentException e) {
            throw new BusinessException(e.getMessage());
        }

        user.setNickname(nickname);
        userRepository.save(user);
        nicknameService.invalidate(user.getUsername(), user.getId());
        nicknameService.put(user.getUsername(), nickname);

        Map<String, Object> response = new HashMap<>();
        response.put("message", "昵称修改成功");
        /**
         * 账户号保持不变，前端用它继续做所有接口的定位
         */
        response.put("username", user.getUsername());
        response.put("nickname", nickname);
        return response;
    }

    /** 头像上传。 */
    @Override
    public Map<String, Object> uploadAvatar(String username, MultipartFile file) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new NotFoundException("用户不存在"));

        try {
            String fileName = UUID.randomUUID().toString()
                    + "_" + StorageKeys.safeName(file.getOriginalFilename());
            storage.put(fileName, file);

            user.setAvatar(fileName);
            userRepository.save(user);

            Map<String, Object> response = new HashMap<>();
            response.put("message", "头像上传成功");
            response.put("avatar", fileName);
            return response;

        } catch (IOException e) {
            throw new ServerErrorException("头像上传失败: " + e.getMessage(), e);
        }
    }

    /** 作品上传。 */
    @Override
    public Map<String, Object> uploadWork(String username, MultipartFile file, String description) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new NotFoundException("用户不存在"));

        try {
            String fileName = "work_" + UUID.randomUUID().toString()
                    + "_" + StorageKeys.safeName(file.getOriginalFilename());
            storage.put(fileName, file);

            List<Map<String, String>> works = readWorks(user);

            Map<String, String> newWork = new HashMap<>();
            newWork.put("path", fileName);
            newWork.put("description", description != null ? description : "");
            newWork.put("uploadTime", LocalDateTime.now().toString());
            newWork.put("id", UUID.randomUUID().toString());

            works.add(newWork);
            user.setWorks(OBJECT_MAPPER.writeValueAsString(works));
            userRepository.save(user);

            Map<String, Object> response = new HashMap<>();
            response.put("message", "作品上传成功");
            response.put("work", newWork);
            return response;

        } catch (IOException e) {
            throw new ServerErrorException("作品上传失败: " + e.getMessage(), e);
        }
    }

    /** 删除作品。 */
    @Override
    public Map<String, Object> deleteWork(String username, String workId) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new NotFoundException("用户不存在"));

        try {
            if (user.getWorks() == null) {
                throw new BusinessException("没有可删除的作品");
            }

            List<Map<String, String>> works = readWorks(user);

            Optional<Map<String, String>> workToDelete = works.stream()
                    .filter(work -> workId.equals(work.get("id")))
                    .findFirst();

            if (!workToDelete.isPresent()) {
                throw new BusinessException("未找到指定作品");
            }

            String fileName = workToDelete.get().get("path");
            try {
                storage.delete(StorageKeys.toKey(fileName));
            } catch (IOException e) {
                System.err.println("删除文件失败: " + fileName + ", 错误: " + e.getMessage());
            }

            works.removeIf(work -> workId.equals(work.get("id")));

            user.setWorks(OBJECT_MAPPER.writeValueAsString(works));
            userRepository.save(user);

            return Collections.singletonMap("message", "作品删除成功");

        } catch (IOException e) {
            throw new ServerErrorException("删除作品失败: " + e.getMessage(), e);
        }
    }

    /** 获取所有作品。 */
    @Override
    public List<Map<String, String>> getAllWorks(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new NotFoundException("用户不存在"));

        try {
            return readWorks(user);
        } catch (IOException e) {
            throw new ServerErrorException("获取作品失败", e);
        }
    }

    /** 作品 JSON → 列表；存量脏数据按空列表兜底 */
    private List<Map<String, String>> readWorks(User user) throws IOException {
        return user.getWorks() != null
                ? OBJECT_MAPPER.readValue(user.getWorks(), new TypeReference<List<Map<String, String>>>() {})
                : new ArrayList<>();
    }

    /** 资料公共字段：昵称、头像、头衔、IP 属地与作品 */
    private Map<String, Object> baseProfile(User user) {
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
        profile.put("titleName", user.getTitle() != null ? user.getTitle().getDisplayName()
                : UserTitle.fromLevel(user.getLevel() == null ? 1 : user.getLevel()).getDisplayName());
        profile.put("titleColor", user.getTitle() != null ? user.getTitle().getColor()
                : UserTitle.fromLevel(user.getLevel() == null ? 1 : user.getLevel()).getColor());
        /**
         * IP 属地（最近登录时记录在 Redis）
         */
        profile.put("ipRegion", ipRegionService.getByUsername(user.getUsername()));

        try {
            profile.put("works", readWorks(user));
        } catch (IOException e) {
            profile.put("works", new ArrayList<>());
        }
        return profile;
    }

    /**
     * 校验手机号格式
     */
    private boolean isValidPhone(String phone) {
        return phone.matches("^1[3-9]\\d{9}$");
    }

    /**
     * 校验邮箱格式
     */
    private boolean isValidEmail(String email) {
        return email.matches("^[\\w-.]+@([\\w-]+\\.)+[\\w-]{2,4}$");
    }
}
