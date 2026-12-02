import 'dart:math';

import 'package:flutter/services.dart';
import 'package:permission_handler/permission_handler.dart';

/// 一次设备定位结果。
class LocationFix {
  const LocationFix(this.latitude, this.longitude);

  final double latitude;
  final double longitude;
}

/// 设备定位的轻量封装。
///
/// 不引入地图/定位第三方插件：Android 侧通过 `LocationManager` 原生通道取一次坐标，
/// 权限交给项目已有的 `permission_handler`。iOS 暂未实现原生通道，调用会返回 null，
/// 页面自动退回服务端的 IP 定位。
///
/// 系统定位返回 WGS84，而后端 IP 定位与 Web 端百度地图都使用 BD09；
/// 这里统一转换成 BD09，保证两端看到的位置一致。
class DeviceLocationService {
  DeviceLocationService._();

  static final DeviceLocationService instance = DeviceLocationService._();

  static const MethodChannel _channel = MethodChannel('egg.eim.com/location');

  Future<LocationFix?> getCurrent() async {
    final status = await Permission.location.request();
    if (!status.isGranted) return null;
    try {
      final raw = await _channel.invokeMapMethod<String, dynamic>(
        'getCurrentLocation',
      );
      final latitude = (raw?['latitude'] as num?)?.toDouble();
      final longitude = (raw?['longitude'] as num?)?.toDouble();
      if (latitude == null || longitude == null) return null;
      if (latitude == 0 && longitude == 0) return null;
      final bd = _wgs84ToBd09(latitude, longitude);
      return LocationFix(bd.$1, bd.$2);
    } on PlatformException {
      return null;
    } on MissingPluginException {
      // iOS / 桌面端未实现原生通道：交给服务端 IP 定位兜底
      return null;
    }
  }

  // ── WGS84 → BD09（与百度地图/后端 IP 定位同一坐标系）────────────────

  static const double _a = 6378245.0;
  static const double _ee = 0.00669342162296594323;
  static const double _xPi = pi * 3000.0 / 180.0;

  static bool _outOfChina(double lat, double lng) =>
      lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271;

  static double _transformLat(double x, double y) {
    var ret =
        -100.0 +
        2.0 * x +
        3.0 * y +
        0.2 * y * y +
        0.1 * x * y +
        0.2 * sqrt(x.abs());
    ret += (20.0 * sin(6.0 * x * pi) + 20.0 * sin(2.0 * x * pi)) * 2.0 / 3.0;
    ret += (20.0 * sin(y * pi) + 40.0 * sin(y / 3.0 * pi)) * 2.0 / 3.0;
    ret += (160.0 * sin(y / 12.0 * pi) + 320 * sin(y * pi / 30.0)) * 2.0 / 3.0;
    return ret;
  }

  static double _transformLng(double x, double y) {
    var ret =
        300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(x.abs());
    ret += (20.0 * sin(6.0 * x * pi) + 20.0 * sin(2.0 * x * pi)) * 2.0 / 3.0;
    ret += (20.0 * sin(x * pi) + 40.0 * sin(x / 3.0 * pi)) * 2.0 / 3.0;
    ret +=
        (150.0 * sin(x / 12.0 * pi) + 300.0 * sin(x / 30.0 * pi)) * 2.0 / 3.0;
    return ret;
  }

  static (double, double) _wgs84ToBd09(double lat, double lng) {
    if (_outOfChina(lat, lng)) return (lat, lng);

    var dLat = _transformLat(lng - 105.0, lat - 35.0);
    var dLng = _transformLng(lng - 105.0, lat - 35.0);
    final radLat = lat / 180.0 * pi;
    var magic = sin(radLat);
    magic = 1 - _ee * magic * magic;
    final sqrtMagic = sqrt(magic);
    dLat = (dLat * 180.0) / ((_a * (1 - _ee)) / (magic * sqrtMagic) * pi);
    dLng = (dLng * 180.0) / (_a / sqrtMagic * cos(radLat) * pi);

    final gcjLat = lat + dLat;
    final gcjLng = lng + dLng;

    final z =
        sqrt(gcjLng * gcjLng + gcjLat * gcjLat) + 0.00002 * sin(gcjLat * _xPi);
    final theta = atan2(gcjLat, gcjLng) + 0.000003 * cos(gcjLng * _xPi);
    final bdLat = z * sin(theta) + 0.006;
    final bdLng = z * cos(theta) + 0.0065;
    return (bdLat, bdLng);
  }
}
