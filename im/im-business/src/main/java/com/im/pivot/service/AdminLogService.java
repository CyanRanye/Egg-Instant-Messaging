package com.im.pivot.service;

import com.im.pivot.dto.AdminLogContent;
import com.im.pivot.dto.AdminLogModuleView;
import com.im.pivot.dto.AdminLogWindowView;

import java.util.List;

/**
 * 服务器日志查询。
 *
 * <p>只读：不删除、不轮转、不修改任何日志文件。
 * 模块、日期、窗口三段参数全部走白名单校验，不接受前端拼接的路径片段。</p>
 */
public interface AdminLogService {

    /**
     * 三个模块的概览：开关状态、开关来源、可用日期、今天已有窗口
     */
    List<AdminLogModuleView> modules();

    /**
     * 某模块某天三个窗口是否已有日志，供页面在窗口切换上标注状态
     */
    List<AdminLogWindowView> windows(String moduleCode, String date);

    /**
     * 读取某模块某天某窗口的日志。
     *
     * @param moduleCode 模块标识（im-business / im-auth / im-gateway）
     * @param date       日期 yyyy-MM-dd
     * @param window     窗口 1/2/3
     * @param mode       {@code tail} 末尾 N 行（默认）、{@code before} 向上翻页、{@code since} 追尾增量
     * @param offset     before 模式传当前页 startOffset，since 模式传上次 endOffset
     * @param limit      最多返回行数
     */
    AdminLogContent read(String moduleCode, String date, int window, String mode, long offset, int limit);
}
