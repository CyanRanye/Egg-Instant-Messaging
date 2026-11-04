package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.im.common.result.R;
import com.im.pivot.config.VerifyCodeProperties;
import com.im.pivot.entity.User;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.client.AuthClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import jakarta.mail.internet.MimeMessage;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * 邮箱验证码服务类
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailVerifyServiceImpl implements EmailVerifyService {
    private final StringRedisTemplate stringRedisTemplate;
    private final JavaMailSender javaMailSender;
    private final VerifyCodeProperties verifyCodeProperties;
    private final AuthClient authClient;
    private final UserRepository userRepository;
    private final OnlineUserService onlineUserService;
    private final EimTokenService eimTokenService;
    private final UserService userService;

    @Value("${spring.mail.username}")
    private String mailUsername;

    @Value("${auth.internal-secret}")
    private String internalSecret;

    /**
     * 邮箱验证码Redis键前缀
     */
    private static final String KEY_PREFIX = "email:verify:";
    private static final String DAILY_PREFIX = "email:daily:";
    private static final Random RANDOM = new Random();
    private static final DateTimeFormatter DTF = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private static final String VERIFY_CODE_TEMPLATE = """
            <!DOCTYPE html>
                               <html>
                               <head>
                                 <meta charset="UTF-8">
                                 <meta name="viewport" content="width=device-width, initial-scale=1.0">
                               </head>
                               <body style="margin:0;padding:0;background-color:#f4f6f9;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI','PingFang SC','Microsoft YaHei',sans-serif;">
                                 <table width="100%" cellpadding="0" cellspacing="0" style="background-color:#f4f6f9;padding:30px 0;">
                                   <tr>
                                     <td align="center">
                                       <table width="600" cellpadding="0" cellspacing="0" style="max-width:600px;width:100%;background-color:#ffffff;border-radius:16px;overflow:hidden;box-shadow:0 4px 24px rgba(0,0,0,0.08);">
                                         <tr>
                                           <td style="background:linear-gradient(135deg,#67c23a,#52b82e);padding:48px 30px 36px;text-align:center;">
                                             <table width="100%" cellpadding="0" cellspacing="0">
            
                                                 <td align="center" style="font-size:26px;font-weight:700;color:#ffffff;letter-spacing:2px;padding-top:12px;">
                                                   邮箱验证
                                                 </td>
                                               </tr>
                                               <tr>
                                                 <td align="center" style="font-size:14px;color:rgba(255,255,255,0.85);padding-top:8px;font-weight:400;">
                                                   请使用以下验证码完成操作
                                                 </td>
                                               </tr>
                                             </table>
                                           </td>
                                         </tr>
                                         <tr>
                                           <td style="padding:40px 36px;">
                                             <table width="100%" cellpadding="0" cellspacing="0">
                                               <tr>
                                                 <td style="font-size:15px;color:#333333;line-height:1.8;padding-bottom:8px;">
                                                   尊敬的用户，您好！
                                                 </td>
                                               </tr>
                                               <tr>
                                                 <td style="font-size:14px;color:#666666;line-height:1.8;padding-bottom:8px;">
                                                   您正在进行邮箱验证操作，以下是您的验证码：
                                                 </td>
                                               </tr>
                                               <tr>
                                                 <td align="center" style="padding:32px 0 28px;">
                                                   <table cellpadding="0" cellspacing="0" style="display:inline-block;background:linear-gradient(135deg,#67c23a,#52b82e);border-radius:12px;box-shadow:0 4px 16px rgba(103,194,58,0.3);">
                                                     <tr>
                                                       <td style="padding:18px 48px;font-size:38px;font-weight:800;color:#ffffff;letter-spacing:10px;font-family:'Courier New',Consolas,monospace;">
                                                         {{VerifyCode}}
                                                       </td>
                                                     </tr>
                                                   </table>
                                                 </td>
                                               </tr>
                                               <tr>
                                                 <td style="font-size:13px;color:#999999;line-height:1.8;text-align:center;padding-bottom:16px;">
                                                   验证码有效期为 <strong style="color:#67c23a;">5 分钟</strong>，请勿泄露给他人
                                                 </td>
                                               </tr>
                                               <tr>
                                                 <td style="height:1px;background-color:#eeeeee;margin:0;font-size:0;">&nbsp;</td>
                                               </tr>
                                               <tr>
                                                 <td style="font-size:13px;color:#999999;line-height:1.8;padding-top:16px;">
                                                   如果您没有进行此操作，请忽略此邮件。<br>
                                                   如遇问题，请联系我们的客服团队。
                                                 </td>
                                               </tr>
                                             </table>
                                           </td>
                                         </tr>
                                       </table>
                                     </td>
                                   </tr>
                                 </table>
                               </body>
                               </html>""";

    /** 下发邮箱验证码。 */
    @Override
    public String sendVerifyCode(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new IllegalArgumentException("用户不存在"));
        String email = user.getEmail();
        if (email == null || email.trim().isEmpty()) {
            throw new IllegalArgumentException("该用户未设置邮箱，无法使用邮箱验证码登录");
        }

        String dailyKey = DAILY_PREFIX + email + ":" + LocalDate.now().format(DATE_FMT);
        String dailyCountStr = stringRedisTemplate.opsForValue().get(dailyKey);
        int dailyCount = 0;
        if (dailyCountStr != null) {
            dailyCount = Integer.parseInt(dailyCountStr);
        }
        if (dailyCount >= verifyCodeProperties.getDailyLimit()) {
            throw new RuntimeException("该邮箱今日验证码发送次数已达上限");
        }

        String resendKey = KEY_PREFIX + "resend:" + email;
        String lastSend = stringRedisTemplate.opsForValue().get(resendKey);
        if (lastSend != null) {
            throw new RuntimeException("请勿频繁发送验证码，请稍后再试");
        }

        int codeLength = verifyCodeProperties.getLength() != null ? verifyCodeProperties.getLength() : 6;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < codeLength; i++) {
            sb.append(RANDOM.nextInt(10));
        }
        String code = sb.toString();

        String sendTime = LocalDateTime.now().format(DTF);
        String redisValue = user.getUsername() + ":" + code + ":" + sendTime;
        String key = KEY_PREFIX + email;

        long expireSeconds = verifyCodeProperties.getExpireSeconds() != null
                ? verifyCodeProperties.getExpireSeconds() : 300;
        stringRedisTemplate.opsForValue().set(key, redisValue, expireSeconds, TimeUnit.SECONDS);

        long resendInterval = verifyCodeProperties.getResendIntervalSeconds() != null
                ? verifyCodeProperties.getResendIntervalSeconds() : 60;
        stringRedisTemplate.opsForValue().set(resendKey, "1", resendInterval, TimeUnit.SECONDS);

        stringRedisTemplate.opsForValue().increment(dailyKey);
        long dailyExpire = 86400L;
        stringRedisTemplate.expire(dailyKey, dailyExpire, TimeUnit.SECONDS);

        try {
            MimeMessage message = javaMailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(mailUsername);
            helper.setTo(email);
            helper.setSubject("EIM即时通讯 - 邮箱验证码");
            String htmlContent = VERIFY_CODE_TEMPLATE.replace("{{VerifyCode}}", code);
            helper.setText(htmlContent, true);
            javaMailSender.send(message);

            log.info("验证码邮件发送成功，收件人：{}，验证码：{}", email, code);
            return "验证码发送成功";
        } catch (Exception e) {
            log.error("验证码邮件发送失败，收件人：{}，错误：{}", email, e.getMessage(), e);
            stringRedisTemplate.delete(key);
            throw new RuntimeException("邮件发送失败，请稍后重试");
        }
    }

    /** 校验邮箱验证码并完成登录，返回 Token 与设备信息。 */
    @Override
    public Map<String, String> verifyCodeAndLogin(String username, String code) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new IllegalArgumentException("用户不存在"));
        String email = user.getEmail();
        if (email == null || email.trim().isEmpty()) {
            throw new IllegalArgumentException("该用户未设置邮箱，无法使用邮箱验证码登录");
        }

        String key = KEY_PREFIX + email;
        String redisValue = stringRedisTemplate.opsForValue().get(key);
        if (redisValue == null) {
            throw new IllegalArgumentException("验证码不存在或已过期，请重新发送");
        }

        String[] parts = redisValue.split(":");
        if (parts.length < 2) {
            throw new IllegalArgumentException("验证码数据异常");
        }
        String storedCode = parts[1];
        if (!storedCode.equals(code)) {
            throw new IllegalArgumentException("验证码错误");
        }

        stringRedisTemplate.delete(key);
        stringRedisTemplate.delete(KEY_PREFIX + "resend:" + email);

        /**
         * 登录时刷新等级与头衔(等级由注册时间推算,老数据可能过期)
         */
        if (userService.refreshLevelAndTitle(user)) {
            userRepository.save(user);
        }

        String deviceId = "email-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                + "-" + Long.toHexString(System.currentTimeMillis());
        onlineUserService.userOnline(username, deviceId);

        Map<String, String> authRequest = new HashMap<>();
        authRequest.put("username", username);
        R<Map<String, String>> loginResult = authClient.login(authRequest, internalSecret);
        Map<String, String> tokens = loginResult != null ? loginResult.getData() : null;
        if (tokens == null) throw new RuntimeException("认证服务未返回令牌");

        /**
         * 存储最新 token 对，供刷新时比对（登出/被踢后失效）
         */
        eimTokenService.storeTokens(username, tokens.get("accessToken"), tokens.get("refreshToken"));

        String now = LocalDateTime.now().format(DTF);
        log.info("[邮箱验证码登录] 用户：{} | 邮箱：{} | 时间：{}", username, email, now);

        Map<String, String> result = new HashMap<>();
        result.putAll(tokens);
        result.put("deviceId", deviceId);
        result.put("username", username);
        return result;
    }
}