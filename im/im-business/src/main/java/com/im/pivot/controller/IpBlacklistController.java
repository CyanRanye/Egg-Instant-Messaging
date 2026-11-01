package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.PageResult;
import com.im.common.result.R;
import com.im.pivot.entity.IpBlacklist;
import com.im.pivot.service.IpBlacklistService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 管理员 IP 黑名单控制器
 */
@RestController
@RequestMapping("/api/ipBlacklist")
@RequiredArgsConstructor
public class IpBlacklistController {
    private final IpBlacklistService ipBlacklistService;

    /**
     * 分页查询黑名单 IP
     */
    @GetMapping
    @EncryptedApi
    public R<PageResult<IpBlacklist>> getPage(@RequestHeader("X-Username") String username,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "10") int size) {
        return R.ok(ipBlacklistService.page(username, page, size));
    }

    /**
     * 新增黑名单 IP
     */
    @PostMapping
    @EncryptedApi
    public R<Void> add(@RequestHeader("X-Username") String username,
                       @RequestBody IpBlacklist body) {
        ipBlacklistService.add(username, body);
        return R.created("已加入黑名单", null);
    }

    /**
     * 删除黑名单 IP（统一使用 POST）
     */
    @PostMapping("/delete/{ip}")
    @EncryptedApi
    public R<Void> delete(@RequestHeader("X-Username") String username,
                          @PathVariable String ip) {
        return ipBlacklistService.delete(username, ip)
                ? R.ok("已移出黑名单", null)
                : R.notFound("该 IP 不在黑名单中");
    }
}
