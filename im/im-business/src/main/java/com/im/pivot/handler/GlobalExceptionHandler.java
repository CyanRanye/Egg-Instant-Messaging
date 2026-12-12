package com.im.pivot.handler;

import com.im.common.result.R;
import com.im.pivot.util.LogThrottle;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * 全局异常处理类
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * 同类失败的日志最小间隔。
     *
     * 401/428/429 属于客户端常态结果，且完全由请求方控制触发频率。
     * 逐条 warn 会被几行 curl 刷满磁盘（见 {@link LogThrottle}），
     * 这里合并成「每 10 秒一条 + 省略计数」，异常不会消失，只是不再线性放大。
     */
    private static final long CLIENT_ERROR_LOG_WINDOW_MS = 10_000L;

    /** 窗口长度（秒），仅用于日志文案 */
    private static final long CLIENT_ERROR_LOG_WINDOW_SECONDS = CLIENT_ERROR_LOG_WINDOW_MS / 1000;

    /**
     * 业务异常处理
     */
    @ExceptionHandler(BusinessException.class)
    public R<String> handleBusinessException(BusinessException e, HttpServletRequest request) {
        return R.badRequest(e.getMessage());
    }

    /**
     * 认证失败处理
     */
    @ExceptionHandler(UnauthorizedException.class)
    public R<String> handleUnauthorizedException(UnauthorizedException e, HttpServletRequest request) {
        if (e.isQuiet()) {
            // 预期内的拒绝（如匿名访客没有 refreshToken）：只留 debug，不进 warn
            log.debug("[认证失败] {} - URI: {}", e.getMessage(), request.getRequestURI());
            return R.unauthorized(e.getMessage());
        }
        int suppressed = LogThrottle.tryAcquire("401:" + e.getMessage(), CLIENT_ERROR_LOG_WINDOW_MS);
        if (suppressed == 0) {
            log.warn("[认证失败] {} - URI: {}", e.getMessage(), request.getRequestURI());
        } else if (suppressed > 0) {
            log.warn("[认证失败] {} - URI: {}（近 {} 秒内同类失败另有 {} 条已省略）",
                    e.getMessage(), request.getRequestURI(), CLIENT_ERROR_LOG_WINDOW_SECONDS, suppressed);
        }
        return R.unauthorized(e.getMessage());
    }

    /**
     * 需要先完成人机验证（428 Precondition Required）
     */
    @ExceptionHandler(CaptchaRequiredException.class)
    public R<String> handleCaptchaRequiredException(CaptchaRequiredException e, HttpServletRequest request) {
        int suppressed = LogThrottle.tryAcquire("428:" + e.getMessage(), CLIENT_ERROR_LOG_WINDOW_MS);
        if (suppressed == 0) {
            log.info("[需要人机验证] {} - URI: {}", e.getMessage(), request.getRequestURI());
        } else if (suppressed > 0) {
            log.info("[需要人机验证] {} - URI: {}（近 {} 秒内另有 {} 条已省略）",
                    e.getMessage(), request.getRequestURI(), CLIENT_ERROR_LOG_WINDOW_SECONDS, suppressed);
        }
        return R.fail(428, e.getMessage());
    }

    /**
     * 请求过于频繁（429），如短时间内刷取验证挑战
     */
    @ExceptionHandler(TooManyRequestsException.class)
    public R<String> handleTooManyRequestsException(TooManyRequestsException e, HttpServletRequest request) {
        int suppressed = LogThrottle.tryAcquire("429:" + e.getMessage(), CLIENT_ERROR_LOG_WINDOW_MS);
        if (suppressed == 0) {
            log.warn("[请求过于频繁] {} - URI: {}", e.getMessage(), request.getRequestURI());
        } else if (suppressed > 0) {
            log.warn("[请求过于频繁] {} - URI: {}（近 {} 秒内另有 {} 条已省略）",
                    e.getMessage(), request.getRequestURI(), CLIENT_ERROR_LOG_WINDOW_SECONDS, suppressed);
        }
        return R.tooManyRequests(e.getMessage());
    }

    /**
     * 参数异常处理
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public R<String> handleIllegalArgumentException(IllegalArgumentException e, HttpServletRequest request) {
        return R.badRequest(e.getMessage());
    }

    /**
     * 设备验证失败处理
     */
    @ExceptionHandler(DeviceValidationException.class)
    public R<String> handleDeviceValidationException(DeviceValidationException e, HttpServletRequest request) {
        log.warn("[设备验证失败] {} - URI: {}", e.getMessage(), request.getRequestURI());
        return R.unauthorized(e.getMessage());
    }

    /**
     * 权限不足处理
     */
    @ExceptionHandler(ForbiddenException.class)
    public R<String> handleForbiddenException(ForbiddenException e, HttpServletRequest request) {
        log.warn("[权限不足] {} - URI: {}", e.getMessage(), request.getRequestURI());
        return R.forbidden(e.getMessage());
    }

    /**
     * 账号锁定处理（密码错误次数过多）
     */
    @ExceptionHandler(AccountLockedException.class)
    public R<String> handleAccountLockedException(AccountLockedException e, HttpServletRequest request) {
        log.warn("[账号锁定] {} - URI: {}", e.getMessage(), request.getRequestURI());
        return R.forbidden(e.getMessage());
    }

    /**
     * 资源不存在处理（如帖子已删除）
     */
    @ExceptionHandler(NotFoundException.class)
    public R<String> handleNotFoundException(NotFoundException e, HttpServletRequest request) {
        log.warn("[资源不存在] {} - URI: {}", e.getMessage(), request.getRequestURI());
        return R.notFound(e.getMessage());
    }

    /**
     * 资源冲突处理（如名称重复）
     */
    @ExceptionHandler(ConflictException.class)
    public R<String> handleConflictException(ConflictException e, HttpServletRequest request) {
        log.warn("[资源冲突] {} - URI: {}", e.getMessage(), request.getRequestURI());
        return R.conflict(e.getMessage());
    }

    /**
     * 服务端处理失败（保留业务给出的错误文案）
     */
    @ExceptionHandler(ServerErrorException.class)
    public R<String> handleServerErrorException(ServerErrorException e, HttpServletRequest request) {
        log.error("[服务异常] {} - URI: {}", e.getMessage(), request.getRequestURI());
        return R.error(e.getMessage());
    }

    /**
     * 请求参数类型不匹配（如 contactId=null / 非数字），返回 400 而不是落入未知异常
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public R<String> handleTypeMismatch(MethodArgumentTypeMismatchException e, HttpServletRequest request) {
        log.warn("[参数类型错误] URI: {}, 参数: {}, 值: {}",
                request.getRequestURI(), e.getName(), e.getValue());
        return R.badRequest("参数 " + e.getName() + " 格式不正确");
    }

    /**
     * 未知异常处理
     */
    @ExceptionHandler(Exception.class)
    public R<String> handleException(Exception e, HttpServletRequest request) {
        log.error("[未知异常] URI: {}, 错误: {}", request.getRequestURI(), e.getMessage(), e);
        return R.error("未知异常、未知参数或者页面永久移动");
    }

    /**
     * 业务异常
     */
    public static class BusinessException extends RuntimeException {
        public BusinessException(String message) {
            super(message);
        }
    }

    /**
     * 认证失败异常
     */
    public static class UnauthorizedException extends RuntimeException {
        /**
         * 是否为「预期内的拒绝」。
         * 典型场景：游客打开页面时没有 refreshToken Cookie —— 这不是异常，
         * 是匿名访客的正常状态，只该出现在 debug 日志里，
         * 否则每个访客每次打开页面都会在 warn 级别留一条，还会被刷量脚本放大。
         */
        private final boolean quiet;

        public UnauthorizedException(String message) {
            this(message, false);
        }

        public UnauthorizedException(String message, boolean quiet) {
            super(message);
            this.quiet = quiet;
        }

        public boolean isQuiet() {
            return quiet;
        }
    }

    /**
     * 人机验证未通过（返回 428，提示前端刷新图形验证码）
     */
    public static class CaptchaRequiredException extends RuntimeException {
        public CaptchaRequiredException(String message) {
            super(message);
        }
    }

    /**
     * 请求过于频繁异常（返回 429）
     */
    public static class TooManyRequestsException extends RuntimeException {
        public TooManyRequestsException(String message) {
            super(message);
        }
    }

    /**
     * 设备验证失败异常
     */
    public static class DeviceValidationException extends RuntimeException {
        public DeviceValidationException(String message) {
            super(message);
        }
    }

    /**
     * 权限不足异常
     */
    public static class ForbiddenException extends RuntimeException {
        public ForbiddenException(String message) {
            super(message);
        }
    }

    /**
     * 账号锁定异常（密码错误次数过多）
     */
    public static class AccountLockedException extends RuntimeException {
        public AccountLockedException(String message) {
            super(message);
        }
    }

    /**
     * 资源不存在异常（返回 404）
     */
    public static class NotFoundException extends RuntimeException {
        public NotFoundException(String message) {
            super(message);
        }
    }

    /**
     * 资源冲突异常（返回 409）
     */
    public static class ConflictException extends RuntimeException {
        public ConflictException(String message) {
            super(message);
        }
    }

    /**
     * 服务端处理失败异常（返回 500，保留业务文案）
     */
    public static class ServerErrorException extends RuntimeException {
        public ServerErrorException(String message) {
            super(message);
        }

        public ServerErrorException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}