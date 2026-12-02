import 'package:flutter_test/flutter_test.dart';

import 'package:eim_app/app/data/models/plaza_models.dart';

void main() {
  group('广场帖子解析', () {
    test('完整字段：图片数组、语音、可见范围、IP 属地、本人标记', () {
      final post = PlazaPost.fromJson({
        'id': 12,
        'username': 'cyanranye',
        'nickname': '浅荷沐雪',
        'avatar': 'avatar_1.png',
        'content': '今天天气不错',
        'images': ['post/a.jpg', 'post/b.jpg', ''],
        'voice': null,
        'voiceDuration': 0,
        'visibility': 2,
        'ipRegion': '广东深圳',
        'commentCount': 3,
        'createdAt': '2026-12-01T10:20:00',
        'updatedAt': null,
        'mine': true,
      });

      expect(post.id, 12);
      expect(post.displayName, '浅荷沐雪');
      expect(post.images, ['post/a.jpg', 'post/b.jpg'], reason: '空白项要被丢掉');
      expect(post.hasVoice, isFalse);
      expect(post.visibilityLabel, '仅限好友');
      expect(post.ipRegionText, '广东深圳');
      expect(post.commentCount, 3);
      expect(post.mine, isTrue);
      expect(post.updatedAt, isNull);
      expect(post.createdAt?.year, 2026);
    });

    test('缺字段时给安全默认值，不抛异常', () {
      final post = PlazaPost.fromJson({'id': '7', 'username': 'x'});

      expect(post.id, 7);
      expect(post.displayName, 'x', reason: '昵称为空时回退账户号');
      expect(post.content, isNull);
      expect(post.images, isEmpty);
      expect(post.visibility, kVisibilityPublic);
      expect(post.ipRegionText, '未知属地');
    });

    test('IP 属地为空白时显示「未知属地」，与 Web 端一致', () {
      final post = PlazaPost.fromJson({'id': 1, 'ipRegion': '   '});
      expect(post.ipRegionText, '未知属地');
    });

    test('可见范围三档文案', () {
      String label(int v) =>
          PlazaPost.fromJson({'id': 1, 'visibility': v}).visibilityLabel;

      expect(label(1), '公开');
      expect(label(2), '仅限好友');
      expect(label(3), '私密');
    });

    test('Jackson 数组形态的 LocalDateTime 也能解析', () {
      final post = PlazaPost.fromJson({
        'id': 1,
        'createdAt': [2026, 12, 1, 17, 20, 0],
      });
      final created = post.createdAt!;
      expect(created.year, 2026);
      expect(created.month, 12);
      expect(created.day, 1);
      expect(created.hour, 17);
      expect(created.minute, 20);
    });
  });

  group('时间与长文判定', () {
    test('相对时间档位：刚刚 / 分钟 / 小时 / 天', () {
      final now = DateTime.now();
      expect(formatPlazaTime(now), '刚刚');
      expect(
        formatPlazaTime(now.subtract(const Duration(minutes: 5))),
        '5 分钟前',
      );
      expect(formatPlazaTime(now.subtract(const Duration(hours: 3))), '3 小时前');
      expect(formatPlazaTime(now.subtract(const Duration(days: 2))), '2 天前');
    });

    test('超过 7 天改为日期，null 返回空串', () {
      final old = DateTime.now().subtract(const Duration(days: 30));
      final text = formatPlazaTime(old);
      expect(text.contains('-'), isTrue, reason: '应该是 MM-dd 或 yyyy-MM-dd');
      expect(formatPlazaTime(null), '');
    });

    test('长文判定阈值与 Web 端一致：>140 字或 >4 行', () {
      expect(isLongContent('短句'), isFalse);
      expect(isLongContent('a' * 140), isFalse);
      expect(isLongContent('a' * 141), isTrue);
      expect(isLongContent('1\n2\n3\n4'), isFalse);
      expect(isLongContent('1\n2\n3\n4\n5'), isTrue);
      expect(isLongContent(null), isFalse);
      expect(isLongContent(''), isFalse);
    });
  });

  group('留言与公告', () {
    test('留言带昵称回退与 IP 属地', () {
      final comment = PlazaComment.fromJson({
        'id': 3,
        'postId': 12,
        'username': 'eimtest02',
        'nickname': '',
        'content': '说两句',
        'ipRegion': null,
        'createdAt': '2026-12-01T10:30:00',
      });
      expect(comment.displayName, 'eimtest02');
      expect(comment.ipRegionText, '未知属地');
      expect(comment.content, '说两句');
    });

    test('公告折叠阈值是 160 字 / 5 行，比帖子宽', () {
      final short = PlazaAnnouncement.fromJson({
        'id': 1,
        'tag': '系统',
        'title': '维护通知',
        'content': 'a' * 160,
        'publisher': 'admin',
      });
      expect(short.isLong, isFalse);

      final long = PlazaAnnouncement.fromJson({
        'id': 2,
        'tag': '系统',
        'title': '维护通知',
        'content': 'a' * 161,
        'publisher': 'admin',
      });
      expect(long.isLong, isTrue);
    });

    test('公告时间用绝对格式而不是相对时间', () {
      final item = PlazaAnnouncement.fromJson({
        'id': 1,
        'publishTime': '2026-12-01T17:20:05',
      });
      expect(item.timeText, '2026/12/01 17:20:05');
    });
  });
}
