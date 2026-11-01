package com.im.pivot.handler;

import com.im.common.result.R;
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
        log.warn("[认证失败] {} - URI: {}", e.getMessage(), request.getRequestURI());
        return R.unauthorized(e.getMessage());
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
        public UnauthorizedException(String message) {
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