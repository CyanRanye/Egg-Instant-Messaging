import 'package:flutter/services.dart';

import '../../config/app_version.dart';

/// 读取安装包真实版本号。
///
/// Android 通过原生 `PackageManager` 读取 versionName，与 `pubspec.yaml` 的
/// version 保持一致（Flutter 构建时会把 pubspec.version 写入 versionName）。
/// 其他平台没有实现原生通道时回退到编译期常量。
class AppInfoService {
  AppInfoService._();

  static final AppInfoService instance = AppInfoService._();

  static const MethodChannel _channel = MethodChannel('egg.eim.com/app_info');

  String? _cached;

  /// 已读取到的版本号（未读取时为 null）。
  String? get cached => _cached;

  Future<String> getVersion() async {
    final existing = _cached;
    if (existing != null) return existing;
    try {
      final version = await _channel.invokeMethod<String>('getVersion');
      if (version != null && version.trim().isNotEmpty) {
        _cached = version.trim();
        return _cached!;
      }
    } on PlatformException {
      // 原生读取失败：走兜底
    } on MissingPluginException {
      // iOS / 桌面端暂未实现：走兜底
    }
    _cached = AppVersion.fallback;
    return _cached!;
  }
}
