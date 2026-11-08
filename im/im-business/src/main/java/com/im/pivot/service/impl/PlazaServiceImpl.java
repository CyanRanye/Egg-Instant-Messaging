package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.im.common.result.PageResult;
import com.im.pivot.dto.PlazaDTO;
import com.im.pivot.entity.PlazaComment;
import com.im.pivot.entity.PlazaPost;
import com.im.pivot.entity.User;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.handler.GlobalExceptionHandler.ForbiddenException;
import com.im.pivot.handler.GlobalExceptionHandler.NotFoundException;
import com.im.pivot.repository.PlazaCommentRepository;
import com.im.pivot.repository.PlazaPostRepository;
import com.im.pivot.repository.UserContactRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.storage.ObjectStorageService;
import com.im.pivot.storage.StorageKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 广场服务
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PlazaServiceImpl implements PlazaService {

    /** 图片/语音对象 key 前缀，对外地址为 /uploads/post/xxx */
    private static final String POST_KEY_PREFIX = "post/";

    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 50;
    private static final int MAX_IMAGES = 9;
    private static final int MAX_CONTENT_LENGTH = 5000;
    private static final int MAX_COMMENT_LENGTH = 1000;
    private static final long MAX_IMAGE_BYTES = 5L * 1024 * 1024;
    private static final long MAX_VOICE_BYTES = 10L * 1024 * 1024;
    private static final String DEFAULT_AVATAR = "default_avatar.png";

    private final UserRepository userRepository;
    private final UserContactRepository userContactRepository;
    private final PlazaPostRepository plazaPostRepository;
    private final PlazaCommentRepository plazaCommentRepository;
    private final SensitiveWordService sensitiveWordService;
    private final IpRegionService ipRegionService;
    private final ObjectStorageService storage;

    /**
     * ==================== 帖子 ====================
     */

    /** 帖子分页列表。 */
    @Override
    public PageResult<Map<String, Object>> listPosts(String viewer, PlazaDTO.PostsQuery query) {
        if (!userRepository.existsByUsername(viewer)) {
            throw new NotFoundException("用户不存在");
        }

        String scope = query == null || query.scope() == null ? "square" : query.scope().trim().toLowerCase();
        String keyword = query == null ? null : query.keyword();
        int page = normalizePage(query == null ? null : query.page());
        int size = normalizeSize(query == null ? null : query.size());
        /**
         * kw 为 null 表示「无关键字」：走不走 LIKE 的独立查询（可走索引），
         * 避免 LIKE '%%' 恒真却依然全表扫描 + count 全表扫描
         */
        String kw = toLikePattern(keyword);
        /**
         * 时间倒序 + id 倒序兜底：同一秒发的帖也能稳定翻页
         */
        PageRequest pageable = PageRequest.of(page - 1, size,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));

        Page<PlazaPost> postPage;
        switch (scope) {
            case "mine" -> postPage = kw == null
                    ? plazaPostRepository.findPostsByAuthorWithoutKeyword(viewer, allVisibilities(), pageable)
                    : plazaPostRepository.searchPostsByAuthor(viewer, allVisibilities(), kw, pageable);
            case "friends" -> {
                String target = query == null ? null : trimToNull(query.targetUsername());
                if (target == null) {
                    /**
                     * 不指定好友＝好友聚合时间线：所有好友的公开 + 仅限好友帖子按发布时间倒序
                     */
                    postPage = kw == null
                            ? plazaPostRepository.findFriendFeedWithoutKeyword(viewer, friendVisibilities(), pageable)
                            : plazaPostRepository.searchFriendFeed(viewer, friendVisibilities(), kw, pageable);
                } else {
                    if (!target.equals(viewer)
                            && !userContactRepository.existsByUsernameAndContactUsername(viewer, target)) {
                        throw new ForbiddenException("只能查看好友的帖子");
                    }
                    postPage = kw == null
                            ? plazaPostRepository.findPostsByAuthorWithoutKeyword(target, friendVisibilities(), pageable)
                            : plazaPostRepository.searchPostsByAuthor(target, friendVisibilities(), kw, pageable);
                }
            }
            default -> postPage = kw == null
                    ? plazaPostRepository.findPublicPostsWithoutKeyword(pageable)
                    : plazaPostRepository.searchPublicPosts(kw, pageable);
        }

        Map<String, User> userMap = loadUsers(postPage.getContent().stream()
                .map(PlazaPost::getUsername).collect(Collectors.toList()));

        List<Map<String, Object>> records = postPage.getContent().stream()
                .map(post -> toPostVo(post, userMap.get(post.getUsername()), viewer))
                .collect(Collectors.toList());

        return new PageResult<>(records, postPage.getTotalElements(), page, size, postPage.getTotalPages());
    }

    /** 帖子详情（可见性校验与列表一致）。 */
    @Override
    public Map<String, Object> getPost(String viewer, Long postId) {
        PlazaPost post = requirePost(postId);
        if (!canView(post, viewer)) {
            throw new ForbiddenException("无权查看该帖子");
        }
        return toPostVo(post, userRepository.findByUsername(post.getUsername()).orElse(null), viewer);
    }

    /** 发布帖子。 */
    @Override
    public Map<String, Object> publishPost(String username,
                                           String content,
                                           Integer visibility,
                                           Integer voiceDuration,
                                           MultipartFile[] images,
                                           MultipartFile voice,
                                           String clientIp) {
        User user = requireUser(username);

        String text = content == null ? "" : content.trim();
        if (text.length() > MAX_CONTENT_LENGTH) {
            throw new BusinessException("正文不能超过" + MAX_CONTENT_LENGTH + "个字符");
        }

        boolean hasImages = images != null && images.length > 0;
        boolean hasVoice = voice != null && !voice.isEmpty();

        /**
         * 一条帖子要么图文、要么语音：混传会让九宫格与语音条在卡片里互相挤压
         */
        if (hasImages && hasVoice) {
            throw new BusinessException("图片和语音不能同时上传");
        }
        if (hasImages && images.length > MAX_IMAGES) {
            throw new BusinessException("最多只能上传" + MAX_IMAGES + "张图片");
        }
        if (!hasImages && !hasVoice && text.isEmpty()) {
            throw new BusinessException("正文、图片、语音至少填写一项");
        }

        int scope = normalizeVisibility(visibility);
        List<String> imageKeys = new ArrayList<>();
        String voiceKey = null;

        try {
            if (hasImages) {
                for (MultipartFile image : images) {
                    if (image == null || image.isEmpty()) {
                        continue;
                    }
                    if (image.getContentType() == null || !image.getContentType().startsWith("image/")) {
                        throw new BusinessException("仅支持上传图片文件");
                    }
                    if (image.getSize() > MAX_IMAGE_BYTES) {
                        throw new BusinessException("单张图片不能超过5MB");
                    }
                    String key = POST_KEY_PREFIX + UUID.randomUUID() + "_"
                            + StorageKeys.safeName(image.getOriginalFilename());
                    storage.put(key, image);
                    imageKeys.add(key);
                }
                if (imageKeys.isEmpty()) {
                    throw new BusinessException("图片上传失败，请重新选择");
                }
            }

            if (hasVoice) {
                if (!isAudio(voice)) {
                    throw new BusinessException("仅支持上传音频文件");
                }
                if (voice.getSize() > MAX_VOICE_BYTES) {
                    throw new BusinessException("语音不能超过10MB");
                }
                voiceKey = POST_KEY_PREFIX + "voice_" + UUID.randomUUID()
                        + audioExtension(voice.getOriginalFilename());
                storage.put(voiceKey, voice);
            }
        } catch (IOException e) {
            log.warn("[广场] 媒体上传失败，回滚已写入文件: {}", e.getMessage());
            cleanupKeys(imageKeys, voiceKey);
            throw new BusinessException("上传失败：" + e.getMessage());
        } catch (RuntimeException e) {
            /**
             * 校验类异常也要把已落盘的对象清掉，避免留下无用文件
             */
            cleanupKeys(imageKeys, voiceKey);
            throw e;
        }

        PlazaPost post = new PlazaPost();
        post.setUserId(user.getId());
        post.setUsername(user.getUsername());
        post.setNickname(user.getDisplayName());
        post.setAvatar(user.getAvatar());
        post.setContent(text.isEmpty() ? null : sensitiveWordService.filter(text));
        post.setImages(imageKeys.isEmpty() ? null : String.join(",", imageKeys));
        post.setVoice(voiceKey);
        post.setVoiceDuration(voiceKey == null ? 0 : Math.max(0, voiceDuration == null ? 0 : voiceDuration));
        post.setVisibility(scope);
        post.setIpRegion(resolveRegion(clientIp));
        post.setCommentCount(0);
        post.setCreatedAt(LocalDateTime.now());

        PlazaPost saved = plazaPostRepository.save(post);

        Map<String, Object> data = new LinkedHashMap<>(4);
        data.put("postId", saved.getId());
        data.put("message", "发布成功");
        return data;
    }

    /** 编辑帖子：正文与可见范围可改，图片/语音保持不变。 */
    @Transactional
    @Override
    public Map<String, Object> updatePost(String username, PlazaDTO.PostUpdate payload) {
        PlazaPost post = requireOwnPost(username, payload == null ? null : payload.postId());

        String text = payload.content() == null ? "" : payload.content().trim();
        if (text.length() > MAX_CONTENT_LENGTH) {
            throw new BusinessException("正文不能超过" + MAX_CONTENT_LENGTH + "个字符");
        }
        /**
         * 纯媒体帖允许清空正文，但不能把唯一的内容来源删掉
         */
        boolean hasMedia = (post.getImages() != null && !post.getImages().isBlank())
                || (post.getVoice() != null && !post.getVoice().isBlank());
        if (text.isEmpty() && !hasMedia) {
            throw new BusinessException("正文不能为空");
        }

        post.setContent(text.isEmpty() ? null : sensitiveWordService.filter(text));
        post.setVisibility(normalizeVisibility(payload.visibility()));
        post.setUpdatedAt(LocalDateTime.now());
        plazaPostRepository.save(post);

        Map<String, Object> data = new LinkedHashMap<>(4);
        data.put("postId", post.getId());
        data.put("message", "修改成功");
        return data;
    }

    /** 删除帖子：留言随帖子一并删除，图片与语音一起清理。 */
    @Transactional
    @Override
    public Map<String, Object> deletePost(String username, Long postId) {
        PlazaPost post = requireOwnPost(username, postId);

        /**
         * 先删留言再删帖子，避免出现「帖子没了、留言还挂在表里」的孤儿数据
         */
        int removedComments = plazaCommentRepository.deleteByPostId(post.getId());
        plazaPostRepository.delete(post);
        cleanupKeys(parseImages(post.getImages()), post.getVoice());

        log.info("[广场] 用户 {} 删除帖子 {}，级联删除留言 {} 条", username, post.getId(), removedComments);

        Map<String, Object> data = new LinkedHashMap<>(4);
        data.put("message", "删除成功");
        data.put("removedComments", removedComments);
        return data;
    }

    /**
     * ==================== 留言 ====================
     */

    /** 留言分页（按时间正序，先发的在前）。 */
    @Override
    public PageResult<Map<String, Object>> listComments(String viewer, PlazaDTO.CommentsQuery query) {
        PlazaPost post = requirePost(query == null ? null : query.postId());
        if (!canView(post, viewer)) {
            throw new ForbiddenException("无权查看该帖子的留言");
        }

        int page = normalizePage(query.page());
        int size = normalizeSize(query.size());
        PageRequest pageable = PageRequest.of(page - 1, size,
                Sort.by(Sort.Order.asc("createdAt"), Sort.Order.asc("id")));

        Page<PlazaComment> commentPage = plazaCommentRepository.findByPostId(post.getId(), pageable);

        Map<String, User> userMap = loadUsers(commentPage.getContent().stream()
                .map(PlazaComment::getUsername).collect(Collectors.toList()));

        List<Map<String, Object>> records = commentPage.getContent().stream()
                .map(comment -> toCommentVo(comment, userMap.get(comment.getUsername())))
                .collect(Collectors.toList());

        return new PageResult<>(records, commentPage.getTotalElements(), page, size,
                commentPage.getTotalPages());
    }

    /** 新增留言：留言人昵称、头像、IP 属地一次落库，返回值可直接插入前端列表。 */
    @Transactional
    @Override
    public Map<String, Object> addComment(String username, PlazaDTO.CommentCreate payload, String clientIp) {
        String text = payload == null || payload.content() == null ? "" : payload.content().trim();
        if (text.isEmpty()) {
            throw new BusinessException("留言内容不能为空");
        }
        if (text.length() > MAX_COMMENT_LENGTH) {
            throw new BusinessException("留言不能超过" + MAX_COMMENT_LENGTH + "个字符");
        }

        User user = requireUser(username);
        PlazaPost post = requirePost(payload.postId());
        if (!canView(post, username)) {
            throw new ForbiddenException("无权评论该帖子");
        }

        PlazaComment comment = new PlazaComment();
        comment.setPostId(post.getId());
        comment.setUserId(user.getId());
        comment.setUsername(user.getUsername());
        comment.setNickname(user.getDisplayName());
        comment.setAvatar(user.getAvatar());
        comment.setContent(sensitiveWordService.filter(text));
        comment.setIpRegion(resolveRegion(clientIp));
        comment.setCreatedAt(LocalDateTime.now());

        PlazaComment saved = plazaCommentRepository.save(comment);
        plazaPostRepository.increaseCommentCount(post.getId());

        return toCommentVo(saved, user);
    }

    /**
     * ==================== 内部：取数与视图 ====================
     */

    private User requireUser(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new NotFoundException("用户不存在"));
    }

    /**
     * 按 ID 取帖子，不存在时抛出 NotFoundException
     */
    private PlazaPost requirePost(Long postId) {
        if (postId == null) {
            throw new BusinessException("缺少帖子ID");
        }
        return plazaPostRepository.findById(postId)
                .orElseThrow(() -> new NotFoundException("帖子不存在或已删除"));
    }

    /**
     * 取帖子并校验为作者本人
     */
    private PlazaPost requireOwnPost(String username, Long postId) {
        PlazaPost post = requirePost(postId);
        if (!post.getUsername().equals(username)) {
            throw new ForbiddenException("只能操作自己发布的帖子");
        }
        return post;
    }

    /** 列表 → 视图：昵称/头像优先取最新资料，取不到时回落到发布时快照 */
    private Map<String, Object> toPostVo(PlazaPost post, User author, String viewer) {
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
        vo.put("createdAt", post.getCreatedAt());
        vo.put("updatedAt", post.getUpdatedAt());
        vo.put("mine", post.getUsername().equals(viewer));
        return vo;
    }

    /**
     * 留言实体转视图对象
     */
    private Map<String, Object> toCommentVo(PlazaComment comment, User author) {
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("id", comment.getId());
        vo.put("postId", comment.getPostId());
        vo.put("username", comment.getUsername());
        vo.put("nickname", displayName(author, comment.getNickname(), comment.getUsername()));
        vo.put("avatar", displayAvatar(author, comment.getAvatar()));
        vo.put("content", comment.getContent());
        vo.put("ipRegion", comment.getIpRegion());
        vo.put("createdAt", comment.getCreatedAt());
        return vo;
    }

    /**
     * 读取用户展示昵称
     */
    private String displayName(User user, String snapshot, String username) {
        String name = user != null ? user.getDisplayName() : snapshot;
        return name == null || name.isBlank() ? username : name;
    }

    /**
     * 读取用户头像，缺失时用默认头像
     */
    private String displayAvatar(User user, String snapshot) {
        String avatar = user != null && user.getAvatar() != null && !user.getAvatar().isBlank()
                ? user.getAvatar() : snapshot;
        return avatar == null || avatar.isBlank() ? DEFAULT_AVATAR : avatar;
    }

    /** 批量取本页涉及的账户资料，避免逐条回源 */
    private Map<String, User> loadUsers(List<String> usernames) {
        List<String> distinct = usernames.stream()
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (distinct.isEmpty()) {
            return Collections.emptyMap();
        }
        return userRepository.findByUsernameIn(distinct).stream()
                .collect(Collectors.toMap(User::getUsername, u -> u, (a, b) -> a));
    }

    /** 可见性校验：本人恒可见，公开帖所有人可见，仅好友帖需好友关系 */
    private boolean canView(PlazaPost post, String viewer) {
        if (post.getUsername().equals(viewer)) {
            return true;
        }
        int visibility = post.getVisibility() == null ? PlazaPost.VISIBILITY_PUBLIC : post.getVisibility();
        if (visibility == PlazaPost.VISIBILITY_PUBLIC) {
            return true;
        }
        if (visibility == PlazaPost.VISIBILITY_FRIENDS) {
            return userContactRepository.existsByUsernameAndContactUsername(viewer, post.getUsername());
        }
        return false;
    }

    /**
     * ==================== 内部：媒体与属地 ====================
     */

    private List<String> parseImages(String images) {
        if (images == null || images.isBlank()) {
            return new ArrayList<>();
        }
        return Arrays.stream(images.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
    }

    /**
     * 批量清理对象存储文件
     */
    private void cleanupKeys(List<String> keys, String voiceKey) {
        List<String> targets = new ArrayList<>(keys);
        if (voiceKey != null && !voiceKey.isBlank()) {
            targets.add(voiceKey);
        }
        for (String key : targets) {
            try {
                storage.delete(key);
            } catch (Exception e) {
                /**
                 * 文件删不掉不影响业务结果，最多留一个孤儿对象
                 */
                log.warn("[广场] 清理对象存储文件失败 {}: {}", key, e.getMessage());
            }
        }
    }

    /** 发布/留言时的 IP 属地（与聊天消息同一套离线库） */
    private String resolveRegion(String clientIp) {
        try {
            String region = ipRegionService.getByIp(clientIp);
            return region == null || region.isBlank() ? null : region;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 判断文件是否为音频
     */
    private boolean isAudio(MultipartFile file) {
        String type = file.getContentType();
        if (type == null) {
            return false;
        }
        return type.startsWith("audio/") || "video/webm".equals(type) || "application/octet-stream".equals(type);
    }

    /**
     * 按文件内容/扩展名取音频后缀
     */
    private String audioExtension(String originalFilename) {
        String name = StorageKeys.safeName(originalFilename);
        int dot = name.lastIndexOf('.');
        if (dot > 0 && dot < name.length() - 1) {
            String ext = name.substring(dot).toLowerCase();
            if (ext.matches("\\.[a-z0-9]{2,5}")) {
                return ext;
            }
        }
        /**
         * 浏览器录音（MediaRecorder）默认产出 webm
         */
        return ".webm";
    }

    /**
     * ==================== 内部：参数归一化 ====================
     */

    private List<Integer> allVisibilities() {
        return Arrays.asList(PlazaPost.VISIBILITY_PUBLIC, PlazaPost.VISIBILITY_FRIENDS,
                PlazaPost.VISIBILITY_PRIVATE);
    }

    /**
     * 好友可见范围集合
     */
    private List<Integer> friendVisibilities() {
        return Arrays.asList(PlazaPost.VISIBILITY_PUBLIC, PlazaPost.VISIBILITY_FRIENDS);
    }

    /**
     * 校正可见范围取值
     */
    private int normalizeVisibility(Integer visibility) {
        if (visibility != null
                && (visibility == PlazaPost.VISIBILITY_FRIENDS || visibility == PlazaPost.VISIBILITY_PRIVATE)) {
            return visibility;
        }
        return PlazaPost.VISIBILITY_PUBLIC;
    }

    /**
     * 校正页码
     */
    private int normalizePage(Integer page) {
        return page == null || page < 1 ? 1 : page;
    }

    /**
     * 校正每页条数
     */
    private int normalizeSize(Integer size) {
        if (size == null || size < 1) {
            return DEFAULT_PAGE_SIZE;
        }
        return Math.min(size, MAX_PAGE_SIZE);
    }

    /**
     * 关键字转 LIKE 模式：空关键字返回 null（调用方改用无 LIKE 的查询），
     * 转义 % 与 _ 防止用户输入被当通配符。
     */
    private String toLikePattern(String keyword) {
        String trimmed = trimToNull(keyword);
        if (trimmed == null) {
            return null;
        }
        String escaped = trimmed.toLowerCase()
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }

    /**
     * 去除空白，空串返回 null
     */
    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
