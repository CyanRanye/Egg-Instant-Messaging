package com.im.pivot.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.common.crypto.EncryptedApi;
import com.im.pivot.entity.MomentsPost;
import com.im.pivot.repository.MomentsPostRepository;
import com.im.pivot.entity.User;
import com.im.pivot.repository.UserContactRepository;
import com.im.pivot.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.owasp.encoder.Encode;
import com.im.common.result.R;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 朋友圈控制器
 */
@RestController
@RequestMapping("/api/pyq")
@RequiredArgsConstructor
public class MomentsController {
    private final UserRepository userRepository;
    private final MomentsPostRepository momentsPostRepository;
    private final UserContactRepository userContactRepository;
    private final ObjectMapper objectMapper;

    private static final String MOMENTS_UPLOAD_DIR = "uploads/pyq/";

    // 安全内容标记
    private static final String SAFE_CONTENT_MARKER = "safe:";


    private boolean isContentSafe(String content) {
        return content != null && content.startsWith(SAFE_CONTENT_MARKER);
    }


    private String getContentForFrontend(String content) {
        if (content == null) return null;
        if (isContentSafe(content)) {
            return content.substring(SAFE_CONTENT_MARKER.length());
        }
        return content;
    }


    private String processContentForStorage(String content, boolean isSafe) {
        if (content == null) return null;
        return isSafe ? SAFE_CONTENT_MARKER + content : content;
    }

    // 获取动态
    @GetMapping("/posts")
    @EncryptedApi
    public R<List<Map<String, Object>>> getMomentsPosts(
            @RequestHeader("X-Username") String currentUsername,
            @RequestParam(required = false) String username,
            @RequestParam(defaultValue = "false") boolean rawContent) {

        Optional<User> userOpt = userRepository.findByUsername(currentUsername);

        if (!userOpt.isPresent()) {
            return R.notFound("用户不存在");
        }

        List<String> friends = userContactRepository.findContactUsernamesByUsername(currentUsername);
        List<String> visibleUsers = new ArrayList<>(friends);
        visibleUsers.add(currentUsername);

        if (username != null && !username.isEmpty()) {
            if (!visibleUsers.contains(username)) {
                return R.forbidden("无权查看该用户的朋友圈");
            }
            visibleUsers = Collections.singletonList(username);
        }

        List<MomentsPost> posts = momentsPostRepository.findPostsByUsernamesOrderByCreatedAtDesc(visibleUsers);
        List<Map<String, Object>> result = new ArrayList<>();

        for (MomentsPost post : posts) {
            Map<String, Object> postMap = new HashMap<>();
            postMap.put("id", post.getId());
            postMap.put("username", post.getUsername());
            postMap.put("avatar", post.getAvatar());

            // 根据参数决定返回原始内容还是处理后的内容
            if (rawContent) {
                postMap.put("content", getContentForFrontend(post.getContent()));
                postMap.put("contentSafe", isContentSafe(post.getContent()));
            } else {
                // 默认情况下，对不安全内容进行转义
                postMap.put("content", isContentSafe(post.getContent()) ?
                        getContentForFrontend(post.getContent()) :
                        Encode.forHtml(post.getContent()));
            }

            postMap.put("images", post.getImages() != null ? Arrays.asList(post.getImages().split(",")) : new ArrayList<>());
            postMap.put("likes", post.getLikes());
            postMap.put("createdAt", post.getCreatedAt());

            try {
                List<Map<String, String>> comments = post.getComments() != null ?
                        objectMapper.readValue(post.getComments(), new TypeReference<List<Map<String, String>>>() {}) :
                        new ArrayList<>();

                // 处理评论内容
                if (!rawContent) {
                    for (Map<String, String> comment : comments) {
                        if (comment.containsKey("content") && !isContentSafe(comment.get("content"))) {
                            comment.put("content", Encode.forHtml(comment.get("content")));
                        }
                    }
                }

                postMap.put("comments", comments);
            } catch (JsonProcessingException e) {
                postMap.put("comments", new ArrayList<>());
            }

            result.add(postMap);
        }

        return R.ok(result);
    }

    // 发布
    @PostMapping("/post")
    public R<Map<String, Object>> createMomentsPost(
            @RequestHeader("X-Username") String username,
            @RequestParam("content") String content,
            @RequestParam(value = "isSafeContent", defaultValue = "false") boolean isSafeContent,
            @RequestParam(value = "images", required = false) MultipartFile[] images) {

        Optional<User> userOpt = userRepository.findByUsername(username);

        if (!userOpt.isPresent()) {
            return R.notFound("用户不存在");
        }

        // 内容长度验证
        if (content != null && content.length() > 5000) {
            return R.badRequest("内容长度不能超过5000个字符");
        }

        User user = userOpt.get();
        MomentsPost post = new MomentsPost();
        post.setUserId(user.getId());
        post.setUsername(username);
        post.setAvatar(user.getAvatar());
        post.setContent(processContentForStorage(content, isSafeContent)); // 存储原始内容，但标记是否安全
        post.setCreatedAt(LocalDateTime.now());

        // 处理图片上传
        if (images != null && images.length > 0) {
            if (images.length > 9) {
                return R.badRequest("最多只能上传9张图片");
            }

            List<String> imagePaths = new ArrayList<>();

            try {
                Path uploadPath = Paths.get(MOMENTS_UPLOAD_DIR);
                if (!Files.exists(uploadPath)) {
                    Files.createDirectories(uploadPath);
                }

                for (MultipartFile image : images) {
                    if (!image.getContentType().startsWith("image/")) {
                        continue; // 跳过非图片文件
                    }

                    // 验证图片大小
                    if (image.getSize() > 5 * 1024 * 1024) { // 5MB
                        continue;
                    }

                    String fileName = UUID.randomUUID().toString() + "_" + image.getOriginalFilename();
                    Path filePath = uploadPath.resolve(fileName);
                    Files.copy(image.getInputStream(), filePath);
                    imagePaths.add(fileName);
                }

                if (!imagePaths.isEmpty()) {
                    post.setImages(String.join(",", imagePaths));
                }
            } catch (IOException e) {
                return R.error("图片上传失败: " + e.getMessage());
            }
        }

        momentsPostRepository.save(post);

        return R.ok(Collections.singletonMap("message", "朋友圈发布成功"));
    }

    // 点赞
    @PostMapping("/like/{postId}")
    @EncryptedApi
    public R<Map<String, Object>> likePost(
            @RequestHeader("X-Username") String username,
            @PathVariable Long postId) {

        Optional<MomentsPost> postOpt = momentsPostRepository.findById(postId);
        if (!postOpt.isPresent()) {
            return R.notFound("帖子不存在");
        }

        MomentsPost post = postOpt.get();
        post.setLikes(post.getLikes() + 1);
        momentsPostRepository.save(post);

        return R.ok(Collections.singletonMap("message", "点赞成功"));
    }

    // 评论
    @PostMapping("/comment/{postId}")
    @EncryptedApi
    public R<Map<String, Object>> addComment(
            @RequestHeader("X-Username") String username,
            @PathVariable Long postId,
            @RequestBody Map<String, String> request) {

        String commentContent = request.get("content");
        boolean isSafeContent = Boolean.parseBoolean(request.getOrDefault("isSafeContent", "false"));

        // 内容验证
        if (commentContent == null || commentContent.trim().isEmpty()) {
            return R.badRequest("评论内容不能为空");
        }

        if (commentContent.length() > 1000) {
            return R.badRequest("评论内容不能超过1000个字符");
        }

        Optional<MomentsPost> postOpt = momentsPostRepository.findById(postId);
        if (!postOpt.isPresent()) {
            return R.notFound("帖子不存在");
        }

        MomentsPost post = postOpt.get();
        List<Map<String, String>> comments;

        try {
            comments = post.getComments() != null ?
                    objectMapper.readValue(post.getComments(), new TypeReference<List<Map<String, String>>>() {}) :
                    new ArrayList<>();

            Map<String, String> newComment = new HashMap<>();
            newComment.put("username", username);
            newComment.put("content", processContentForStorage(commentContent, isSafeContent));
            newComment.put("time", LocalDateTime.now().toString());
            newComment.put("isSafeContent", String.valueOf(isSafeContent));

            comments.add(newComment);
            post.setComments(objectMapper.writeValueAsString(comments));
            momentsPostRepository.save(post);

            return R.ok(Collections.singletonMap("message", "评论成功"));
        } catch (JsonProcessingException e) {
            return R.error("评论失败: " + e.getMessage());
        }
    }

    // 删除动态
    @PostMapping("/post/{postId}")
    @EncryptedApi
    public R<Map<String, Object>> deletePost(
            @RequestHeader("X-Username") String username,
            @PathVariable Long postId) {

        Optional<MomentsPost> postOpt = momentsPostRepository.findById(postId);

        if (!postOpt.isPresent()) {
            return R.notFound("帖子不存在");
        }

        MomentsPost post = postOpt.get();

        // 检查是否是帖子所有者
        if (!post.getUsername().equals(username)) {
            return R.forbidden("只能删除自己发布的帖子");
        }

        try {
            // 删除关联的图片
            if (post.getImages() != null && !post.getImages().isEmpty()) {
                String[] images = post.getImages().split(",");
                for (String image : images) {
                    Path imagePath = Paths.get(MOMENTS_UPLOAD_DIR + image);
                    Files.deleteIfExists(imagePath);
                }
            }

            momentsPostRepository.delete(post);
            return R.ok(Collections.singletonMap("message", "帖子删除成功"));
        } catch (IOException e) {
            return R.error("删除图片失败: " + e.getMessage());
        }
    }
}