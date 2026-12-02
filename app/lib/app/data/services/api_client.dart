import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:dio/dio.dart';
import 'package:dio/io.dart';
import 'package:flutter/foundation.dart';

import '../../config/api_config.dart';
import '../models/api_result.dart';
import 'public_ip_service.dart';
import 'session_service.dart';

/// 续期结果。区分「换到了」「服务端明确说没凭据」「这次没换成但凭据可能还有」。
///
/// 这个区分很关键：只有 [noCredential] 才应该把用户踢回登录页。
/// 断网、5xx、超时都属于 [unavailable]——此时 token 可能只是暂时换不成，
/// 一断网就把人踢下线是最差的产品行为（Web 端同样如此处理）。
enum RefreshOutcome {
  /// 拿到了新的 accessToken
  ok,

  /// 服务端明确拒绝（refreshToken 过期 / 已登出 / 被顶号）
  noCredential,

  /// 网络异常、超时、5xx 等，凭据状态未知
  unavailable,
}

/// accessToken 续期与有效期判断。
///
/// 后端 accessToken 只有 30 分钟有效期（`im-auth.yml: jwt.access-token-expiration`），
/// 到点后网关 `AuthGlobalFilter` 直接返回 401 且**响应体为空**。
///
/// 续期策略与 Web 端 `token-manager.js` / `api-client.js` 对齐：
///  1. **提前续期**（主路径）：发请求前解析 JWT 的 `exp`，剩余不足
///     [proactiveWindow] 就先换新，401 根本不会出现；
///  2. **401 兜底**：万一时钟漂移或服务端提前吊销，仍然续期并重放一次；
///  3. **冷却窗口**：服务端已明确说没凭据时，短时间内不再重复去问，
///     避免把 401 打成一串；
///  4. **进程级单例**：多个 service 各自 new 一个 ApiClient，续期必须共享，
///     否则 refreshToken 轮换时会互相把对方刚换到的 token 打成失效。
class TokenRefresher {
  TokenRefresher._();

  /// 提前续期的提前量。Web 端取 10 分钟，这里保持一致。
  static const Duration proactiveWindow = Duration(minutes: 10);

  /// 服务端明确说「没有有效 refreshToken」后的静默期。
  static const Duration noCredentialCooldown = Duration(seconds: 30);

  /// 续期遇到网络异常 / 5xx 后的退避窗口。
  ///
  /// 提前续期是在请求发出前 `await` 的，弱网下若不退避，每个请求都要先
  /// 白等一次 10 秒超时，整页数据会集体卡住。退避期间直接放行请求，
  /// 让用户先看到「网络异常」的真实原因，而不是一串莫名其妙的延迟。
  static const Duration unavailableBackoff = Duration(seconds: 20);

  /// 进行中的续期任务。并发调用共享同一个 Future，只发一次网络请求。
  static Future<RefreshOutcome>? _inFlight;

  /// 冷却截止时间，null 表示不冷却。
  static DateTime? _noCredentialUntil;

  /// 网络失败退避截止时间。
  static DateTime? _unavailableUntil;

  /// JWT `exp` 解析缓存：token 没变就不必每次请求都 base64 解码一遍。
  static String? _expiryCacheToken;
  static DateTime? _expiryCacheValue;

  /// debug 专用的裸 Dio（不经过鉴权拦截器，避免续期请求自己 401 再触发续期）。
  static Dio? _dio;

  static Dio get _client {
    final existing = _dio;
    if (existing != null) return existing;
    final dio = Dio(
      BaseOptions(
        connectTimeout: const Duration(seconds: 10),
        receiveTimeout: const Duration(seconds: 10),
        contentType: Headers.jsonContentType,
        responseType: ResponseType.json,
        validateStatus: (status) => status != null && status < 500,
      ),
    );
    // profile 也要放行：profile 是用来测真实帧率的，连不上开发网关就白跑。
    if (kDebugMode || kProfileMode) {
      (dio.httpClientAdapter as IOHttpClientAdapter).createHttpClient = () {
        final client = HttpClient();
        client.badCertificateCallback = (cert, host, port) => true;
        return client;
      };
    }
    _dio = dio;
    return dio;
  }

  /// 登录成功 / 用户主动重试时解除冷却。
  static void resetCooldown() {
    _noCredentialUntil = null;
    _unavailableUntil = null;
  }

  /// 解析 JWT 载荷里的过期时间；解析不出来返回 null。
  ///
  /// 不引第三方 JWT 库：只需要 `payload.exp`，自己拆 base64url 足够，
  /// 也便于单测覆盖。验签由网关负责，客户端只读不信任。
  static DateTime? expiryOf(String? token) {
    if (token == null || token.isEmpty) return null;
    if (identical(token, _expiryCacheToken)) return _expiryCacheValue;

    DateTime? expiry;
    try {
      final parts = token.split('.');
      if (parts.length == 3) {
        final payload = utf8.decode(
          base64Url.decode(base64Url.normalize(parts[1])),
        );
        final json = jsonDecode(payload);
        if (json is Map && json['exp'] is num) {
          expiry = DateTime.fromMillisecondsSinceEpoch(
            (json['exp'] as num).toInt() * 1000,
            isUtc: true,
          );
        }
      }
    } catch (_) {
      expiry = null;
    }
    _expiryCacheToken = token;
    _expiryCacheValue = expiry;
    return expiry;
  }

  /// 判断某个 token 是否已经进入「该续期了」的窗口。
  ///
  /// 解析不出 `exp` 时返回 false：这种情况交给 401 兜底，不做盲目预判。
  /// 无 token 同样返回 false（未登录没什么可续的）。
  static bool isExpiringSoon(
    String? token, {
    Duration window = proactiveWindow,
  }) {
    if (token == null || token.isEmpty) return false;
    final expiry = expiryOf(token);
    if (expiry == null) return false;
    return expiry.difference(DateTime.now()).compareTo(window) < 0;
  }

  /// 当前 accessToken 是否临近过期。
  static bool needsProactiveRefresh() =>
      isExpiringSoon(SessionService.instance.accessToken);

  /// 续期一次。并发调用共享同一个请求。
  static Future<RefreshOutcome> run() {
    final existing = _inFlight;
    if (existing != null) return existing;
    final task = _refresh().whenComplete(() => _inFlight = null);
    _inFlight = task;
    return task;
  }

  static Future<RefreshOutcome> _refresh() async {
    final now = DateTime.now();

    final noCredentialUntil = _noCredentialUntil;
    if (noCredentialUntil != null && now.isBefore(noCredentialUntil)) {
      return RefreshOutcome.noCredential;
    }
    // 刚失败过（网络不通/5xx）：短时间内不再阻塞请求去重试。
    // 提前续期是在请求发出前 await 的，若不退避，弱网下每个请求
    // 都要先白等一次 10 秒超时，页面会集体卡住。
    final unavailableUntil = _unavailableUntil;
    if (unavailableUntil != null && now.isBefore(unavailableUntil)) {
      return RefreshOutcome.unavailable;
    }

    final refreshToken = SessionService.instance.refreshToken;
    if (refreshToken == null || refreshToken.isEmpty) {
      // 本地就没有凭据，不必白打一次网络请求
      _noCredentialUntil = now.add(noCredentialCooldown);
      return RefreshOutcome.noCredential;
    }

    try {
      final dio = _client;
      dio.options.baseUrl = ApiConfig.baseUrl;
      final response = await dio.post<dynamic>(
        '/api/auth/refreshToken',
        // 后端从 HttpOnly Cookie 读 refreshToken，这里手工塞进请求头。
        options: Options(headers: {'Cookie': 'refreshToken=$refreshToken'}),
      );

      final status = response.statusCode ?? 0;
      if (status == 401 || status == 403) {
        // 服务端明确判定 refreshToken 无效：冷却期内不再重复问
        _noCredentialUntil = now.add(noCredentialCooldown);
        return RefreshOutcome.noCredential;
      }

      final body = response.data;
      if (body is! Map) return _unavailable();
      final code = (body['code'] as num?)?.toInt() ?? status;
      if (code == 401 || code == 403) {
        _noCredentialUntil = now.add(noCredentialCooldown);
        return RefreshOutcome.noCredential;
      }
      if (code != 200 && code != 201) return _unavailable();

      final payload = body['data'];
      if (payload is! Map) return _unavailable();
      final accessToken = payload['accessToken']?.toString();
      if (accessToken == null || accessToken.isEmpty) {
        return _unavailable();
      }

      final setCookies = response.headers.map['set-cookie'] ?? const <String>[];
      final rotated =
          extractRefreshToken(setCookies.join('; ')) ??
          extractRefreshToken(payload['refreshToken']?.toString()) ??
          refreshToken;
      await SessionService.instance.saveTokens(
        accessToken: accessToken,
        refreshToken: rotated,
      );
      _noCredentialUntil = null;
      _unavailableUntil = null;
      if (kDebugMode) {
        // ignore: avoid_print
        print('[TokenRefresher] 续期成功，新 token 到期时间=${expiryOf(accessToken)}');
      }
      return RefreshOutcome.ok;
    } catch (e) {
      if (kDebugMode) {
        // ignore: avoid_print
        print('[TokenRefresher] 续期请求异常（非凭据失效）：$e');
      }
      return _unavailable();
    }
  }

  /// 记一次「这次没换成」，并按退避窗口静默一段时间。
  static RefreshOutcome _unavailable() {
    _unavailableUntil = DateTime.now().add(unavailableBackoff);
    return RefreshOutcome.unavailable;
  }

  /// 从 `Set-Cookie` 或响应字段里提取 refreshToken。
  static String? extractRefreshToken(String? raw) {
    if (raw == null || raw.isEmpty) return null;
    final match = RegExp(r'refreshToken=([^;,\s]+)').firstMatch(raw);
    return match?.group(1);
  }
}

/// 聊天媒体上传结果（不同于 `R` 包装接口，这里只有成败与路径）。
class ChatUploadResult {
  const ChatUploadResult._(this.path, this.error);

  final String path;
  final String error;

  bool get isOk => path.isNotEmpty;

  factory ChatUploadResult.ok(String path) => ChatUploadResult._(path, '');
  factory ChatUploadResult.fail(String error) => ChatUploadResult._('', error);
}

/// SSE 流异常：用于区分「连接就失败了」和「流到一半断了」。
class SseException implements Exception {
  const SseException(this.message);

  final String message;

  @override
  String toString() => message;
}

/// 统一 HTTP 客户端：负责 baseUrl、Authorization 注入、401 自动续期与 `R<T>` 响应解析。
class ApiClient {
  ApiClient._() {
    _dio = Dio(
      BaseOptions(
        connectTimeout: const Duration(seconds: 12),
        receiveTimeout: const Duration(seconds: 15),
        sendTimeout: const Duration(seconds: 15),
        contentType: Headers.jsonContentType,
        responseType: ResponseType.json,
        // 401/403 不抛异常，交给下面的拦截器判断是否需要续期。
        validateStatus: (status) => status != null && status < 500,
      ),
    );
    // debug / profile 开发网关是自签名证书，真机调试需放行；release 必须校验证书。
    if (kDebugMode || kProfileMode) {
      (_dio.httpClientAdapter as IOHttpClientAdapter).createHttpClient = () {
        final client = HttpClient();
        client.badCertificateCallback = (
          X509Certificate cert,
          String host,
          int port,
        ) => true;
        return client;
      };
    }
    _dio.interceptors.add(
      InterceptorsWrapper(
        onRequest: (options, handler) async {
          options.baseUrl = ApiConfig.baseUrl;
          final publicPath = _isPublicPath(options.path);

          // 提前续期（主路径）：临过期就先换新 token 再发请求。
          // Web 端靠每 5 分钟的定时器做这件事，移动端再加一道「发请求前检查」，
          // 这样即使用户长时间没操作，下一次点击也不会撞上 401。
          //
          // 续期失败不影响本次请求：此刻 accessToken 可能还有几分钟寿命，
          // 凭据真失效时由下面的 401 分支统一决定是否回登录页，
          // 不在这里提前把用户踢下线。
          if (!publicPath && TokenRefresher.needsProactiveRefresh()) {
            final outcome = await TokenRefresher.run();
            // 换到了新 token 说明登录态健康，放开"已通知过期"的闸门。
            if (outcome == RefreshOutcome.ok) _expiredNotified = false;
          }

          final token = SessionService.instance.accessToken;
          if (!publicPath && token != null && token.isNotEmpty) {
            options.headers['Authorization'] = 'Bearer $token';
          }
          // 内网部署时后端看不到公网出口 IP，由客户端上报，供 IP 属地查询使用。
          // 缓存拿不到就先不带：绝不能为了这个头把请求卡在网络上。
          final publicIp = PublicIpService.instance.cached;
          if (publicIp != null && publicIp.isNotEmpty) {
            options.headers['X-Client-Public-IP'] = publicIp;
          } else {
            unawaited(PublicIpService.instance.refresh());
          }
          if (kDebugMode) {
            // ignore: avoid_print
            print(
              '→ ${options.method} ${options.baseUrl}${options.path} '
              'auth=${options.headers['Authorization'] != null}',
            );
          }
          handler.next(options);
        },
        onResponse: (response, handler) {
          // 网关鉴权失败只回状态码、不带 body，所以这里只能看 statusCode。
          if (response.statusCode == 401) {
            unawaited(_handleUnauthorized(response).then(handler.resolve));
            return;
          }
          handler.next(response);
        },
        onError: (error, handler) {
          // validateStatus 已放行 4xx，走到这里的通常是网络层异常；
          // 只有个别适配器会把 401 抛成异常，一并兜住。
          final failed = error.response;
          if (failed != null && failed.statusCode == 401) {
            unawaited(_handleUnauthorized(failed).then(handler.resolve));
            return;
          }
          // 连不上服务端：可能是开发网关换了 IP，重扫后补发一次。
          if (_isConnectionFailure(error)) {
            unawaited(_retryAfterHostRecovery(error, handler));
            return;
          }
          handler.next(error);
        },
      ),
    );
  }

  late final Dio _dio;

  /// 进程级共享实例。
  ///
  /// 各 service 都写 `ApiClient()`，如果每次真的 new 一个，就会产生
  /// 8+ 个 Dio / HttpClient，各自一套连接池，既无法复用 TCP/TLS 会话，
  /// 并发请求时握手开销也会成倍增加。这里统一成单例，行为完全不变。
  static final ApiClient _shared = ApiClient._();

  factory ApiClient() => _shared;

  /// 会话彻底失效（续期也失败）时的回调，由 App 层注入：
  /// 清本地凭证 + 跳登录页。数据层不直接依赖 GetX 路由。
  /// 会话过期回调：参数是给用户看的原因（顶号 / 登录状态已过期）。
  static void Function(String reason)? onSessionExpired;

  /// 防止并发 401 连续触发多次跳转。
  static bool _expiredNotified = false;

  static bool _isPublicPath(String path) {
    return path.contains('/api/users/login') ||
        path.contains('/api/users/register') ||
        path.contains('/api/auth/refreshToken') ||
        path.contains('/api/auth/email/');
  }

  /// 401 → 续期 → 重放原请求（最多一次）。返回应当交给调用方的最终响应。
  ///
  /// 正常情况下走不到这里：请求前已经做过提前续期。
  /// 留着它是为了兜住时钟漂移、服务端提前吊销、以及 `exp` 解析失败的情况。
  Future<Response<dynamic>> _handleUnauthorized(
    Response<dynamic> response,
  ) async {
    final options = response.requestOptions;
    if (options.extra['__eim_retried'] == true || _isPublicPath(options.path)) {
      return response;
    }

    final outcome = await TokenRefresher.run();
    switch (outcome) {
      case RefreshOutcome.ok:
        break;
      case RefreshOutcome.noCredential:
        // 只有服务端明确拒绝才踢回登录页。
        notifySessionExpired('登录状态已过期，请重新登录');
        return response;
      case RefreshOutcome.unavailable:
        // 网络/5xx：凭据状态未知，不能当作会话失效，把原响应交回上层。
        return response;
    }

    options.extra['__eim_retried'] = true;
    options.headers['Authorization'] =
        'Bearer ${SessionService.instance.accessToken}';
    try {
      // fetch 直接走传输层，不会再进一遍拦截器，不会无限递归。
      final retried = await _dio.fetch<dynamic>(options);
      if (retried.statusCode == 401) {
        notifySessionExpired('登录状态已过期，请重新登录');
      } else {
        _expiredNotified = false;
      }
      return retried;
    } on DioException catch (e) {
      return e.response ?? response;
    }
  }

  /// 通知会话彻底失效（带防重入）：HTTP 401 兜底、WS 被踢、语音信令握手
  /// 失败等所有路径统一走这里，避免同一轮失效弹多次「下线提醒」。
  static void notifySessionExpired(String reason) {
    if (_expiredNotified) return;
    _expiredNotified = true;
    final notify = onSessionExpired;
    if (notify == null) return;
    // 放在微任务里：此时 Dio 还没走完整个拦截器链，同步切路由会打断调用栈。
    scheduleMicrotask(() => notify(reason));
  }

  /// 是否属于「请求根本没送到服务端」的连接层失败。
  ///
  /// 只有这类失败才可能由开发机 IP 变化引起；4xx/5xx 说明已经连上了，
  /// 换地址毫无意义，还会把真实错误掩盖成"网络异常"。
  static bool _isConnectionFailure(DioException error) {
    if (error.response != null) return false;
    switch (error.type) {
      case DioExceptionType.connectionTimeout:
      case DioExceptionType.sendTimeout:
      case DioExceptionType.receiveTimeout:
      case DioExceptionType.connectionError:
      case DioExceptionType.unknown:
        return true;
      case DioExceptionType.badCertificate:
      case DioExceptionType.badResponse:
      case DioExceptionType.cancel:
      // transformTimeout 是响应体解析超时，数据已经收到了，与地址无关。
      case DioExceptionType.transformTimeout:
        return false;
    }
  }

  /// 连接失败 → 重扫开发网关 → 换新地址重放一次。
  ///
  /// 这解决的是"换了电脑 / 开发机换了 IP，App 还抱着旧地址不放"：
  /// 缓存里的主机已经不可达，[ApiConfig.rediscover] 会清缓存并重新扫网段，
  /// 换到了新地址就把本次请求补发一次，用户完全无感。
  ///
  /// 每个请求最多尝试一次（`__eim_host_recovered` 标记），且重扫本身有并发合并
  /// 与失败退避，网关没开时不会演变成"每个请求扫一遍整网段"。
  Future<void> _retryAfterHostRecovery(
    DioException error,
    ErrorInterceptorHandler handler,
  ) async {
    final options = error.requestOptions;
    final tried = options.extra['__eim_host_recovered'] == true;
    if (tried || !ApiConfig.isDebug) {
      handler.next(error);
      return;
    }

    final previousBaseUrl = ApiConfig.baseUrl;
    final host = await ApiConfig.rediscover();
    // 没扫到新地址，或扫到的还是同一个地址：原地放弃，把原始错误交给上层。
    if (host == null || ApiConfig.baseUrl == previousBaseUrl) {
      handler.next(error);
      return;
    }

    options.extra['__eim_host_recovered'] = true;
    options.baseUrl = ApiConfig.baseUrl;
    try {
      // fetch 走传输层，不会再进一遍拦截器，不会递归。
      handler.resolve(await _dio.fetch<dynamic>(options));
    } on DioException catch (e) {
      handler.reject(e);
    }
  }

  Future<ApiResult<T>> get<T>(
    String path, {
    Map<String, dynamic>? query,
    Map<String, dynamic>? headers,
  }) => _request<T>('GET', path, query: query, headers: headers);

  Future<ApiResult<T>> post<T>(
    String path, {
    Object? data,
    Map<String, dynamic>? query,
    Map<String, dynamic>? headers,
  }) => _request<T>('POST', path, data: data, query: query, headers: headers);

  /// 单文件上传（multipart/form-data）。
  ///
  /// 群头像等上传接口后端固定使用 `file` 字段，这里只暴露最必要的参数。
  Future<ApiResult<T>> uploadFile<T>(
    String path, {
    required String filePath,
    String field = 'file',
  }) async {
    try {
      final form = FormData.fromMap({
        field: await MultipartFile.fromFile(filePath),
      });
      final response = await _dio.post<dynamic>(
        path,
        data: form,
        options: Options(contentType: 'multipart/form-data'),
      );
      return _parse<T>(response);
    } on DioException catch (e) {
      return ApiResult.fail(
        _friendlyError(e),
        code: e.response?.statusCode ?? -1,
      );
    } catch (e) {
      return ApiResult.fail('上传失败：$e');
    }
  }

  /// 多文件 + 多字段的 multipart 提交（广场发帖：正文 + 图片数组 + 语音）。
  ///
  /// 后端对图片/语音都校验 `Content-Type` 前缀（`image/*`、`audio/*`），
  /// 而 Dio 不传 contentType 时默认是 `application/octet-stream`，会被直接拒掉，
  /// 所以这里按扩展名显式推断。
  Future<ApiResult<T>> uploadFiles<T>(
    String path, {
    Map<String, String> fields = const {},
    Map<String, List<String>> filePaths = const {},
  }) async {
    try {
      final map = <String, dynamic>{...fields};
      for (final entry in filePaths.entries) {
        final files = <MultipartFile>[];
        for (final filePath in entry.value) {
          files.add(
            await MultipartFile.fromFile(
              filePath,
              contentType: _mediaTypeOf(filePath),
            ),
          );
        }
        if (files.isEmpty) continue;
        // 单文件传对象、多文件传数组：与后端 MultipartFile / MultipartFile[] 对应。
        map[entry.key] = files.length == 1 ? files.first : files;
      }
      final response = await _dio.post<dynamic>(
        path,
        data: FormData.fromMap(map),
        options: Options(contentType: 'multipart/form-data'),
      );
      return _parse<T>(response);
    } on DioException catch (e) {
      return ApiResult.fail(
        _friendlyError(e),
        code: e.response?.statusCode ?? -1,
      );
    } catch (e) {
      return ApiResult.fail('上传失败：$e');
    }
  }

  /// 上传聊天媒体：后端 `/api/v1/files/upload-chat-*` 成功时返回裸
  /// `{"success":true,"path":"chat-image/xxx.jpg"}`，没有 `R` 外壳，
  /// 走 [uploadFile] 会被 `_parse` 当成"没有 data"而丢掉 path。
  Future<ChatUploadResult> uploadChatMedia(
    String path, {
    required String filePath,
    required String contentType,
  }) async {
    try {
      final form = FormData.fromMap({
        'file': await MultipartFile.fromFile(
          filePath,
          contentType: DioMediaType.parse(contentType),
        ),
      });
      final response = await _dio.post<dynamic>(
        path,
        data: form,
        options: Options(contentType: 'multipart/form-data'),
      );
      final body = response.data;
      if (body is! Map) {
        return ChatUploadResult.fail('上传失败（HTTP ${response.statusCode}）');
      }
      if (body['success'] == true) {
        return ChatUploadResult.ok((body['path'] ?? '').toString());
      }
      final message = (body['error'] ?? body['detail'] ?? '').toString();
      return ChatUploadResult.fail(message.isEmpty ? '上传失败' : message);
    } on DioException catch (e) {
      // 后端上传接口拒绝时返回 500 + {success:false,error:...}，
      // 要把真实原因透出来，不能套进 _friendlyError 变成「网络异常」误导排查。
      final data = e.response?.data;
      if (data is Map) {
        final message = (data['error'] ?? data['detail'] ?? '').toString();
        if (message.isNotEmpty) return ChatUploadResult.fail(message);
      }
      return ChatUploadResult.fail(_friendlyError(e));
    } catch (e) {
      return ChatUploadResult.fail('上传失败：$e');
    }
  }

  /// 发起 SSE 流式请求，按事件返回 `data:` 后的负载。
  ///
  /// 只用于 AI 助手：服务端用 `SseStream` 逐块写 `data: {"t":"d","c":"..."}`。
  /// 调用方拿到的是原始 JSON 字符串，解析放在业务层，网络层不猜业务格式。
  Stream<String> ssePost(String path, Map<String, dynamic> body) async* {
    final response = await _dio.post<ResponseBody>(
      path,
      data: body,
      options: Options(
        responseType: ResponseType.stream,
        headers: {'Accept': 'text/event-stream'},
        // SSE 是长连接，按块吐字，不能用普通的 15 秒接收超时。
        receiveTimeout: const Duration(minutes: 3),
      ),
    );
    final stream = response.data?.stream;
    if (stream == null) {
      throw const SseException('当前环境不支持流式响应');
    }
    // 只保留「尚未凑成完整事件」的尾巴。
    // 原实现每收到一块都对整个缓冲 toString 再把剩余文本写回去，
    // 长回复会退化成 O(n²) 字符串拷贝；这里只拼接未消费的部分。
    var pending = '';
    await for (final chunk in stream) {
      pending += utf8.decode(chunk, allowMalformed: true);
      // 兼容 CRLF 分帧（部分网关会改写换行）。
      if (pending.contains('\r\n')) {
        pending = pending.replaceAll('\r\n', '\n');
      }
      var index = pending.indexOf('\n\n');
      while (index >= 0) {
        final block = pending.substring(0, index);
        pending = pending.substring(index + 2);
        for (final line in const LineSplitter().convert(block)) {
          if (!line.startsWith('data:')) continue;
          final payload = line.substring(5).trim();
          if (payload.isEmpty) continue;
          yield payload;
        }
        index = pending.indexOf('\n\n');
      }
    }
  }

  static DioMediaType? _mediaTypeOf(String filePath) {
    final dot = filePath.lastIndexOf('.');
    final ext = dot < 0 ? '' : filePath.substring(dot + 1).toLowerCase();
    const map = <String, String>{
      'jpg': 'image/jpeg',
      'jpeg': 'image/jpeg',
      'png': 'image/png',
      'webp': 'image/webp',
      'gif': 'image/gif',
      'heic': 'image/heic',
      'bmp': 'image/bmp',
      'm4a': 'audio/mp4',
      'mp3': 'audio/mpeg',
      'aac': 'audio/aac',
      'wav': 'audio/wav',
      'ogg': 'audio/ogg',
      'opus': 'audio/opus',
      'webm': 'audio/webm',
    };
    final type = map[ext];
    return type == null ? null : DioMediaType.parse(type);
  }

  /// 下载二进制资源（语音等媒体）。
  ///
  /// Android 系统播放器走 HttpsURLConnection，不信任自签证书
  /// （Trust anchor for certification path not found），
  /// 所以媒体播放一律先走 Dio（debug 放行自签）下载成字节再落本地文件。
  Future<List<int>?> downloadBytes(String url) async {
    try {
      final response = await _dio.get<List<int>>(
        url,
        options: Options(responseType: ResponseType.bytes),
      );
      return response.data;
    } on DioException {
      return null;
    } catch (_) {
      return null;
    }
  }

  /// 下载公开静态资源（头像 / 广场图等 `/uploads/**`）。
  ///
  /// 这些资源不需要鉴权，也不该走 Token 预续期与 401 重放：
  /// 冷启动时如果 accessToken 临近过期，走 [_dio] 会让第一张头像先等一次
  /// refresh 请求，表现为"头像要好几秒才出来"。这里用独立的轻量客户端，
  /// 只负责二进制下载，避免鉴权链路拖慢图片。
  Dio? _mediaDio;

  Dio get _mediaClient {
    final existing = _mediaDio;
    if (existing != null) return existing;
    final dio = Dio(
      BaseOptions(
        connectTimeout: const Duration(seconds: 10),
        receiveTimeout: const Duration(seconds: 20),
        responseType: ResponseType.bytes,
        validateStatus: (status) => status != null && status < 500,
      ),
    );
    if (kDebugMode || kProfileMode) {
      (dio.httpClientAdapter as IOHttpClientAdapter).createHttpClient = () {
        final client = HttpClient();
        client.badCertificateCallback = (cert, host, port) => true;
        return client;
      };
    }
    _mediaDio = dio;
    return dio;
  }

  Future<List<int>?> downloadPublicBytes(String url) async {
    try {
      final response = await _mediaClient.get<List<int>>(
        url,
        options: Options(responseType: ResponseType.bytes),
      );
      return response.data;
    } on DioException {
      return null;
    } catch (_) {
      return null;
    }
  }

  Future<ApiResult<T>> _request<T>(
    String method,
    String path, {
    Object? data,
    Map<String, dynamic>? query,
    Map<String, dynamic>? headers,
  }) async {
    try {
      final response = await _dio.request<dynamic>(
        path,
        data: data,
        queryParameters: query,
        options: Options(method: method, headers: headers),
      );
      return _parse<T>(response);
    } on DioException catch (e) {
      return ApiResult.fail(
        _friendlyError(e),
        code: e.response?.statusCode ?? -1,
      );
    } catch (e) {
      return ApiResult.fail('请求异常：$e');
    }
  }

  ApiResult<T> _parse<T>(Response<dynamic> response) {
    final status = response.statusCode ?? 0;
    final headerMap = <String, String>{};
    response.headers.map.forEach((key, values) {
      if (values.isNotEmpty) headerMap[key.toLowerCase()] = values.first;
    });
    final setCookies = response.headers.map['set-cookie'] ?? const <String>[];
    if (setCookies.isNotEmpty) headerMap['set-cookie'] = setCookies.join('; ');

    final body = response.data;
    if (body is! Map) {
      if (status >= 200 && status < 300) {
        return ApiResult.success(null, headers: headerMap);
      }
      return ApiResult.fail(
        _statusMessage(status),
        code: status,
        headers: headerMap,
      );
    }

    final code =
        (body['code'] as num?)?.toInt() ??
        (status >= 200 && status < 300 ? 200 : status);
    final message = (body['message'] ?? body['msg'] ?? '').toString();
    final payload = body['data'];

    if (code == 200 || code == 201) {
      return ApiResult.success(
        payload is T ? payload : payload as T?,
        message: message.isEmpty ? '操作成功' : message,
        headers: headerMap,
      );
    }
    return ApiResult.fail(
      message.isEmpty ? _statusMessage(code) : message,
      code: code,
      headers: headerMap,
    );
  }

  /// 网关鉴权失败不带响应体，这里给出可读文案，避免直接抛「HTTP 401」给用户。
  static String _statusMessage(int status) {
    switch (status) {
      case 401:
        return '登录状态已失效，请重新登录';
      case 403:
        return '没有访问权限';
      case 404:
        return '接口不存在（HTTP 404）';
      case 429:
        return '操作过于频繁，请稍后再试';
      default:
        return '服务异常（HTTP $status）';
    }
  }

  String _friendlyError(DioException e) {
    switch (e.type) {
      case DioExceptionType.connectionTimeout:
      case DioExceptionType.sendTimeout:
      case DioExceptionType.receiveTimeout:
        return '网络超时，请检查网络后重试';
      case DioExceptionType.connectionError:
      case DioExceptionType.badCertificate:
        return '网络连接失败，请检查 API 地址与网络';
      case DioExceptionType.cancel:
        return '请求已取消';
      default:
        return '网络异常，请稍后重试';
    }
  }
}
