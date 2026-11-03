package com.im.pivot.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;

/**
 * 上传物回源的响应头加固。
 */
@Component
public class UploadSecurityHeaderFilter extends OncePerRequestFilter {

    private static final String UPLOADS_PREFIX = "/uploads/";

    /**
     * 允许浏览器内联展示的媒体扩展名；其余（zip、未知后缀）一律按附件下载
     */
    private static final Set<String> INLINE_EXTENSIONS =
            Set.of("jpg", "jpeg", "png", "gif", "webp", "bmp", "mp3", "mp4");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();
        if (path != null && path.startsWith(request.getContextPath() + UPLOADS_PREFIX)) {
            response.setHeader("X-Content-Type-Options", "nosniff");
            if (!isInlineAllowed(path)) {
                response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment");
            }
        }
        filterChain.doFilter(request, response);
    }

    /**
     * 判断路径最后一段的扩展名是否属于可内联的媒体类型
     */
    private boolean isInlineAllowed(String path) {
        int slash = path.lastIndexOf('/');
        String name = slash >= 0 ? path.substring(slash + 1) : path;
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return false;
        }
        return INLINE_EXTENSIONS.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }
}
