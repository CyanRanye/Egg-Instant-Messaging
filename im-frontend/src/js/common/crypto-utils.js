// 模块级缓存变量，确保跨调用持久化
import { getAccessToken } from './token-manager.js';

let _rsaPublicKey = null;
let _importedPublicKey = null;
let _publicKeyPromise = null;

class CryptoUtils {
    // 从后端获取RSA公钥
    static async fetchPublicKey() {
        try {
            const token = getAccessToken();
            const headers = token ? { 'Authorization': `Bearer ${token}` } : {};
            const response = await fetch('/api/crypto/publicKey', { headers });
            // 后端返回 R 结构，统一解包取 data（{success, key}）
            const data = (await response.json()).data;
            if (data.success && data.key) {
                _rsaPublicKey = data.key;
                return data.key;
            } else {
                throw new Error('获取公钥失败: ' + data.message);
            }
        } catch (e) {
            throw e;
        }
    }
    // 导入RSA公钥
    static async importRsaPublicKey() {
        // 如果已经导入并缓存了公钥，直接返回
        if (_importedPublicKey) {
            return _importedPublicKey;
        }
        
        // 如果正在获取公钥，等待现有请求完成
        if (_publicKeyPromise) {
            await _publicKeyPromise;
            // 另一个并发调用可能已经导入并缓存了公钥
            if (_importedPublicKey) {
                return _importedPublicKey;
            }
        } else if (!_rsaPublicKey) {
            // 没有缓存的公钥，发起获取请求
            _publicKeyPromise = this.fetchPublicKey();
            await _publicKeyPromise;
            _publicKeyPromise = null;
        }
        
        // 导入公钥并缓存
        _importedPublicKey = await window.crypto.subtle.importKey(
            'jwk',
            _rsaPublicKey,
            {
                name: 'RSA-OAEP',
                hash: 'SHA-256'
            },
            false,
            ['encrypt']
        );
        
        return _importedPublicKey;
    }

    // 生成随机AES密钥（256位 = 32字节）
    static generateAesKey() {
        return window.crypto.getRandomValues(new Uint8Array(32));
    }

    // AES-GCM加密
    static async aesEncrypt(plaintext, key) {
        // 验证密钥长度
        if (key.length !== 32) {
            throw new Error('AES密钥长度必须为32字节（256位）');
        }

        // 生成随机IV（12字节）
        const iv = window.crypto.getRandomValues(new Uint8Array(12));

        // 导入AES密钥
        const cryptoKey = await window.crypto.subtle.importKey(
            'raw',
            key,
            'AES-GCM',
            false,
            ['encrypt']
        );

        // 加密
        const encodedText = new TextEncoder().encode(plaintext);
        const ciphertext = await window.crypto.subtle.encrypt(
            { name: 'AES-GCM', iv: iv },
            cryptoKey,
            encodedText
        );

        // 拼接IV和密文
        const ivAndCiphertext = new Uint8Array(iv.length + ciphertext.byteLength);
        ivAndCiphertext.set(iv, 0);
        ivAndCiphertext.set(new Uint8Array(ciphertext), iv.length);

        // Base64编码返回
        return this.uint8ArrayToBase64(ivAndCiphertext);
    }

    // AES-GCM解密
    static async aesDecrypt(encryptedBase64, key) {
        // 验证密钥长度
        if (key.length !== 32) {
            throw new Error('AES密钥长度必须为32字节（256位）');
        }

        // Base64解码
        const encryptedData = this.base64ToUint8Array(encryptedBase64);

        // 分离IV和密文（IV长度为12字节）
        const iv = encryptedData.slice(0, 12);
        const ciphertext = encryptedData.slice(12);

        // 导入AES密钥
        const cryptoKey = await window.crypto.subtle.importKey(
            'raw',
            key,
            'AES-GCM',
            false,
            ['decrypt']
        );

        // 解密
        const decryptedBuffer = await window.crypto.subtle.decrypt(
            { name: 'AES-GCM', iv: iv },
            cryptoKey,
            ciphertext
        );

        // 转换为字符串
        return new TextDecoder().decode(decryptedBuffer);
    }

    // RSA加密（使用公钥）
    static async rsaEncrypt(plaintext) {
        const publicKey = await this.importRsaPublicKey();
        const encodedText = new TextEncoder().encode(plaintext);

        const ciphertext = await window.crypto.subtle.encrypt(
            { name: 'RSA-OAEP' },
            publicKey,
            encodedText
        );

        return this.uint8ArrayToBase64(new Uint8Array(ciphertext));
    }

    // 加密请求体（混合加密）
    static async encryptRequestBody(body) {
        // 将body转换为JSON字符串
        const jsonStr = typeof body === 'string' ? body : JSON.stringify(body);

        // 生成随机AES密钥
        const aesKey = this.generateAesKey();

        // AES加密body
        const encryptedBody = await this.aesEncrypt(jsonStr, aesKey);

        // RSA加密AES密钥（先转换为JSON数组字符串）
        const aesKeyJson = JSON.stringify(Array.from(aesKey));
        const encryptedAesKey = await this.rsaEncrypt(aesKeyJson);

        return {
            encryptedBody,
            encryptedAesKey
        };
    }

    // Uint8Array转Base64
    static uint8ArrayToBase64(array) {
        let binary = '';
        const len = array.byteLength;
        for (let i = 0; i < len; i++) {
            binary += String.fromCharCode(array[i]);
        }
        return window.btoa(binary);
    }

   // Base64转Uint8Array
    static base64ToUint8Array(base64) {
        const binary_string = window.atob(base64);
        const len = binary_string.length;
        const bytes = new Uint8Array(len);
        for (let i = 0; i < len; i++) {
            bytes[i] = binary_string.charCodeAt(i);
        }
        return bytes;
    }
}

export default CryptoUtils;