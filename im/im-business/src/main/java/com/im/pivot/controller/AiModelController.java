package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.PageResult;
import com.im.common.result.R;
import com.im.pivot.entity.AiModel;
import com.im.pivot.repository.AiModelRepository;
import com.im.pivot.security.SseRequestAuthenticator;
import com.im.pivot.service.AdminUserService;
import com.im.pivot.service.AiModelService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 模型控制器。
 *
 * <p>这个类服务两类调用方，因此路径分两组（类上不再挂统一的 {@code @RequestMapping}）：</p>
 * <ul>
 *   <li><b>{@code /api/ai/models/list}</b> —— 任何登录用户可访问。对话页和角色配置页的
 *       模型下拉框都读它。这里只能给普通用户看的东西：标识、展示名、启用状态；
 *       {@code endpoint_id} 属于基础设施细节，不对外。</li>
 *   <li><b>{@code /api/pw/aiModels/**}</b> —— 管理端 CRUD，每个方法都先校验超级管理员。</li>
 * </ul>
 *
 * <p>注意 list 不能放在 {@code /api/pw/**} 下：那条路径整体要求超管身份，
 * 普通用户打开对话页会直接 403。</p>
 */
@RestController
@RequiredArgsConstructor
public class AiModelController {

    private final AdminUserService adminUserService;
    private final AiModelService aiModelService;
    private final AiModelRepository aiModelRepository;
    private final SseRequestAuthenticator authenticator;

    /**
     * 全部模型（含停用），供下拉框使用。
     *
     * <p>返回停用项而不是只返回启用项：角色配置页需要显示「当前角色引用的模型已被停用」，
     * 否则下拉框会静默变成空选中，管理员不知道发生了什么。
     * 对话页自行过滤掉 {@code status != 1} 的项。</p>
     */
    @GetMapping("/api/ai/models/list")
    public R<List<Map<String, Object>>> list(HttpServletRequest httpRequest) {
        if (authenticator.authenticate(httpRequest) == null) {
            return R.unauthorized("未认证");
        }
        List<Map<String, Object>> data = new ArrayList<>();
        for (AiModel model : aiModelRepository.findAll(
                Sort.by(Sort.Direction.ASC, "sortOrder").and(Sort.by(Sort.Direction.ASC, "id")))) {
            Map<String, Object> item = new LinkedHashMap<>(3);
            item.put("key", model.getModelKey());
            item.put("label", model.getDisplayName());
            item.put("status", model.getStatus());
            data.add(item);
        }
        return R.ok(data);
    }

    /** 分页查询（含停用模型） */
    @EncryptedApi
    @GetMapping("/api/pw/aiModels/page")
    public R<PageResult<AiModel>> page(
            @RequestHeader("X-Username") String username,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        if (!adminUserService.isSuperAdmin(username)) {
            return R.forbidden("无权限访问");
        }
        return R.ok(aiModelService.page(page, size));
    }

    /** 新增模型 */
    @EncryptedApi
    @PostMapping("/api/pw/aiModels")
    public R<AiModel> create(@RequestHeader("X-Username") String username,
                             @RequestBody AiModel body) {
        if (!adminUserService.isSuperAdmin(username)) {
            return R.forbidden("无权限访问");
        }
        return aiModelService.create(body);
    }

    /** 编辑模型 */
    @EncryptedApi
    @PostMapping("/api/pw/aiModels/{id}")
    public R<AiModel> update(@RequestHeader("X-Username") String username,
                             @PathVariable Long id,
                             @RequestBody AiModel body) {
        if (!adminUserService.isSuperAdmin(username)) {
            return R.forbidden("无权限访问");
        }
        return aiModelService.update(id, body);
    }

    /** 启用 / 停用 */
    @EncryptedApi
    @PostMapping("/api/pw/aiModels/{id}/status")
    public R<AiModel> setStatus(@RequestHeader("X-Username") String username,
                                @PathVariable Long id,
                                @RequestParam int status) {
        if (!adminUserService.isSuperAdmin(username)) {
            return R.forbidden("无权限访问");
        }
        return aiModelService.setStatus(id, status);
    }

    /** 删除 */
    @EncryptedApi
    @PostMapping("/api/pw/aiModels/delete/{id}")
    public R<Void> delete(@RequestHeader("X-Username") String username,
                          @PathVariable Long id) {
        if (!adminUserService.isSuperAdmin(username)) {
            return R.forbidden("无权限访问");
        }
        return aiModelService.delete(id);
    }
}
