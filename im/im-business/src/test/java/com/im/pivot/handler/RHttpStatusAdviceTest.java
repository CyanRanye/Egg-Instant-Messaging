package com.im.pivot.handler;

import com.im.common.result.R;
import com.im.pivot.advice.RHttpStatusAdvice;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletResponse;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RHttpStatusAdvice 单元测试：验证 R.code 同步到 HTTP 状态码，且只作用于直接返回 R 的方法。
 */
class RHttpStatusAdviceTest {

    private final RHttpStatusAdvice advice = new RHttpStatusAdvice();

    /** 测试用控制器：直接返回 R 与返回 ResponseEntity 的方法签名 */
    @SuppressWarnings("unused")
    static class DemoController {
        public R<String> rMethod() { return R.ok(); }
        public org.springframework.http.ResponseEntity<R<String>> entityMethod() { return null; }
        public String stringMethod() { return ""; }
    }

    private MethodParameter param(String methodName) throws NoSuchMethodException {
        Method method = DemoController.class.getDeclaredMethod(methodName);
        return new MethodParameter(method, -1);
    }

    @Test
    void supports_onlyReturnsTrueForRReturnType() throws NoSuchMethodException {
        Class<? extends HttpMessageConverter<?>> converter = StringHttpMessageConverter.class;
        assertTrue(advice.supports(param("rMethod"), converter), "返回 R 的方法应被处理");
        assertFalse(advice.supports(param("entityMethod"), converter), "返回 ResponseEntity 的方法不应被处理");
        assertFalse(advice.supports(param("stringMethod"), converter), "返回普通类型的方法不应被处理");
    }

    @Test
    void beforeBodyWrite_setsHttpStatusFromCode() {
        MockHttpServletResponse mockResponse = new MockHttpServletResponse();
        ServletServerHttpResponse serverResponse = new ServletServerHttpResponse(mockResponse);
        R<String> body = R.forbidden("权限不足");

        Object result = advice.beforeBodyWrite(body, null, MediaType.APPLICATION_JSON,
                StringHttpMessageConverter.class, null, serverResponse);

        assertSame(body, result, "body 应原样返回，不包装");
        assertEquals(403, mockResponse.getStatus(), "HTTP 状态码应等于 R.code");
    }

    @Test
    void beforeBodyWrite_successCodeMapsTo200() {
        MockHttpServletResponse mockResponse = new MockHttpServletResponse();
        ServletServerHttpResponse serverResponse = new ServletServerHttpResponse(mockResponse);
        R<String> body = R.ok("成功");

        advice.beforeBodyWrite(body, null, MediaType.APPLICATION_JSON,
                StringHttpMessageConverter.class, null, serverResponse);

        assertEquals(200, mockResponse.getStatus());
    }

    @Test
    void beforeBodyWrite_createdCodeMapsTo201() {
        MockHttpServletResponse mockResponse = new MockHttpServletResponse();
        ServletServerHttpResponse serverResponse = new ServletServerHttpResponse(mockResponse);
        R<String> body = R.created("创建成功");

        advice.beforeBodyWrite(body, null, MediaType.APPLICATION_JSON,
                StringHttpMessageConverter.class, null, serverResponse);

        assertEquals(201, mockResponse.getStatus());
    }

    @Test
    void beforeBodyWrite_conflictAndTooManyRequestsMapToHttpStatus() {
        MockHttpServletResponse mockResponse = new MockHttpServletResponse();
        ServletServerHttpResponse serverResponse = new ServletServerHttpResponse(mockResponse);
        R<String> body = R.conflict("群名已存在");

        advice.beforeBodyWrite(body, null, MediaType.APPLICATION_JSON,
                StringHttpMessageConverter.class, null, serverResponse);

        assertEquals(409, mockResponse.getStatus());

        // 复用 advice 验证 429
        R<String> rateBody = R.tooManyRequests("请求过于频繁，请稍后再试");
        advice.beforeBodyWrite(rateBody, null, MediaType.APPLICATION_JSON,
                StringHttpMessageConverter.class, null, serverResponse);
        assertEquals(429, mockResponse.getStatus());
    }

    @Test
    void beforeBodyWrite_illegalCodeIsIgnored() {
        // code 超出 HTTP 范围时不应设置状态码（保持默认 200），也不应抛异常
        MockHttpServletResponse mockResponse = new MockHttpServletResponse();
        ServletServerHttpResponse serverResponse = new ServletServerHttpResponse(mockResponse);
        R<String> body = new R<>(999, "非法code", null);

        advice.beforeBodyWrite(body, null, MediaType.APPLICATION_JSON,
                StringHttpMessageConverter.class, null, serverResponse);

        assertEquals(200, mockResponse.getStatus());
    }
}
