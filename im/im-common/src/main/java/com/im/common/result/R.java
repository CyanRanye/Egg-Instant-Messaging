package com.im.common.result;

import java.io.Serial;
import java.util.Date;
import java.io.Serializable;
import com.fasterxml.jackson.annotation.JsonFormat;
/**
 * 统一响应体
 * 约定：HTTP 状态码与业务 {@code code} 保持一致（由 {@code RHttpStatusAdvice} 同步）
 * 前端可直接以 HTTP 状态码（{@code response.ok} / {@code response.status}）判断成败
 * 200 成功、201 创建成功、400 参数错误、401 未认证、403 禁止、404 不存在、409 冲突、429 请求过于频繁、500 服务器错误
 * @param <T> 业务数据类型
 */
public class R<T> implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public static final int SUCCESS = 200;
    public static final int CREATED = 201;
    public static final int BAD_REQUEST = 400;
    public static final int UNAUTHORIZED = 401;
    public static final int FORBIDDEN = 403;
    public static final int NOT_FOUND = 404;
    public static final int CONFLICT = 409;
    public static final int TOO_MANY_REQUESTS = 429;
    public static final int ERROR = 500;

    private int code;
    private String message;
    private T data;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date timestamp;

    public R() {
        this.code = SUCCESS;
        this.message = "成功";
        this.timestamp = new Date();
    }

    public R(int code, String message, T data) {
        this.code = code;
        this.message = message;
        this.data = data;
        this.timestamp = new Date();
    }

    // ==================== 成功响应 ====================

    public static <T> R<T> ok() {
        return restResult(null, SUCCESS, "操作成功");
    }

    public static <T> R<T> ok(T data) {
        return restResult(data, SUCCESS, "操作成功");
    }

    public static <T> R<T> ok(String message, T data) {
        return restResult(data, SUCCESS, message);
    }

    // ==================== 创建成功响应（201） ====================

    public static <T> R<T> created() {
        return restResult(null, CREATED, "创建成功");
    }

    public static <T> R<T> created(T data) {
        return restResult(data, CREATED, "创建成功");
    }

    public static <T> R<T> created(String message, T data) {
        return restResult(data, CREATED, message);
    }

    // ==================== 失败响应 ====================

    public static <T> R<T> fail(String message) {
        return restResult(null, ERROR, message);
    }

    public static <T> R<T> fail(int code) {
        return restResult(null, code, null);
    }

    public static <T> R<T> fail(int code, String message) {
        return restResult(null, code, message);
    }

    public static <T> R<T> fail(int code, String message, T data) {
        return restResult(data, code, message);
    }

    // ==================== 预设失败响应 ====================

    public static <T> R<T> badRequest(String message) {
        return restResult(null, BAD_REQUEST, message);
    }

    public static <T> R<T> unauthorized(String message) {
        return restResult(null, UNAUTHORIZED, message);
    }

    public static <T> R<T> forbidden(String message) {
        return restResult(null, FORBIDDEN, message);
    }

    public static <T> R<T> notFound(String message) {
        return restResult(null, NOT_FOUND, message);
    }

    public static <T> R<T> conflict(String message) {
        return restResult(null, CONFLICT, message);
    }

    public static <T> R<T> tooManyRequests(String message) {
        return restResult(null, TOO_MANY_REQUESTS, message);
    }

    public static <T> R<T> error(String message) {
        return restResult(null, ERROR, message);
    }

    // ==================== 统一构建入口 ====================

    private static <T> R<T> restResult(T data, int code, String message) {
        R<T> result = new R<>();
        result.setCode(code);
        result.setData(data);
        result.setMessage(message);
        return result;
    }

    // ==================== 判断方法 ====================

    public boolean isSuccess() {
        return this.code == SUCCESS;
    }

    // ==================== getter / setter（链式调用） ====================

    public int getCode() {
        return code;
    }

    public R<T> setCode(int code) {
        this.code = code;
        return this;
    }

    public String getMessage() {
        return message;
    }

    public R<T> setMessage(String message) {
        this.message = message;
        return this;
    }

    public T getData() {
        return data;
    }

    public R<T> setData(T data) {
        this.data = data;
        return this;
    }

    public Date getTimestamp() {
        return timestamp;
    }

    public R<T> setTimestamp(Date timestamp) {
        this.timestamp = timestamp;
        return this;
    }

    // ==================== toString ====================

    @Override
    public String toString() {
        return "R{" +
                "code=" + code +
                ", message='" + message + '\'' +
                ", data=" + data +
                ", timestamp=" + timestamp +
                '}';
    }
}