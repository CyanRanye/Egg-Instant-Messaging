import 'dart:io';

import 'package:flutter/services.dart';
import 'package:permission_handler/permission_handler.dart';

/// Android 系统通知桥。
///
/// 只做两件事：
///  - 申请通知权限（Android 13+），
///  - 在 App 退到后台时拉起一个前台服务，让现有 WebSocket 继续存活，
///    并把到达的消息交给系统通知栏展示。
///
/// 不接入 FCM / 个推 / 极光等推送 SDK：进程被用户手动杀掉后不会推送，
/// 只覆盖「用户离开 App 但没有杀后台」的场景。
class SystemNotificationService {
  SystemNotificationService._();

  static final SystemNotificationService instance =
      SystemNotificationService._();

  static const MethodChannel _channel = MethodChannel(
    'egg.eim.com/notifications',
  );

  /// 密聊通知固定 id：后到的消息覆盖前一条，不堆一屏。
  static const int secretNotificationId = 8801;

  bool _permissionAsked = false;

  bool get _supported => Platform.isAndroid;

  /// 首次进入主界面时申请一次通知权限（Android 13+ 必需）。
  Future<void> ensurePermission() async {
    if (!_supported || _permissionAsked) return;
    _permissionAsked = true;
    try {
      final status = await Permission.notification.status;
      if (status.isDenied) {
        await Permission.notification.request();
      }
    } catch (_) {
      // 旧系统或厂商 ROM 不支持时静默跳过，不影响聊天。
    }
  }

  /// App 退到后台：拉起前台服务，抬高进程优先级，保住 WebSocket。
  Future<void> startForeground() async {
    if (!_supported) return;
    try {
      await _channel.invokeMethod<void>('startForeground');
    } catch (_) {
      // 系统限制后台启动前台服务时忽略，回到前台后还会再尝试。
    }
  }

  /// 回到前台：停掉前台服务，避免常驻通知占着通知栏。
  Future<void> stopForeground() async {
    if (!_supported) return;
    try {
      await _channel.invokeMethod<void>('stopForeground');
    } catch (_) {}
  }

  /// 在通知栏展示一条消息。
  ///
  /// [id] 相同会覆盖旧通知：同一个会话只保留最新一条，密聊统一用固定 id，
  /// 且内容固定为「有新的密聊消息」，不暴露发送者与正文。
  Future<void> showMessage({
    required int id,
    required String title,
    required String body,
  }) async {
    if (!_supported) return;
    try {
      await _channel.invokeMethod<void>('show', {
        'id': id,
        'title': title,
        'body': body,
      });
    } catch (_) {}
  }

  Future<void> cancel(int id) async {
    if (!_supported) return;
    try {
      await _channel.invokeMethod<void>('cancel', {'id': id});
    } catch (_) {}
  }
}
