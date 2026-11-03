package com.im.pivot.service;

import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * 文件类型一致性校验
 */
public final class FileSignatureValidator {

    /** 嗅探头部字节数：ISO BMFF 的 major brand 位于 offset 8~11 */
    private static final int SNIFF_BYTES = 32;

    private FileSignatureValidator() {
    }

    /**
     * 识别出的真实文件类型。EXECUTABLE 系列只用于拒绝，不参与上传白名单。
     */
    public enum FileType {
        JPEG, PNG, GIF, WEBP, BMP,
        MP3, MP4, QUICKTIME, ZIP,
        WINDOWS_EXECUTABLE, LINUX_EXECUTABLE, MACHO_EXECUTABLE, JAVA_CLASS, SCRIPT, OLE_DOCUMENT,
        UNKNOWN
    }

    /**
     * 读取文件头部，判断真实类型
     */
    public static FileType sniff(MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            return FileType.UNKNOWN;
        }
        byte[] head = new byte[SNIFF_BYTES];
        int read;
        try (InputStream in = file.getInputStream()) {
            read = in.readNBytes(head, 0, SNIFF_BYTES);
        }
        return detect(head, read);
    }

    /**
     * 按扩展名给出期望类型；不在白名单内返回 {@code null}
     */
    public static FileType typeOfExtension(String extension) {
        if (extension == null || extension.isBlank()) {
            return null;
        }
        String ext = extension.startsWith(".") ? extension.substring(1) : extension;
        return switch (ext.toLowerCase(Locale.ROOT)) {
            case "jpg", "jpeg" -> FileType.JPEG;
            case "png" -> FileType.PNG;
            case "gif" -> FileType.GIF;
            case "webp" -> FileType.WEBP;
            case "bmp" -> FileType.BMP;
            case "mp3" -> FileType.MP3;
            case "mp4" -> FileType.MP4;
            case "zip" -> FileType.ZIP;
            default -> null;
        };
    }

    public static boolean isImage(FileType type) {
        return type == FileType.JPEG || type == FileType.PNG || type == FileType.GIF
                || type == FileType.WEBP || type == FileType.BMP;
    }

    /**
     * 是否带可执行特征：命中即拒绝，与扩展名无关
     */
    public static boolean isExecutable(FileType type) {
        return switch (type) {
            case WINDOWS_EXECUTABLE, LINUX_EXECUTABLE, MACHO_EXECUTABLE,
                 JAVA_CLASS, SCRIPT, OLE_DOCUMENT -> true;
            default -> false;
        };
    }

    /**
     * 用于错误提示的友好名称
     */
    public static String label(FileType type) {
        return switch (type) {
            case JPEG -> "JPG";
            case PNG -> "PNG";
            case GIF -> "GIF";
            case WEBP -> "WEBP";
            case BMP -> "BMP";
            case MP3 -> "MP3";
            case MP4 -> "MP4";
            case QUICKTIME -> "MOV";
            case ZIP -> "ZIP";
            default -> "未知";
        };
    }

    /**
     * 魔数判定。可执行特征优先，避免被后面的媒体规则误判。
     *
     * @param b   头部字节
     * @param read 实际读取长度
     */
    static FileType detect(byte[] b, int read) {
        if (read < 2) {
            return FileType.UNKNOWN;
        }

        // ---- 可执行 / 脚本特征（优先判定） ----
        if (b[0] == 'M' && b[1] == 'Z') {
            return FileType.WINDOWS_EXECUTABLE;
        }
        if (read >= 4 && (b[0] & 0xFF) == 0x7F && b[1] == 'E' && b[2] == 'L' && b[3] == 'F') {
            return FileType.LINUX_EXECUTABLE;
        }
        if (read >= 4 && (b[0] & 0xFF) == 0xCA && (b[1] & 0xFF) == 0xFE
                && (b[2] & 0xFF) == 0xBA && (b[3] & 0xFF) == 0xBE) {
            // Java class 与 Mach-O fat binary 共用魔数，两者都该拒
            return FileType.JAVA_CLASS;
        }
        if (read >= 4 && isMachOThin(b)) {
            return FileType.MACHO_EXECUTABLE;
        }
        if (b[0] == '#' && b[1] == '!') {
            return FileType.SCRIPT;
        }
        if (read >= 8 && (b[0] & 0xFF) == 0xD0 && (b[1] & 0xFF) == 0xCF
                && (b[2] & 0xFF) == 0x11 && (b[3] & 0xFF) == 0xE0
                && (b[4] & 0xFF) == 0xA1 && (b[5] & 0xFF) == 0xB1
                && (b[6] & 0xFF) == 0x1A && (b[7] & 0xFF) == 0xE1) {
            return FileType.OLE_DOCUMENT;
        }

        // ---- 图片 ----
        if (read >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return FileType.JPEG;
        }
        if (read >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G'
                && (b[4] & 0xFF) == 0x0D && (b[5] & 0xFF) == 0x0A
                && (b[6] & 0xFF) == 0x1A && (b[7] & 0xFF) == 0x0A) {
            return FileType.PNG;
        }
        if (read >= 6 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8'
                && (b[4] == '7' || b[4] == '9') && b[5] == 'a') {
            return FileType.GIF;
        }
        if (read >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return FileType.WEBP;
        }
        if (b[0] == 'B' && b[1] == 'M') {
            return FileType.BMP;
        }

        // ---- 音频 ----
        if (read >= 3 && b[0] == 'I' && b[1] == 'D' && b[2] == '3') {
            return FileType.MP3;
        }
        if (isMpegAudioFrame(b)) {
            return FileType.MP3;
        }

        // ---- 视频（ISO BMFF） ----
        if (read >= 12 && b[4] == 'f' && b[5] == 't' && b[6] == 'y' && b[7] == 'p') {
            String brand = new String(b, 8, 4, StandardCharsets.ISO_8859_1);
            // QuickTime（.mov）同属 ISO BMFF，但不是 mp4，按需求单独拒绝
            return "qt  ".equals(brand) ? FileType.QUICKTIME : FileType.MP4;
        }

        // ---- 压缩包 ----
        if (read >= 4 && b[0] == 'P' && b[1] == 'K') {
            int third = b[2] & 0xFF;
            int fourth = b[3] & 0xFF;
            if ((third == 0x03 && fourth == 0x04)   // 普通条目
                    || (third == 0x05 && fourth == 0x06)  // 空压缩包
                    || (third == 0x07 && fourth == 0x08)) { // 分卷
                return FileType.ZIP;
            }
        }

        return FileType.UNKNOWN;
    }

    /**
     * MP3 帧同步：11 个连续 1，且 version / layer 不能是保留值。
     * 加上 layer 判断可以把 AAC ADTS（layer=00）排除在外。
     */
    private static boolean isMpegAudioFrame(byte[] b) {
        int b1 = b[1] & 0xFF;
        if ((b1 & 0xE0) != 0xE0) {
            return false;
        }
        int version = (b1 >> 3) & 0x03;
        int layer = (b1 >> 1) & 0x03;
        return version != 0x01 && layer != 0x00;
    }

    /**
     * Mach-O 32/64 位、大小端四种魔数
     */
    private static boolean isMachOThin(byte[] b) {
        int m = ((b[0] & 0xFF) << 24) | ((b[1] & 0xFF) << 16) | ((b[2] & 0xFF) << 8) | (b[3] & 0xFF);
        return m == 0xFEEDFACE || m == 0xFEEDFACF || m == 0xCEFAEDFE || m == 0xCFFAEDFE;
    }
}
