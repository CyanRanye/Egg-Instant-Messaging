/**
 * PC 端头像下载的入参校验测试
 *
 * fetchAvatarBase64 只应处理「站内相对路径」：允许协议或 .. 越界，
 * 就会变成任意 URL 请求 / 读任意文件的口子，这里把拒绝条件逐个钉住。
 * （合法相对路径会真的发起 https 请求，不在单测范围内）
 */
import test from 'node:test'
import assert from 'node:assert/strict'
import { fetchAvatarBase64 } from '../lib/network.js'

test('fetchAvatarBase64: 空值与非字符串直接返回空串', async () => {
    assert.equal(await fetchAvatarBase64(''), '')
    assert.equal(await fetchAvatarBase64(undefined as unknown as string), '')
    assert.equal(await fetchAvatarBase64(null as unknown as string), '')
    assert.equal(await fetchAvatarBase64(123 as unknown as string), '')
})

test('fetchAvatarBase64: 带协议的绝对地址不允许（避免被当成任意 URL 请求）', async () => {
    assert.equal(await fetchAvatarBase64('http://evil.example.com/a.png'), '')
    assert.equal(await fetchAvatarBase64('https://evil.example.com/a.png'), '')
    assert.equal(await fetchAvatarBase64('file:///C:/secret.png'), '')
})

test('fetchAvatarBase64: 目录穿越与反斜杠路径不允许', async () => {
    assert.equal(await fetchAvatarBase64('../secret.png'), '')
    assert.equal(await fetchAvatarBase64('../../etc/passwd'), '')
    assert.equal(await fetchAvatarBase64('uploads\\..\\secret.png'), '')
    assert.equal(await fetchAvatarBase64('uploads\\secret.png'), '')
})
