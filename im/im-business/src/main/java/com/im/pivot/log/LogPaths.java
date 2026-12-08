package com.im.pivot.log;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * 日志文件路径拼装与白名单校验。
 *
 * <p>根目录来自 {@code im.log.root}（与 logback 的 LOG_ROOT 同源，默认 los），
 * 各模块在 Nacos 上可以配自己的 root，因此路径一律按「该模块配置的 root」拼，
 * 再统一做 normalize + 前缀校验，杜绝 {@code ../../} 之类的穿越。</p>
 */
@Component
public class LogPaths {

    /** 目录名与文件名使用的日期格式，与 DayWindowRollingPolicy 的 dateFormat 一致 */
    public static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /** 本服务自身的日志根目录（绝对化后缓存，避免每次请求触碰工作目录） */
    private final Path defaultRoot;

    public LogPaths(@Value("${im.log.root:los}") String root) {
        this.defaultRoot = toAbsolute(root);
    }

    /** 本服务配置的根目录 */
    public Path defaultRoot() {
        return defaultRoot;
    }

    /**
     * 解析某模块配置的根目录；为空时回落到本服务的根目录。
     * 相对路径按进程工作目录展开，与 logback 的行为一致。
     */
    public Path rootOf(String configuredRoot) {
        if (configuredRoot == null || configuredRoot.isBlank()) {
            return defaultRoot;
        }
        return toAbsolute(configuredRoot.trim());
    }

    /** 模块目录：{root}/{module} */
    public Path moduleDir(Path root, LogModule module) {
        return root.resolve(module.dirName()).normalize();
    }

    /** 某天的目录：{root}/{module}/{yyyy-MM-dd} */
    public Path dayDir(Path root, LogModule module, LocalDate date) {
        return moduleDir(root, module).resolve(date.format(DATE_FORMAT)).normalize();
    }

    /**
     * 某天某窗口的日志文件：{root}/{module}/{yyyy-MM-dd}/{yyyy-MM-dd}-{window}.log
     *
     * @throws IllegalArgumentException 拼出来的路径越出模块目录（理论上不可达，兜底防御）
     */
    public Path windowFile(Path root, LogModule module, LocalDate date, int window) {
        Path base = moduleDir(root, module);
        Path file = base.resolve(date.format(DATE_FORMAT))
                .resolve(date.format(DATE_FORMAT) + "-" + window + ".log")
                .normalize();
        if (!file.startsWith(base)) {
            throw new IllegalArgumentException("日志路径越界");
        }
        return file;
    }

    /**
     * 给前端看的相对路径，只到「模块/日期/文件名」，不暴露服务器磁盘结构
     */
    public String displayName(LogModule module, LocalDate date, int window) {
        String d = date.format(DATE_FORMAT);
        return module.dirName() + "/" + d + "/" + d + "-" + window + ".log";
    }

    private static Path toAbsolute(String root) {
        return Path.of(root).toAbsolutePath().normalize();
    }
}
