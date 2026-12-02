package com.im.pivot.dto;

/**
 * 检查更新结果。
 *
 * <p>{@code latest=true} 时只返回提示文案；有更新时附带最新版本与下载地址。</p>
 */
public record UpdateCheckResult(
        boolean latest,
        String message,
        String channel,
        String currentVersion,
        String latestVersion,
        String downloadUrl,
        String fileName,
        long fileSize,
        String notes
) {
    public static UpdateCheckResult latest(String channel, String currentVersion, String latestVersion) {
        return new UpdateCheckResult(
                true,
                "当前为最新版本",
                channel,
                currentVersion,
                latestVersion,
                null,
                null,
                0,
                null
        );
    }
}
