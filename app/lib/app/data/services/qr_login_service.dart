import '../models/api_result.dart';
import 'api_client.dart';
import 'session_service.dart';

/// 扫码登录（设备交接）服务。
///
/// 与「顶号」的区别：这里是由本机用户主动授权，随后本机自己退出登录，
/// 服务端确认槽位已空之后才给电脑端签发凭证 —— 电脑端拿到的是一次正常首登，
/// 不会触发任何顶号提示。
class QrLoginService {
  QrLoginService({ApiClient? client}) : _api = client ?? ApiClient();

  final ApiClient _api;

  /// 扫码上报：把当前账号绑定到票据，此步不产生任何下线。
  Future<ApiResult<Map<String, dynamic>>> scan(String ticketId) {
    return _api.post<Map<String, dynamic>>(
      '/api/auth/qr/scan',
      data: {
        'ticketId': ticketId,
        'deviceId': SessionService.instance.deviceId ?? '',
      },
    );
  }

  /// 确认授权：服务端返回 ready 后，本机必须调用 [logoutOnServer] 主动下线。
  Future<ApiResult<Map<String, dynamic>>> authorize(String ticketId) {
    return _api.post<Map<String, dynamic>>(
      '/api/auth/qr/authorize',
      data: {
        'ticketId': ticketId,
        'deviceId': SessionService.instance.deviceId ?? '',
      },
    );
  }

  /// 服务端登出。
  ///
  /// 必须走服务端而不是只清本地：只有服务端删掉 `user:online` 与 token，
  /// 电脑端才会被判定为「槽位已空」并拿到凭证。
  Future<bool> logoutOnServer() async {
    final deviceId = SessionService.instance.deviceId ?? '';
    final result = await _api.post<Map<String, dynamic>>(
      '/api/users/logout',
      query: {'deviceId': deviceId},
    );
    return result.isOk;
  }

  /// 从二维码内容里解析票据 ID。
  ///
  /// 约定内容为 `eim://qr-login?t={ticketId}`；同时兼容直接贴 ticketId 的场合
  /// （例如内网调试时手工输入），避免解析失败就整条链路不可用。
  static String? parseTicketId(String raw) {
    final text = raw.trim();
    if (text.isEmpty) return null;
    if (text.startsWith('eim://') || text.startsWith('http://') || text.startsWith('https://')) {
      try {
        final uri = Uri.parse(text);
        final ticket = uri.queryParameters['t'] ?? uri.queryParameters['ticket'];
        if (ticket != null && ticket.isNotEmpty) return ticket;
      } catch (_) {
        return null;
      }
      return null;
    }
    // 票据是 32 位十六进制字符串，长度不符视为无效二维码
    if (RegExp(r'^[0-9a-fA-F]{16,64}$').hasMatch(text)) {
      return text;
    }
    return null;
  }
}
