#!/usr/bin/env python3
"""时序图 SVG 生成器：参与者泳道 + 消息箭头 + 备注框 + CSS 流动动画"""
import os
from html import escape as esc

W = 940
ROW = 40          # 每行高度
TOP = 190         # 第一条消息基线（留出参与者框与首个阶段条的空间）
BOX_W = 156
BOX_H = 46

HEAD = '''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" width="{W}" height="{H}" role="img" aria-labelledby="t d">
<title id="t">{title}</title>
<desc id="d">{desc}</desc>
<defs>
<marker id="a" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">
<path d="M2 1L8 5L2 9" fill="none" stroke="#378ADD" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"/>
</marker>
<marker id="ag" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">
<path d="M2 1L8 5L2 9" fill="none" stroke="#0F6E56" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"/>
</marker>
<style>
@keyframes dash {{ to {{ stroke-dashoffset: -20; }} }}
text {{ font-family: -apple-system, "Segoe UI", "PingFang SC", "Microsoft YaHei", sans-serif }}
.life {{ stroke: #CBD5E1; stroke-width: 1.2; stroke-dasharray: 4 5 }}
.msg {{ stroke: #378ADD; stroke-width: 1.5; fill: none }}
.rsp {{ stroke: #0F6E56; stroke-width: 1.5; fill: none; stroke-dasharray: 6 4; animation: dash 1.6s linear infinite }}
.lbl {{ font-size: 11.5px; fill: #1E293B }}
.lbl-r {{ font-size: 11.5px; fill: #0F6E56 }}
.note {{ fill: #FEF9E7; stroke: #E5D9A8; stroke-width: 0.8 }}
.note-t {{ font-size: 11px; fill: #6B5B2E }}
.phase {{ fill: #EEF2F7; stroke: #D6DEE8; stroke-width: 0.8 }}
.phase-t {{ font-size: 11px; fill: #475569 }}
@media (prefers-reduced-motion: reduce) {{ .rsp {{ animation: none }} }}
</style>
</defs>

<rect x="0" y="0" width="{W}" height="{H}" rx="16" fill="#F8FAFC"/>
<rect x="0.5" y="0.5" width="{W1}" height="{H1}" rx="16" fill="none" stroke="#E2E8F0"/>
<text x="36" y="42" font-size="17" font-weight="500" fill="#042C53">{title}</text>
<text x="36" y="64" font-size="12" fill="#64748B">{subtitle}</text>
'''


def build(title, subtitle, desc, parts, rows, fname):
    """parts: [(label, sub)]  等距分布
       rows: ('msg', i, j, text, kind) / ('self', i, text) / ('note', text, i, j) / ('phase', text)"""
    n = len(parts)
    xs = [int(W * (k + 0.5) / n) for k in range(n)]
    h = TOP + len(rows) * ROW + 46

    out = [HEAD.format(W=W, H=h, W1=W - 1, H1=h - 1, title=esc(title), subtitle=esc(subtitle), desc=esc(desc))]

    # 参与者框 + 生命线
    for k, (label, sub) in enumerate(parts):
        x = xs[k]
        out.append(f'<g><rect x="{x - BOX_W // 2}" y="86" width="{BOX_W}" height="{BOX_H}" rx="8" fill="#E6F1FB" stroke="#85B7EB" stroke-width="0.8"/>')
        out.append(f'<text x="{x}" y="{104}" font-size="12.5" font-weight="500" fill="#042C53" text-anchor="middle" dominant-baseline="central">{esc(label)}</text>')
        if sub:
            out.append(f'<text x="{x}" y="{121}" font-size="10.5" fill="#185FA5" text-anchor="middle" dominant-baseline="central">{esc(sub)}</text>')
        out.append('</g>')
        out.append(f'<line class="life" x1="{x}" y1="{86 + BOX_H}" x2="{x}" y2="{h - 24}"/>')

    y = TOP
    for row in rows:
        kind = row[0]
        if kind == 'msg':
            _, i, j, text, k2 = row
            x1, x2 = xs[i], xs[j]
            x1s = x1 + BOX_W // 2 if x2 > x1 else x1 - BOX_W // 2
            x2s = x2 - BOX_W // 2 - 2 if x2 > x1 else x2 + BOX_W // 2 + 2
            cls, mk, tcls = ('msg', 'a', 'lbl') if k2 == 's' else ('rsp', 'ag', 'lbl-r')
            out.append(f'<line class="{cls}" x1="{x1s}" y1="{y}" x2="{x2s}" y2="{y}" marker-end="url(#{mk})"/>')
            mid = (x1s + x2s) // 2
            out.append(f'<text class="{tcls}" x="{mid}" y="{y - 7}" text-anchor="middle">{esc(text)}</text>')
            y += ROW
        elif kind == 'self':
            _, i, text = row
            x = xs[i]
            out.append(f'<path class="msg" d="M{x} {y} L{x + 34} {y} L{x + 34} {y + 16} L{x + 3} {y + 16}" marker-end="url(#a)"/>')
            out.append(f'<text class="lbl" x="{x + 42}" y="{y + 6}" text-anchor="start">{esc(text)}</text>')
            y += ROW
        elif kind == 'note':
            _, text, i, j = row
            x1 = xs[i] - BOX_W // 2 + 8
            x2 = xs[j] + BOX_W // 2 - 8
            out.append(f'<rect class="note" x="{x1}" y="{y - 22}" width="{x2 - x1}" height="26" rx="5"/>')
            out.append(f'<text class="note-t" x="{(x1 + x2) // 2}" y="{y - 5}" text-anchor="middle">{esc(text)}</text>')
            y += ROW - 6
        elif kind == 'phase':
            _, text = row
            out.append(f'<rect class="phase" x="28" y="{y - 22}" width="{W - 56}" height="26" rx="5"/>')
            out.append(f'<text class="phase-t" x="44" y="{y - 5}" text-anchor="start">{esc(text)}</text>')
            y += ROW - 6

    out.append('</svg>\n')
    path = os.path.join('docs', fname)
    open(path, 'w', encoding='utf-8').write('\n'.join(out))
    import xml.etree.ElementTree as ET
    ET.parse(path)
    print(f'OK {path}  ({h}px)')


# ========== 5.1 认证与 Token 刷新 ==========
build(
    '认证与 Token 刷新', '双 Token 体系 · 网关与业务分层验签 · refreshToken 单次有效轮换',
    '客户端登录经网关转发到业务节点，业务节点携内部密钥向 im-auth 换取令牌；业务请求由网关本地验签；刷新时轮换令牌并重写 HttpOnly Cookie',
    [('客户端', ''), ('im-gateway', ':8444'), ('im-business', ':8080'), ('im-auth', ':8081')],
    [
        ('phase', '① 登录：令牌由 im-auth 签发'),
        ('msg', 0, 1, 'POST /api/users/login', 's'),
        ('msg', 1, 2, '转发（白名单路径）', 's'),
        ('self', 2, '校验密码 / 验证码'),
        ('msg', 2, 3, '/api/auth/login + X-Internal-Secret', 's'),
        ('msg', 3, 2, 'accessToken(30min) + refreshToken(7d)', 'r'),
        ('msg', 2, 0, '返回 Token', 'r'),
        ('phase', '② 业务请求：验签在网关本地完成'),
        ('msg', 0, 1, 'Authorization: Bearer accessToken', 's'),
        ('self', 1, '本地验签（HS512 共享密钥）'),
        ('msg', 1, 2, '转发 + X-Username + X-Real-IP', 's'),
        ('note', 'WS 握手由 AuthHandshakeInterceptor 本地再次验签，不经过网关', 1, 2),
        ('phase', '③ 令牌刷新：单次有效轮换'),
        ('msg', 0, 1, 'POST /api/auth/refreshToken（Cookie）', 's'),
        ('msg', 1, 2, '转发（白名单路径）', 's'),
        ('msg', 2, 3, '轮换 Token + X-Internal-Secret', 's'),
        ('msg', 3, 2, '新 accessToken / refreshToken', 'r'),
        ('msg', 2, 0, '新 accessToken + 重写 HttpOnly Cookie', 'r'),
    ],
    'seq-auth.svg'
)

# ========== 5.2 接口加密 ==========
build(
    '接口加密 · RSA + AES 混合加密', 'RSA 仅护送会话密钥，请求与响应体由 AES 加密',
    '前端获取 RSA 公钥后生成一次性 AES 密钥，用 AES 加密请求体、RSA 加密密钥；服务端反向解密并用同一密钥加密响应',
    [('前端', ''), ('im-business', ':8080')],
    [
        ('msg', 0, 1, 'GET /api/crypto/publicKey', 's'),
        ('msg', 1, 0, 'RSA 公钥', 'r'),
        ('note', '生成一次性 AES 密钥 → AES 加密请求体 → RSA 公钥加密该密钥', 0, 0),
        ('msg', 0, 1, '{ encryptedBody, encryptedAesKey } + X-Encrypted: true', 's'),
        ('self', 1, 'RSA 解出 AES 密钥 → AES 解密请求体'),
        ('note', 'DecryptRequestBodyAdvice', 1, 1),
        ('msg', 1, 0, '响应体 AES 加密（EncryptResponseBodyAdvice）', 'r'),
        ('note', '前端用本地 AES 密钥解密响应', 0, 0),
    ],
    'seq-crypto.svg'
)

# ========== 5.3 私聊消息链路 ==========
build(
    '私聊消息链路 · 异步持久化 + 节点路由', '发送不等待落库，ACK 在批量入库之后回推',
    '发送节点校验好友关系后异步投递 MQ，消费者批量 INSERT IGNORE 后计算未读并按 user→node 路由投递到接收方所有在线 session',
    [('发送方', ''), ('发送节点', 'im-business'), ('好友缓存', 'Caffeine'), ('RocketMQ', 'PRIVATE_CHAT_PERSIST'),
     ('持久化 Consumer', ''), ('MySQL', ''), ('Redis', '')],
    [
        ('msg', 0, 1, 'type=message · receiverId · content · clientId', 's'),
        ('self', 1, '好友关系校验（命中零 SQL）'),
        ('self', 1, 'Snowflake ID + client_id'),
        ('msg', 1, 3, 'asyncSend（不等待 DB）', 's'),
        ('msg', 3, 4, '批量拉取（默认 500 条 / 批）', 's'),
        ('msg', 4, 5, 'INSERT IGNORE 批量写入（client_id 幂等）', 's'),
        ('msg', 4, 6, '会话未读 UPSERT + INCRBY', 's'),
        ('msg', 4, 6, '查询 user → node 路由（TTL 120s）', 's'),
        ('note', '落库成功后按发送者聚合回推 message_ack_batch —— “已送达”等于“已入库”', 4, 4),
    ],
    'seq-private.svg'
)

# ========== 5.4 群聊消息链路 ==========
build(
    '群聊消息链路 · 两阶段投递', '第一阶段落库，事务提交后才扩散（GROUP_CHAT → GROUP_FANOUT）',
    '发送线程仅投递 GROUP_CHAT 即返回；消费者整批单事务落库后，把 32 条扩散条目合批为 GROUP_FANOUT，各节点按群分组批量投递',
    [('发送方客户端', ''), ('im-business', 'WS'), ('RocketMQ', ''), ('群聊持久化消费者', ''), ('群聊广播消费者', '各节点')],
    [
        ('msg', 0, 1, '发送群消息 { clientId, groupId, content }', 's'),
        ('note', '前端按 clientId 乐观插入占位', 0, 0),
        ('msg', 1, 2, 'asyncSend GROUP_CHAT', 's'),
        ('msg', 2, 3, '消费 GROUP_CHAT', 's'),
        ('self', 3, '幂等查重（clientId + groupId 唯一索引）'),
        ('self', 3, '整批单事务批量写库（500 条 / 批）'),
        ('msg', 3, 2, 'asyncSend GROUP_FANOUT（32 条扩散条目合批）', 's'),
        ('msg', 2, 4, '批量消费 64 条（BROADCASTING，各节点各一份）', 's'),
        ('msg', 4, 0, '按 group:{id} 分组批量投递', 's'),
        ('note', '客户端按 id 渲染替换乐观占位；离线用户上线后经历史拉取兜底', 0, 4),
    ],
    'seq-group.svg'
)

# ========== 5.7 语音通话链路 ==========
build(
    '语音通话链路 · WebRTC P2P', '信令经 WebSocket 转发，媒体流点对点直连，服务器不中转音视频',
    '主叫发起 call_request，服务端用 Lua 原子占位双向索引；占位成功后转发给被叫，双方交换 SDP 与 ICE 候选后媒体直连',
    [('主叫 A', ''), ('im-business', 'VoiceChatHandler'), ('Redis', 'im:voice:*'), ('被叫 B', '')],
    [
        ('note', '登录后即建立 /wss/voice-chat（账号级常驻）；通话期间前端全屏锁定', 0, 3),
        ('msg', 0, 1, 'call_request { callId, target, offer }', 's'),
        ('msg', 1, 2, 'Lua 原子占位（双向索引 · TTL 5min）', 's'),
        ('msg', 1, 0, 'user_busy { reason: calling / ringing / busy }', 'r'),
        ('msg', 1, 3, 'call_request { callId, from, offer }（占位成功）', 's'),
        ('msg', 1, 0, 'call_ringing（投递回执）', 'r'),
        ('msg', 3, 1, 'call_response { callId, accepted: true, answer }', 's'),
        ('msg', 1, 2, 'state = ESTABLISHED', 's'),
        ('msg', 1, 0, 'call_response { from, answer }', 'r'),
        ('note', '双向交换 ICE 候选（loop），双方 connectionState=connected 后才显示“通话中”', 0, 3),
        ('note', '媒体流 P2P 直连（DTLS/SRTP），服务器不中转任何媒体数据', 0, 3),
        ('msg', 0, 1, 'end_call { callId }', 's'),
        ('msg', 1, 2, 'CAS 删除索引与通话对象', 's'),
        ('msg', 1, 3, 'end_call', 's'),
    ],
    'seq-voice.svg'
)

# ========== 5.9 文件存储链路 ==========
build(
    '文件存储链路 · SeaweedFS + 本地回退', 'S3 模式与本地模式共用 /uploads/** 对外 URL',
    '上传由业务节点写入对象存储，下载经 /uploads/** 回源；S3 不可用时自动回退本地磁盘',
    [('前端', ''), ('im-business', ':8080'), ('SeaweedFS', 'S3 :8333'), ('本地磁盘', 'uploads/')],
    [
        ('phase', '上传（storage.type = s3）'),
        ('msg', 0, 1, 'POST /api/v1/files/upload-chat-image（multipart）', 's'),
        ('self', 1, '校验类型与大小 · 生成对象 key'),
        ('msg', 1, 2, 'S3 PutObject（path-style）', 's'),
        ('msg', 1, 0, '{ path: chat-images/img_xxx.png }', 'r'),
        ('phase', '下载（浏览器 <img> 直接访问）'),
        ('msg', 0, 1, 'GET /uploads/chat-images/img_xxx.png', 's'),
        ('msg', 1, 2, 'S3 GetObject 回源', 's'),
        ('msg', 1, 0, '文件流（Content-Type 按扩展名推断）', 'r'),
        ('phase', '降级（S3 启动健康检查失败）'),
        ('msg', 1, 3, '自动切换 LocalObjectStorageService，写上传目录', 's'),
        ('note', '对外 URL 不变；ZIP 下载走独立鉴权接口，不暴露公开路径', 0, 3),
    ],
    'seq-storage.svg'
)

# ========== 5.7 语音通话链路（TRTC 形态） ==========
build(
    '语音通话链路 · TRTC 形态', 'im.rtc.mode = trtc：信令与状态机不变，媒体改由腾讯云 TRTC 中转',
    '两种模式共用同一套信令与状态机；差异只在媒体面——enterRoom 后音频经 TRTC 中转，静音即停止上行',
    [('主叫 A', ''), ('im-business', 'VoiceChatHandler'), ('Redis', 'im:voice:*'), ('被叫 B', ''), ('腾讯云 TRTC', '房间')],
    [
        ('note', '信令仍为 /wss/voice-chat（账号级常驻）；媒体改由 TRTC 中转', 0, 3),
        ('msg', 0, 1, 'call_request { callId, target, offer: { media: "trtc" } }', 's'),
        ('msg', 1, 2, 'Lua 原子占位（双向索引 · TTL 5min）', 's'),
        ('msg', 1, 0, 'user_busy { reason: calling / ringing / busy }', 'r'),
        ('msg', 1, 3, 'call_request { callId, from, offer }（占位成功）', 's'),
        ('msg', 1, 0, 'call_ringing', 'r'),
        ('msg', 3, 4, 'enterRoom（主播）+ startLocalAudio', 's'),
        ('msg', 3, 1, 'call_response { callId, accepted: true, answer: { media: "trtc" } }', 's'),
        ('msg', 1, 2, 'state = ESTABLISHED', 's'),
        ('msg', 1, 0, 'call_response { from, answer }', 'r'),
        ('msg', 0, 4, 'enterRoom（主播）+ startLocalAudio', 's'),
        ('note', '音频经 TRTC 中转，静音即停止上行（updateLocalAudio mute）', 0, 3),
        ('msg', 0, 1, 'end_call { callId }', 's'),
        ('msg', 1, 2, 'CAS 删除索引与通话对象', 's'),
        ('msg', 1, 3, 'end_call', 's'),
        ('msg', 0, 4, 'exitRoom', 's'),
        ('msg', 3, 4, 'exitRoom', 's'),
    ],
    'seq-voice-trtc.svg'
)
