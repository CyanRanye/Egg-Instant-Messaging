package com.im.pivot.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 请求体反序列化测试。
 *
 * <p>record 里除了规范构造器还有一个 4 参便利构造器（给只关心消息内容的调用方用）。
 * Jackson 对多构造器的 record 可能选错创建器，而这类问题只会在「第一次真实请求」时
 * 才暴露——所以在这里先把它钉住。</p>
 */
class AiAssistDTOTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 群聊请求：前端实际发送的形状（含群名、成员数、空提问） */
    @Test
    void deserializesGroupPayload() throws Exception {
        String json = """
                {
                  "roleCode": "group_digest",
                  "windowSize": 100,
                  "question": "",
                  "messages": [
                    {"from": "zhangsan", "content": "周六爬不爬", "time": "20:31"},
                    {"from": "me", "content": "我可以", "time": "20:40"}
                  ],
                  "groupName": "周末爬山群",
                  "memberCount": 12
                }
                """;

        AiAssistDTO dto = objectMapper.readValue(json, AiAssistDTO.class);

        assertEquals("group_digest", dto.roleCode());
        assertEquals(100, dto.windowSize());
        assertEquals("", dto.question());
        assertEquals(2, dto.messages().size());
        assertEquals("周末爬山群", dto.groupName());
        assertEquals(12, dto.memberCount());

        assertEquals("zhangsan", dto.messages().get(0).from());
        assertFalse(dto.messages().get(0).fromMe());
        assertTrue(dto.messages().get(1).fromMe());
    }

    /** 私聊请求不带群字段，缺失值必须是 null 而不是反序列化失败 */
    @Test
    void deserializesPrivatePayloadWithoutGroupFields() throws Exception {
        String json = """
                {
                  "roleCode": "private_reply_helper",
                  "windowSize": 10,
                  "question": "她这是拒绝吗",
                  "messages": [{"from": "peer", "content": "再说吧", "time": "21:03"}]
                }
                """;

        AiAssistDTO dto = objectMapper.readValue(json, AiAssistDTO.class);

        assertEquals("private_reply_helper", dto.roleCode());
        assertEquals("她这是拒绝吗", dto.question());
        assertNull(dto.groupName());
        assertNull(dto.memberCount());
        assertFalse(dto.messages().get(0).fromMe());
    }

    /** 序列化回环：保证便利构造器没有把规范构造器的属性顺序搞乱 */
    @Test
    void roundTripsThroughSerialization() throws Exception {
        AiAssistDTO origin = new AiAssistDTO("group_digest", 50, "", null, "测试群", 3);
        String json = objectMapper.writeValueAsString(origin);
        AiAssistDTO back = objectMapper.readValue(json, AiAssistDTO.class);

        assertEquals("group_digest", back.roleCode());
        assertEquals(50, back.windowSize());
        assertEquals("测试群", back.groupName());
        assertEquals(3, back.memberCount());
    }
}
