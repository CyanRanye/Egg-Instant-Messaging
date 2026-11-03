package com.im.pivot.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 上传物回源的安全响应头：媒体可内联，其余强制下载，且一律 nosniff。
 */
class UploadSecurityHeaderFilterTest {

    private final UploadSecurityHeaderFilter filter = new UploadSecurityHeaderFilter();

    @Test
    void mediaIsInlineButNoSniff() throws Exception {
        MockHttpServletResponse response = doFilter("/uploads/chat-mp4/video_1.mp4");

        assertEquals("nosniff", response.getHeader("X-Content-Type-Options"));
        assertNull(response.getHeader("Content-Disposition"));
    }

    @Test
    void archiveIsForcedToDownload() throws Exception {
        MockHttpServletResponse response = doFilter("/uploads/wj/a.zip");

        assertEquals("nosniff", response.getHeader("X-Content-Type-Options"));
        assertEquals("attachment", response.getHeader("Content-Disposition"));
    }

    @Test
    void unknownExtensionIsForcedToDownload() throws Exception {
        MockHttpServletResponse response = doFilter("/uploads/chat-images/shell.jsp");

        assertEquals("attachment", response.getHeader("Content-Disposition"));
    }

    @Test
    void nonUploadPathIsUntouched() throws Exception {
        MockHttpServletResponse response = doFilter("/api/v1/contacts/list");

        assertNull(response.getHeader("X-Content-Type-Options"));
        assertNull(response.getHeader("Content-Disposition"));
    }

    private MockHttpServletResponse doFilter(String uri) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> {
        });
        return response;
    }
}
