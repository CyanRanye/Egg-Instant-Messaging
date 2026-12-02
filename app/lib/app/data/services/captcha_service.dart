import 'package:get_storage/get_storage.dart';

import '../models/api_result.dart';
import 'api_client.dart';
import 'session_service.dart';

class CaptchaChallenge {
  final String challengeId;
  final double targetX;
  final double targetY;
  final int expiresIn;
  final int passTtlSeconds;

  const CaptchaChallenge({
    required this.challengeId,
    required this.targetX,
    required this.targetY,
    required this.expiresIn,
    required this.passTtlSeconds,
  });

  factory CaptchaChallenge.fromJson(Map<String, dynamic> json) {
    return CaptchaChallenge(
      challengeId: json['challengeId']?.toString() ?? '',
      targetX: (json['targetX'] as num?)?.toDouble() ?? 0,
      targetY: (json['targetY'] as num?)?.toDouble() ?? 0,
      expiresIn: (json['expiresIn'] as num?)?.toInt() ?? 0,
      passTtlSeconds: (json['passTtlSeconds'] as num?)?.toInt() ?? 0,
    );
  }
}

class CaptchaPass {
  final String token;
  final int expiresAt;

  const CaptchaPass({required this.token, required this.expiresAt});

  bool get isExpired => DateTime.now().millisecondsSinceEpoch >= expiresAt;
}

/// 滑块验证服务：挑战、校验、凭证持久化与状态查询。
class CaptchaService {
  CaptchaService({ApiClient? client})
    : _api = client ?? CaptchaService._defaultClient;

  static ApiClient? _sharedClient;
  static ApiClient get _defaultClient => _sharedClient ??= ApiClient();

  static final CaptchaService instance = CaptchaService();

  final ApiClient _api;
  final GetStorage _box = GetStorage();

  static const _tokenKey = 'eim_captcha_pass_token';
  static const _expiresKey = 'eim_captcha_pass_expires_at';
  static const _deviceKey = 'eim_captcha_pass_device_id';

  Future<ApiResult<CaptchaChallenge>> challenge() async {
    final result = await _api.post<Map<String, dynamic>>(
      '/api/captcha/challenge',
      data: {'deviceId': SessionService.instance.deviceId},
    );
    if (!result.isOk || result.data == null) {
      return ApiResult.fail(result.message, code: result.code);
    }
    return ApiResult.success(CaptchaChallenge.fromJson(result.data!));
  }

  Future<ApiResult<CaptchaPass>> verify({
    required String challengeId,
    required int offsetX,
    required int duration,
  }) async {
    final result = await _api.post<Map<String, dynamic>>(
      '/api/captcha/verify',
      data: {
        'challengeId': challengeId,
        'offsetX': offsetX,
        'duration': duration,
        'deviceId': SessionService.instance.deviceId,
      },
    );
    if (!result.isOk || result.data == null) {
      return ApiResult.fail(result.message, code: result.code);
    }
    final token = result.data!['token']?.toString() ?? '';
    final expiresAt = (result.data!['expiresAt'] as num?)?.toInt() ?? 0;
    if (token.isEmpty) {
      return ApiResult.fail('验证失败，请重试', code: result.code);
    }
    final pass = CaptchaPass(token: token, expiresAt: expiresAt);
    await savePass(pass);
    return ApiResult.success(pass);
  }

  /// 查询服务端凭证状态（仅在本地凭证存在时调用）。
  Future<bool> checkRemote(String token) async {
    final result = await _api.post<Map<String, dynamic>>(
      '/api/captcha/status',
      data: {'token': token, 'deviceId': SessionService.instance.deviceId},
    );
    return result.isOk && result.data?['valid'] == true;
  }

  CaptchaPass? get localPass {
    final token = _box.read<String>(_tokenKey) ?? '';
    final expiresAt = _box.read<int>(_expiresKey) ?? 0;
    final deviceId = _box.read<String>(_deviceKey) ?? '';
    if (token.isEmpty || expiresAt == 0) return null;
    if (deviceId != SessionService.instance.deviceId) return null;
    if (DateTime.now().millisecondsSinceEpoch >= expiresAt - 5 * 60 * 1000) {
      return null;
    }
    return CaptchaPass(token: token, expiresAt: expiresAt);
  }

  Future<void> savePass(CaptchaPass pass) async {
    await _box.write(_tokenKey, pass.token);
    await _box.write(_expiresKey, pass.expiresAt);
    await _box.write(_deviceKey, SessionService.instance.deviceId);
  }

  /// 登录成功后，后端可能续期并返回新的 captchaToken。
  Future<void> saveFromLoginResult(Map<String, dynamic> data) async {
    final token = data['captchaToken']?.toString();
    final expiresAt = (data['captchaExpiresAt'] as num?)?.toInt();
    if (token != null && token.isNotEmpty && expiresAt != null) {
      await savePass(CaptchaPass(token: token, expiresAt: expiresAt));
    }
  }

  Future<void> clear() async {
    await _box.remove(_tokenKey);
    await _box.remove(_expiresKey);
    await _box.remove(_deviceKey);
  }
}
