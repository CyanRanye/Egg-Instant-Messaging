package com.im.common.crypto;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.MGF1ParameterSpec;
import java.util.Base64;

/**
 * 加密工具类 - AES-256-GCM 加解密
 */
public class CryptoUtils {

    // AES算法参数
    private static final String AES_ALGORITHM = "AES";
    private static final String AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_IV_LENGTH = 12;  // GCM标准IV长度
    private static final int GCM_TAG_LENGTH = 128; // 认证标签长度（bits）

    /**
     * AES-GCM加密
     * @param plaintext 明文
     * @param key 密钥（32字节 = 256位）
     * @return 加密结果：[IV][密文][认证标签]，Base64编码
     */
    public static String aesEncrypt(String plaintext, byte[] key) throws Exception {
        // 验证密钥长度
        if (key.length != 32) {
            throw new IllegalArgumentException("AES密钥长度必须为32字节（256位）");
        }

        // 生成随机IV
        byte[] iv = new byte[GCM_IV_LENGTH];
        SecureRandom random = new SecureRandom();
        random.nextBytes(iv);

        // 初始化加密器
        SecretKeySpec keySpec = new SecretKeySpec(key, AES_ALGORITHM);
        GCMParameterSpec gcmSpec = new GCMParameterSpec(GCM_TAG_LENGTH, iv);
        Cipher cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, gcmSpec);

        // 加密
        byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));

        // 拼接：IV + 密文（包含认证标签）
        byte[] result = new byte[iv.length + encrypted.length];
        System.arraycopy(iv, 0, result, 0, iv.length);
        System.arraycopy(encrypted, 0, result, iv.length, encrypted.length);

        // Base64编码返回
        return Base64.getEncoder().encodeToString(result);
    }

    /**
     * AES-GCM解密
     * @param encryptedBase64 加密数据（Base64编码）
     * @param key 密钥（32字节 = 256位）
     * @return 明文
     */
    public static String aesDecrypt(String encryptedBase64, byte[] key) throws Exception {
        // 验证密钥长度
        if (key.length != 32) {
            throw new IllegalArgumentException("AES密钥长度必须为32字节（256位）");
        }

        // Base64解码
        byte[] encryptedData = Base64.getDecoder().decode(encryptedBase64);

        // 分离IV和密文
        byte[] iv = new byte[GCM_IV_LENGTH];
        byte[] ciphertext = new byte[encryptedData.length - GCM_IV_LENGTH];
        System.arraycopy(encryptedData, 0, iv, 0, GCM_IV_LENGTH);
        System.arraycopy(encryptedData, GCM_IV_LENGTH, ciphertext, 0, ciphertext.length);

        // 初始化解密器
        SecretKeySpec keySpec = new SecretKeySpec(key, AES_ALGORITHM);
        GCMParameterSpec gcmSpec = new GCMParameterSpec(GCM_TAG_LENGTH, iv);
        Cipher cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, keySpec, gcmSpec);

        // 解密
        byte[] decrypted = cipher.doFinal(ciphertext);
        return new String(decrypted, StandardCharsets.UTF_8);
    }

    /**
     * RSA解密（使用私钥）
     * @param encryptedBase64 加密数据（Base64编码）
     * @param privateKey RSA私钥
     * @return 明文
     */
    public static String rsaDecrypt(String encryptedBase64, Key privateKey) throws Exception {
        byte[] encryptedData = Base64.getDecoder().decode(encryptedBase64);

        // 明确指定SHA-256作为主哈希和MGF1哈希，与前端Web Crypto API配置一致
        OAEPParameterSpec oaepParams = new OAEPParameterSpec(
                "SHA-256",
                "MGF1",
                new MGF1ParameterSpec("SHA-256"),
                PSource.PSpecified.DEFAULT
        );

        Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        cipher.init(Cipher.DECRYPT_MODE, privateKey, oaepParams);

        byte[] decrypted = cipher.doFinal(encryptedData);
        return new String(decrypted, StandardCharsets.UTF_8);
    }

    /**
     * RSA加密（使用公钥）
     * @param plaintext 明文
     * @param publicKey RSA公钥
     * @return 加密结果，Base64编码
     */
    public static String rsaEncrypt(String plaintext, PublicKey publicKey) throws Exception {
        byte[] encodedText = plaintext.getBytes(StandardCharsets.UTF_8);

        // 明确指定SHA-256作为主哈希和MGF1哈希，与前端Web Crypto API配置一致
        OAEPParameterSpec oaepParams = new OAEPParameterSpec(
                "SHA-256",
                "MGF1",
                new MGF1ParameterSpec("SHA-256"),
                PSource.PSpecified.DEFAULT
        );

        Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, publicKey, oaepParams);
        byte[] encrypted = cipher.doFinal(encodedText);

        return Base64.getEncoder().encodeToString(encrypted);
    }

    /**
     * 生成随机AES密钥（256位）
     * @return 32字节密钥
     */
    public static byte[] generateAesKey() {
        byte[] key = new byte[32];
        SecureRandom random = new SecureRandom();
        random.nextBytes(key);
        return key;
    }
}