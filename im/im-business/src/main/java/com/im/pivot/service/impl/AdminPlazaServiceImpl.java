package com.im.pivot.service.impl;

import com.im.common.result.PageResult;
import com.im.pivot.entity.PlazaComment;
import com.im.pivot.entity.PlazaPost;
import com.im.pivot.entity.User;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.handler.GlobalExceptionHandler.NotFoundException;
import com.im.pivot.repository.PlazaCommentRepository;
import com.im.pivot.repository.PlazaPostRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.AdminPlazaService;
import com.im.pivot.storage.ObjectStorageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 管理端广场管理服务：全可见性帖子分页、详情、留言查看、删帖。
 * <p>管理员不受可见性与作者本人限制；删除级联留言并清理对象存储。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminPlazaServiceImpl implements AdminPlazaService {

    private final PlazaPostRepository plazaPostRepository;
    private final PlazaCommentRepository plazaCommentRepository;
    private final UserRepository userRepository;
    private final ObjectStorageService storage;

    /** 管理端每页最大条数 */
    private static final int MAX_PAGE_SIZE = 100;
    private static final String DEFAULT_AVATAR = "default_avatar.png";

    @Override
    public PageResult<Map<String, Object>> listPostsForAdmin(String operator, int page, int size,
                                                             Integer visibility, String keyword) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        String safeKeyword = keyword == null || keyword.trim().isEmpty() ? null : keyword.trim();

        PageRequest pageable = PageRequest.of(safePage - 1, safeSize,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        Page<PlazaPost> postPage = plazaPostRepository.findAllForAdmin(visibility, safeKeyword, pageable);

        Map<String, User> userMap = loadUsers(postPage.getContent().stream()
                .map(PlazaPost::getUsername).collect(Collectors.toList()));
        List<Map<String, Object>> records = postPage.getContent().stream()
                .map(post -> toPostVo(post, userMap.get(post.getUsername())))
                .collect(Collectors.toList());

        return new PageResult<>(records, postPage.getTotalElements(), safePage, safeSize, postPage.getTotalPages());
    }

    @Override
    public Map<String, Object> getPostForAdmin(String operator, Long postId) {
        PlazaPost post = requirePost(postId);
        User author = userRepository.findByUsername(post.getUsername()).orElse(null);
        Map<String, Object> vo = toPostVo(post, author);
        // 图片/语音的对象访问地址，供管理端预览
        vo.put("imageUrls", parseImages(post.getImages()).stream()
                .map(this::toObjectUrl).collect(Collectors.toList()));
        vo.put("voiceUrl", post.getVoice() == null || post.getVoice().isBlank()
                ? null : toObjectUrl(post.getVoice()));
        return vo;
    }

    @Override
    public PageResult<Map<String, Object>> listCommentsForAdmin(String operator, Long postId, int page, int size) {
        requirePost(postId);
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        PageRequest pageable = PageRequest.of(safePage - 1, safeSize,
                Sort.by(Sort.Order.asc("createdAt"), Sort.Order.asc("id")));
        Page<PlazaComment> commentPage = plazaCommentRepository.findByPostId(postId, pageable);

        Map<String, User> userMap = loadUsers(commentPage.getContent().stream()
                .map(PlazaComment::getUsername).collect(Collectors.toList()));
        List<Map<String, Object>> records = commentPage.getContent().stream()
                .map(c -> toCommentVo(c, userMap.get(c.getUsername())))
                .collect(Collectors.toList());

        return new PageResult<>(records, commentPage.getTotalElements(), safePage, safeSize,
                commentPage.getTotalPages());
    }

    @Override
    @Transactional
    public Map<String, Object> deletePostForAdmin(String operator, Long postId) {
        PlazaPost post = requirePost(postId);

        // 先删留言再删帖子，避免孤儿数据
        int removedComments = plazaCommentRepository.deleteByPostId(post.getId());
        plazaPostRepository.delete(post);
        cleanupKeys(parseImages(post.getImages()), post.getVoice());

        log.info("[广场管理] 管理员 {} 删除帖子 {}（作者 {}），级联删除留言 {} 条",
                operator, post.getId(), post.getUsername(), removedComments);

        Map<String, Object> data = new LinkedHashMap<>(4);
        data.put("message", "删除成功");
        data.put("removedComments", removedComments);
        return data;
    }

    /** ==================== 内部辅助 ==================== */

    private PlazaPost requirePost(Long postId) {
        if (postId == null) {
            throw new BusinessException("缺少帖子ID");
        }
        return plazaPostRepository.findById(postId)
                .orElseThrow(() -> new NotFoundException("帖子不存在或已删除"));
    }

    /** 视图：昵称/头像优先取最新资料，缺失回落发布时快照（与用户端 toPostVo 一致） */
    private Map<String, Object> toPostVo(PlazaPost post, User author) {
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("id", post.getId());
        vo.put("username", post.getUsername());
        vo.put("nickname", displayName(author, post.getNickname(), post.getUsername()));
        vo.put("avatar", displayAvatar(author, post.getAvatar()));
        vo.put("content", post.getContent());
        vo.put("images", parseImages(post.getImages()));
        vo.put("voice", post.getVoice());
        vo.put("voiceDuration", post.getVoiceDuration() == null ? 0 : post.getVoiceDuration());
        vo.put("visibility", post.getVisibility());
        vo.put("ipRegion", post.getIpRegion());
        vo.put("commentCount", post.getCommentCount() == null ? 0 : post.getCommentCount());
        vo.put("createdAt", post.getCreatedAt() != null ? post.getCreatedAt().toString() : null);
        vo.put("updatedAt", post.getUpdatedAt() != null ? post.getUpdatedAt().toString() : null);
        return vo;
    }

    private Map<String, Object> toCommentVo(PlazaComment c, User author) {
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("id", c.getId());
        vo.put("postId", c.getPostId());
        vo.put("username", c.getUsername());
        vo.put("nickname", displayName(author, c.getNickname(), c.getUsername()));
        vo.put("avatar", displayAvatar(author, c.getAvatar()));
        vo.put("content", c.getContent());
        vo.put("ipRegion", c.getIpRegion());
        vo.put("createdAt", c.getCreatedAt() != null ? c.getCreatedAt().toString() : null);
        return vo;
    }

    private String displayName(User user, String snapshot, String username) {
        String name = user != null ? user.getDisplayName() : snapshot;
        return name == null || name.isBlank() ? username : name;
    }

    private String displayAvatar(User user, String snapshot) {
        String avatar = user != null && user.getAvatar() != null && !user.getAvatar().isBlank()
                ? user.getAvatar() : snapshot;
        return avatar == null || avatar.isBlank() ? DEFAULT_AVATAR : avatar;
    }

    private Map<String, User> loadUsers(List<String> usernames) {
        List<String> distinct = usernames.stream()
                .filter(Objects::nonNull).distinct().collect(Collectors.toList());
        if (distinct.isEmpty()) {
            return Collections.emptyMap();
        }
        return userRepository.findByUsernameIn(distinct).stream()
                .collect(Collectors.toMap(User::getUsername, u -> u, (a, b) -> a));
    }

    private List<String> parseImages(String images) {
        if (images == null || images.isBlank()) {
            return new ArrayList<>();
        }
        return Arrays.stream(images.split(","))
                .map(String::trim).filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
    }

    /** 对象 key → 对外访问地址（与用户端 fileUrl 的 /uploads/ 规则一致） */
    private String toObjectUrl(String key) {
        if (key == null || key.isBlank()) return null;
        return key.startsWith("http") ? key : "/uploads/" + key;
    }

    /** 批量清理对象存储文件（失败不影响业务结果） */
    private void cleanupKeys(List<String> keys, String voiceKey) {
        List<String> targets = new ArrayList<>(keys);
        if (voiceKey != null && !voiceKey.isBlank()) {
            targets.add(voiceKey);
        }
        for (String key : targets) {
            try {
                storage.delete(key);
            } catch (Exception e) {
                log.warn("[广场管理] 清理对象存储文件失败 {}: {}", key, e.getMessage());
            }
        }
    }
}
