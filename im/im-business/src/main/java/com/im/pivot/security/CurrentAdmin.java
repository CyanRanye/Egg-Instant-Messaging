package com.im.pivot.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 注入当前管理端操作者。
 *
 * <p>只能用于 {@code /api/admin/**} 下的接口——身份由 {@code AdminAuthInterceptor}
 * 校验后写入，{@code CurrentAdminArgumentResolver} 负责取出注入。</p>
 */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface CurrentAdmin {
}
