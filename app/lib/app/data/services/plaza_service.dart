import '../models/api_result.dart';
import '../models/contact_models.dart' show PagedResult;
import '../models/plaza_models.dart';
import 'api_client.dart';

/// 广场数据服务。
///
/// 与 Web 端 `src/api/user/chat/Plaza.js` / `PlazaAnnouncement.js` 一一对应；
/// 网关前缀 `/api` 与服务端 `PlazaController` 的 `@RequestMapping("/plaza")` 拼合，
/// 公告走 `AnnouncementController` 的 `/announcements`。
class PlazaService {
  PlazaService({ApiClient? client}) : _api = client ?? ApiClient();

  final ApiClient _api;

  /// 帖子列表。
  ///
  /// [scope]：`square` 全站公开帖 / `friends` 好友动态 / `mine` 我的。
  /// `friends` 不传 [targetUsername] 就是「全部好友」的聚合时间线。
  Future<ApiResult<PagedResult<PlazaPost>>> posts({
    required String scope,
    String? targetUsername,
    String keyword = '',
    int page = 1,
    int size = 10,
  }) async {
    final trimmed = keyword.trim();
    final result = await _api.post<dynamic>(
      '/api/plaza/posts',
      data: {
        'scope': scope,
        if (targetUsername != null && targetUsername.isNotEmpty)
          'targetUsername': targetUsername,
        'page': page,
        'size': size,
        'keyword': trimmed.isEmpty ? null : trimmed,
      },
    );
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    return ApiResult.success(
      PagedResult.parse<PlazaPost>(
        result.data,
        PlazaPost.fromJson,
        fallbackPage: page,
      ),
    );
  }

  /// 帖子的留言（分页，按时间正序）。
  Future<ApiResult<PagedResult<PlazaComment>>> comments({
    required int postId,
    int page = 1,
    int size = 10,
  }) async {
    final result = await _api.post<dynamic>(
      '/api/plaza/comments',
      data: {'postId': postId, 'page': page, 'size': size},
    );
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    return ApiResult.success(
      PagedResult.parse<PlazaComment>(
        result.data,
        PlazaComment.fromJson,
        fallbackPage: page,
      ),
    );
  }

  /// 发表留言，返回后端落库后的留言对象（带昵称/头像/IP 属地）。
  Future<ApiResult<PlazaComment>> addComment({
    required int postId,
    required String content,
  }) async {
    final result = await _api.post<dynamic>(
      '/api/plaza/comment',
      data: {'postId': postId, 'content': content},
    );
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    final raw = result.data;
    if (raw is! Map) {
      return ApiResult<PlazaComment>.fail('留言成功，但返回数据异常');
    }
    return ApiResult.success(
      PlazaComment.fromJson(Map<String, dynamic>.from(raw)),
    );
  }

  /// 发布帖子（multipart）。图片最多 9 张，语音仅 1 条，二者互斥。
  ///
  /// 返回新帖 ID（后端 `{postId, message}`）。
  Future<ApiResult<int>> publish({
    required String content,
    required int visibility,
    List<String> imagePaths = const [],
    String? voicePath,
    int voiceDuration = 0,
  }) async {
    final result = await _api.uploadFiles<dynamic>(
      '/api/plaza/post/publish',
      fields: {
        'content': content,
        'visibility': '$visibility',
        if (voicePath != null) 'voiceDuration': '$voiceDuration',
      },
      filePaths: {
        if (imagePaths.isNotEmpty) 'images': imagePaths,
        if (voicePath != null) 'voice': [voicePath],
      },
    );
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    final raw = result.data;
    final postId = raw is Map ? int.tryParse('${raw['postId'] ?? ''}') ?? 0 : 0;
    return ApiResult.success(postId);
  }

  /// 编辑帖子：只改正文与可见范围，媒体不重传（与后端约定一致）。
  Future<ApiResult<void>> update({
    required int postId,
    required String content,
    required int visibility,
  }) async {
    final result = await _api.post<dynamic>(
      '/api/plaza/post/update',
      data: {'postId': postId, 'content': content, 'visibility': visibility},
    );
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    return ApiResult.success(null);
  }

  /// 删除帖子：级联删除留言与媒体对象。
  Future<ApiResult<void>> delete(int postId) async {
    final result = await _api.post<dynamic>(
      '/api/plaza/post/delete',
      data: {'postId': postId},
    );
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    return ApiResult.success(null);
  }

  /// 平台公告（分页，支持关键词）。
  Future<ApiResult<PagedResult<PlazaAnnouncement>>> announcements({
    int page = 1,
    int size = 8,
    String keyword = '',
  }) async {
    final trimmed = keyword.trim();
    final result = await _api.post<dynamic>(
      '/api/announcements/page',
      data: {
        'page': page,
        'size': size,
        'keyword': trimmed.isEmpty ? null : trimmed,
      },
    );
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    return ApiResult.success(
      PagedResult.parse<PlazaAnnouncement>(
        result.data,
        PlazaAnnouncement.fromJson,
        fallbackPage: page,
      ),
    );
  }
}
