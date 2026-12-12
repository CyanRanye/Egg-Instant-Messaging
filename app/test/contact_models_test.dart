import 'package:flutter_test/flutter_test.dart';

import 'package:eim_app/app/data/models/contact_models.dart';

/// 通讯录模型的解析口径与业务判定。
///
/// 后端 Map 里的 int / String / null 常常混用，解析兜底一旦写错：
/// 好友请求列表整页空白、群机器人明明该禁用却显示「可用」、
/// 陌生人被当成好友展示「删除好友」按钮 —— 都不会抛异常，只能靠单测守住。
void main() {
  group('后端类型兜底', () {
    test('布尔字段兼容 bool / 数字 / 字符串', () {
      final user = ContactUser.fromJson({
        'username': 'alice',
        'online': 1,
        'isFriend': 'true',
        'isCurrentUser': true,
        'requestPending': 0,
        'requestedMe': null,
      });

      expect(user.online, isTrue, reason: '1 视为在线');
      expect(user.isFriend, isTrue, reason: "'true' 视为已是好友");
      expect(user.isCurrentUser, isTrue);
      expect(user.requestPending, isFalse);
      expect(user.requestedMe, isFalse);
    });

    test('缺字段时全部安全默认，不抛异常', () {
      final user = ContactUser.fromJson({'username': 'bob'});
      expect(user.displayName, 'bob', reason: '昵称空时回退账户号');
      expect(user.avatar, '');
      expect(user.online, isFalse);
      expect(user.isFriend, isFalse);
    });

    test('copyWith 只改传入字段，关系标记不丢', () {
      const user = ContactUser(
        username: 'alice',
        nickname: '爱丽丝',
        avatar: 'old.png',
        online: true,
        isFriend: true,
        requestedMe: true,
      );

      final updated = user.copyWith(avatar: 'new.png', online: false);
      expect(updated.avatar, 'new.png');
      expect(updated.online, isFalse);
      expect(updated.isFriend, isTrue, reason: '头像更新不能把「已是好友」抹掉');
      expect(updated.requestedMe, isTrue);
      expect(updated.nickname, '爱丽丝');
    });
  });

  group('分页结果', () {
    test('标准分页对象：页码、总数、是否还有下一页', () {
      final paged = PagedResult.parse<FriendRequestItem>({
        'records': [
          {'requestId': 3, 'fromUser': 'alice'},
          {'requestId': 4, 'fromUser': 'bob'},
        ],
        'total': 12,
        'page': 1,
        'totalPages': 3,
      }, FriendRequestItem.fromJson);

      expect(paged.items.length, 2);
      expect(paged.total, 12);
      expect(paged.hasMore, isTrue);
    });

    test('page 缺失或非法时按 fallbackPage 处理，避免越界请求', () {
      final paged = PagedResult.parse<GroupMemberItem>(
        {'records': <Object>[], 'page': 0, 'totalPages': 1},
        GroupMemberItem.fromJson,
        fallbackPage: 2,
      );
      expect(paged.page, 2, reason: 'page<1 属于脏数据');
      expect(paged.items, isEmpty);
      expect(paged.hasMore, isFalse);
    });

    test('缺 total / totalPages 时用条目数兜底', () {
      final paged = PagedResult.parse<GroupMemberItem>({
        'records': [
          {'username': 'alice'},
        ],
      }, GroupMemberItem.fromJson);
      expect(paged.total, 1);
      expect(paged.totalPages, 1, reason: '非空但缺 totalPages 时至少 1 页');
      expect(paged.hasMore, isFalse);
    });

    test('纯数组与 null 都能解析', () {
      final asList = PagedResult.parse<GroupMemberItem>([
        {'username': 'carol'},
      ], GroupMemberItem.fromJson);
      expect(asList.items.single.username, 'carol');
      expect(asList.total, 1);
      expect(asList.page, 1);
      expect(asList.totalPages, 1);

      final nothing = PagedResult.parse<GroupMemberItem>(null, GroupMemberItem.fromJson);
      expect(nothing.items, isEmpty);
      expect(nothing.totalPages, 0);
    });
  });

  group('好友请求 / 入群申请', () {
    test('好友请求头像取 fromAvatar，昵称空时回退账户号', () {
      final request = FriendRequestItem.fromJson({
        'requestId': '11',
        'fromUser': 'alice',
        'fromNickname': '',
        'fromAvatar': 'avatar_2.png',
        'createdAt': '2026-12-01T10:00:00',
      });

      expect(request.requestId, 11, reason: '请求 id 可能是字符串');
      expect(request.displayName, 'alice');
      expect(request.avatar, 'avatar_2.png');
      expect(request.createdAt, '2026-12-01T10:00:00');
    });

    test('入群申请同时提供群主与申请人的展示名', () {
      final pending = GroupJoinRequestItem.fromJson({
        'id': 5,
        'groupId': '9',
        'groupName': '产品组',
        'applicant': 'bob',
        'applicantNickname': '小鲍',
      });
      expect(pending.groupId, 9);
      expect(pending.applicantDisplayName, '小鲍');

      final mine = GroupJoinRequestItem.fromJson({
        'id': 6,
        'groupId': 9,
        'groupName': '产品组',
        'groupOwner': 'alice',
        'groupOwnerNickname': '',
        'groupAvatar': 'group_1.png',
      });
      expect(mine.groupOwnerDisplayName, 'alice', reason: '群主昵称空时回退账户号');
      expect(mine.groupAvatar, 'group_1.png');
      expect(mine.applicantDisplayName, '');
    });

    test('群摘要与成员：展示名回退与副本更新', () {
      final group = GroupSummary.fromJson({
        'id': 3,
        'name': '项目组',
        'owner': 'alice',
        'ownerNickname': '',
        'totalMembers': 8,
        'isOwner': '1',
        'isFull': 0,
      });
      expect(group.ownerDisplayName, 'alice');
      expect(group.totalMembers, 8);
      expect(group.isOwner, isTrue);
      expect(group.isFull, isFalse);

      const member = GroupMemberItem(
        username: 'bob',
        nickname: '',
        avatar: 'old.png',
        isOwner: false,
        isSelf: true,
      );
      expect(member.displayName, 'bob');
      final refreshed = member.copyWith(avatar: 'new.png');
      expect(refreshed.avatar, 'new.png');
      expect(refreshed.isSelf, isTrue);
      expect(refreshed.username, 'bob');
    });
  });

  group('群机器人开关判定', () {
    GroupBotInfo build({
      bool roleEnabled = true,
      int memberCount = 10,
      int minGroupMembers = 5,
      bool isOwner = true,
    }) {
      return GroupBotInfo.fromJson({
        'roleEnabled': roleEnabled,
        'memberCount': memberCount,
        'minGroupMembers': minGroupMembers,
        'isOwner': isOwner,
      });
    }

    test('角色启用 + 人数达标 + 群主 才允许开启', () {
      expect(build().canEnable, isTrue);
      expect(build(roleEnabled: false).canEnable, isFalse);
      expect(build(memberCount: 4).canEnable, isFalse, reason: '人数差 1 也不能开');
      expect(build(memberCount: 5).canEnable, isTrue, reason: '恰好达标可以开');
      expect(build(isOwner: false).canEnable, isFalse);
    });

    test('状态文案区分「已开启 / 可用 / 暂不可用」', () {
      expect(
        GroupBotInfo.fromJson({'available': true, 'enabled': true}).statusText,
        '已开启，群成员可在群聊里召唤',
      );
      expect(
        GroupBotInfo.fromJson({'available': true, 'enabled': false}).statusText,
        '可用',
      );
      expect(GroupBotInfo.fromJson({'available': false}).statusText, '暂不可用');
      expect(
        GroupBotInfo.fromJson({'available': false, 'message': '群人数不足'}).statusText,
        '群人数不足',
        reason: '后端给了原因就展示原因',
      );
    });

    test('冷却时间与字段兜底', () {
      final info = GroupBotInfo.fromJson({'cooldownSeconds': '30', 'reason': 'cooldown'});
      expect(info.cooldownSeconds, 30);
      expect(info.available, isFalse);
      expect(info.roleName, '');
    });
  });

  group('通讯录用户资料', () {
    test('未返回关系字段时标记为未知，避免把陌生人当好友', () {
      final legacy = UserProfile.fromJson({'username': 'dave'});
      expect(legacy.hasRelationInfo, isFalse);

      final withRelation = UserProfile.fromJson({'username': 'erin', 'isFriend': false});
      expect(withRelation.hasRelationInfo, isTrue);
      expect(withRelation.isFriend, isFalse);
    });

    test('性别文案与空值', () {
      expect(UserProfile.fromJson({'gender': 'MALE'}).genderText, '男');
      expect(UserProfile.fromJson({'gender': 'female'}).genderText, '女');
      expect(UserProfile.fromJson({'gender': ''}).genderText, '保密');
    });

    test('注册时间兼容 Jackson 数组形态', () {
      final full = UserProfile.fromJson({
        'username': 'alice',
        'joinDate': [2025, 11, 30, 12, 5, 0],
      });
      expect(full.joinDayText, '2025-11-30');
      expect(full.joinFullText, '加入于 2025年11月');

      final dateOnly = UserProfile.fromJson({
        'username': 'alice',
        'joinDate': [2025, 3, 8],
      });
      expect(dateOnly.joinDayText, '2025-03-08');

      final broken = UserProfile.fromJson({'username': 'alice', 'joinDate': 'null'});
      expect(broken.joinDate, '');
      expect(broken.joinDayText, '');
    });

    test('作品列表丢掉空路径，其余字段原样保留', () {
      final profile = UserProfile.fromJson({
        'username': 'alice',
        'works': [
          {'path': 'work_1.png'},
          {'path': ''},
          {'path': 'work_2.png'},
        ],
        'level': '7',
        'phone': '13800000000',
      });

      expect(profile.works, ['work_1.png', 'work_2.png']);
      expect(profile.level, 7);
      expect(profile.phone, '13800000000');
    });
  });
}
