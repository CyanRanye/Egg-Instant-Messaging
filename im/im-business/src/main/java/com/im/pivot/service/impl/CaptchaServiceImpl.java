package com.im.pivot.service.impl;

import com.im.pivot.config.CaptchaProperties;
import com.im.pivot.dto.CaptchaImageResponse;
import com.im.pivot.handler.GlobalExceptionHandler.CaptchaRequiredException;
import com.im.pivot.handler.GlobalExceptionHandler.ServerErrorException;
import com.im.pivot.handler.GlobalExceptionHandler.TooManyRequestsException;
import com.im.pivot.service.CaptchaService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import javax.imageio.ImageIO;

/**
 * 图形验证码服务实现（参照 yb-master 的登录验证码流程）
 *
 * <ol>
 *   <li>出图：随机生成字符，写入 {@code captcha:image:{captchaId}}（短 TTL）；</li>
 *   <li>登录：原子取出并删除答案（GETDEL），忽略大小写比对；</li>
 *   <li>失败：抛 428，前端刷新图片后重试；成功：答案已被消费，无法重放。</li>
 * </ol>
 *
 * <p>图片使用 JDK 内置字体绘制，不依赖服务器安装特殊字体，容器环境可直接运行。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CaptchaServiceImpl implements CaptchaService {

    private static final String IMAGE_KEY_PREFIX = "captcha:image:";
    private static final String RATE_KEY_PREFIX = "captcha:rate:";

    /** 去掉 0/O/1/I/l 等易混淆字符 */
    private static final String CODE_CHARS = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final int IMAGE_WIDTH = 120;
    private static final int IMAGE_HEIGHT = 40;

    private final RedisTemplate<String, Object> redisTemplate;
    private final CaptchaProperties properties;
    private final SecureRandom random = new SecureRandom();

    @Override
    public boolean isEnabled() {
        return properties.isEnabled();
    }

    @Override
    public CaptchaImageResponse createImage(String clientIp) {
        checkRate(clientIp);

        int length = Math.max(2, Math.min(8, properties.getCodeLength()));
        StringBuilder code = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            code.append(CODE_CHARS.charAt(random.nextInt(CODE_CHARS.length())));
        }

        String captchaId = UUID.randomUUID().toString().replace("-", "");
        long ttl = Math.max(30, properties.getImageTtlSeconds());
        try {
            redisTemplate.opsForValue().set(IMAGE_KEY_PREFIX + captchaId, code.toString(),
                    Duration.ofSeconds(ttl));
        } catch (Exception e) {
            log.error("[图形验证码] 写入答案失败: {}", errorChain(e), e);
            throw new ServerErrorException("验证码服务暂不可用，请稍后重试", e);
        }

        return new CaptchaImageResponse(captchaId, renderImage(code.toString()), ttl);
    }

    @Override
    public void validate(String captchaId, String captchaCode) {
        if (!properties.isEnabled()) {
            return;
        }
        if (captchaId == null || captchaId.isBlank()
                || captchaCode == null || captchaCode.isBlank()) {
            throw new CaptchaRequiredException("请输入验证码");
        }

        Object raw;
        try {
            // GETDEL：答案无论对错都只能用一次
            raw = redisTemplate.opsForValue().getAndDelete(IMAGE_KEY_PREFIX + captchaId.trim());
        } catch (Exception e) {
            log.error("[图形验证码] 读取答案失败: {}", errorChain(e), e);
            throw new ServerErrorException("验证码服务暂不可用，请稍后重试", e);
        }
        if (!(raw instanceof String expected)) {
            throw new CaptchaRequiredException("验证码已过期，请点击图片刷新");
        }
        if (!expected.equalsIgnoreCase(captchaCode.trim())) {
            throw new CaptchaRequiredException("验证码不正确，请重新输入");
        }
    }

    /** 单 IP 每分钟出图上限，防止刷 Redis */
    private void checkRate(String clientIp) {
        int limit = properties.getMaxImagesPerMinute();
        if (limit <= 0) {
            return;
        }
        String ip = clientIp == null || clientIp.isBlank() ? "unknown" : clientIp;
        String window = String.valueOf(System.currentTimeMillis() / 60_000L);
        String key = RATE_KEY_PREFIX + ip + ":" + window;
        try {
            Long count = redisTemplate.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redisTemplate.expire(key, Duration.ofSeconds(90));
            }
            if (count != null && count > limit) {
                throw new TooManyRequestsException("验证码请求过于频繁，请稍后再试");
            }
        } catch (TooManyRequestsException e) {
            throw e;
        } catch (Exception e) {
            log.warn("[图形验证码] 限流检查失败，跳过本次限流: {}", e.getMessage());
        }
    }

    /** 用内置字体绘制干扰线 + 噪点，输出 base64 PNG */
    private String renderImage(String code) {
        BufferedImage image = new BufferedImage(IMAGE_WIDTH, IMAGE_HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        g.setColor(new Color(244, 248, 255));
        g.fillRect(0, 0, IMAGE_WIDTH, IMAGE_HEIGHT);

        for (int i = 0; i < 8; i++) {
            g.setColor(randomLineColor());
            int x1 = random.nextInt(IMAGE_WIDTH);
            int y1 = random.nextInt(IMAGE_HEIGHT);
            g.drawLine(x1, y1, x1 + random.nextInt(40) + 10, y1 + random.nextInt(16) - 8);
        }

        Font font = new Font(Font.SANS_SERIF, Font.BOLD | Font.ITALIC, IMAGE_HEIGHT - 10);
        g.setFont(font);
        int step = (IMAGE_WIDTH - 16) / Math.max(1, code.length());
        for (int i = 0; i < code.length(); i++) {
            int x = 8 + step * i;
            int y = IMAGE_HEIGHT - 11;
            double angle = Math.PI / 9 * (random.nextDouble() - 0.5);
            g.setColor(new Color(30 + random.nextInt(70), 50 + random.nextInt(70), 90 + random.nextInt(80)));
            g.rotate(angle, x, y);
            g.drawString(String.valueOf(code.charAt(i)), x, y);
            g.rotate(-angle, x, y);
        }

        for (int i = 0; i < 60; i++) {
            image.setRGB(random.nextInt(IMAGE_WIDTH), random.nextInt(IMAGE_HEIGHT),
                    new Color(180 + random.nextInt(60), 190 + random.nextInt(60), 210 + random.nextInt(45)).getRGB());
        }
        g.dispose();

        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return Base64.getEncoder().encodeToString(out.toByteArray());
        } catch (Exception e) {
            throw new ServerErrorException("验证码图片生成失败", e);
        }
    }

    private Color randomLineColor() {
        return new Color(120 + random.nextInt(100), 140 + random.nextInt(90), 180 + random.nextInt(70));
    }

    private static String errorChain(Throwable error) {
        StringBuilder chain = new StringBuilder();
        Throwable current = error;
        int depth = 0;
        while (current != null && depth++ < 5) {
            if (chain.length() > 0) {
                chain.append(" <- ");
            }
            chain.append(current.getClass().getSimpleName()).append(": ").append(current.getMessage());
            current = current.getCause();
        }
        return chain.toString();
    }
}
