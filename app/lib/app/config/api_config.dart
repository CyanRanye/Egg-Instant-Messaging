import 'dart:async';
import 'package:flutter/foundation.dart';
import 'package:get_storage/get_storage.dart';
import 'lan_scanner.dart';

/// API 地址配置
///
/// - release：固定走生产地址（当前为占位符，可用 dart-define 覆盖）。
/// - debug：优先用上次探测到的网关（本地缓存），没有缓存时才扫描局域网；
///   扫描失败时回落到 Android 模拟器宿主地址 10.0.2.2。
///   也可用 --dart-define=EIM_DEBUG_API_BASE_URL=... 显式指定。
///
/// 缓存不是一劳永逸的：开发机重连路由器、换电脑、切 WiFi 都会让 IP 变化，
/// 此时缓存会指向一个不存在的地址。所以这里做了全自动的两级兜底：
/// 启动时探活缓存 → 探活失败或请求连不上时重扫网段（[rediscover]）。
/// 界面上不暴露地址、也不提供手动入口，正常使用不需要开发者介入。
class ApiConfig {
  ApiConfig._();

  /// 生产地址占位符。发布时用 dart-define 覆盖。
  static const String prodBaseUrl = String.fromEnvironment(
    'EIM_PROD_API_BASE_URL',
    defaultValue: 'https://eim.example.com',
  );

  /// debug 显式地址；为空则自动探测。
  static const String _explicitDebugBaseUrl = String.fromEnvironment(
    'EIM_DEBUG_API_BASE_URL',
    defaultValue: '',
  );

  static const String _emulatorFallback = 'http://10.0.2.2:8443/';

  /// 上次探测成功的网关主机名（仅主机，不含协议端口）。
  static const String _hostCacheKey = 'eim_dev_api_host';

  /// 缓存地址 TCP 探活超时。局域网内通常几十毫秒，给足余量防弱 WiFi。
  static const Duration probeTimeout = Duration(milliseconds: 1200);

  /// 重扫失败后的静默期：避免网关没开时每个失败请求都扫一遍全网段。
  static const Duration rediscoverCooldown = Duration(seconds: 30);

  static String _debugBaseUrl = _explicitDebugBaseUrl.isEmpty
      ? _emulatorFallback
      : _explicitDebugBaseUrl;
  static bool _initialized = false;
  static bool _hasCachedHost = false;

  /// 进行中的重扫任务，并发调用共享同一个 Future，只扫一次网段。
  static Future<String?>? _rediscovering;

  /// 重扫失败的冷却截止时间，null 表示不冷却。
  static DateTime? _rediscoverCooldownUntil;

  /// debug 与 profile 都算「开发运行时」：两者都要连局域网网关、放行自签名证书。
  ///
  /// profile 也要支持，是为了能测真实帧率 —— debug 的 JIT 会把卡顿放大好几倍，
  /// 拿它判断"App 到底卡不卡"是不准的。
  static bool get _devRuntime => kDebugMode || kProfileMode;

  static String _withSlash(String url) {
    final trimmed = url.trim();
    if (trimmed.isEmpty) return trimmed;
    return trimmed.endsWith('/') ? trimmed : '$trimmed/';
  }

  /// runApp 之前调用：**同步**读缓存，让首帧就能拿到正确地址，不做任何网络探测。
  static void restoreCachedHost() {
    if (!_devRuntime || _explicitDebugBaseUrl.isNotEmpty) return;
    final cached = GetStorage().read<String>(_hostCacheKey);
    if (cached == null || cached.isEmpty) return;
    _debugBaseUrl = 'https://$cached:${LanScanner.gatewayPort}/';
    _hasCachedHost = true;
  }

  /// 启动页里调用：没有缓存时扫描局域网；有缓存时先花一次 TCP 连接确认它还有效。
  ///
  /// 探活这一步是必需的：缓存可能是上个网络环境留下的（换电脑 / 开发机换了 IP），
  /// 直接拿去用会让用户停在登录页怎么都登不上，且没有任何提示。
  static Future<void> initialize() async {
    if (_initialized) return;
    _initialized = true;
    if (!_devRuntime || _explicitDebugBaseUrl.isNotEmpty) return;

    if (_hasCachedHost) {
      if (await probeCurrentHost()) {
        if (kDebugMode) {
          // ignore: avoid_print
          print('[ApiConfig] 缓存地址可用 baseUrl=$_debugBaseUrl');
        }
        return;
      }
      if (kDebugMode) {
        // ignore: avoid_print
        print('[ApiConfig] 缓存地址 $_debugBaseUrl 已失联，重新探测');
      }
      // 只清标记、不清 _debugBaseUrl：清空会让请求 URL 变成相对路径直接崩，
      // 留着旧值兜底，扫描成功后再覆盖。
      _hasCachedHost = false;
      await GetStorage().remove(_hostCacheKey);
    }

    await _scanAndCache();
  }

  /// 当前 baseUrl 指向的主机还能不能连上（只探 TCP，不扫网段）。
  ///
  /// 只判断"端口通不通"，不判断业务是否健康：这里的目的是确认 IP 是否还指向
  /// 那台开发机，网关后面的服务挂没挂与地址是否正确无关。
  static Future<bool> probeCurrentHost({Duration? timeout}) async {
    if (!_devRuntime || _explicitDebugBaseUrl.isNotEmpty) return true;
    final host = currentHost;
    if (host == null || host.isEmpty) return false;
    final port = Uri.tryParse(baseUrl)?.port;
    return LanScanner.probe(
      host,
      port == null || port == 0 ? LanScanner.gatewayPort : port,
      timeout ?? probeTimeout,
    );
  }

  /// 缓存地址连不上时（开发机换了 IP）清掉缓存，下次 [initialize] 会重新扫描。
  ///
  /// 关键点：必须同时复位 `_initialized`。否则 initialize() 一进来就因为
  /// "已初始化" 直接返回，缓存清了也永远扫不到新地址 —— 这个函数就成了摆设。
  static Future<void> invalidateCachedHost() async {
    if (!_devRuntime) return;
    _initialized = false;
    _hasCachedHost = false;
    await GetStorage().remove(_hostCacheKey);
  }

  /// 清缓存 + 立即重扫一次，返回新主机名；扫不到返回 null。
  ///
  /// 由网络层在"连接失败"时自动调用，同一时刻只会有一轮扫描在跑；
  /// 扫描失败后有 [rediscoverCooldown] 静默期，防止每个失败请求都扫一遍网段。
  static Future<String?> rediscover() {
    if (!_devRuntime || _explicitDebugBaseUrl.isNotEmpty) {
      return Future<String?>.value();
    }
    final existing = _rediscovering;
    if (existing != null) return existing;

    final until = _rediscoverCooldownUntil;
    if (until != null && DateTime.now().isBefore(until)) {
      return Future<String?>.value();
    }

    final task = _doRediscover().whenComplete(() => _rediscovering = null);
    _rediscovering = task;
    return task;
  }

  static Future<String?> _doRediscover() async {
    await invalidateCachedHost();
    final host = await _scanAndCache();
    if (host == null) {
      _rediscoverCooldownUntil = DateTime.now().add(rediscoverCooldown);
      if (kDebugMode) {
        // ignore: avoid_print
        print('[ApiConfig] 重扫未发现可用网关，${rediscoverCooldown.inSeconds}s 内不再尝试');
      }
    } else {
      _rediscoverCooldownUntil = null;
    }
    return host;
  }

  static Future<String?> _scanAndCache() async {
    final host = await LanScanner.findApiHost();
    if (host == null || host.isEmpty) {
      if (kDebugMode) {
        // ignore: avoid_print
        print('[ApiConfig] 探测失败，沿用 baseUrl=$_debugBaseUrl');
      }
      return null;
    }
    _debugBaseUrl = 'https://$host:${LanScanner.gatewayPort}/';
    _hasCachedHost = true;
    unawaited(GetStorage().write(_hostCacheKey, host));
    if (kDebugMode) {
      // ignore: avoid_print
      print('[ApiConfig] 探测结果 baseUrl=$_debugBaseUrl host=$host');
    }
    return host;
  }

  static String get baseUrl {
    if (!_devRuntime) return _withSlash(prodBaseUrl);
    return _withSlash(_debugBaseUrl);
  }

  /// 当前使用的网关主机名
  static String? get currentHost {
    final uri = Uri.tryParse(baseUrl);
    final host = uri?.host;
    if (host == null || host.isEmpty) return null;
    return host;
  }

  static bool get isDebug => _devRuntime;
}
