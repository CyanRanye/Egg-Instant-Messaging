import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:get_storage/get_storage.dart';

/// 客户端公网出口 IP。
///
/// **为什么需要它**：后端是内网部署，网关看到的客户端地址是 `10.x` / `192.168.x`
/// 这类内网 IP，而 IP 属地要靠 ip2region 查公网库 —— 内网 IP 查不出任何地理信息。
/// 所以 Web 端会先问一次免费的公网 IP 服务，把出口 IP 放在 `X-Client-Public-IP`
/// 请求头上报，后端 [IpUtils] 优先取这个值再查属地。
///
/// 不实现这一层，广场帖子的「IP 属地」永远只会是「未知属地」。这不是可选装饰，
/// 是 IP 属地功能能出数据的前提。
///
/// 与 Web 端 `js/common/ip-client.js` 保持一致：24 小时缓存、多个服务依次尝试、
/// 并发去重、绝不阻塞当前请求（拿不到就先不带，下次请求再带）。
class PublicIpService {
  PublicIpService._();

  static final PublicIpService instance = PublicIpService._();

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

  /// 同步读缓存（可能为 null）。拦截器里每发一个请求都会调它，必须零延迟。
  String? get cached {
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
  Future<String?> refresh() {
    final existing = _inFlight;
    if (existing != null) return existing;
    final task = _fetch().whenComplete(() => _inFlight = null);
    _inFlight = task;
    return task;
  }

  /// 启动时预热：有缓存就直接返回，没有则后台拉一次（不 await，不拖启动）。
  void warmUp() {
    if (cached != null) return;
    unawaited(refresh());
  }

  Future<String?> _fetch() async {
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

  /// 覆盖缓存（测试用）。
  @visibleForTesting
  void debugSetCached(String? ip) {
    _loaded = true;
    _cached = ip;
    _cachedAt = ip == null ? null : DateTime.now();
  }
}
