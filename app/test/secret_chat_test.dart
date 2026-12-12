import 'package:flutter_test/flutter_test.dart';

import 'package:eim_app/app/data/services/secret_chat_service.dart';

/// 密聊（阅后即焚）的纯展示口径。
///
/// 销毁倒计时算错的表现是：气泡早已过期仍停在屏幕上、或刚发出就显示「0 秒」；
/// 这些值只在内存里存在，没有服务端兜底，只能靠单测守住。
void main() {
  group('阅后即焚倒计时', () {
    SecretChatMessage messageExpiringIn(Duration left) {
      final now = DateTime.now();
      return SecretChatMessage(
        id: 'm1',
        sessionId: 's1',
        sender: 'alice',
        content: '看后即焚',
        time: now,
        expiresAt: now.add(left),
      );
    }

    test('剩余 30 秒显示 30', () {
      expect(messageExpiringIn(const Duration(seconds: 30)).remainingSeconds, 30);
    });

    test('不足 1 秒向上取整，避免最后一秒显示 0 却还没销毁', () {
      expect(
        messageExpiringIn(const Duration(milliseconds: 300)).remainingSeconds,
        1,
      );
    });

    test('已过期或刚好到期都显示 0，且不会出现负数', () {
      expect(
        messageExpiringIn(const Duration(seconds: -5)).remainingSeconds,
        0,
      );
      expect(messageExpiringIn(Duration.zero).remainingSeconds, 0);
    });
  });

  group('密聊会话展示', () {
    test('昵称优先，空昵称回退账户号；copyWith 只更新时间', () {
      final now = DateTime(2026, 12, 1, 10, 0, 0);
      final anonymous = SecretChatSession(
        sessionId: 's1',
        peer: 'alice',
        peerNickname: '',
        peerAvatar: 'a.png',
        time: now,
      );
      expect(anonymous.displayName, 'alice');

      final named = SecretChatSession(
        sessionId: 's2',
        peer: 'bob',
        peerNickname: '小鲍',
        peerAvatar: '',
        time: now,
      );
      expect(named.displayName, '小鲍');

      final later = now.add(const Duration(minutes: 3));
      final touched = anonymous.copyWith(time: later);
      expect(touched.time, later);
      expect(touched.sessionId, 's1');
      expect(touched.peer, 'alice');
      expect(touched.peerAvatar, 'a.png');

      expect(anonymous.copyWith().time, now, reason: '不传时间时保持原值');
    });
  });

  group('与 Web 端共享的偏好取值', () {
    test('接收模式与提示模式的字面量不能改（Web 端按同名字符串读写）', () {
      expect(kSecretReceiveNone, 'none');
      expect(kSecretReceiveFriends, 'friends');
      expect(kSecretReceiveAll, 'all');
      expect(kSecretPopupOn, 'popup');
      expect(kSecretPopupSilent, 'silent');
    });
  });
}
