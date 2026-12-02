import '../models/api_result.dart';
import '../models/profile_model.dart';
import 'api_client.dart';

/// 个人资料服务：对应 Web 端 `src/api/user/mine/Profile.js`。
class ProfileService {
  ProfileService({ApiClient? client}) : _api = client ?? ApiClient();

  final ApiClient _api;

  /// 当前登录用户的资料（含头像文件名、手机、邮箱、作品、注册时间）。
  Future<ApiResult<MyProfile>> getMyProfile() async {
    final result = await _api.get<dynamic>('/api/profile');
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    final raw = result.data;
    if (raw is! Map) {
      return ApiResult.success(const MyProfile());
    }
    return ApiResult.success(
      MyProfile.fromJson(Map<String, dynamic>.from(raw)),
    );
  }

  /// 更新资料：昵称 / 性别 / 年龄 / 地区 / 手机号 / 邮箱 / 个性签名。
  Future<ApiResult<void>> updateProfile({
    required String nickname,
    required String gender,
    required int? age,
    required String region,
    required String phone,
    required String email,
    required String bio,
  }) async {
    final result = await _api.post<dynamic>(
      '/api/profile/update',
      data: {
        'nickname': nickname,
        'gender': gender,
        'age': age,
        'region': region,
        'phone': phone,
        'email': email,
        'bio': bio,
      },
    );
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    return ApiResult.success(null);
  }

  /// 只更新邮箱。
  ///
  /// 后端 `updateProfile` 按 key 局部更新，所以这里只带 email，
  /// 不会把其它字段覆盖成空值。邮箱唯一性由后端校验。
  Future<ApiResult<void>> updateEmail(String email) async {
    final result = await _api.post<dynamic>(
      '/api/profile/update',
      data: {'email': email.trim()},
    );
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    return ApiResult.success(null);
  }

  /// 校验账户号 + 密码（改邮箱等敏感操作前二次确认身份）。
  Future<ApiResult<void>> verifyPassword({
    required String username,
    required String password,
  }) async {
    final result = await _api.post<dynamic>(
      '/api/users/verifyCredentials',
      data: {'username': username, 'password': password},
    );
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    return ApiResult.success(null);
  }

  /// 修改登录密码。
  Future<ApiResult<void>> changePassword({
    required String oldPassword,
    required String newPassword,
  }) async {
    final result = await _api.post<dynamic>(
      '/api/users/changePassword',
      data: {'oldPassword': oldPassword, 'newPassword': newPassword},
    );
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    return ApiResult.success(null);
  }

  /// 上传头像，成功后返回新的头像文件名（如 `uuid_xxx.png`）。
  Future<ApiResult<String>> uploadAvatar(String filePath) async {
    final result = await _api.uploadFile<dynamic>(
      '/api/profile/avatar',
      filePath: filePath,
      field: 'file',
    );
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    final raw = result.data;
    if (raw is Map) {
      final avatar = raw['avatar']?.toString() ?? '';
      if (avatar.isNotEmpty) return ApiResult.success(avatar);
    }
    return ApiResult.fail('上传成功但未返回头像地址');
  }

  /// 上传一个作品。
  Future<ApiResult<void>> uploadWork(String filePath) async {
    final result = await _api.uploadFile<dynamic>(
      '/api/profile/works',
      filePath: filePath,
      field: 'file',
    );
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    return ApiResult.success(null);
  }

  /// 删除作品。
  Future<ApiResult<void>> deleteWork(String workId) async {
    final result = await _api.post<dynamic>('/api/profile/works/$workId');
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    return ApiResult.success(null);
  }

  /// 查询账号是否被封禁（账户号或邮箱均可）。
  Future<bool> checkBanned(String credential) async {
    final result = await _api.post<dynamic>(
      '/api/users/check-ban',
      data: {'credential': credential},
    );
    if (!result.isOk || result.data is! Map) return false;
    return (result.data as Map)['isBanned'] == true;
  }
}
