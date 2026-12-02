import 'dart:async';

import '../models/api_result.dart';
import 'api_client.dart';
import 'app_preferences.dart';
import 'captcha_service.dart';
import 'session_service.dart';

/// 认证服务：注册、密码登录、邮箱登录、静默刷新。
class AuthService {
  AuthService({ApiClient? client, CaptchaService? captchaService})
    : _api = client ?? ApiClient(),
      _captcha = captchaService ?? CaptchaService.instance;

  final ApiClient _api;
  final CaptchaService _captcha;

  /// 密码登录。
  ///
  /// captchaToken 为空时自动使用本地有效的滑块凭证（7 天有效期）。
  /// 后端返回 428 表示需要滑块验证，调用方应跳到滑块页后重试。
  Future<ApiResult<Map<String, dynamic>>> login({
    required String username,
    required String password,
    String? captchaToken,
    bool remember = true,
  }) async {
    final token = captchaToken ?? _captcha.localPass?.token ?? '';
    final result = await _api.post<Map<String, dynamic>>(
      '/api/users/login',
      data: {
        'username': username.trim(),
        'password': password,
        'deviceId': SessionService.instance.deviceId,
        'captchaToken': token,
      },
    );
    if (result.code == 428) {
      await _captcha.clear();
      return result;
    }
    if (result.isOk && result.data != null) {
      await _captcha.saveFromLoginResult(result.data!);
      await _saveLoginResult(
        result.data!,
        fallbackUsername: username,
        setCookie: result.headers?['set-cookie'],
        remember: remember,
      );
    }
    return result;
  }

  /// 注册（成功后不自动登录，返回登录页）。
  Future<ApiResult<void>> register({
    required String username,
    required String password,
    String? nickname,
    String? email,
  }) {
    return _api.post<void>(
      '/api/users/register',
      data: {
        'username': username.trim(),
        'password': password,
        if (nickname != null && nickname.trim().isNotEmpty)
          'nickname': nickname.trim(),
        if (email != null && email.trim().isNotEmpty) 'email': email.trim(),
      },
    );
  }

  /// 查询账号是否在线，以及当前在线设备 ID（用于顶号判定）。
  ///
  /// 该接口在网关白名单内，不依赖 token；支持用户名或邮箱。
  /// 返回结构：`{ isOnline: bool, deviceId?: String }`。
  Future<ApiResult<Map<String, dynamic>>> checkOnline(String username) {
    return _api.post<Map<String, dynamic>>(
      '/api/users/checkLogin',
      data: {'username': username.trim()},
    );
  }

  /// 发送邮箱验证码（后端按账户号查询其绑定邮箱）。
  Future<ApiResult<void>> sendEmailCode(String username) {
    return _api.post<void>(
      '/api/auth/email/send-code',
      data: {'username': username.trim()},
    );
  }

  /// 邮箱验证码登录。
  Future<ApiResult<Map<String, dynamic>>> emailLogin({
    required String username,
    required String code,
    bool remember = true,
  }) async {
    final result = await _api.post<Map<String, dynamic>>(
      '/api/auth/email/login',
      data: {'username': username.trim(), 'code': code.trim()},
    );
    if (result.isOk && result.data != null) {
      await _saveLoginResult(
        result.data!,
        fallbackUsername: username,
        setCookie: result.headers?['set-cookie'],
        remember: remember,
      );
    }
    return result;
  }

  /// 冷启动静默刷新：用安全存储的 refreshToken 换新的 accessToken。
  /// 不会调用 userOnline，因此不会误踢 web/electron 端。
  ///
  /// 具体实现复用 [TokenRefresher]：运行期 401 的自动续期走的也是这一份逻辑，
  /// 两处若各写一遍，refreshToken 轮换时很容易互相把对方换到的 token 置为失效。
  Future<bool> trySilentLogin() async =>
      await TokenRefresher.run() == RefreshOutcome.ok;

  /// 本地退出：清凭证，不调用 userOffline，避免误判在线状态。
  Future<void> localLogout() => SessionService.instance.clear();

  /// 通知服务端登出：清理在线状态、token 与勿扰标记。
  ///
  /// 勿扰标记必须由服务端在登出时清掉，否则会残留 30 天，
  /// 其他用户发起密聊 / 语音时被误判为「对方处于勿扰模式」。
  /// 网络失败静默：本地退出流程不能因此被阻塞。
  Future<void> logoutOnServer() async {
    try {
      await _api.post<dynamic>(
        '/api/users/logout',
        query: {'deviceId': SessionService.instance.deviceId ?? ''},
      );
    } catch (_) {
      // 忽略：服务端在线状态会由心跳过期兜底
    }
  }

  Future<void> _saveLoginResult(
    Map<String, dynamic> data, {
    required String fallbackUsername,
    String? setCookie,
    bool remember = true,
  }) async {
    final access = data['accessToken']?.toString() ?? '';
    final username = data['username']?.toString() ?? fallbackUsername;
    final deviceId = data['deviceId']?.toString();
    if (deviceId != null && deviceId.isNotEmpty) {
      // 服务端下发的 deviceId 为权威值
      final secure = SessionService.instance;
      await secure.saveDeviceId(deviceId);
    }
    await SessionService.instance.saveTokens(
      accessToken: access,
      refreshToken:
          _extractRefreshToken(setCookie) ??
          _extractRefreshToken(data['refreshToken']?.toString()),
      username: remember ? username : null,
    );
    if (!remember) {
      await SessionService.instance.clearRememberedUsername();
    }
    // 顶号检测需要"当前登录身份"，与是否记住账号无关。
    await SessionService.instance.setCurrentUsername(username);
    // 刚拿到全新凭据，解除可能残留的「无凭据」冷却，否则登录后第一次
    // 提前续期会被冷却窗口直接短路掉。
    TokenRefresher.resetCooldown();
    // 异地登录检测：与 Web 端 Loging.vue 的 checkLoginLocation 对齐 ——
    // 设置开关打开时，登录成功先记快照再查一次异地记录（结果由服务端
    // 负责投递提醒），失败静默，绝不影响登录主流程。
    if (AppPreferences.instance.remoteLoginAlert) {
      unawaited(
        _api
            .post<void>('/api/users/remote-login/snapshot', data: {})
            .then<void>((_) {}),
      );
      unawaited(
        _api
            .post<void>('/api/users/remote-login/check', data: {})
            .then<void>((_) {}),
      );
    }
  }

  /// 从 Set-Cookie 或响应字段里提取 refreshToken。
  static String? _extractRefreshToken(String? raw) =>
      TokenRefresher.extractRefreshToken(raw);
}
