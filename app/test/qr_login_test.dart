import 'package:flutter_test/flutter_test.dart';

import 'package:eim_app/app/data/services/qr_login_service.dart';

/// 扫码登录二维码的票据解析。
///
/// 解析过松会拿无效票据去打服务端（扫任何二维码都提示「登录失败」），
/// 过严则内网手工输入票据的调试链路直接不可用。
void main() {
  group('二维码内容解析', () {
    test('约定协议 eim://qr-login?t=票据', () {
      expect(
        QrLoginService.parseTicketId('eim://qr-login?t=0123456789abcdef0123456789abcdef'),
        '0123456789abcdef0123456789abcdef',
      );
    });

    test('http(s) 链接同样取 t 参数，便于网页端出码', () {
      const ticket = 'fedcba9876543210fedcba9876543210';
      expect(
        QrLoginService.parseTicketId('https://im.example.com/qr-login?t=$ticket'),
        ticket,
      );
      expect(
        QrLoginService.parseTicketId('http://10.0.0.2:8443/login?ticket=$ticket'),
        ticket,
        reason: 'ticket 作为 t 的别名',
      );
    });

    test('前后空白与换行不影响解析（扫码结果常带空白）', () {
      expect(
        QrLoginService.parseTicketId('  eim://qr-login?t=aaaabbbbccccdddd  \n'),
        'aaaabbbbccccdddd',
      );
    });

    test('直接粘贴的纯票据也接受，但必须是 16~64 位十六进制', () {
      expect(QrLoginService.parseTicketId('0123456789abcdef'), '0123456789abcdef');
      expect(QrLoginService.parseTicketId('A1B2C3D4E5F60718'), 'A1B2C3D4E5F60718',
          reason: '大小写都合法');
      expect(QrLoginService.parseTicketId('a' * 64), 'a' * 64);

      expect(QrLoginService.parseTicketId('0123456789abcde'), isNull,
          reason: '15 位过短');
      expect(QrLoginService.parseTicketId('a' * 65), isNull, reason: '65 位过长');
      expect(QrLoginService.parseTicketId('not-a-ticket'), isNull);
      expect(QrLoginService.parseTicketId('0123456789abcdeg'), isNull,
          reason: '非十六进制字符');
    });

    test('空值与协议里缺少票据都返回 null', () {
      expect(QrLoginService.parseTicketId(''), isNull);
      expect(QrLoginService.parseTicketId('   '), isNull);
      expect(QrLoginService.parseTicketId('eim://qr-login'), isNull);
      expect(QrLoginService.parseTicketId('eim://qr-login?t='), isNull);
    });

    test('协议里的票据只做非空校验，长度/字符集交给服务端兜底', () {
      // 网页端出的码只要带了 t 参数就放行，避免票据格式调整后 App 端整条链路不可用
      expect(QrLoginService.parseTicketId('eim://qr-login?t=short'), 'short');
    });
  });
}
