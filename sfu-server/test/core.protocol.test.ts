/**
 * SFU 协议层安全规则的单元测试
 *
 * - admin 信封：浏览器透传路径不能伪造 close_room（能关任意房间）
 * - safeEqual：内部通道 token 比较
 * - 令牌桶：开播瞬间的入房突发不能被误杀，持续失控流量必须被限
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { isAdminEnvelope, safeEqual, sessionKey, takeRateToken } from '../src/lib/core.js';

const ADMIN_TYPES = new Set(['close_room', 'ping']);

test('isAdminEnvelope: Spring 组装的 admin 信封通过', () => {
  assert.equal(isAdminEnvelope({ channel: 'admin', type: 'close_room', roomId: 'r1' }, ADMIN_TYPES), true);
  assert.equal(isAdminEnvelope({ channel: 'admin', type: 'ping' }, ADMIN_TYPES), true);
});

test('isAdminEnvelope: 带 sessionId 的 user 信封不能冒充管理指令', () => {
  assert.equal(
    isAdminEnvelope({ channel: 'admin', type: 'close_room', roomId: 'r1', sessionId: 'alice' }, ADMIN_TYPES),
    false,
    'sessionId 存在即为浏览器请求路径，必须拒绝',
  );
  assert.equal(isAdminEnvelope({ channel: 'admin', type: 'ping', sessionId: '' }, ADMIN_TYPES), false);
});

test('isAdminEnvelope: channel 不是 admin / type 不在管理集 一律拒绝', () => {
  assert.equal(isAdminEnvelope({ channel: 'user', type: 'close_room', roomId: 'r1' }, ADMIN_TYPES), false);
  assert.equal(isAdminEnvelope({ type: 'close_room', roomId: 'r1' }, ADMIN_TYPES), false);
  assert.equal(isAdminEnvelope({ channel: 'admin', type: 'produce', roomId: 'r1' }, ADMIN_TYPES), false);
  assert.equal(isAdminEnvelope(null, ADMIN_TYPES), false);
  assert.equal(isAdminEnvelope('admin', ADMIN_TYPES), false);
});

test('isAdminEnvelope: close_room 必须带非空 roomId，ping 不需要', () => {
  assert.equal(isAdminEnvelope({ channel: 'admin', type: 'close_room' }, ADMIN_TYPES), false);
  assert.equal(isAdminEnvelope({ channel: 'admin', type: 'close_room', roomId: '' }, ADMIN_TYPES), false);
  assert.equal(isAdminEnvelope({ channel: 'admin', type: 'close_room', roomId: 0 }, ADMIN_TYPES), true, 'roomId=0 是合法房间号');
  assert.equal(isAdminEnvelope({ channel: 'admin', type: 'ping', roomId: '' }, ADMIN_TYPES), true);
});

test('safeEqual: 只有完全相同的字符串才相等', () => {
  assert.equal(safeEqual('eim-dev-sfu-token', 'eim-dev-sfu-token'), true);
  assert.equal(safeEqual('eim-dev-sfu-token', 'eim-dev-sfu-tokeN'), false);
  assert.equal(safeEqual('short', 'longer-token'), false, '长度不同直接 false，不进入 timingSafeEqual');
  assert.equal(safeEqual('', ''), true);
  assert.equal(safeEqual(undefined, ''), true, '未传 token 归一化为空串');
  assert.equal(safeEqual(undefined, 'eim-dev-sfu-token'), false);
});

test('sessionKey: 有 clientId 时区分同名标签页，无 clientId 时兼容旧版', () => {
  assert.equal(sessionKey('alice', 'tab-1'), 'alice#tab-1');
  assert.notEqual(sessionKey('alice', 'tab-1'), sessionKey('alice', 'tab-2'));
  assert.equal(sessionKey('alice', null), 'alice');
  assert.equal(sessionKey('alice', ''), 'alice', '空 clientId 视为未提供');
});

test('takeRateToken: 突发额度内全部放行，超额后拒绝', () => {
  const bucket = { tokens: 3, last: 0 };
  assert.equal(takeRateToken(bucket, { ratePerSec: 1, burst: 3, now: 1000 }), true);
  assert.equal(takeRateToken(bucket, { ratePerSec: 1, burst: 3, now: 1000 }), true);
  assert.equal(takeRateToken(bucket, { ratePerSec: 1, burst: 3, now: 1000 }), true);
  assert.equal(takeRateToken(bucket, { ratePerSec: 1, burst: 3, now: 1000 }), false, '同一毫秒第 4 条应被限速');
});

test('takeRateToken: 随时间匀速回填，回填上限为 burst', () => {
  const bucket = { tokens: 0, last: 0 };
  assert.equal(takeRateToken(bucket, { ratePerSec: 10, burst: 20, now: 100 }), true, '0.1s 回填 1 个令牌');
  assert.equal(takeRateToken(bucket, { ratePerSec: 10, burst: 20, now: 100 }), false);

  // 长时间空闲后只能回填到 burst 上限，不会攒出无限额度的突发
  const idle = { tokens: 0, last: 0 };
  assert.equal(takeRateToken(idle, { ratePerSec: 10, burst: 5, now: 60_000 }), true);
  assert.equal(idle.tokens, 4);
});

test('takeRateToken: 时间倒退不会凭空产生令牌', () => {
  const bucket = { tokens: 0, last: 5_000 };
  assert.equal(takeRateToken(bucket, { ratePerSec: 1000, burst: 10, now: 1_000 }), false);
  assert.equal(bucket.tokens, 0, 'elapsed 为负时按 0 处理');
  assert.equal(bucket.last, 1_000);
});

test('takeRateToken: 开播瞬间的千条入房信令不被误杀（突发额度生效）', () => {
  const bucket = { tokens: 3000, last: 0 };
  let accepted = 0;
  for (let i = 0; i < 3000; i += 1) {
    if (takeRateToken(bucket, { ratePerSec: 1000, burst: 3000, now: 10 })) accepted += 1;
  }
  assert.equal(accepted, 3000);
  assert.equal(takeRateToken(bucket, { ratePerSec: 1000, burst: 3000, now: 10 }), false);
});
