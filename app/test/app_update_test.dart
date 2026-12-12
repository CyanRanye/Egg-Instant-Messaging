import 'package:flutter_test/flutter_test.dart';

import 'package:eim_app/app/config/api_config.dart';
import 'package:eim_app/app/data/services/app_update_service.dart';

/// 热更新相关的解析与下载状态口径。
///
/// 判定错的表现：已是最新版本仍反复弹更新框，或下载进度条超过 100%、
/// 失败态被当成进行中导致「一直卡住不结束」。
void main() {
  group('更新检查结果解析', () {
    test('只有 latest === true 才算已是最新', () {
      expect(AppUpdateInfo.fromJson({'latest': true}).latest, isTrue);
      expect(AppUpdateInfo.fromJson({'latest': 'true'}).latest, isFalse,
          reason: '字符串不认，避免后端字段类型漂移后误判');
      expect(AppUpdateInfo.fromJson({'latest': 1}).latest, isFalse);
      expect(AppUpdateInfo.fromJson({}).latest, isFalse);
    });

    test('完整字段解析与缺省值', () {
      final info = AppUpdateInfo.fromJson({
        'latest': false,
        'message': '发现新版本',
        'latestVersion': '7.27.0',
        'downloadUrl': '/download/eim.apk',
        'fileName': 'eim-7.27.0.apk',
        'fileSize': 1024,
        'notes': '修复若干问题',
      });

      expect(info.latest, isFalse);
      expect(info.message, '发现新版本');
      expect(info.latestVersion, '7.27.0');
      expect(info.downloadUrl, '/download/eim.apk');
      expect(info.fileName, 'eim-7.27.0.apk');
      expect(info.fileSize, 1024);
      expect(info.notes, '修复若干问题');

      final minimal = AppUpdateInfo.fromJson({});
      expect(minimal.message, '');
      expect(minimal.fileSize, 0);
      expect(minimal.latestVersion, isNull);
      expect(minimal.downloadUrl, isNull);
    });
  });

  group('原生下载状态解析', () {
    test('进度按 received / total 计算，并封顶 100%', () {
      expect(
        NativeDownloadStatus.fromJson({'received': 50, 'total': 200}).progress,
        0.25,
      );
      expect(
        NativeDownloadStatus.fromJson({'received': 300, 'total': 200}).progress,
        1.0,
        reason: 'DownloadManager 偶发上报超额字节，进度不能超过 100%',
      );
      expect(
        NativeDownloadStatus.fromJson({'received': 10, 'total': 0}).progress,
        isNull,
        reason: '总大小未知时不显示进度',
      );
    });

    test('进行中 / 成功 / 失败 三态互斥', () {
      for (final state in ['running', 'pending', 'paused']) {
        final status = NativeDownloadStatus.fromJson({'state': state});
        expect(status.isRunning, isTrue, reason: '$state 属于进行中');
        expect(status.isSuccess, isFalse);
        expect(status.isFailed, isFalse);
      }

      final success = NativeDownloadStatus.fromJson({'state': 'successful'});
      expect(success.isSuccess, isTrue);
      expect(success.isRunning, isFalse);

      final failed = NativeDownloadStatus.fromJson({'state': 'failed', 'reason': 1006});
      expect(failed.isFailed, isTrue);
      expect(failed.reason, 1006);
    });

    test('缺字段时状态为 unknown，不会误判成进行中', () {
      final unknown = NativeDownloadStatus.fromJson({});
      expect(unknown.state, 'unknown');
      expect(unknown.isRunning, isFalse);
      expect(unknown.isSuccess, isFalse);
      expect(unknown.isFailed, isFalse);
      expect(unknown.localUri, '');
    });
  });

  group('下载地址拼装', () {
    test('相对地址拼到当前 baseUrl 上', () {
      final url = AppUpdateService.instance.absoluteUrl('/download/eim.apk');
      expect(url.startsWith(ApiConfig.baseUrl), isTrue);
      expect(url.endsWith('/download/eim.apk'), isTrue);
      expect(url.contains('//download'), isFalse, reason: '不能拼出双斜杠');
    });

    test('已是绝对地址时原样返回（CDN 场景）', () {
      const https = 'https://cdn.example.com/eim.apk';
      const http = 'http://cdn.example.com/eim.apk';
      expect(AppUpdateService.instance.absoluteUrl(https), https);
      expect(AppUpdateService.instance.absoluteUrl(http), http);
    });
  });

  test('下载异常的文案直接面向用户', () {
    expect(const UpdateDownloadException('当前设备不支持原生下载').toString(),
        '当前设备不支持原生下载');
  });
}
