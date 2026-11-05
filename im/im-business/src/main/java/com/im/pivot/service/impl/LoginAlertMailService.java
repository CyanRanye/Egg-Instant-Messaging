package com.im.pivot.service.impl;

import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

/**
 * 异地登录安全提醒邮件发送服务。
 * 独立于验证码邮件，使用专用线程池异步发送，SMTP 失败仅记录日志。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LoginAlertMailService {
    private static final String TEMPLATE = """
            <!DOCTYPE html>
            <html>
            <head>
              <meta charset="UTF-8">
              <meta name="viewport" content="width=device-width, initial-scale=1.0">
            </head>
            <body style="margin:0;padding:0;background-color:#f5f7fb;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI','PingFang SC','Microsoft YaHei',Arial,sans-serif;">
              <table width="100%" cellpadding="0" cellspacing="0" style="background-color:#f5f7fb;padding:36px 16px;">
                <tr>
                  <td align="center">
                    <table width="600" cellpadding="0" cellspacing="0" style="max-width:600px;width:100%;background-color:#ffffff;border:1px solid #e6ebf4;border-radius:12px;overflow:hidden;">
                      <tr>
                        <td style="height:4px;background-color:#2563eb;font-size:0;line-height:0;">&nbsp;</td>
                      </tr>
                      <tr>
                        <td style="padding:26px 40px 0;">
                          <table width="100%" cellpadding="0" cellspacing="0">
                            <tr>
                              <td align="left">
                                <table cellpadding="0" cellspacing="0">
                                  <tr>
                                    <td style="width:30px;height:30px;background-color:#2563eb;border-radius:6px;color:#ffffff;font-size:16px;font-weight:700;text-align:center;line-height:30px;">E</td>
                                    <td style="padding-left:10px;font-size:15px;font-weight:600;color:#0f172a;letter-spacing:0.5px;">EIM 即时通讯</td>
                                  </tr>
                                </table>
                              </td>
                              <td align="right">
                                <span style="display:inline-block;padding:4px 10px;background-color:#eff6ff;border-radius:20px;font-size:11px;color:#2563eb;letter-spacing:0.5px;">账号安全</span>
                              </td>
                            </tr>
                          </table>
                        </td>
                      </tr>
                      <tr>
                        <td style="padding:30px 40px 0;">
                          <table width="100%" cellpadding="0" cellspacing="0">
                            <tr>
                              <td style="font-size:23px;font-weight:700;color:#0f172a;line-height:1.4;">异地登录提醒</td>
                            </tr>
                            <tr>
                              <td style="font-size:14px;color:#64748b;line-height:1.9;padding-top:10px;">
                                你好，{{Nickname}}：<br>
                                我们检测到你的账号在一个新的地点登录，请确认是否为本人操作。
                              </td>
                            </tr>
                          </table>
                        </td>
                      </tr>
                      <tr>
                        <td style="padding:24px 40px 0;">
                          <table width="100%" cellpadding="0" cellspacing="0" style="background-color:#f8fafc;border:1px solid #e9eef6;border-radius:10px;">
                            <tr>
                              <td style="padding:16px 18px 8px;font-size:12px;color:#94a3b8;letter-spacing:1px;">本次登录</td>
                              <td align="right" style="padding:16px 18px 8px;font-size:12px;color:#94a3b8;">{{LoginTime}}</td>
                            </tr>
                            <tr>
                              <td colspan="2" style="padding:0 18px 14px;font-size:16px;font-weight:700;color:#1d4ed8;">{{CurrentLocation}}</td>
                            </tr>
                            <tr>
                              <td colspan="2" style="height:1px;background-color:#e9eef6;font-size:0;line-height:0;">&nbsp;</td>
                            </tr>
                            <tr>
                              <td style="padding:14px 18px 8px;font-size:12px;color:#94a3b8;letter-spacing:1px;">上次登录</td>
                              <td align="right" style="padding:14px 18px 8px;font-size:12px;color:#94a3b8;">{{PreviousTime}}</td>
                            </tr>
                            <tr>
                              <td colspan="2" style="padding:0 18px 14px;font-size:15px;font-weight:600;color:#0f172a;">{{PreviousLocation}}</td>
                            </tr>
                            <tr>
                              <td colspan="2" style="height:1px;background-color:#e9eef6;font-size:0;line-height:0;">&nbsp;</td>
                            </tr>
                            <tr>
                              <td style="width:84px;padding:12px 18px 14px;font-size:12px;color:#94a3b8;">登录设备</td>
                              <td align="right" style="padding:12px 18px 14px;font-size:13px;color:#475569;">{{Device}}</td>
                            </tr>
                          </table>
                        </td>
                      </tr>
                      <tr>
                        <td style="padding:20px 40px 32px;">
                          <table width="100%" cellpadding="0" cellspacing="0" style="background-color:#f2f7ff;border-left:3px solid #bfdbfe;">
                            <tr>
                              <td style="padding:14px 16px;font-size:13px;color:#475569;line-height:1.8;">
                                如果这不是你本人的操作，请立即修改密码，并检查账号的登录设备。
                              </td>
                            </tr>
                          </table>
                        </td>
                      </tr>
                      <tr>
                        <td style="background-color:#f8fafc;border-top:1px solid #eef2f7;padding:18px 40px;text-align:center;font-size:12px;color:#94a3b8;line-height:1.9;">
                          本邮件由系统自动发送，请勿直接回复。<br>
                          EIM 即时通讯 · 让沟通更简单
                        </td>
                      </tr>
                    </table>
                  </td>
                </tr>
              </table>
            </body>
            </html>""";

    private final JavaMailSender javaMailSender;

    @Value("${spring.mail.username}")
    private String mailUsername;

    /**
     * 异步发送异地登录提醒。
     */
    @Async("loginAlertExecutor")
    public void sendAlert(String to, String nickname, String currentLocation, String previousLocation,
                          String previousTime, String loginTime, String device) {
        try {
            MimeMessage message = javaMailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(mailUsername);
            helper.setTo(to);
            helper.setSubject("EIM - 异地登录提醒");
            helper.setText(buildHtml(nickname, currentLocation, previousLocation, previousTime,
                    loginTime, device), true);
            javaMailSender.send(message);
            log.info("[异地登录提醒] 邮件发送成功，收件人：{}，{} -> {}", to, previousLocation, currentLocation);
        } catch (Exception e) {
            log.error("[异地登录提醒] 邮件发送失败，收件人：{}，原因：{}", to, e.getMessage(), e);
        }
    }

    private String buildHtml(String nickname, String currentLocation, String previousLocation,
                             String previousTime, String loginTime, String device) {
        return TEMPLATE
                .replace("{{Nickname}}", text(nickname, "用户"))
                .replace("{{CurrentLocation}}", text(currentLocation, "未知"))
                .replace("{{PreviousLocation}}", text(previousLocation, "未知"))
                .replace("{{PreviousTime}}", text(previousTime, "未知"))
                .replace("{{LoginTime}}", text(loginTime, "未知"))
                .replace("{{Device}}", text(device, "未知设备"));
    }

    private String text(String value, String fallback) {
        String safeValue = value == null || value.isBlank() ? fallback : value;
        return HtmlUtils.htmlEscape(safeValue);
    }
}
