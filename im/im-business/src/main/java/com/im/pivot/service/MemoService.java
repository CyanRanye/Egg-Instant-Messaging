package com.im.pivot.service;

import com.im.pivot.repository.MemoRepository;
import com.im.pivot.entity.Memo;
import com.im.pivot.storage.ObjectStorageService;
import com.im.pivot.storage.StorageKeys;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 备忘录服务
 */
@Service
public class MemoService {
    private static final String AUDIO_KEY_PREFIX = "bwl/";

    private final MemoRepository memoRepository;
    private final ObjectStorageService storage;

    public MemoService(MemoRepository memoRepository, ObjectStorageService storage) {
        this.memoRepository = memoRepository;
        this.storage = storage;
    }

    public Memo createMemo(String username, String content, MultipartFile audioFile) throws IOException {
        Memo memo = new Memo();
        memo.setUsername(username);
        memo.setContent(content);
        memo.setCreatedTime(LocalDateTime.now());

        if (audioFile != null && !audioFile.isEmpty()) {
            String fileName = storeFile(audioFile);
            memo.setAudioPath(fileName);
        }

        return memoRepository.save(memo);
    }

    public List<Memo> getMemosByUser(String username) {
        return memoRepository.findByUsernameOrderByCreatedTimeDesc(username);
    }

    public List<Memo> getTodayMemosByUser(String username) {
        LocalDateTime start = LocalDate.now().atStartOfDay();
        return memoRepository.findTodayMemosByUser(username, start, start.plusDays(1));
    }
    private void deleteAudioFile(String fileName) throws IOException {
        storage.delete(AUDIO_KEY_PREFIX + fileName);
    }

    public boolean updateMemo(Long id, String username, String content, MultipartFile audioFile) throws IOException {
        String audioPath = null;
        if (audioFile != null && !audioFile.isEmpty()) {
            audioPath = storeFile(audioFile);
        }

        int updated = memoRepository.updateMemo(id, username, content, audioPath);
        return updated > 0;
    }

    public boolean deleteMemo(Long id, String username) {
        // 先获取备忘录信息，以便知道是否有音频文件需要删除
        Optional<Memo> memoOptional = memoRepository.findByIdAndUsername(id, username);
        if (!memoOptional.isPresent()) {
            return false;
        }

        Memo memo = memoOptional.get();

        // 先删除数据库记录
        int deleted = memoRepository.deleteMemo(id, username);

        if (deleted > 0 && memo.getAudioPath() != null) {
            // 删除对应的音频文件
            try {
                deleteAudioFile(memo.getAudioPath());
            } catch (IOException e) {
                // 记录错误但继续执行，因为数据库记录已经删除
                System.err.println("删除音频文件失败: " + memo.getAudioPath());
            }
        }

        return deleted > 0;
    }

    public Resource loadAudioFile(String fileName) throws IOException {
        String key = AUDIO_KEY_PREFIX + fileName;
        if (!storage.exists(key)) {
            throw new RuntimeException("文件未找到: " + fileName);
        }
        return storage.get(key).toResource();
    }

    private String storeFile(MultipartFile file) throws IOException {
        // 生成唯一文件名
        String originalFileName = StorageKeys.safeName(file.getOriginalFilename());
        String fileExtension = "";
        if (originalFileName != null && originalFileName.contains(".")) {
            fileExtension = originalFileName.substring(originalFileName.lastIndexOf("."));
        }
        String fileName = UUID.randomUUID().toString() + fileExtension;

        // 确保文件名以.mp3结尾
        if (!fileName.toLowerCase().endsWith(".mp3")) {
            fileName += ".mp3";
        }

        // 保存文件
        storage.put(AUDIO_KEY_PREFIX + fileName, file);

        return fileName;
    }
}