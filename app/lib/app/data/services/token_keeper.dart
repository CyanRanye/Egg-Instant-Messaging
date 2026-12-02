import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter/widgets.dart';

import 'api_client.dart';
import 'chat_session.dart';

/// Token 保活：与 Web 端 `startProactiveTokenRefresh()` 对齐。
///
/// Web 端每 5 分钟检查一次 `exp`，剩余不足 10 分钟就提前续期，
/// 让 401 在正常使用中完全不出现。移动端在这基础上多考虑两点：
///
///  - **回前台补一次**：App 在后台被系统挂起时定时器不会走，
///    回到前台那一刻 token 很可能已经过期，先续期再让用户操作，
///    否则用户点开第一个页面就是「登录状态已失效」。
///  - **只在 resumed 状态计时**：后台不跑定时器，省电也省流量。
///
/// 真正的兜底仍然是 [TokenRefresher.needsProactiveRefresh]——
/// 每个请求发出前都会检查，即使定时器被系统杀掉也不会漏。
class TokenKeeper with WidgetsBindingObserver {
  TokenKeeper._();

  static final TokenKeeper instance = TokenKeeper._();

  /// 检查间隔，与 Web 端一致。
  static const Duration interval = Duration(minutes: 5);

  Timer? _timer;
  bool _bound = false;

  /// 应用启动时调用一次即可（幂等）。
  void start() {
    if (_bound) return;
    _bound = true;
    WidgetsBinding.instance.addObserver(this);
    _tick();
    _restartTimer();
  }

  void stop() {
    if (!_bound) return;
    _bound = false;
    WidgetsBinding.instance.removeObserver(this);
    _timer?.cancel();
    _timer = null;
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    switch (state) {
      case AppLifecycleState.resumed:
        // 后台期间定时器停摆，先补一次再恢复计时
        _tick();
        _restartTimer();
        // 后台时系统可能已经把 WebSocket 挂了：回前台立刻补一次连接，
        // 否则用户切回来会静默收不到消息，直到下一次发消息才发现掉线。
        ChatSession.instance.ensureAlive();
      case AppLifecycleState.paused:
      case AppLifecycleState.inactive:
      case AppLifecycleState.detached:
      case AppLifecycleState.hidden:
        _timer?.cancel();
        _timer = null;
    }
  }

  void _restartTimer() {
    _timer?.cancel();
    _timer = Timer.periodic(interval, (_) => _tick());
  }

  /// 只在「已登录 + 临近过期」时才真正发请求，其余情况零开销。
  void _tick() {
    if (!TokenRefresher.needsProactiveRefresh()) return;
    if (kDebugMode) {
      // ignore: avoid_print
      print('[TokenKeeper] 临近过期，提前续期');
    }
    unawaited(TokenRefresher.run());
  }
}
