/**
 * SFU 健康状态与 Prometheus 指标渲染的单元测试
 *
 * healthz 决定编排层是否重启容器（down=503），指标决定限速 / 降级能否被告警，
 * 状态机与文本格式都属于「错了没人发现」的类型，必须逐条断言。
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { deriveHealthStatus, hasPortCapacity, renderMetrics } from '../src/lib/metrics.js';

test('deriveHealthStatus: 没有存活 worker 一定是 down', () => {
  assert.equal(
    deriveHealthStatus({ aliveWorkers: 0, gaveUp: false, draining: false, shuttingDown: false, noCapacity: false }),
    'down',
  );
  assert.equal(
    deriveHealthStatus({ aliveWorkers: 0, gaveUp: true, draining: true, shuttingDown: true, noCapacity: true }),
    'down',
    'down 优先级高于 degraded',
  );
});

test('deriveHealthStatus: 下线 / 重建放弃 / 端口耗尽 都降级但不重启', () => {
  const base = { aliveWorkers: 2, gaveUp: false, draining: false, shuttingDown: false, noCapacity: false };
  assert.equal(deriveHealthStatus(base), 'ok');
  assert.equal(deriveHealthStatus({ ...base, draining: true }), 'degraded');
  assert.equal(deriveHealthStatus({ ...base, shuttingDown: true }), 'degraded');
  assert.equal(deriveHealthStatus({ ...base, gaveUp: true }), 'degraded');
  assert.equal(deriveHealthStatus({ ...base, noCapacity: true }), 'degraded');
});

test('hasPortCapacity: 至少一个存活 worker 未占满才算有容量', () => {
  assert.equal(hasPortCapacity([], 100), false);
  assert.equal(hasPortCapacity([{ alive: false, transports: 0 }], 100), false, '死掉的 worker 不提供容量');
  assert.equal(hasPortCapacity([{ alive: true, transports: 99 }], 100), true);
  assert.equal(hasPortCapacity([{ alive: true, transports: 100 }], 100), false);
  assert.equal(hasPortCapacity([{ alive: true, transports: 100 }, { alive: true, transports: 0 }], 100), true);
});

const METRICS_INPUT = {
  draining: false,
  workersTotal: 4,
  workersAlive: 3,
  rooms: 2,
  sessions: 17,
  transports: 9,
  producers: 3,
  consumers: 12,
  signalingTotal: 1234,
  signalingErrors: 5,
  rateLimited: 7,
  malformed: 2,
  deniedAdmin: 1,
  rejectedDraining: 0,
  uptimeSec: 88,
} as const;

test('renderMetrics: 每个指标都按输入值输出，且带 HELP/TYPE', () => {
  const text = renderMetrics({ ...METRICS_INPUT });
  const expected: Array<[string, string | number]> = [
    ['sfu_up', 1],
    ['sfu_draining', 0],
    ['sfu_workers_total', 4],
    ['sfu_workers_alive', 3],
    ['sfu_rooms', 2],
    ['sfu_sessions', 17],
    ['sfu_transports', 9],
    ['sfu_producers', 3],
    ['sfu_consumers', 12],
    ['sfu_signaling_total', 1234],
    ['sfu_signaling_errors', 5],
    ['sfu_rate_limited', 7],
    ['sfu_malformed', 2],
    ['sfu_denied_admin', 1],
    ['sfu_rejected_draining', 0],
    ['sfu_uptime_seconds', 88],
  ];
  for (const [name, value] of expected) {
    assert.ok(text.includes(`# HELP ${name} `), `${name} 缺少 HELP 行`);
    assert.ok(text.includes(`# TYPE ${name} `), `${name} 缺少 TYPE 行`);
    assert.ok(text.includes(`\n${name} ${value}\n`), `${name} 的值应为 ${value}`);
  }
  assert.ok(text.endsWith('\n'), 'Prometheus 文本格式要求以换行结尾');
});

test('renderMetrics: 没有存活 worker / 正在下线时 up 与 draining 翻转', () => {
  const text = renderMetrics({ ...METRICS_INPUT, workersAlive: 0, draining: true });
  assert.ok(text.includes('\nsfu_up 0\n'));
  assert.ok(text.includes('\nsfu_draining 1\n'));
});

test('renderMetrics: 不输出房间名 / 用户名 / token 等敏感信息', () => {
  const text = renderMetrics({ ...METRICS_INPUT });
  assert.equal(/roomId|username|token/i.test(text), false, '指标里不能出现业务标识与密钥字段');
});
