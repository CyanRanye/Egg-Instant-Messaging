import 'package:flutter/services.dart';

import '../../config/api_config.dart';
import 'api_client.dart';
import 'app_info_service.dart';

/// 后端返回的更新检查结果。
class AppUpdateInfo {
  const AppUpdateInfo({
    required this.latest,
    required this.message,
    this.latestVersion,
    this.downloadUrl,
    this.fileName,
    this.fileSize = 0,
    this.notes,
  });

  final bool latest;
  final String message;
  final String? latestVersion;
  final String? downloadUrl;
  final String? fileName;
  final int fileSize;
  final String? notes;

  factory AppUpdateInfo.fromJson(Map<String, dynamic> json) {
    return AppUpdateInfo(
      latest: json['latest'] == true,
      message: (json['message'] ?? '').toString(),
      latestVersion: json['latestVersion']?.toString(),
      downloadUrl: json['downloadUrl']?.toString(),
      fileName: json['fileName']?.toString(),
      fileSize: (json['fileSize'] as num?)?.toInt() ?? 0,
      notes: json['notes']?.toString(),
    );
  }
}

/// 原生下载任务状态。
class NativeDownloadStatus {
  const NativeDownloadStatus({
    required this.state,
    required this.received,
    required this.total,
    required this.reason,
    required this.localUri,
  });

  final String state;
  final int received;
  final int total;
  final int reason;
  final String localUri;

  bool get isRunning =>
      state == 'running' || state == 'pending' || state == 'paused';
  bool get isSuccess => state == 'successful';
  bool get isFailed => state == 'failed';

  double? get progress => total > 0 ? (received / total).clamp(0.0, 1.0) : null;

  factory NativeDownloadStatus.fromJson(Map<String, dynamic> json) {
    return NativeDownloadStatus(
      state: (json['state'] ?? 'unknown').toString(),
      received: (json['received'] as num?)?.toInt() ?? 0,
      total: (json['total'] as num?)?.toInt() ?? 0,
      reason: (json['reason'] as num?)?.toInt() ?? 0,
      localUri: (json['localUri'] ?? '').toString(),
    );
  }
}

class UpdateDownloadException implements Exception {
  const UpdateDownloadException(this.message);

  final String message;

  @override
  String toString() => message;
}

/// APP 热更新：检查版本 + 原生 DownloadManager 下载。
class AppUpdateService {
  AppUpdateService._();

  static final AppUpdateService instance = AppUpdateService._();

  static const MethodChannel _downloadChannel = MethodChannel(
    'egg.eim.com/update_download',
  );

  final ApiClient _api = ApiClient();

  Future<AppUpdateInfo?> check() async {
    final version = await AppInfoService.instance.getVersion();
    final result = await _api.get<dynamic>(
      '/api/client-package/update/check',
      query: {'version': version, 'channel': 'APP'},
    );
    if (!result.isOk) return null;
    final data = result.data;
    if (data is! Map) return null;
    return AppUpdateInfo.fromJson(Map<String, dynamic>.from(data));
  }

  /// 启动原生下载，返回 DownloadManager 任务 ID。
  Future<int?> startDownload(AppUpdateInfo info) async {
    final relative = info.downloadUrl ?? '';
    if (relative.isEmpty) return null;
    final url = Uri.parse(ApiConfig.baseUrl).resolve(relative).toString();
    final fileName = (info.fileName == null || info.fileName!.isEmpty)
        ? 'eim-${info.latestVersion ?? 'update'}.apk'
        : info.fileName!;
    try {
      final id = await _downloadChannel.invokeMethod<num>('enqueue', {
        'url': url,
        'fileName': fileName,
      });
      return id?.toInt();
    } on PlatformException catch (e) {
      throw UpdateDownloadException(e.message ?? '下载启动失败');
    } on MissingPluginException {
      throw const UpdateDownloadException('当前设备不支持原生下载');
    }
  }

  Future<NativeDownloadStatus?> query(int id) async {
    try {
      final raw = await _downloadChannel.invokeMapMethod<String, dynamic>(
        'query',
        {'id': id},
      );
      if (raw == null) return null;
      return NativeDownloadStatus.fromJson(raw);
    } on PlatformException {
      return null;
    } on MissingPluginException {
      return null;
    }
  }

  Future<void> cancel(int id) async {
    try {
      await _downloadChannel.invokeMethod<void>('cancel', {'id': id});
    } on PlatformException {
      // 取消失败不影响页面
    } on MissingPluginException {
      // 当前平台不支持
    }
  }

  /// 把后端返回的相对下载地址转换成绝对地址（备用）。
  String absoluteUrl(String relative) {
    if (relative.startsWith('http://') || relative.startsWith('https://')) {
      return relative;
    }
    return Uri.parse(ApiConfig.baseUrl).resolve(relative).toString();
  }
}
