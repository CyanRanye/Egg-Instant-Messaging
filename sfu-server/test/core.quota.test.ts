/**
 * SFU 配额 / 资源归属 / 生命周期判定 的单元测试
 *
 * 这些规则一旦写错，表现是「同名多标签页互相踢掉」「配额被虚高的关闭对象占满」
 * 或「任意用户能操作别人的 transport」，都不会有异常日志，所以必须钉住。
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import {
  ownedCount,
  liveCount,
  assertQuota,
  pruneClosed,
  ownEntity,
  shouldReleaseTransport,
  isAbandonedTransport,
  clampSpatialLayer,
  clampTemporalLayer,
} from '../src/lib/core.js';

interface FakeMedia {
  closed: boolean;
  appData?: { username?: string; clientId?: string | null };
}

function media(closed: boolean, username?: string, clientId?: string | null): FakeMedia {
  return { closed, appData: { username, clientId } };
}

function mapOf(entries: Array<[string, FakeMedia]>): Map<string, FakeMedia> {
  return new Map(entries);
}

test('ownedCount: 只统计「未关闭 + 属于该用户」的对象', () => {
  const transports = mapOf([
    ['t1', media(false, 'alice')],
    ['t2', media(false, 'alice')],
    ['t3', media(false, 'bob')],
    ['t4', media(true, 'alice')],
  ]);
  assert.equal(ownedCount(transports, 'alice'), 2);
  assert.equal(ownedCount(transports, 'bob'), 1);
  assert.equal(ownedCount(transports, 'carol'), 0);
});

test('liveCount: 统计房间内全部存活对象', () => {
  const consumers = mapOf([
    ['c1', media(false, 'alice')],
    ['c2', media(false, 'bob')],
    ['c3', media(true, 'alice')],
  ]);
  assert.equal(liveCount(consumers), 2);
  assert.equal(liveCount(new Map()), 0);
});

test('assertQuota: 达到上限抛错，未达到放行', () => {
  assert.doesNotThrow(() => assertQuota(0, 12, '每用户 transport 数'));
  assert.doesNotThrow(() => assertQuota(11, 12, '每用户 transport 数'));
  assert.throws(() => assertQuota(12, 12, '每用户 transport 数'), /每用户 transport 数达到上限 12/);
  assert.throws(() => assertQuota(13, 12, '每用户 transport 数'), /达到上限/);
});

test('pruneClosed: 剔除 mediasoup 已关闭但事件未回调的残留对象', () => {
  const producers = mapOf([
    ['p1', media(false, 'alice')],
    ['p2', media(true, 'alice')],
    ['p3', media(true, 'bob')],
  ]);
  pruneClosed(producers);
  assert.deepEqual([...producers.keys()], ['p1']);
});

test('ownEntity: 不存在 / 已关闭 / 非本人 三种情况都必须拒绝', () => {
  const transports = mapOf([['t1', media(false, 'alice')], ['t2', media(true, 'alice')]]);

  assert.equal(ownEntity(transports, 't1', 'alice', 'transport').appData?.username, 'alice');
  assert.throws(() => ownEntity(transports, 'missing', 'alice', 'transport'), /transport 不存在或已关闭/);
  assert.throws(() => ownEntity(transports, 't2', 'alice', 'transport'), /transport 不存在或已关闭/);
  assert.throws(() => ownEntity(transports, 't1', 'bob', 'transport'), /无权操作该 transport/);
});

test('ownEntity: producer / consumer 的错误信息与告警语义保持原样', () => {
  const producers = mapOf([['p1', media(false, 'alice')], ['p2', { closed: false }]]);
  assert.throws(() => ownEntity(producers, 'p2', 'alice', 'producer'), /无权操作该 producer/);
  assert.throws(() => ownEntity(producers, 'nope', 'alice', 'producer'), /producer 不存在或已关闭/);

  const consumers = mapOf([['c1', media(false, 'alice')]]);
  assert.throws(() => ownEntity(consumers, 'c1', 'bob', 'consumer'), /无权操作该 consumer/);
});

test('shouldReleaseTransport: 同一用户的另一个标签页不受影响', () => {
  const tab1 = { username: 'alice', clientId: 'tab-1' };
  const tab2 = { username: 'alice', clientId: 'tab-2' };
  assert.equal(shouldReleaseTransport(tab1, 'alice', 'tab-1'), true);
  assert.equal(shouldReleaseTransport(tab2, 'alice', 'tab-1'), false, '关掉 tab-1 不能连带清掉 tab-2');
  assert.equal(shouldReleaseTransport({ username: 'bob', clientId: 'tab-1' }, 'alice', 'tab-1'), false);
});

test('shouldReleaseTransport: 旧版 Spring 不带 clientId 时按 username 全量释放', () => {
  assert.equal(shouldReleaseTransport({ username: 'alice', clientId: 'tab-1' }, 'alice', null), true);
  assert.equal(shouldReleaseTransport({ username: 'alice', clientId: null }, 'alice', 'tab-1'), true, '历史对象没有归属实例，按用户释放');
  assert.equal(shouldReleaseTransport({ username: 'alice' }, 'alice', null), true);
  assert.equal(shouldReleaseTransport(undefined, 'alice', null), false);
  assert.equal(shouldReleaseTransport({ clientId: 'tab-1' }, 'alice', 'tab-1'), false, '没有归属用户的对象不能按用户名释放');
});

test('isAbandonedTransport: 创建后迟迟未 connect 的才视为废弃', () => {
  const ttl = 60_000;
  const now = 1_000_000;
  assert.equal(isAbandonedTransport({ username: 'alice', connected: false, createdAt: now - ttl }, 'alice', now, ttl), true);
  assert.equal(
    isAbandonedTransport({ username: 'alice', connected: false, createdAt: now - ttl + 1 }, 'alice', now, ttl),
    false,
    'TTL 内不动，避免误伤「先批量建两个 transport 再依次 connect」',
  );
  assert.equal(
    isAbandonedTransport({ username: 'alice', connected: true, createdAt: now - ttl * 10 }, 'alice', now, ttl),
    false,
    '已握手的 transport 不清理',
  );
  assert.equal(isAbandonedTransport({ username: 'bob', createdAt: 0 }, 'alice', now, ttl), false, '只清理自己的对象');
  assert.equal(isAbandonedTransport(undefined, 'alice', now, ttl), false);
});

test('clampSpatialLayer: 越界层号降级到有效区间', () => {
  assert.equal(clampSpatialLayer(0, 3), 0);
  assert.equal(clampSpatialLayer(2, 3), 2);
  assert.equal(clampSpatialLayer(9, 3), 2, '前端挡位表比服务端多时按最大层生效');
  assert.equal(clampSpatialLayer(1, 1), 0, '单层 producer 只能落到 0');
});

test('clampTemporalLayer: 只保留 0~2，未传则不下发', () => {
  assert.equal(clampTemporalLayer(undefined), undefined);
  assert.equal(clampTemporalLayer(0), 0);
  assert.equal(clampTemporalLayer(2), 2);
  assert.equal(clampTemporalLayer(5), 2);
});
