package com.im.pivot.advice;

import com.im.common.result.R;
import org.springframework.core.MethodParameter;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * R 响应体 → HTTP 状态码同步
 * 约定：HTTP 状态码与 {@link R#getCode()} 保持一致（200/201/400/401/403/404/409/429/500）。
 * 前端继续以 {@code response.ok} / {@code response.status} 判断成败，无需解析业务 code
 * 只处理控制器方法直接返回 {@link R} 的场景；以下情况天然不受影响：
 * 返回 {@code ResponseEntity} 的方法（泛型被擦除，supports 拿到的不是 R）
 * 文件下载（{@code Resource}）、AI 流式（SSE / void 写流）——返回类型均非 R
 *
 * <p>必须以最高优先级执行：{@link com.im.pivot.advice.EncryptResponseBodyAdvice}
 * 会把 R 整体替换成 {@code {encryptedBody}} 结构，若加密先行，
 * 这里的 {@code body instanceof R} 判定失效，401/403 等错误状态码会被吞成 200
 * （直接后果：前端 {@code response.ok} 恒为 true，「密码错误」被当成成功放行）。</p>
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RHttpStatusAdvice implements ResponseBodyAdvice<Object> {

    /**
     * 是否支持 {@link R} 类型的响应体
     * @param returnType
     * @param converterType
     * @return
     */
    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        Class<?> returnClass = returnType.getParameterType();
        return R.class.isAssignableFrom(returnClass);
    }

    /**
     * 在响应体写入前处理，根据 {@link R#getCode()} 设置 HTTP 状态码
     * @param body
     * @param returnType
     * @param selectedContentType
     * @param selectedConverterType
     * @param request
     * @param response
     * @return
     */
    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType selectedContentType,
                                  Class<? extends HttpMessageConverter<?>> selectedConverterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        if (body instanceof R<?> r) {
            int code = r.getCode();
            if (code >= 200 && code <= 599 && response instanceof ServletServerHttpResponse servletResponse) {
                servletResponse.getServletResponse().setStatus(code);
            }
        }
        return body;
    }
}
