/**
 * SFU 环境参数 / 网络地址 / 端口切分 的单元测试
 *
 * 这些规则出错的表现都是「生产黑屏但日志无异常」：
 * 监听地址选错、端口段切错、worker 数解析成 0，所以逐条钉住。
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import {
  positiveInt,
  resolveWorkerCount,
  buildListenIps,
  isLoopbackOnly,
  buildStartupWarnings,
  detectLanIpv4,
  computePortLayout,
  portRangeFor,
} from '../src/lib/core.js';

test('positiveInt: 非法值 / 非正数一律回退，正数取整', () => {
  assert.equal(positiveInt(undefined, 12), 12);
  assert.equal(positiveInt('', 12), 12);
  assert.equal(positiveInt('abc', 12), 12);
  assert.equal(positiveInt(0, 12), 12, '0 不是有效上限');
  assert.equal(positiveInt(-5, 12), 12);
  assert.equal(positiveInt('7.9', 12), 7, '小数向下取整');
  assert.equal(positiveInt(1, 12), 1, '1 是合法值');
});

test('resolveWorkerCount: 默认留一个核且最多 4 个，env 值不超过物理核数', () => {
  assert.equal(resolveWorkerCount(undefined, 1), 1, '单核机器至少 1 个 worker');
  assert.equal(resolveWorkerCount(undefined, 2), 1);
  assert.equal(resolveWorkerCount(undefined, 8), 4, '默认上限 4');
  assert.equal(resolveWorkerCount('6', 8), 6, '显式配置优先');
  assert.equal(resolveWorkerCount('99', 8), 8, '不得超过核数');
  assert.equal(resolveWorkerCount('0', 8), 4, '0 视为未配置，回退默认');
  assert.equal(resolveWorkerCount('-2', 8), 4);
});

test('buildListenIps: 显式 listenIp + announcedIp 以配置为准', () => {
  const r = buildListenIps({ listenIp: '10.0.0.5', announcedIp: '1.2.3.4', lanIp: '192.168.1.2' });
  assert.deepEqual(r.listenIps, [{ ip: '10.0.0.5', announcedIp: '1.2.3.4' }]);
  assert.equal(r.notice, undefined);
});

test('buildListenIps: 只配 listenIp 时不带 announcedIp', () => {
  const r = buildListenIps({ listenIp: '10.0.0.5', lanIp: '192.168.1.2' });
  assert.deepEqual(r.listenIps, [{ ip: '10.0.0.5' }]);
});

test('buildListenIps: 0.0.0.0 且无 announcedIp 属于无效组合，回退回环并提示', () => {
  const r = buildListenIps({ listenIp: '0.0.0.0' });
  assert.deepEqual(r.listenIps, [{ ip: '127.0.0.1' }]);
  assert.match(String(r.notice), /SFU_ANNOUNCED_IP/);
});

test('buildListenIps: 0.0.0.0 + announcedIp 合法（容器常见配置）', () => {
  const r = buildListenIps({ listenIp: '0.0.0.0', announcedIp: '203.0.113.9' });
  assert.deepEqual(r.listenIps, [{ ip: '0.0.0.0', announcedIp: '203.0.113.9' }]);
});

test('buildListenIps: 只配 announcedIp 时用局域网 IP 监听', () => {
  assert.deepEqual(
    buildListenIps({ announcedIp: '203.0.113.9', lanIp: '192.168.1.2' }).listenIps,
    [{ ip: '192.168.1.2', announcedIp: '203.0.113.9' }],
  );
  assert.deepEqual(
    buildListenIps({ announcedIp: '203.0.113.9' }).listenIps,
    [{ ip: '127.0.0.1', announcedIp: '203.0.113.9' }],
    '探测不到局域网 IP 时退回回环监听',
  );
});

test('buildListenIps: 都不配时同时监听回环与局域网', () => {
  assert.deepEqual(buildListenIps({ lanIp: '192.168.1.2' }).listenIps, [
    { ip: '127.0.0.1' },
    { ip: '192.168.1.2' },
  ]);
  assert.deepEqual(buildListenIps({}).listenIps, [{ ip: '127.0.0.1' }]);
});

test('isLoopbackOnly: 只有回环候选才算「仅本机可拉流」', () => {
  assert.equal(isLoopbackOnly([{ ip: '127.0.0.1' }]), true);
  assert.equal(isLoopbackOnly([{ ip: '::1' }]), true);
  assert.equal(isLoopbackOnly([{ ip: '127.0.0.1' }, { ip: '127.0.0.1', announcedIp: '127.0.0.1' }]), true);
  assert.equal(isLoopbackOnly([{ ip: '127.0.0.1' }, { ip: '192.168.1.2' }]), false);
  assert.equal(isLoopbackOnly([{ ip: '10.0.0.5', announcedIp: '203.0.113.9' }]), false);
  assert.equal(
    isLoopbackOnly([{ ip: '10.0.0.5', announcedIp: '127.0.0.1' }]),
    false,
    '监听地址非回环时不算回环部署',
  );
});

test('buildStartupWarnings: 回环 / announced 不是本机 / 容器内回环 / 默认密钥', () => {
  assert.deepEqual(
    buildStartupWarnings({
      loopbackOnly: true,
      inContainer: false,
      announcedIp: '',
      announcedIpIsLocal: false,
      usingDefaultToken: true,
    }),
    ['media_loopback_only', 'default_internal_token'],
  );
  assert.deepEqual(
    buildStartupWarnings({
      loopbackOnly: false,
      inContainer: false,
      announcedIp: '203.0.113.9',
      announcedIpIsLocal: false,
      usingDefaultToken: false,
    }),
    ['announced_ip_not_local'],
  );
  assert.deepEqual(
    buildStartupWarnings({
      loopbackOnly: false,
      inContainer: false,
      announcedIp: '0.0.0.0',
      announcedIpIsLocal: false,
      usingDefaultToken: false,
    }),
    [],
    '0.0.0.0 不是合法 announcedIp 值，交给 listenIps 逻辑回退，不再重复告警',
  );
  assert.deepEqual(
    buildStartupWarnings({
      loopbackOnly: false,
      inContainer: true,
      announcedIp: '127.0.0.1',
      announcedIpIsLocal: true,
      usingDefaultToken: false,
    }),
    ['announced_ip_loopback_in_container'],
  );
  assert.deepEqual(
    buildStartupWarnings({
      loopbackOnly: false,
      inContainer: false,
      announcedIp: '192.168.1.2',
      announcedIpIsLocal: true,
      usingDefaultToken: false,
    }),
    [],
    '全部配置正确时不应有任何告警',
  );
});

test('detectLanIpv4: 跳过 internal / IPv6 / 虚拟网卡，但仍记录所有地址', () => {
  const iface = (address: string, family: string, internal: boolean) => ({
    address,
    netmask: '255.255.255.0',
    family,
    mac: 'aa:bb:cc:dd:ee:ff',
    internal,
    cidr: `${address}/24`,
  });
  const result = detectLanIpv4({
    '以太网': [iface('192.168.1.20', 'IPv4', false)],
    'vEthernet (WSL)': [iface('172.29.0.1', 'IPv4', false)],
    'Loopback Pseudo-Interface 1': [iface('127.0.0.1', 'IPv4', true)],
    '以太网 IPv6': [iface('fe80::1', 'IPv6', false)],
  } as never);

  assert.equal(result.ip, '192.168.1.20', '虚拟网卡与回环不应被选为对外 IP');
  assert.deepEqual(result.all, ['192.168.1.20(以太网)', '172.29.0.1(vEthernet (WSL))']);
});

test('detectLanIpv4: 无可用网卡时回退空串', () => {
  assert.deepEqual(detectLanIpv4({}), { ip: '', all: [] });
});

test('computePortLayout: 端口段按 worker 数等分，容量取一半', () => {
  const layout = computePortLayout(40000, 49999, 4);
  assert.deepEqual(layout, { workerCount: 4, portChunk: 2500, transportsPerWorker: 1250 });

  const single = computePortLayout(40000, 49999, 1);
  assert.deepEqual(single, { workerCount: 1, portChunk: 10000, transportsPerWorker: 5000 });
});

test('computePortLayout: worker 数超过端口总数时不会除零', () => {
  const layout = computePortLayout(40000, 40002, 10);
  assert.equal(layout.workerCount, 3, '最多每个端口一个 worker');
  assert.equal(layout.portChunk, 1);
  assert.equal(layout.transportsPerWorker, 1, '容量下限为 1');
});

test('portRangeFor: 各段首尾相接且最后一段吃到 rtcMax', () => {
  const layout = computePortLayout(40000, 49999, 4);
  const ranges = [0, 1, 2, 3].map((id) => portRangeFor(id, layout, 40000, 49999));
  assert.deepEqual(ranges[0], { min: 40000, max: 42499 });
  assert.deepEqual(ranges[3], { min: 47500, max: 49999 });
  for (let i = 1; i < ranges.length; i += 1) {
    assert.equal(ranges[i].min, ranges[i - 1].max + 1, '相邻 worker 的端口段不能重叠也不能留空洞');
  }
  assert.equal(ranges[0].min, 40000);
  assert.equal(ranges[ranges.length - 1].max, 49999);
});

test('portRangeFor: 余数端口归最后一段，不产生空洞', () => {
  // 10001 个端口分给 3 个 worker：chunk=3333，前两段各 3333，最后一段吃掉剩下的 3335
  const layout = computePortLayout(40000, 50000, 3);
  assert.equal(layout.portChunk, 3333);
  const last = portRangeFor(2, layout, 40000, 50000);
  assert.deepEqual(last, { min: 46666, max: 50000 });
});
