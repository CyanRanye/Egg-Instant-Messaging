package com.im.pivot.security;

import org.springframework.core.MethodParameter;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * 把 {@link AdminAuthInterceptor} 写入的 {@link AdminPrincipal} 注入到
 * {@code @CurrentAdmin} 参数上。
 *
 * <p>缺失时直接抛错而不是注入 null：能走到这里说明路径挂在 {@code /api/admin/**} 下，
 * 拦截器本该已经放好 principal，缺了就是配置错误，宁可 500 也不要静默放行。</p>
 */
@Component
public class CurrentAdminArgumentResolver implements HandlerMethodArgumentResolver {

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.hasParameterAnnotation(CurrentAdmin.class)
                && AdminPrincipal.class.isAssignableFrom(parameter.getParameterType());
    }

    @Override
    public Object resolveArgument(MethodParameter parameter,
                                  ModelAndViewContainer mavContainer,
                                  NativeWebRequest webRequest,
                                  WebDataBinderFactory binderFactory) {
        Object principal = webRequest.getAttribute(AdminPrincipal.ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        if (principal == null) {
            throw new IllegalStateException(
                    "@CurrentAdmin 只能用于 /api/admin/** 接口（需经 AdminAuthInterceptor 校验）");
        }
        return principal;
    }
}
