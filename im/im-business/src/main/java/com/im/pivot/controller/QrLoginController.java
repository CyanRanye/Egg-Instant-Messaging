package com.im.pivot.controller;

import com.im.common.result.R;
import com.im.pivot.service.QrLoginService;
import com.im.pivot.util.IpUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 扫码登录（设备交接）接口。
 *
 * <p>三个免鉴权端点（create / poll / cancel）在网关 {@code AuthGlobalFilter} 白名单内，
 * 因为此时 PC 端尚未持有任何凭证；它们的安全性由「一次性票据 + 独立的 pollSecret」保证：
 * 二维码里只放 ticketId，pollSecret 只回给创建者，截图泄露不等于能兑换凭证。</p>
 *
 * <p>scan / authorize 必须带用户身份（网关验签注入 X-Username），
 * 因为「把哪个账号交接给电脑」只能由已登录的设备决定。</p>
 */
@RestController
@RequestMapping("/api/auth/qr")
@RequiredArgsConstructor
public class QrLoginController {

    private final QrLoginService qrLoginService;

    /** PC 建票：返回 ticketId、pollSecret、二维码内容与 PC 的 deviceId。 */
    @PostMapping("/create")
    public R<Map<String, Object>> create(HttpServletRequest request) {
        String ip = IpUtils.getClientIp(request);
        String userAgent = request.getHeader("User-Agent");
        return R.ok(qrLoginService.create(ip, userAgent));
    }

    /**
     * PC 轮询。
     *
     * <p>状态为 ISSUED 时本次响应直接携带 accessToken 并下发 refreshToken Cookie，
     * 不再要求二次请求 —— 旧设备已经下线，任何额外的往返都在扩大「两端都不可用」的窗口。</p>
     */
    @GetMapping("/poll")
    public R<Map<String, Object>> poll(@RequestParam("ticket") String ticketId,
                                       @RequestParam("secret") String pollSecret,
                                       HttpServletRequest request,
                                       HttpServletResponse response) {
        return R.ok(qrLoginService.poll(ticketId, pollSecret, request, response));
    }

    /** APP 扫码：把当前账号绑定到票据（此步不下线任何设备）。 */
    @PostMapping("/scan")
    public R<Map<String, Object>> scan(@RequestHeader("X-Username") String username,
                                       @RequestBody Map<String, String> body) {
        String ticketId = body == null ? null : body.get("ticketId");
        String deviceId = body == null ? null : body.get("deviceId");
        return R.ok(qrLoginService.scan(ticketId, username, deviceId, null));
    }

    /** APP 确认授权：返回 ready，APP 收到后主动调用登出接口下线。 */
    @PostMapping("/authorize")
    public R<Map<String, Object>> authorize(@RequestHeader("X-Username") String username,
                                            @RequestBody Map<String, String> body) {
        String ticketId = body == null ? null : body.get("ticketId");
        String deviceId = body == null ? null : body.get("deviceId");
        return R.ok(qrLoginService.authorize(ticketId, username, deviceId));
    }

    /** PC 取消或 APP 反悔：释放槽位预留。 */
    @PostMapping("/cancel")
    public R<Void> cancel(@RequestBody Map<String, String> body) {
        String ticketId = body == null ? null : body.get("ticketId");
        String pollSecret = body == null ? null : body.get("pollSecret");
        qrLoginService.cancel(ticketId, pollSecret);
        return R.ok();
    }
}
