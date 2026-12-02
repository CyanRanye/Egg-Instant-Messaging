import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';

import 'package:eim_app/app/config/api_config.dart';
import 'package:eim_app/app/config/lan_scanner.dart';
import 'package:eim_app/app/data/models/contact_models.dart';
import 'package:eim_app/app/data/models/profile_model.dart';
import 'package:eim_app/app/data/services/api_client.dart';
import 'package:eim_app/app/modules/login/login_page.dart';
import 'package:eim_app/app/modules/profile/profile_meta.dart';
import 'package:eim_app/app/theme/app_theme.dart';
import 'package:eim_app/app/widgets/eim_avatar.dart';

void main() {
  test('主题主色与 Vue 端一致', () {
    expect(AppTheme.primary.toARGB32(), 0xFF2F6BFF);
  });

  group('登录校验（防止空密码锁号）', () {
    test('空账户号被拦截', () {
      expect(LoginController.validateLoginInput('', 'Passw0rd'), '请输入账户号');
    });

    test('空密码被拦截，不会发往后端', () {
      expect(LoginController.validateLoginInput('demo', ''), '请输入密码');
      expect(LoginController.validateLoginInput('demo', '   '), '请输入密码');
    });

    test('合法输入通过', () {
      expect(LoginController.validateLoginInput('demo', 'Passw0rd'), isNull);
    });

    test('中文、非法字符与 SQL 关键字被拦截', () {
      expect(
        LoginController.validateLoginInput('中文', 'Passw0rd'),
        contains('中文'),
      );
      expect(
        LoginController.validateLoginInput('demo', "p'ass"),
        contains('非法字符'),
      );
      expect(
        LoginController.validateLoginInput('demo', 'select'),
        contains('可疑关键词'),
      );
    });
  });

  group('通讯录分页解析', () {
    test('标准 PageResult 解析出好友与在线状态', () {
      final paged = PagedResult.parse<ContactUser>({
        'records': [
          {'username': 'alice', 'nickname': '爱丽丝', 'online': true},
          {'username': 'bob', 'online': 0},
        ],
        'total': 2,
        'page': 1,
        'totalPages': 1,
      }, ContactUser.fromJson);
      expect(paged.items.length, 2);
      expect(paged.items.first.displayName, '爱丽丝');
      expect(paged.items.first.online, isTrue);
      expect(paged.items.last.displayName, 'bob');
      expect(paged.items.last.online, isFalse);
      expect(paged.total, 2);
      expect(paged.hasMore, isFalse);
    });

    test('分页未到末页时 hasMore 为真', () {
      final paged = PagedResult.parse<GroupSummary>({
        'records': [
          {'id': 7, 'name': '产品组', 'totalMembers': 5, 'isOwner': true},
        ],
        'total': 60,
        'page': 1,
        'totalPages': 2,
      }, GroupSummary.fromJson);
      expect(paged.hasMore, isTrue);
      expect(paged.items.single.isOwner, isTrue);
      expect(paged.items.single.totalMembers, 5);
    });

    test('纯数组与 null 都能兜底', () {
      final list = PagedResult.parse<ContactUser>([
        {'username': 'carol'},
      ], ContactUser.fromJson);
      expect(list.items.single.username, 'carol');
      expect(list.total, 1);

      final empty = PagedResult.parse<ContactUser>(null, ContactUser.fromJson);
      expect(empty.items, isEmpty);
      expect(empty.hasMore, isFalse);
    });
  });

  group('头像与个人资料', () {
    test('头像文件名拼成网关 /uploads 地址', () {
      expect(resolveAvatarUrl('abc.png'), endsWith('/uploads/abc.png'));
      expect(
        resolveAvatarUrl('/uploads/abc.png'),
        endsWith('/uploads/abc.png'),
      );
      expect(resolveAvatarUrl('uploads/abc.png'), endsWith('/uploads/abc.png'));
      expect(resolveAvatarUrl(''), '');
      expect(resolveAvatarUrl('  '), '');
    });

    test('已是完整 URL 的头像原样返回', () {
      const url = 'https://cdn.example.com/a.png';
      expect(resolveAvatarUrl(url), url);
    });

    test('资料解析：昵称兜底、性别文案与空值容错', () {
      final profile = MyProfile.fromJson({
        'username': 'alice',
        'nickname': '爱丽丝',
        'avatar': 'uuid_1.png',
        'gender': 'FEMALE',
        'age': '18',
        'level': 3,
        'phone': '13800000000',
        'email': 'a@b.com',
        'bio': null,
      });
      expect(profile.displayName, '爱丽丝');
      expect(profile.avatar, 'uuid_1.png');
      expect(profile.genderText, '女');
      expect(profile.age, 18);
      expect(profile.bio, '');

      final noNickname = MyProfile.fromJson({'username': 'bob'});
      expect(noNickname.displayName, 'bob');
      expect(noNickname.genderText, '保密');
      expect(noNickname.age, 0);
    });

    test('头像单独更新不影响其他字段', () {
      const profile = MyProfile(
        username: 'alice',
        nickname: '爱丽丝',
        avatar: 'old.png',
        level: 2,
      );
      final updated = profile.copyWith(avatar: 'new.png');
      expect(updated.avatar, 'new.png');
      expect(updated.nickname, '爱丽丝');
      expect(updated.level, 2);
    });

    test('作品与注册时间解析（含 Jackson 数组形态）', () {
      final profile = MyProfile.fromJson({
        'username': 'alice',
        'works': [
          {'id': 'w1', 'path': 'work_1.png', 'description': ''},
          {'id': 'w2', 'path': '', 'description': '空路径应被丢弃'},
        ],
        'joinDate': [2025, 11, 30, 12, 0, 0],
      });
      expect(profile.works.length, 1);
      expect(profile.works.single.path, 'work_1.png');
      expect(profile.worksCount, 1);
      expect(profile.joinYearMonth, '2025-11');
      expect(profile.joinFullText, '加入于 2025年11月');
      expect(profile.levelProgress, 0);
    });

    test('等级进度按每级 10% 计算并封顶', () {
      expect(const MyProfile(level: 3).levelProgress, closeTo(0.3, 1e-9));
      expect(const MyProfile(level: 99).levelProgress, 1);
    });
  });

  group('详细资料关系判定', () {
    test('后端带关系字段时可判定好友 / 陌生人', () {
      final friend = UserProfile.fromJson({
        'username': 'bob',
        'nickname': '小鲍',
        'isFriend': true,
        'isSelf': false,
        'works': [
          {'path': 'a.png'},
        ],
      });
      expect(friend.hasRelationInfo, isTrue);
      expect(friend.isFriend, isTrue);
      expect(friend.isSelf, isFalse);
      expect(friend.works, ['a.png']);

      final stranger = UserProfile.fromJson({
        'username': 'carol',
        'isFriend': false,
      });
      expect(stranger.hasRelationInfo, isTrue);
      expect(stranger.isFriend, isFalse);
    });

    test('后端未返回关系字段时标记为未知，交给前端确认', () {
      final legacy = UserProfile.fromJson({'username': 'dave'});
      expect(legacy.hasRelationInfo, isFalse);
      expect(legacy.isFriend, isFalse);
      expect(legacy.isSelf, isFalse);
    });

    test('性别文案与注册日期格式化', () {
      final profile = UserProfile.fromJson({
        'username': 'erin',
        'gender': 'male',
        'joinDate': '2025-03-08T10:20:30',
        'age': 26,
        'region': '广东省',
      });
      expect(profile.genderText, '男');
      expect(profile.joinFullText, '加入于 2025年3月');
      expect(profile.joinDayText, '2025-03-08');
      expect(profile.age, 26);
      expect(profile.region, '广东省');
    });
  });

  group('账号安全校验规则', () {
    test('邮箱与手机号正则与后端一致', () {
      expect(kEmailPattern.hasMatch('a@b.com'), isTrue);
      expect(kEmailPattern.hasMatch('a@b'), isFalse);
      expect(kPhonePattern.hasMatch('13800000000'), isTrue);
      expect(kPhonePattern.hasMatch('12345'), isFalse);
    });

    test('密码强度规则：长度 / 大小写 / 数字 / 两次一致', () {
      final weak = PasswordChecks.of('abc', 'abc');
      expect(weak.allOk, isFalse);
      expect(weak.lengthOk, isFalse);
      expect(weak.uppercase, isFalse);

      final strong = PasswordChecks.of('Passw0rd!', 'Passw0rd!');
      expect(strong.allOk, isTrue);
      expect(PasswordChecks.strengthLabel('Passw0rd!'), '密码强度：强');
      expect(PasswordChecks.strengthLabel('abc'), '密码强度：弱');
    });

    test('资料字段拦截可执行标记', () {
      expect(containsUnsafeMarkup('普通签名'), isFalse);
      expect(containsUnsafeMarkup('<script>alert(1)</script>'), isTrue);
      expect(containsUnsafeMarkup('javascript:void(0)'), isTrue);
    });
  });

  group('accessToken 续期', () {
    test('从 Set-Cookie 里取出轮换后的 refreshToken', () {
      expect(
        TokenRefresher.extractRefreshToken(
          'refreshToken=abc.def.ghi; Path=/; HttpOnly; Max-Age=604800',
        ),
        'abc.def.ghi',
      );
    });

    test('多段 Cookie 拼接时只取 refreshToken 那一段', () {
      expect(
        TokenRefresher.extractRefreshToken(
          'JSESSIONID=xxx; Path=/; HttpOnly, refreshToken=rotated-token; Path=/',
        ),
        'rotated-token',
      );
    });

    test('没有 refreshToken 时返回 null，不会把整段 Cookie 当 token', () {
      expect(TokenRefresher.extractRefreshToken(null), isNull);
      expect(TokenRefresher.extractRefreshToken(''), isNull);
      expect(
        TokenRefresher.extractRefreshToken('JSESSIONID=xxx; Path=/'),
        isNull,
      );
    });
  });

  group('提前续期（不与 401 赛跑）', () {
    test('解析 JWT 载荷里的 exp', () {
      final token = _fakeJwt(DateTime.now().add(const Duration(minutes: 20)));
      final expiry = TokenRefresher.expiryOf(token);
      expect(expiry, isNotNull);
      expect(expiry!.difference(DateTime.now()).inMinutes, closeTo(20, 1));
    });

    test('畸形 token 解析为 null，交给 401 兜底而不是盲目预判', () {
      expect(TokenRefresher.expiryOf(null), isNull);
      expect(TokenRefresher.expiryOf(''), isNull);
      expect(TokenRefresher.expiryOf('not-a-jwt'), isNull);
      expect(TokenRefresher.expiryOf('a.b'), isNull);
      // 载荷不是合法 JSON
      expect(TokenRefresher.expiryOf('a.@@@.c'), isNull);
      // 载荷合法但没有 exp
      expect(
        TokenRefresher.expiryOf(
          'a.${base64Url.encode(utf8.encode('{"sub":"u"}')).replaceAll('=', '')}.c',
        ),
        isNull,
      );
    });

    test('剩余不足 10 分钟才续期，够久则不动', () {
      expect(
        TokenRefresher.isExpiringSoon(
          _fakeJwt(DateTime.now().add(const Duration(minutes: 25))),
        ),
        isFalse,
      );
      expect(
        TokenRefresher.isExpiringSoon(
          _fakeJwt(DateTime.now().add(const Duration(minutes: 4))),
        ),
        isTrue,
      );
      // 已过期同样需要续期
      expect(
        TokenRefresher.isExpiringSoon(
          _fakeJwt(DateTime.now().subtract(const Duration(minutes: 2))),
        ),
        isTrue,
      );
    });

    test('未登录（无 token）不触发续期', () {
      expect(TokenRefresher.isExpiringSoon(null), isFalse);
      expect(TokenRefresher.isExpiringSoon(''), isFalse);
    });

    test('提前量可配置，方便按 token 寿命调整', () {
      final token = _fakeJwt(DateTime.now().add(const Duration(minutes: 20)));
      expect(TokenRefresher.isExpiringSoon(token), isFalse);
      expect(
        TokenRefresher.isExpiringSoon(
          token,
          window: const Duration(minutes: 30),
        ),
        isTrue,
      );
    });
  });

  group('开发网关地址自愈（换电脑 / 换 IP）', () {
    test('TCP 探活：端口通返回 true，服务关闭后返回 false', () async {
      final server = await ServerSocket.bind(InternetAddress.loopbackIPv4, 0);
      final port = server.port;
      addTearDown(() => server.close());

      expect(
        await LanScanner.probe(
          '127.0.0.1',
          port,
          const Duration(milliseconds: 800),
        ),
        isTrue,
      );

      await server.close();
      // 端口已释放，连接会被立即拒绝
      expect(
        await LanScanner.probe(
          '127.0.0.1',
          port,
          const Duration(milliseconds: 500),
        ),
        isFalse,
      );
    });

    test('currentHost 能从 baseUrl 还原主机名', () {
      // 未探测时 debug 包默认指向模拟器宿主地址
      expect(ApiConfig.currentHost, '10.0.2.2');
      expect(ApiConfig.baseUrl.endsWith('/'), isTrue);
    });
  });
}

/// 构造一个只有 `exp` 的假 JWT（不做签名，客户端只读载荷）。
String _fakeJwt(DateTime expiry) {
  String encode(Object value) =>
      base64Url.encode(utf8.encode(jsonEncode(value))).replaceAll('=', '');
  final header = encode({'alg': 'HS512', 'typ': 'JWT'});
  final payload = encode({
    'sub': 'cyanranye',
    'exp': expiry.millisecondsSinceEpoch ~/ 1000,
  });
  return '$header.$payload.sig';
}
