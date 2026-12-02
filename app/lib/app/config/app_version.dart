/// APP 版本号兜底值。
///
/// 正常运行时由 [AppInfoService] 从原生 PackageManager 读取真实 versionName
/// （与 pubspec.yaml 的 version 一致）；只有原生通道不可用时才使用这里的值。
class AppVersion {
  AppVersion._();

  static const String fallback = String.fromEnvironment(
    'EIM_APP_VERSION',
    defaultValue: '1.0.0',
  );
}
