package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.pivot.repository.MemoRepository;
import com.im.pivot.service.MemoService;
import com.im.pivot.entity.Memo;
import com.im.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

/**
 * 备忘录控制器
 */
@RestController
@RequestMapping("/api/bwl")
@RequiredArgsConstructor
public class MemoController {
    private final MemoService memoService;
    private final MemoRepository memoRepository;

    /**
     * 创建备忘录
     */
    @PostMapping
    public R<?> createMemo(
            @RequestParam(value = "content", required = false) String content,
            @RequestParam(value = "audioFile", required = false) MultipartFile audioFile,
            @RequestHeader("X-Username") String username) throws IOException {

        Memo memo = memoService.createMemo(username, content, audioFile);
        return R.ok(memo);
    }

    @GetMapping
    @EncryptedApi
    public R<List<Memo>> getMemos(
            @RequestHeader("X-Username") String username) {
        List<Memo> memos = memoService.getMemosByUser(username);
        return R.ok(memos);
    }

    @GetMapping("/today")
    @EncryptedApi
    public R<List<Memo>> getTodayMemos(
            @RequestHeader("X-Username") String username) {
        List<Memo> memos = memoService.getTodayMemosByUser(username);
        return R.ok(memos);
    }

    @PostMapping("/{id}")
    @EncryptedApi
    public R<?> updateMemo(
            @PathVariable Long id,
            @RequestParam(value = "content", required = false) String content,
            @RequestParam(value = "audioFile", required = false) MultipartFile audioFile,
            @RequestHeader("X-Username") String username) throws IOException {

        boolean success = memoService.updateMemo(id, username, content, audioFile);

        if (success) {
            return R.ok();
        } else {
            return R.badRequest("更新备忘录失败，可能备忘录不存在");
        }
    }

    @PostMapping("/delete/{id}")
    @EncryptedApi
    public R<?> deleteMemo(
            @PathVariable Long id,
            @RequestHeader("X-Username") String username) {

        boolean success = memoService.deleteMemo(id, username);

        if (success) {
            return R.ok();
        } else {
            return R.badRequest("删除备忘录失败，可能备忘录不存在");
        }
    }

    @GetMapping("/download/{fileName:.+}")
    public ResponseEntity<Resource> downloadAudioFile(
            @PathVariable String fileName,
            @RequestHeader("X-Username") String username) throws MalformedURLException {

        // 验证用户权限

        // 确保文件属于当前用户
        Optional<Memo> memo = memoRepository.findByAudioPathAndUsername(fileName, username);
        if (!memo.isPresent()) {
            return ResponseEntity.notFound().build();
        }

        // 获取文件资源
        Resource resource = memoService.loadAudioFile(fileName);

        // 检查文件是否存在
        if (!resource.exists()) {
            return ResponseEntity.notFound().build();
        }

        String filename = resource.getFilename();
        String encodedFilename = URLEncoder.encode(filename, StandardCharsets.UTF_8)
                .replaceAll("\\+", "%20");
        String fallbackName = filename.replaceAll("[^\\x00-\\x7F]", "_");

        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("audio/mpeg"))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "inline; filename=\"" + fallbackName + "\"; filename*=UTF-8''" + encodedFilename)
                .body(resource);
    }
}