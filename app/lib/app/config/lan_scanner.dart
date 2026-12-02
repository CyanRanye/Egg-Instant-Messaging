import 'dart:io';

/// 仅用于 debug 包：找出当前局域网里开放 8443 端口的机器，
/// 作为本机开发网关地址（通常是运行 EIM 后端/前端的电脑）。
///
/// 冷启动体验上做了两件事：
/// 1. 先读系统默认网关（Android 上在 /proc/net/route），开发机一般就是网关，
///    一次 TCP 探测就能命中，不用扫全网段；
/// 2. 真需要扫时把超时压到 120ms、批量提到 64，最坏情况从 ~3.5s 降到 ~0.5s。
class LanScanner {
  LanScanner._();

  static const int gatewayPort = 8443;

  static Future<String?> findApiHost({
    int port = gatewayPort,
    Duration perHostTimeout = const Duration(milliseconds: 140),
    int batchSize = 64,
  }) async {
    try {
      // 默认网关优先：命中率最高，且只需一次连接。
      final gateway = await _defaultGateway();
      if (gateway != null && await probe(gateway, port, perHostTimeout)) {
        return gateway;
      }

      final interfaces = await NetworkInterface.list(
        type: InternetAddressType.IPv4,
        includeLoopback: false,
      );
      final ownIps = interfaces
          .expand((element) => element.addresses)
          .map((address) => address.address)
          .where((ip) => ip != '127.0.0.1' && ip.split('.').length == 4)
          .toList();
      if (ownIps.isEmpty) return null;

      for (final ownIp in ownIps) {
        final parts = ownIp.split('.');
        final prefix = parts.take(3).join('.');
        final ownLast = int.tryParse(parts.last) ?? 0;
        final candidates = <String>[];
        for (var last = 1; last <= 254; last++) {
          if (last == ownLast) continue;
          candidates.add('$prefix.$last');
        }
        // 网关 .1 和邻近地址优先，命中更快
        candidates.sort((a, b) {
          final aLast = int.parse(a.split('.').last);
          final bLast = int.parse(b.split('.').last);
          final aScore = aLast == 1 ? 0 : (aLast - ownLast).abs();
          final bScore = bLast == 1 ? 0 : (bLast - ownLast).abs();
          return aScore.compareTo(bScore);
        });

        final found = await _probe(candidates, port, perHostTimeout, batchSize);
        if (found != null) return found;
      }
      return null;
    } catch (_) {
      return null;
    }
  }

  /// 读取系统默认网关。Android/Linux 下 /proc/net/route 的第二列是网关
  /// （小端十六进制，如 0102A8C0 = 192.168.2.1）。
  static Future<String?> _defaultGateway() async {
    if (!(Platform.isAndroid || Platform.isLinux)) return null;
    try {
      final file = File('/proc/net/route');
      if (!file.existsSync()) return null;
      for (final line in await file.readAsLines()) {
        final cols = line.split(RegExp(r'\s+'));
        if (cols.length < 3) continue;
        // Destination 为 0.0.0.0 的那一行就是默认路由
        if (cols[1] != '00000000') continue;
        final hex = cols[2];
        if (hex.length != 8) continue;
        final value = int.tryParse(hex, radix: 16);
        if (value == null || value == 0) continue;
        final b1 = value & 0xFF;
        final b2 = (value >> 8) & 0xFF;
        final b3 = (value >> 16) & 0xFF;
        final b4 = (value >> 24) & 0xFF;
        return '$b1.$b2.$b3.$b4';
      }
    } catch (_) {
      // 读不到就走网段扫描
    }
    return null;
  }

  /// 单点 TCP 探活：端口通返回 true。只判断可达性，不发任何应用层数据。
  ///
  /// 供 [ApiConfig] 校验缓存地址是否还有效，比扫整个网段快两三个数量级。
  static Future<bool> probe(
    String host,
    int port, [
    Duration timeout = const Duration(milliseconds: 1200),
  ]) async {
    Socket? socket;
    try {
      socket = await Socket.connect(host, port, timeout: timeout);
      return true;
    } catch (_) {
      return false;
    } finally {
      socket?.destroy();
    }
  }

  static Future<String?> _probe(
    List<String> hosts,
    int port,
    Duration timeout,
    int batchSize,
  ) async {
    for (var start = 0; start < hosts.length; start += batchSize) {
      final end = (start + batchSize).clamp(0, hosts.length);
      final batch = hosts.sublist(start, end);
      final results = await Future.wait<List<String?>>(
        batch.map((host) async {
          Socket? socket;
          try {
            socket = await Socket.connect(host, port, timeout: timeout);
            return <String?>[host];
          } catch (_) {
            return <String?>[null];
          } finally {
            socket?.destroy();
          }
        }),
      );
      for (final result in results) {
        if (result.isNotEmpty && result.first != null) return result.first;
      }
    }
    return null;
  }
}
