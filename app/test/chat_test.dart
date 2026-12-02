import 'package:flutter_test/flutter_test.dart';

import 'package:eim_app/app/data/models/chat_models.dart';
import 'package:eim_app/app/data/services/chat_sound.dart';

/// 聊天数据模型的关键口径：
/// 这些规则一旦错了，界面表现是「气泡空白 / 时间整列消失 / 图片渲染成空气泡」，
/// 而且不会抛异常，只能靠单测守住。
void main() {
  group('私聊消息解析', () {
    test('完整字段', () {
      final message = ChatMessage.fromJson({
        'id': '1968000000000000001',
        'sender': 'alice',
        'senderNickname': '爱丽丝',
        'receiver': 'bob',
        'content': '在吗',
        'tp': '',
        'msgType': 1,
        'sentTime': '2026-12-01T10:20:30',
        'ipRegion': '广东深圳',
      }, selfUsername: 'bob');

      expect(message.id, '1968000000000000001');
      expect(message.displaySender, '爱丽丝');
      expect(message.msgType, kMsgText);
      expect(message.ipRegion, '广东深圳');
      expect(message.mine, isFalse);
      expect(message.sentTime, DateTime(2026, 12, 1, 10, 20, 30));
    });

    test('自己发的消息标记为 mine', () {
      final message = ChatMessage.fromJson({
        'id': '1',
        'sender': 'bob',
        'content': '嗯',
        'sentTime': '2026-12-01T10:20:30',
      }, selfUsername: 'bob');
      expect(message.mine, isTrue);
    });

    test('后端把 LocalDateTime 序列化成数组时也要能解析', () {
      final message = ChatMessage.fromJson({
        'id': '2',
        'sender': 'alice',
        'content': '测试',
        'sentTime': [2026, 12, 1, 9, 5, 3],
      }, selfUsername: 'bob');
      expect(message.sentTime, DateTime(2026, 12, 1, 9, 5, 3));
    });

    test('数字 id 统一转字符串，避免长整型精度丢失', () {
      final message = ChatMessage.fromJson({
        'id': 1968000000000000001,
        'sender': 'alice',
        'sentTime': '2026-12-01T10:00:00',
      }, selfUsername: 'bob');
      expect(message.id, '1968000000000000001');
      // 19 位以上才认作服务端 id，可以撤回
      expect(message.id.length >= 16, isTrue);
    });
  });

  group('媒体消息类型推断', () {
    test('缺 msgType 时按后缀兜底', () {
      ChatMessage build(String path) => ChatMessage.fromJson({
        'id': '1',
        'sender': 'alice',
        'tp': path,
        'sentTime': '2026-12-01T10:00:00',
      }, selfUsername: 'bob');

      expect(build('chat-mp3/a.mp3').msgType, kMsgVoice);
      expect(build('chat-mp4/b.mp4').msgType, kMsgVideo);
      expect(build('chat-image/c.jpg').msgType, kMsgImage);
      expect(build('').msgType, kMsgText);
    });

    test('群聊用 imagePath 传媒体，字段名不同但归一化到 mediaPath', () {
      final message = ChatMessage.fromJson({
        'id': '8',
        'sender': 'alice',
        'imagePath': 'chat-mp3/x.mp3',
        'msgType': 3,
        'voiceDuration': 7,
        'groupId': 12,
      }, selfUsername: 'bob');

      expect(message.mediaPath, 'chat-mp3/x.mp3');
      expect(message.voiceDuration, 7);
      expect(message.groupId, 12);
    });

    test('机器人消息带 senderType=2', () {
      final message = ChatMessage.fromJson({
        'id': '9',
        'sender': 'xiaoyou',
        'senderNickname': '小悠',
        'content': '你好',
        'senderType': 2,
        'groupId': 3,
      }, selfUsername: 'bob');
      expect(message.senderType, kSenderBot);
    });
  });

  group('会话预览文案', () {
    ChatMessage make({int msgType = kMsgText, String content = ''}) {
      return ChatMessage(
        id: '1',
        sender: 'alice',
        content: content,
        sentTime: DateTime(2026, 12, 1),
        msgType: msgType,
      );
    }

    test('文本直接显示内容', () {
      expect(make(content: '今晚一起吃饭').previewText, '今晚一起吃饭');
    });

    test('媒体显示占位符，避免第二行空白', () {
      expect(make(msgType: kMsgVoice).previewText, '[语音]');
      expect(make(msgType: kMsgImage).previewText, '[图片]');
      expect(make(msgType: kMsgVideo).previewText, '[视频]');
    });

    test('撤回消息不再暴露原文', () {
      final message = make(content: '不该被看到的内容')..recalled = true;
      expect(message.previewText, contains('撤回了一条消息'));
      expect(message.previewText.contains('不该被看到'), isFalse);
    });
  });

  group('撤回时限', () {
    final now = DateTime(2026, 12, 1, 12, 0, 0);

    ChatMessage sent({
      required String id,
      required Duration ago,
      bool mine = true,
    }) {
      return ChatMessage(
        id: id,
        sender: mine ? 'me' : 'peer',
        content: 'x',
        sentTime: now.subtract(ago),
        mine: mine,
        sendState: ChatSendState.sent,
      );
    }

    test('两分钟内且已拿到服务端 id 才能撤回', () {
      final message = sent(id: '1968000000000000001', ago: const Duration(seconds: 30));
      expect(message.canRecallAt(now), isTrue);
    });

    test('超过两分钟不可撤回', () {
      final message = sent(id: '1968000000000000001', ago: const Duration(minutes: 3));
      expect(message.canRecallAt(now), isFalse);
    });

    test('本地临时 id（13 位毫秒戳）不能撤回：服务端删不到真实消息', () {
      final message = sent(id: '1733000000000', ago: const Duration(seconds: 5));
      expect(message.canRecallAt(now), isFalse);
    });

    test('别人的消息不能撤回', () {
      final message = sent(
        id: '1968000000000000001',
        ago: const Duration(seconds: 5),
        mine: false,
      );
      expect(message.canRecallAt(now), isFalse);
    });
  });

  group('时间展示', () {
    test('今天显示时:分', () {
      final now = DateTime.now();
      final time = DateTime(now.year, now.month, now.day, 9, 7);
      expect(formatConversationTime(time), '09:07');
    });

    test('昨天显示「昨天」', () {
      final yesterday = DateTime.now().subtract(const Duration(days: 1));
      expect(formatConversationTime(yesterday), '昨天');
    });

    test('一周内按天数递减', () {
      final threeDaysAgo = DateTime.now().subtract(const Duration(days: 3));
      expect(formatConversationTime(threeDaysAgo), '3天前');
    });

    test('空时间不显示任何字符', () {
      expect(formatConversationTime(null), '');
    });

    test('分割线：今天 / 昨天 / 前天', () {
      final now = DateTime.now();
      expect(formatDateDivider(now), '今天');
      expect(
        formatDateDivider(now.subtract(const Duration(days: 1))),
        '昨天',
      );
      expect(
        formatDateDivider(now.subtract(const Duration(days: 2))),
        '前天',
      );
    });

    test('气泡时间补零', () {
      expect(formatBubbleTime(DateTime(2026, 1, 2, 8, 5)), '08:05');
    });

    test('isSameDay 忽略时分秒', () {
      expect(
        isSameDay(
          DateTime(2026, 12, 1, 0, 1),
          DateTime(2026, 12, 1, 23, 59),
        ),
        isTrue,
      );
      expect(
        isSameDay(DateTime(2026, 12, 1), DateTime(2026, 12, 2)),
        isFalse,
      );
    });
  });

  group('会话排序', () {
    ConversationItem make({
      required String title,
      required DateTime time,
      bool pinned = false,
    }) {
      return ConversationItem(
        kind: ChatKind.private,
        title: title,
        username: title,
        time: time,
        pinned: pinned,
      );
    }

    test('置顶永远排在未置顶前面，哪怕时间更早', () {
      final old = make(
        title: '旧消息',
        time: DateTime(2026, 1, 1),
        pinned: true,
      );
      final newMessage = make(title: '新消息', time: DateTime(2026, 12, 1));
      final list = [newMessage, old]..sort((a, b) => a.compareTo(b));
      expect(list.first.title, '旧消息');
    });

    test('同为未置顶时按时间倒序', () {
      final a = make(title: 'a', time: DateTime(2026, 12, 1, 10));
      final b = make(title: 'b', time: DateTime(2026, 12, 1, 12));
      final list = [a, b]..sort((x, y) => x.compareTo(y));
      expect(list.first.title, 'b');
    });
  });

  group('会话唯一键', () {
    test('私聊与群聊键不冲突', () {
      final priv = ConversationItem(
        kind: ChatKind.private,
        title: '张三',
        username: 'zhangsan',
      );
      final group = ConversationItem(
        kind: ChatKind.group,
        title: '项目组',
        groupId: 42,
      );
      expect(priv.key, 'p:zhangsan');
      expect(group.key, 'g:42');
      expect(priv.key == group.key, isFalse);
    });
  });

  group('群聊摘要预览', () {
    GroupChatSummary make({
      required String sender,
      required String nickname,
      required String content,
      int senderType = kSenderUser,
    }) {
      return GroupChatSummary(
        groupId: 1,
        groupName: '群',
        lastMessage: content,
        lastSender: sender,
        lastSenderNickname: nickname,
        lastSenderType: senderType,
      );
    }

    test('自己发的加「我: 」前缀', () {
      final summary = make(sender: 'me', nickname: '我', content: '收到');
      expect(summary.previewFor('me'), '我: 收到');
    });

    test('他人发的带昵称前缀', () {
      final summary = make(sender: 'alice', nickname: '爱丽丝', content: '几点');
      expect(summary.previewFor('me'), '爱丽丝：几点');
    });

    test('机器人用昵称展示', () {
      final summary = make(
        sender: 'xiaoyou',
        nickname: '小悠',
        content: '大家好',
        senderType: kSenderBot,
      );
      expect(summary.previewFor('me'), '小悠：大家好');
    });

    test('空群聊显示暂无消息', () {
      const summary = GroupChatSummary(groupId: 2, groupName: '空群');
      expect(summary.previewFor('me'), '暂无消息');
    });
  });

  group('提示音档位解析', () {
    test('未知值回落到默认档', () {
      expect(chatSoundToneFromValue('ding'), ChatSoundTone.ding);
      expect(chatSoundToneFromValue('nope'), ChatSoundTone.chime);
      expect(chatSoundToneFromValue(null), ChatSoundTone.chime);
    });
  });
}

/// 把枚举解析函数暴露给测试（生产代码里 `ChatSoundTone.fromValue` 是静态方法）。
ChatSoundTone chatSoundToneFromValue(String? value) =>
    ChatSoundTone.fromValue(value);
