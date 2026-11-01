package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.PageResult;
import com.im.common.result.R;
import com.im.pivot.entity.AiModel;
import com.im.pivot.security.SseRequestAuthenticator;
import com.im.pivot.service.AiModelService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * AI 模型控制器。
 */
@RestController
@RequiredArgsConstructor
public class AiModelController {
    private final AiModelService aiModelService;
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
        return R.ok(aiModelService.list());
    }

    /** 分页查询（含停用模型） */
    @EncryptedApi
    @GetMapping("/api/pw/aiModels/page")
    public R<PageResult<AiModel>> page(
            @RequestHeader("X-Username") String username,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return R.ok(aiModelService.page(username, page, size));
    }

    /** 新增模型 */
    @EncryptedApi
    @PostMapping("/api/pw/aiModels")
    public R<AiModel> create(@RequestHeader("X-Username") String username,
                             @RequestBody AiModel body) {
        return R.created("创建成功", aiModelService.create(username, body));
    }

    /** 编辑模型 */
    @EncryptedApi
    @PostMapping("/api/pw/aiModels/{id}")
    public R<AiModel> update(@RequestHeader("X-Username") String username,
                             @PathVariable Long id,
                             @RequestBody AiModel body) {
        AiModelService.ModelSaveResult result = aiModelService.update(username, id, body);
        return R.ok(result.message(), result.model());
    }

    /** 启用 / 停用 */
    @EncryptedApi
    @PostMapping("/api/pw/aiModels/{id}/status")
    public R<AiModel> setStatus(@RequestHeader("X-Username") String username,
                                @PathVariable Long id,
                                @RequestParam int status) {
        AiModelService.ModelSaveResult result = aiModelService.setStatus(username, id, status);
        return R.ok(result.message(), result.model());
    }

    /** 删除 */
    @EncryptedApi
    @PostMapping("/api/pw/aiModels/delete/{id}")
    public R<Void> delete(@RequestHeader("X-Username") String username,
                          @PathVariable Long id) {
        aiModelService.delete(username, id);
        return R.ok("删除成功", null);
    }
}
