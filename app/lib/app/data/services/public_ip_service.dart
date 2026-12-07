import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:get_storage/get_storage.dart';

/// 客户端公网出口 IP（仅开发模式启用）
///
/// 合规约束：生产模式下前端绝不请求任何第三方公网 IP 服务商，也不读取/上报
/// 客户端出口 IP。IP 属地由服务端从原生连接 IP（网关 RemoteAddress /
/// X-Forwarded-For）解析，原始 IP 不出服务器。
///
/// 开关在下方 [PublicIpService._reportEnabled] 常量，默认 true（局域网调试模式）。
/// 【重要】打生产包前必须改成 false，否则会向第三方泄露用户出口 IP，违反个保法。
/// 详见 app/README.md。
class PublicIpService {
  PublicIpService._();

  static final PublicIpService instance = PublicIpService._();

  /// IP 上报开关（硬编码，默认 true = 局域网调试模式，允许上报）。
  ///
  /// true（局域网调试模式）：前端向第三方公网 IP 服务查询出口 IP 并上报，
  ///   后端才能从公网 IP 解析出属地。仅限内网/局域网调试使用。
  ///
  /// false（生产模式）：禁止请求第三方、禁止上报出口 IP，属地由服务端从原生
  ///   连接 IP 解析。《个人信息保护法》合规要求，生产构建必须为此值。
  ///
  /// 【开发者注意】本项目默认值为 true 方便局域网调试。打正式包发布给真实用户前，
  ///   必须把本行改为 false！详见 app/README.md。
  static const bool _reportEnabled = true;

  /// 是否启用第三方 IP 上报（供外部判断，便于测试与诊断）。
  static bool get reportEnabled => _reportEnabled;

  static const String _cacheKey = 'eim_client_public_ip';
  static const Duration _ttl = Duration(hours: 24);
  static const Duration _timeout = Duration(seconds: 5);

  /// 只用「强制 IPv4」的服务：ip2region 的 v4 离线库解析不了 IPv6。
  static const List<String> _services = [
    'https://api-ipv4.ip.sb/ip',
    'https://ipinfo.io/ip',
    'https://ip.3322.net',
    'https://ipv4.icanhazip.com',
  ];

  static final RegExp _ipv4 = RegExp(r'^\d{1,3}(\.\d{1,3}){3}$');

  String? _cached;
  DateTime? _cachedAt;
  Future<String?>? _inFlight;
  bool _loaded = false;

  /// 测试用强制开关：让 [debugSetCached] 注入的值在 production 构建下也可读出。
  bool _testForceEnabled = false;

  /// 同步读缓存（可能为 null）。拦截器里每发一个请求都会调它，必须零延迟。
  String? get cached {
    if (!_reportEnabled && !_testForceEnabled) return null;
    if (!_loaded) {
      _loaded = true;
      _restore();
    }
    final at = _cachedAt;
    if (at == null || DateTime.now().difference(at) > _ttl) return null;
    return _cached;
  }

  void _restore() {
    try {
      final raw = GetStorage().read<dynamic>(_cacheKey);
      if (raw is! Map) return;
      final ip = raw['ip']?.toString();
      final ts = raw['ts'];
      if (!_isValidIpv4(ip) || ts is! int) return;
      _cached = ip;
      _cachedAt = DateTime.fromMillisecondsSinceEpoch(ts);
    } catch (_) {
      // 缓存损坏按缺失处理，下次请求会重新拉
    }
  }

  /// 主动刷新（缓存缺失/过期时调用）。并发调用共享同一个请求。
  /// 生产模式恒返回 null，不发起任何网络请求。
  Future<String?> refresh() {
    if (!_reportEnabled && !_testForceEnabled) return Future.value(null);
    final existing = _inFlight;
    if (existing != null) return existing;
    final task = _fetch().whenComplete(() => _inFlight = null);
    _inFlight = task;
    return task;
  }

  /// 启动时预热：有缓存就直接返回，没有则后台拉一次（不 await，不拖启动）。
  /// 生产模式为空操作。
  void warmUp() {
    if (!_reportEnabled && !_testForceEnabled) return;
    if (cached != null) return;
    unawaited(refresh());
  }

  Future<String?> _fetch() async {
    if (!_reportEnabled && !_testForceEnabled) return null;
    for (final url in _services) {
      HttpClient? client;
      try {
        client = HttpClient()..connectionTimeout = _timeout;
        final request = await client.getUrl(Uri.parse(url));
        final response = await request.close().timeout(_timeout);
        if (response.statusCode != HttpStatus.ok) continue;
        final text = (await response.transform(utf8.decoder).join()).trim();
        final ip = _extractIp(text);
        if (_isValidIpv4(ip)) {
          _cached = ip;
          _cachedAt = DateTime.now();
          try {
            await GetStorage().write(_cacheKey, {
              'ip': ip,
              'ts': _cachedAt!.millisecondsSinceEpoch,
            });
          } catch (_) {
            // 写缓存失败不影响本次使用
          }
          if (kDebugMode) {
            // ignore: avoid_print
            print('[PublicIp] 公网出口 IP=$ip');
          }
          return ip;
        }
      } catch (_) {
        // 该服务不可达，换下一个
      } finally {
        client?.close(force: true);
      }
    }
    if (kDebugMode) {
      // ignore: avoid_print
      print('[PublicIp] 所有服务都不可达，本次请求不带头部');
    }
    return cached;
  }

  /// 有的服务回 JSON `{"ip":"1.2.3.4"}`，有的直接回纯文本。
  static String? _extractIp(String text) {
    if (text.isEmpty) return null;
    if (text.startsWith('{')) {
      try {
        final decoded = jsonDecode(text);
        if (decoded is Map) return decoded['ip']?.toString();
      } catch (_) {
        return null;
      }
      return null;
    }
    // 纯文本可能带换行/空白
    return text
        .split(RegExp(r'\s'))
        .firstWhere((s) => s.isNotEmpty, orElse: () => '');
  }

  static bool _isValidIpv4(String? ip) {
    if (ip == null || !_ipv4.hasMatch(ip)) return false;
    for (final part in ip.split('.')) {
      final n = int.tryParse(part);
      if (n == null || n < 0 || n > 255) return false;
    }
    return true;
  }

  /// 覆盖缓存（测试用）会自动打开测试强制开关，使 production 构建下也可验证缓存逻辑。
  @visibleForTesting
  void debugSetCached(String? ip) {
    _testForceEnabled = true;
    _loaded = true;
    _cached = ip;
    _cachedAt = ip == null ? null : DateTime.now();
  }
}
