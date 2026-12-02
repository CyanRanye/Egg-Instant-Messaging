package com.im.pivot.service.impl;

import com.im.pivot.dto.ClientPackageView;
import com.im.pivot.dto.UpdateCheckResult;
import com.im.pivot.entity.ClientPackage;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.repository.ClientPackageRepository;
import com.im.pivot.service.ClientPackageService;
import com.im.pivot.storage.ObjectStorageService;
import com.im.pivot.storage.StorageKeys;
import com.im.pivot.storage.StorageObjectNotFoundException;
import com.im.pivot.storage.StoredObject;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * 客户端安装包服务实现。
 *
 * <p>文件统一落到对象存储的 {@code exe/}（PC）或 {@code apk/}（APP）目录；
 * 删除版本时先删文件再删记录，保证两层不会留下孤儿文件。</p>
 */
@Service
@RequiredArgsConstructor
public class ClientPackageServiceImpl implements ClientPackageService {

    public static final String CHANNEL_PC = "PC";
    public static final String CHANNEL_APP = "APP";

    private final ClientPackageRepository repository;
    private final ObjectStorageService storage;

    @Override
    public List<ClientPackageView> list(String channel) {
        String normalized = normalizeChannel(channel, true);
        List<ClientPackage> items = normalized == null
                ? repository.findAllByOrderByChannelAscCreatedAtDescIdDesc()
                : repository.findByChannelOrderByCreatedAtDescIdDesc(normalized);
        return items.stream().map(ClientPackageView::of).toList();
    }

    @Override
    public ClientPackageView upload(String channel, String version, String notes, MultipartFile file) {
        String normalizedChannel = normalizeChannel(channel, false);
        String normalizedVersion = normalizeVersion(version);
        if (file == null || file.isEmpty()) {
            throw new BusinessException("请选择要上传的安装包");
        }

        String originalName = StorageKeys.safeName(file.getOriginalFilename());
        String lower = originalName.toLowerCase(Locale.ROOT);
        if (CHANNEL_PC.equals(normalizedChannel) && !lower.endsWith(".exe")) {
            throw new BusinessException("桌面端安装包必须是 .exe 文件");
        }
        if (CHANNEL_APP.equals(normalizedChannel) && !lower.endsWith(".apk")) {
            throw new BusinessException("APP 端安装包必须是 .apk 文件");
        }
        if (repository.findByChannelAndVersion(normalizedChannel, normalizedVersion).isPresent()) {
            throw new BusinessException("该渠道的 " + normalizedVersion + " 版本已存在，请先删除旧包");
        }

        String folder = CHANNEL_PC.equals(normalizedChannel) ? "exe/" : "apk/";
        // 版本子目录：同名安装包的不同版本不会互相覆盖，历史版本可继续下载。
        String objectKey = folder + normalizedVersion + "/" + originalName;
        try {
            storage.put(objectKey, file);
        } catch (IOException e) {
            throw new BusinessException("安装包上传失败：" + e.getMessage());
        }

        ClientPackage item = new ClientPackage();
        item.setChannel(normalizedChannel);
        item.setVersion(normalizedVersion);
        item.setFileName(originalName);
        item.setObjectKey(objectKey);
        item.setFileSize(file.getSize());
        item.setNotes(notes == null ? null : notes.trim());
        try {
            return ClientPackageView.of(repository.save(item));
        } catch (RuntimeException e) {
            // 数据库写入失败时回收刚上传的文件，避免留下孤儿对象
            deleteQuietly(objectKey);
            throw e;
        }
    }

    @Override
    public void delete(Long id) {
        if (id == null) {
            throw new BusinessException("安装包 ID 不能为空");
        }
        ClientPackage item = repository.findById(id)
                .orElseThrow(() -> new BusinessException("安装包不存在"));
        try {
            storage.delete(item.getObjectKey());
        } catch (StorageObjectNotFoundException ignored) {
            // 文件已经不在了，继续删记录
        } catch (IOException e) {
            throw new BusinessException("删除安装包文件失败：" + e.getMessage());
        }
        repository.delete(item);
    }

    @Override
    public ClientPackageView latest(String channel) {
        String normalized = normalizeChannel(channel, false);
        return latestOf(normalized).map(ClientPackageView::of).orElse(null);
    }

    @Override
    public UpdateCheckResult checkUpdate(String channel, String currentVersion) {
        String normalized = normalizeChannel(channel, false);
        String current = currentVersion == null ? "" : currentVersion.trim();
        ClientPackage latest = latestOf(normalized).orElse(null);

        // 表里没有任何安装包：一律按最新版本处理。
        if (latest == null) {
            return UpdateCheckResult.latest(normalized, current, null);
        }
        // 当前版本不低于最新版本，不做降级提示。
        if (!current.isEmpty() && compareVersion(current, latest.getVersion()) >= 0) {
            return UpdateCheckResult.latest(normalized, current, latest.getVersion());
        }
        ClientPackageView view = ClientPackageView.of(latest);
        return new UpdateCheckResult(
                false,
                "发现新版本 " + latest.getVersion(),
                normalized,
                current,
                latest.getVersion(),
                view.downloadUrl(),
                view.fileName(),
                view.fileSize(),
                view.notes()
        );
    }

    @Override
    public ClientPackage findForDownload(Long id, String channel) {
        if (id != null) {
            return repository.findById(id)
                    .orElseThrow(() -> new BusinessException("安装包不存在"));
        }
        String normalized = normalizeChannel(channel, false);
        return latestOf(normalized)
                .orElseThrow(() -> new BusinessException("暂无可用安装包"));
    }

    @Override
    public StoredObject open(ClientPackage item) {
        try {
            return storage.get(item.getObjectKey());
        } catch (StorageObjectNotFoundException e) {
            throw new BusinessException("安装包文件不存在或已被删除");
        } catch (IOException e) {
            throw new BusinessException("安装包读取失败：" + e.getMessage());
        }
    }

    private void deleteQuietly(String key) {
        try {
            storage.delete(key);
        } catch (Exception ignored) {
            // 回收失败不影响主流程
        }
    }

    /**
     * 该渠道下版本号最大的记录；版本相同时取最近上传的一条。
     */
    private Optional<ClientPackage> latestOf(String channel) {
        return repository.findByChannelOrderByCreatedAtDescIdDesc(channel).stream()
                .max((left, right) -> {
                    int compared = compareVersion(left.getVersion(), right.getVersion());
                    if (compared != 0) {
                        return compared;
                    }
                    return left.getCreatedAt().compareTo(right.getCreatedAt());
                });
    }

    private static String normalizeChannel(String channel, boolean nullable) {
        if (channel == null || channel.isBlank()) {
            if (nullable) {
                return null;
            }
            throw new BusinessException("渠道不能为空（PC / APP）");
        }
        String value = channel.trim().toUpperCase(Locale.ROOT);
        if (!Objects.equals(value, CHANNEL_PC) && !Objects.equals(value, CHANNEL_APP)) {
            throw new BusinessException("不支持的渠道：" + channel);
        }
        return value;
    }

    private static String normalizeVersion(String version) {
        if (version == null || version.isBlank()) {
            throw new BusinessException("版本号不能为空");
        }
        String value = version.trim();
        if (!value.matches("[0-9A-Za-z._-]{1,32}")) {
            throw new BusinessException("版本号只能包含字母、数字、点、下划线与短横线");
        }
        return value;
    }

    /**
     * 按数字段比较版本号：7.26.12.2 vs 7.26.9.0；无法解析的段按 0 处理。
     */
    static int compareVersion(String left, String right) {
        String[] a = left.split("[^0-9]+");
        String[] b = right.split("[^0-9]+");
        int length = Math.max(a.length, b.length);
        for (int i = 0; i < length; i++) {
            int x = segment(a, i);
            int y = segment(b, i);
            if (x != y) {
                return Integer.compare(x, y);
            }
        }
        return 0;
    }

    private static int segment(String[] parts, int index) {
        if (index >= parts.length || parts[index].isEmpty()) {
            return 0;
        }
        try {
            return Integer.parseInt(parts[index]);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
