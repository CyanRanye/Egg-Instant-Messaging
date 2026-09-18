package com.im.pivot.interceptor;

import com.im.common.crypto.CryptoUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ResponseKeyInterceptor 单元测试：验证从 X-Response-Key 解密出 AES 密钥并写入 attribute，
 * 以及缺头/解密失败的 fail-open（始终放行）行为。
 */
class ResponseKeyInterceptorTest {

    private ResponseKeyInterceptor interceptor;
    private KeyPair keyPair;

    @BeforeEach
    void setUp() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keyPair = generator.generateKeyPair();
        PrivateKey privateKey = keyPair.getPrivate();
        interceptor = new ResponseKeyInterceptor(privateKey);
    }

    @Test
    void decryptsAesKeyAndStoresAttribute() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Response-Key", CryptoUtils.rsaEncrypt("[1,2,3]", keyPair.getPublic()));
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertTrue(interceptor.preHandle(request, response, null));

        byte[] decrypted = (byte[]) request.getAttribute("decryptedAesKey");
        assertTrue(decrypted != null, "成功解密后应写入 decryptedAesKey");
        assertTrue(Arrays.equals(new byte[]{1, 2, 3}, decrypted), "应按 JSON 数组反序列化为字节数组");
    }

    @Test
    void missingHeader_leavesNoAttributeAndPasses() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertTrue(interceptor.preHandle(request, response, null));
        assertNull(request.getAttribute("decryptedAesKey"));
    }

    @Test
    void invalidHeader_failsOpenWithoutThrowing() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Response-Key", "not-a-valid-encrypted-key");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertTrue(interceptor.preHandle(request, response, null), "解密失败仍应放行");
        assertNull(request.getAttribute("decryptedAesKey"));
    }
}