package com.im.pivot.handler;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 世界频道清洗：预编译正则 + 删除转义后不可能命中的 script 分支，
 * 输出语义保持与改造前一致。
 */
class ChatWebSocketHandlerSanitizeTest {

    /** 标签先被转义成实体，script 分支本就不可能命中；转义结果原样保留 */
    @Test
    void scriptTagIsEscapedNotStripped() {
        assertEquals("&lt;script&gt;alert(1)&lt;/script&gt;",
                ChatWebSocketHandler.sanitizeMessage("<script>alert(1)</script>"));
    }

    /** javascript: 协议片段仍要被清除 */
    @Test
    void javascriptProtocolIsRemoved() {
        assertEquals("alert(1)", ChatWebSocketHandler.sanitizeMessage("javascript:alert(1)"));
    }

    /** 事件属性 onerror / onload 仍要被清除，其余内容保留 */
    @Test
    void eventHandlersAreRemoved() {
        assertEquals("&lt;img src=x alert(1)&gt;",
                ChatWebSocketHandler.sanitizeMessage("<img src=x onerror=alert(1)>"));
        assertEquals("&lt;body alert(1)&gt;",
                ChatWebSocketHandler.sanitizeMessage("<body onload=alert(1)>"));
    }

    /** 大小写不敏感，与旧实现的正则旗标一致 */
    @Test
    void removalIsCaseInsensitive() {
        assertEquals("alert(1)", ChatWebSocketHandler.sanitizeMessage("JavaScript:alert(1)"));
        assertEquals("&lt;img src=x alert(1)&gt;",
                ChatWebSocketHandler.sanitizeMessage("<img src=x ONERROR=alert(1)>"));
    }

    /** 普通文本原样返回，不引入额外改动 */
    @Test
    void plainTextIsUnchanged() {
        assertEquals("hello 世界", ChatWebSocketHandler.sanitizeMessage("hello 世界"));
    }
}
