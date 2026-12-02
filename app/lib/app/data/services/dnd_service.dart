import 'dart:async';

import 'package:get/get.dart';
import 'package:get_storage/get_storage.dart';

import 'api_client.dart';
import 'app_preferences.dart';

/// 勿扰模式（DND）—— 严格对标 Web 端 stores/messagePopup.js + DndServiceImpl。
///
/// Web 契约：
/// - 本地事实源 `localStorage['eim_dnd_enabled']` = '1' / '0'；
/// - 上报 `POST /api/users/dnd {"enabled": bool}`，服务端 Redis `user:dnd:{username}`
///   TTL 30 天，主叫据此收到 `user_dnd`；
/// - 开启后：断消息弹窗 WS、断语音信令 WS、来电本地拒接 reason=dnd；
///   但主聊天 WS 不断、通讯录在线状态照常。
///
/// APP 侧对应：本地用 GetStorage（key 与 Web 同名，便于迁移），
/// 断语音 WS 与横幅由 VoiceCallService / ChatSession 读取本服务的状态实现。
class DndService extends GetxService {
  DndService._();

  static final DndService instance = DndService._();

  static const String storageKey = 'eim_dnd_enabled';

  final GetStorage _box = GetStorage();
  final ApiClient _api = ApiClient();

  final _enabled = false.obs;
  bool get enabled => _enabled.value;
  RxBool get enabledRx => _enabled;

  /// 冷启动读本地状态（唯一的本地事实源，与 Web 一致）。
  void load() {
    final saved = _box.read<dynamic>(storageKey);
    _enabled.value = saved == true || saved == '1' || saved == 1;
  }

  /// 切换并持久化，随后静默上报服务端（失败不影响本地状态）。
  /// 返回新的状态值。
  Future<bool> toggle() async {
    final next = !_enabled.value;
    _enabled.value = next;
    await _box.write(storageKey, next ? '1' : '0');
    await _reportToServer(next);
    return next;
  }

  /// 显式设置（登录后用服务端/本地值校准时）。
  Future<void> set(bool value) async {
    if (_enabled.value == value) return;
    _enabled.value = value;
    await _box.write(storageKey, value ? '1' : '0');
    await _reportToServer(value);
  }

  Future<void> _reportToServer(bool value) async {
    try {
      await _api.post<void>('/api/users/dnd', data: {'enabled': value});
    } catch (_) {
      // 上报失败静默：本地是事实源，服务端只用于让主叫拿到更准确的提示
    }
  }

  /// 登录后把本地状态补报一次（服务端 Redis 可能过期/换设备）。
  Future<void> syncToServer() => _reportToServer(_enabled.value);

  /// 登录/冷启动时应用「默认勿扰模式」偏好（设置页开关）：
  /// 开启则自动进入勿扰并同步上报。注意这里先同步置位再异步持久化，
  /// 保证紧随其后的 VoiceCallService.start() 能立刻读到勿扰状态、
  /// 不拉起语音信令连接。
  ///
  /// 本次会话内用户手动关闭后不会被反复拉回，下次登录再按偏好恢复。
  Future<void> applyDefault() async {
    if (!AppPreferences.instance.defaultDnd || _enabled.value) return;
    _enabled.value = true;
    await _box.write(storageKey, '1');
    unawaited(_reportToServer(true));
  }
}
