import 'package:get_storage/get_storage.dart';

/// APP 端通用偏好设置（GetStorage 持久化）。
///
/// key 命名与 Web 端 `js/common/settings.js` 对齐（跨端迁移友好）：
/// - 异地登录通知：`eim.security.remote_login_alert`，默认开（Web 同款语义）；
/// - 默认勿扰模式：`eim.security.default_dnd`，APP 端自有概念，默认关。
class AppPreferences {
  AppPreferences._();

  static final AppPreferences instance = AppPreferences._();

  static const String _remoteLoginAlertKey = 'eim.security.remote_login_alert';
  static const String _defaultDndKey = 'eim.security.default_dnd';

  final GetStorage _box = GetStorage();

  /// 异地登录通知：默认开启（与 Web 端 readRemoteLoginAlert 的默认值一致）。
  bool get remoteLoginAlert =>
      _box.read<String>(_remoteLoginAlertKey) != '0';

  Future<void> setRemoteLoginAlert(bool value) =>
      _box.write(_remoteLoginAlertKey, value ? '1' : '0');

  /// 默认勿扰模式：开启后每次登录/冷启动自动进入勿扰模式。
  /// 本次会话内手动关闭不会被反复拉回，下次登录再按偏好恢复。
  bool get defaultDnd => _box.read<String>(_defaultDndKey) == '1';

  Future<void> setDefaultDnd(bool value) =>
      _box.write(_defaultDndKey, value ? '1' : '0');
}
