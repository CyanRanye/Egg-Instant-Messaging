package com.im.pivot.dto;

import com.im.pivot.entity.ClientPackage;

import java.time.LocalDateTime;

/**
 * 客户端安装包展示模型。
 */
public record ClientPackageView(
        Long id,
        String channel,
        String version,
        String fileName,
        long fileSize,
        String notes,
        LocalDateTime createdAt,
        String downloadUrl
) {
    public static ClientPackageView of(ClientPackage item) {
        return new ClientPackageView(
                item.getId(),
                item.getChannel(),
                item.getVersion(),
                item.getFileName(),
                item.getFileSize() == null ? 0 : item.getFileSize(),
                item.getNotes(),
                item.getCreatedAt(),
                "/api/public/client-packages/download?id=" + item.getId()
        );
    }
}
