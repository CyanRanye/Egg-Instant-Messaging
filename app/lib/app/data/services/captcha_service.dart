import '../models/api_result.dart';
import 'api_client.dart';

/// 图形验证码图片（来自 /api/captcha/image）
class CaptchaImage {
  final String captchaId;
  final String image;
  final int ttlSeconds;

  const CaptchaImage({
    required this.captchaId,
    required this.image,
    required this.ttlSeconds,
  });

  factory CaptchaImage.fromJson(Map<String, dynamic> json) {
    return CaptchaImage(
      captchaId: json['captchaId']?.toString() ?? '',
      image: json['image']?.toString() ?? '',
      ttlSeconds: (json['ttlSeconds'] as num?)?.toInt() ?? 0,
    );
  }
}

/// 用户完成输入后的验证码结果，登录时随请求提交
class CaptchaResult {
  final String captchaId;
  final String code;

  const CaptchaResult({required this.captchaId, required this.code});

  bool get isValid => captchaId.isNotEmpty && code.trim().isNotEmpty;
}

/// 登录图形验证码服务：只负责出图，答案由登录接口一次性校验。
class CaptchaService {
  CaptchaService({ApiClient? client}) : _api = client ?? ApiClient();

  static final CaptchaService instance = CaptchaService();

  final ApiClient _api;

  Future<ApiResult<CaptchaImage>> image() async {
    final result = await _api.get<Map<String, dynamic>>(
      '/api/captcha/image',
      query: {'t': DateTime.now().millisecondsSinceEpoch},
    );
    if (!result.isOk || result.data == null) {
      return ApiResult.fail(result.message, code: result.code);
    }
    final data = CaptchaImage.fromJson(result.data!);
    if (data.captchaId.isEmpty || data.image.isEmpty) {
      return ApiResult.fail('验证码加载失败', code: -1);
    }
    return ApiResult.success(data);
  }
}
