import 'dart:async';

import 'package:flutter/widgets.dart';

import 'session_service.dart';
import 'system_notification_service.dart';

/// 全局前后台状态。
///
/// 挂在 App 根部（`main()` 里 attach），比页面级 observer 更可靠：
/// 无论当前压在栈上的是资料页还是密聊页，都能拿到同一份前后台状态。
///
/// 退到后台时同时拉起 Android 前台服务，让聊天 WebSocket 继续收消息，
/// 消息由 [SystemNotificationService] 投递到系统通知栏。
class AppLifecycleService with WidgetsBindingObserver {
  AppLifecycleService._();

  static final AppLifecycleService instance = AppLifecycleService._();

  bool _inForeground = true;
  bool get inForeground => _inForeground;

  void attach() {
    WidgetsBinding.instance.addObserver(this);
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    switch (state) {
      case AppLifecycleState.resumed:
        _inForeground = true;
        unawaited(SystemNotificationService.instance.stopForeground());
      case AppLifecycleState.paused:
        _inForeground = false;
        if (SessionService.instance.isLoggedIn) {
          unawaited(SystemNotificationService.instance.startForeground());
        }
      case AppLifecycleState.detached:
        _inForeground = false;
        unawaited(SystemNotificationService.instance.stopForeground());
      case AppLifecycleState.inactive:
      case AppLifecycleState.hidden:
        // 下拉通知栏 / 分屏切换也会触发 inactive，不能当成离开 App。
        break;
    }
  }
}
