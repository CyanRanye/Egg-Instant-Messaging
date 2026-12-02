import 'dart:math';

import 'package:flutter/foundation.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:get_storage/get_storage.dart';

/// 登录会话存储
///
/// accessToken / refreshToken / deviceId 放安全存储；
/// 上次登录账号放 GetStorage（仅用于"记住账号"，非凭证）。
class SessionService {
  SessionService._();

  static final SessionService instance = SessionService._();

  final FlutterSecureStorage _secure = const FlutterSecureStorage(
    aOptions: AndroidOptions(encryptedSharedPreferences: true),
  );
  final GetStorage _box = GetStorage();

  static const _accessKey = 'eim_access_token';
  static const _refreshKey = 'eim_refresh_token';
  static const _deviceKey = 'eim_device_id';
  static const _usernameKey = 'eim_last_username';
  static const _currentUserKey = 'eim_current_username';
  static const _agreedKey = 'eim_agreed_terms';

  String? accessToken;
  String? refreshToken;
  String? deviceId;

  /// 会话被终结时要给用户看的原因（顶号 / 管理员下线 / 登录状态已过期）。
  /// 登录页读完即清；纯内存，不持久化。
  String? sessionNotice;

  String? get rememberedUsername => _box.read<String>(_usernameKey);

  /// 当前已登录账号（与"记住账号"解耦：不勾选记住也会保存，登出即清）。
  /// 顶号轮询需要知道"我是谁"才能向服务端核对自己的权威设备。
  String? get currentUsername => _box.read<String>(_currentUserKey);

  Future<void> setCurrentUsername(String username) =>
      _box.write(_currentUserKey, username);

  /// 用户协议同意状态（与 Web 端 localStorage.agreedToTerms 对齐）
  bool get agreedToTerms => _box.read<bool>(_agreedKey) ?? false;

  Future<void> setAgreedToTerms(bool value) async {
    if (value) {
      await _box.write(_agreedKey, true);
    } else {
      await _box.remove(_agreedKey);
    }
  }

  Future<void> clearRememberedUsername() => _box.remove(_usernameKey);

  Future<void> init() async {
    accessToken = await _secure.read(key: _accessKey);
    refreshToken = await _secure.read(key: _refreshKey);
    deviceId = await _secure.read(key: _deviceKey);
    deviceId ??= _generateDeviceId();
    await _secure.write(key: _deviceKey, value: deviceId!);
  }

  Future<void> saveTokens({
    required String accessToken,
    String? refreshToken,
    String? username,
  }) async {
    this.accessToken = accessToken;
    await _secure.write(key: _accessKey, value: accessToken);
    if (refreshToken != null && refreshToken.isNotEmpty) {
      this.refreshToken = refreshToken;
      await _secure.write(key: _refreshKey, value: refreshToken);
    }
    if (username != null && username.isNotEmpty) {
      await _box.write(_usernameKey, username);
    }
  }

  Future<void> saveDeviceId(String value) async {
    deviceId = value;
    await _secure.write(key: _deviceKey, value: value);
  }

  Future<void> clear() async {
    accessToken = null;
    refreshToken = null;
    await _secure.delete(key: _accessKey);
    await _secure.delete(key: _refreshKey);
    await _box.remove(_currentUserKey);
  }

  bool get isLoggedIn => accessToken != null && accessToken!.isNotEmpty;

  String _generateDeviceId() {
    final random = Random.secure();
    final bytes = List<int>.generate(16, (_) => random.nextInt(256));
    final hex = bytes.map((b) => b.toRadixString(16).padLeft(2, '0')).join();
    return 'app-$hex';
  }

  @visibleForTesting
  Future<void> resetForTest() async {
    await clear();
    await _secure.delete(key: _deviceKey);
    await _box.remove(_usernameKey);
    await _box.remove(_currentUserKey);
  }
}
