package com.im.pivot.service.impl;

import com.im.pivot.dto.AdminLogContent;
import com.im.pivot.dto.AdminLogModuleView;
import com.im.pivot.dto.AdminLogWindowView;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.log.LogFileReader;
import com.im.pivot.log.LogModule;
import com.im.pivot.log.LogPaths;
import com.im.pivot.log.LogSwitchProbe;
import com.im.pivot.log.LogWindow;
import com.im.pivot.service.AdminLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 服务器日志查询实现。
 *
 * <p>三个模块的日志各自写在自己的根目录下，Docker 部署时三个容器共用 im-logs 卷，
 * 因此在本服务里能同时读到 im-business / im-auth / im-gateway 三个目录；
 * 本地开发需要把三份 {@code im.log.root} 指向同一个绝对路径，否则只有本模块可见。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminLogServiceImpl implements AdminLogService {

    /** 默认返回行数：够看一次报错上下文，又不至于让首屏卡住 */
    private static final int DEFAULT_LIMIT = 2000;

    private static final int MIN_LIMIT = 100;
    private static final int MAX_LIMIT = 5000;

    /** 日期选择最多给 30 天，避免目录里堆了几百天时一次扫太多 */
    private static final int MAX_DATES = 30;

    private final LogPaths logPaths;
    private final LogSwitchProbe switchProbe;

    @Override
    public List<AdminLogModuleView> modules() {
        List<AdminLogModuleView> views = new ArrayList<>(LogModule.values().length);
        for (LogModule module : LogModule.values()) {
            views.add(view(module));
        }
        return views;
    }

    @Override
    public List<AdminLogWindowView> windows(String moduleCode, String date) {
        LogModule module = LogModule.ofCode(moduleCode);
        if (module == null) {
            throw new BusinessException("未知日志模块：" + moduleCode);
        }
        LocalDate day = parseDate(date);
        Path root = logPaths.rootOf(switchProbe.probe(module).root());

        List<AdminLogWindowView> views = new ArrayList<>(LogWindow.COUNT);
        for (int w = 1; w <= LogWindow.COUNT; w++) {
            Path file = logPaths.windowFile(root, module, day, w);
            boolean exists = LogFileReader.readable(file);
            long size = 0;
            if (exists) {
                try {
                    size = Files.size(file);
                } catch (IOException e) {
                    exists = false;
                }
            }
            views.add(new AdminLogWindowView(w, LogWindow.range(w), exists, size));
        }
        return views;
    }

    @Override
    public AdminLogContent read(String moduleCode, String date, int window, String mode, long offset, int limit) {
        LogModule module = LogModule.ofCode(moduleCode);
        if (module == null) {
            throw new BusinessException("未知日志模块：" + moduleCode);
        }
        LocalDate day = parseDate(date);
        if (!LogWindow.isValid(window)) {
            throw new BusinessException("窗口只能是 1、2、3");
        }

        LogSwitchProbe.LogSwitch logSwitch = switchProbe.probe(module);
        Path file = logPaths.windowFile(logPaths.rootOf(logSwitch.root()), module, day, window);
        String display = logPaths.displayName(module, day, window);
        String dateText = day.format(LogPaths.DATE_FORMAT);
        int lines = clampLimit(limit);

        if (!LogFileReader.readable(file)) {
            return missing(module, dateText, window, display, logSwitch.fileEnabled());
        }

        try {
            long size = Files.size(file);
            LogFileReader.Chunk chunk = switch (mode == null ? "" : mode) {
                case "before" -> LogFileReader.before(file, offset, lines);
                case "since" -> LogFileReader.since(file, offset, lines);
                default -> LogFileReader.tail(file, lines);
            };
            return new AdminLogContent(
                    true,
                    null,
                    module.dirName(),
                    module.label(),
                    dateText,
                    window,
                    LogWindow.range(window),
                    display,
                    size,
                    chunk.lines(),
                    chunk.startOffset(),
                    chunk.endOffset(),
                    chunk.hasMoreBefore(),
                    chunk.hasMoreAfter(),
                    chunk.lineTrimmed());
        } catch (IOException e) {
            log.warn("[日志查询] 读取失败: file={}, err={}", display, e.getMessage());
            return new AdminLogContent(
                    false,
                    "日志文件读取失败：" + e.getMessage(),
                    module.dirName(),
                    module.label(),
                    dateText,
                    window,
                    LogWindow.range(window),
                    display,
                    0,
                    List.of(),
                    0,
                    0,
                    false,
                    false,
                    false);
        }
    }

    private AdminLogModuleView view(LogModule module) {
        LogSwitchProbe.LogSwitch logSwitch = switchProbe.probe(module);
        Path root = logPaths.rootOf(logSwitch.root());
        Path dir = logPaths.moduleDir(root, module);

        String rootState;
        List<String> dates = List.of();
        if (!Files.exists(dir)) {
            rootState = "missing";
        } else if (!Files.isDirectory(dir) || !Files.isReadable(dir)) {
            rootState = "denied";
        } else {
            rootState = "ok";
            dates = listDates(dir);
        }

        List<Integer> todayWindows = new ArrayList<>(LogWindow.COUNT);
        LocalDate today = LocalDate.now();
        for (int w = 1; w <= LogWindow.COUNT; w++) {
            if (LogFileReader.readable(logPaths.windowFile(root, module, today, w))) {
                todayWindows.add(w);
            }
        }

        return new AdminLogModuleView(
                module.dirName(),
                module.label(),
                logSwitch.fileEnabled(),
                logSwitch.source(),
                rootState,
                dates,
                todayWindows);
    }

    /** 扫描模块目录下形如 yyyy-MM-dd 的子目录，倒序返回 */
    private List<String> listDates(Path moduleDir) {
        List<String> dates = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(moduleDir)) {
            for (Path path : stream) {
                if (!Files.isDirectory(path)) {
                    continue;
                }
                String name = path.getFileName().toString();
                try {
                    LocalDate.parse(name, LogPaths.DATE_FORMAT);
                } catch (DateTimeParseException e) {
                    continue;
                }
                dates.add(name);
            }
        } catch (IOException e) {
            log.debug("[日志查询] 扫描日期目录失败: {}, err={}", moduleDir, e.getMessage());
            return List.of();
        }
        dates.sort(Comparator.reverseOrder());
        return dates.size() > MAX_DATES ? List.copyOf(dates.subList(0, MAX_DATES)) : List.copyOf(dates);
    }

    private LocalDate parseDate(String date) {
        if (date == null || date.isBlank()) {
            throw new BusinessException("请选择日期");
        }
        try {
            return LocalDate.parse(date.trim(), LogPaths.DATE_FORMAT);
        } catch (DateTimeParseException e) {
            throw new BusinessException("日期格式不正确，应为 yyyy-MM-dd");
        }
    }

    private int clampLimit(int limit) {
        if (limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.max(MIN_LIMIT, Math.min(limit, MAX_LIMIT));
    }

    /**
     * 文件不存在时的响应。
     *
     * <p>开关关闭时补一句提示，避免管理员误以为是页面坏了 —— 这是最常见的「没有日志」原因。</p>
     */
    private AdminLogContent missing(LogModule module, String date, int window, String display, boolean fileEnabled) {
        String message = "没有当天日志内容";
        if (!fileEnabled) {
            message = "没有当天日志内容（该模块的文件日志开关未开启）";
        }
        return new AdminLogContent(
                false,
                message,
                module.dirName(),
                module.label(),
                date,
                window,
                LogWindow.range(window),
                display,
                0,
                List.of(),
                0,
                0,
                false,
                false,
                false);
    }
}
