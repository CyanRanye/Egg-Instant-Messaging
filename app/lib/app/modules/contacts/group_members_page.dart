import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../data/models/contact_models.dart';
import '../../data/services/avatar_store.dart';
import '../../data/services/contacts_service.dart';
import '../../data/services/secret_chat_service.dart';
import '../../theme/app_theme.dart';
import '../../widgets/eim_avatar.dart';
import '../secret_chat/secret_chat_page.dart';
import 'user_profile_page.dart';
import 'widgets/contacts_common.dart';

/// 群成员列表：支持搜索过滤、群主踢人、加载更多。
class GroupMembersPage extends StatefulWidget {
  const GroupMembersPage({
    super.key,
    required this.groupId,
    required this.groupName,
    this.isOwner = false,
    this.memberCount,
  });

  final int groupId;
  final String groupName;
  final bool isOwner;
  final int? memberCount;

  @override
  State<GroupMembersPage> createState() => _GroupMembersPageState();
}

class _GroupMembersPageState extends State<GroupMembersPage> {
  final ContactsService _service = ContactsService();
  final TextEditingController _search = TextEditingController();

  final List<GroupMemberItem> _members = [];
  bool _loading = true;
  bool _loadingMore = false;
  bool _hasMore = false;
  int _page = 1;
  String? _error;
  String _query = '';
  bool _changed = false;

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void dispose() {
    _search.dispose();
    super.dispose();
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
      _page = 1;
    });
    final result = await _service.groupMembers(widget.groupId, page: 1);
    if (!mounted) return;
    setState(() {
      _loading = false;
      if (result.isOk) {
        _members
          ..clear()
          ..addAll(result.data?.items ?? const []);
        _hasMore = result.data?.hasMore ?? false;
        _page = 1;
      } else {
        _error = result.message;
      }
    });
    if (result.isOk) unawaited(_enrichAvatars());
  }

  /// 补齐成员头像。
  ///
  /// 后端新版本已直接返回 avatar，此时整页都非空，这里零开销直接返回。
  /// 老版本不返回头像，用好友头像映射（带缓存）兜一次，避免列表全是首字母。
  Future<void> _enrichAvatars() async {
    if (_members.isEmpty) return;
    final selfAvatar = AvatarStore.instance.avatar;
    final missing = _members.any((m) => m.avatar.isEmpty);
    if (!missing) return;

    Map<String, String> map = const {};
    if (_members.any((m) => m.avatar.isEmpty && !m.isSelf)) {
      map = await _service.friendAvatarMap();
    }
    if (!mounted) return;

    var changed = false;
    for (var i = 0; i < _members.length; i++) {
      final member = _members[i];
      if (member.avatar.isNotEmpty) continue;
      final avatar = member.isSelf ? selfAvatar : (map[member.username] ?? '');
      if (avatar.isEmpty) continue;
      _members[i] = member.copyWith(avatar: avatar);
      changed = true;
    }
    if (changed && mounted) setState(() {});
  }

  Future<void> _loadMore() async {
    if (_loadingMore || !_hasMore) return;
    setState(() => _loadingMore = true);
    final next = _page + 1;
    final result = await _service.groupMembers(widget.groupId, page: next);
    if (!mounted) return;
    setState(() {
      _loadingMore = false;
      if (result.isOk) {
        _members.addAll(result.data?.items ?? const []);
        _hasMore = result.data?.hasMore ?? false;
        _page = next;
      }
    });
  }

  /// 从群成员列表发起密聊（对齐 Web 群成员面板的锁按钮）。
  void _secretChat(GroupMemberItem member) {
    if (member.isSelf) return;
    if (!SecretChatService.instance.isEnabled) {
      showContactsToast(context, '你当前未开启密聊接收，请先在设置中开启');
      return;
    }
    Navigator.of(context).push(
      MaterialPageRoute(
        builder: (_) => SecretChatPage(
          targetUsername: member.username,
          targetNickname: member.displayName,
          targetAvatar: member.avatar,
        ),
      ),
    );
  }

  Future<void> _kick(GroupMemberItem member) async {
    final ok = await showContactsConfirm(
      context,
      title: '移出群聊',
      content: '确定将「${member.displayName}」移出「${widget.groupName}」吗？',
      confirmText: '移出',
      danger: true,
    );
    if (!ok || !mounted) return;
    final result = await _service.kickMember(widget.groupId, member.username);
    if (!mounted) return;
    if (result.isOk) {
      showContactsToast(context, '已移出群聊');
      setState(() {
        _members.removeWhere((m) => m.username == member.username);
        _changed = true;
      });
    } else {
      showContactsToast(context, result.message);
    }
  }

  List<GroupMemberItem> get _filtered {
    final query = _query.trim().toLowerCase();
    if (query.isEmpty) return _members;
    return _members
        .where(
          (m) =>
              m.username.toLowerCase().contains(query) ||
              m.displayName.toLowerCase().contains(query),
        )
        .toList();
  }

  GroupMemberItem? get _owner {
    for (final member in _members) {
      if (member.isOwner) return member;
    }
    return null;
  }

  @override
  Widget build(BuildContext context) {
    final members = _filtered;
    final owner = _owner;
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (didPop, _) {
        if (didPop) return;
        Navigator.of(context).pop(_changed);
      },
      child: Scaffold(
        backgroundColor: AppTheme.background,
        appBar: AppBar(
          title: Text(
            widget.groupName,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
          ),
        ),
        body: Column(
          children: [
            Container(
              color: Colors.white,
              padding: const EdgeInsets.fromLTRB(16, 10, 16, 10),
              child: Row(
                children: [
                  Expanded(
                    child: ContactsSearchField(
                      controller: _search,
                      hintText: '搜索群成员',
                      onChanged: (value) => setState(() => _query = value),
                    ),
                  ),
                  const SizedBox(width: 10),
                  Text(
                    '共 ${widget.memberCount ?? _members.length} 人',
                    style: const TextStyle(
                      fontSize: 11.5,
                      color: Color(0xFF9AA8BF),
                    ),
                  ),
                ],
              ),
            ),
            if (owner != null)
              ContactsEntryTile(
                icon: Icons.workspace_premium_outlined,
                title: '群主 ${owner.displayName}',
                subtitle: owner.isSelf ? '你是本群群主' : '账户号 ${owner.username}',
                iconColor: const Color(0xFFF6A609),
                showChevron: false,
              ),
            Expanded(
              child: _loading
                  ? const Center(
                      child: SizedBox(
                        width: 22,
                        height: 22,
                        child: CircularProgressIndicator(strokeWidth: 2.2),
                      ),
                    )
                  : _error != null
                  ? ListView(
                      children: [
                        ContactsErrorBox(message: _error!, onRetry: _load),
                      ],
                    )
                  : members.isEmpty
                  ? EimEmptyState(
                      icon: _query.isNotEmpty
                          ? Icons.search_off
                          : Icons.groups_outlined,
                      title: _query.isNotEmpty ? '没有匹配的成员' : '暂无群成员',
                    )
                  : RefreshIndicator(
                      onRefresh: _load,
                      color: AppTheme.primary,
                      child: ListView.builder(
                        physics: const AlwaysScrollableScrollPhysics(),
                        itemCount: members.length + 1,
                        itemBuilder: (context, index) {
                          if (index == members.length) {
                            return _footer();
                          }
                          final member = members[index];
                          return _MemberTile(
                            member: member,
                            canKick:
                                widget.isOwner &&
                                !member.isOwner &&
                                !member.isSelf,
                            onKick: () => _kick(member),
                            onSecret: () => _secretChat(member),
                            onTap: () => Navigator.of(context).push(
                              MaterialPageRoute(
                                builder: (_) => UserProfilePage(
                                  username: member.username,
                                  nickname: member.displayName,
                                  relation: member.isSelf
                                      ? UserRelation.self
                                      : UserRelation.unknown,
                                ),
                              ),
                            ),
                            showDivider: index != members.length - 1,
                          );
                        },
                      ),
                    ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _footer() {
    if (_loadingMore) {
      return const Padding(
        padding: EdgeInsets.symmetric(vertical: 16),
        child: Center(
          child: SizedBox(
            width: 18,
            height: 18,
            child: CircularProgressIndicator(strokeWidth: 2),
          ),
        ),
      );
    }
    if (_hasMore) {
      return Padding(
        padding: const EdgeInsets.symmetric(vertical: 12),
        child: Center(
          child: TextButton(
            onPressed: _loadMore,
            child: const Text('加载更多', style: TextStyle(fontSize: 13)),
          ),
        ),
      );
    }
    return const SizedBox(height: 20);
  }
}

class _MemberTile extends StatelessWidget {
  const _MemberTile({
    required this.member,
    required this.canKick,
    required this.onKick,
    required this.onSecret,
    required this.onTap,
    required this.showDivider,
  });

  final GroupMemberItem member;
  final bool canKick;
  final VoidCallback onKick;
  final VoidCallback onSecret;
  final VoidCallback onTap;
  final bool showDivider;

  @override
  Widget build(BuildContext context) {
    return Material(
      color: Colors.white,
      child: InkWell(
        onTap: onTap,
        child: Container(
          height: 62,
          padding: const EdgeInsets.symmetric(horizontal: 16),
          decoration: BoxDecoration(
            border: showDivider
                ? const Border(
                    bottom: BorderSide(color: AppTheme.divider, width: 0.5),
                  )
                : null,
          ),
          child: Row(
            children: [
              EimAvatar(
                name: member.displayName,
                avatar: member.avatar,
                size: 40,
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  mainAxisAlignment: MainAxisAlignment.center,
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Row(
                      children: [
                        Flexible(
                          child: Text(
                            member.displayName,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: const TextStyle(
                              fontSize: 14,
                              fontWeight: FontWeight.w500,
                              color: AppTheme.textPrimary,
                            ),
                          ),
                        ),
                        if (member.isOwner) ...[
                          const SizedBox(width: 6),
                          const ContactsTag('群主', color: Color(0xFFF6A609)),
                        ],
                        if (member.isSelf) ...[
                          const SizedBox(width: 6),
                          const ContactsTag('我', color: Color(0xFF36B8C9)),
                        ],
                      ],
                    ),
                    const SizedBox(height: 2),
                    Text(
                      member.username,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        fontSize: 11.5,
                        color: Color(0xFFB4BFD2),
                      ),
                    ),
                  ],
                ),
              ),
              if (!member.isSelf)
                IconButton(
                  tooltip: '发起密聊',
                  onPressed: onSecret,
                  icon: const Icon(Icons.lock_outline, size: 18),
                  color: const Color(0xFF9AA8BF),
                  visualDensity: VisualDensity.compact,
                ),
              if (canKick)
                ContactsButton(
                  label: '移出',
                  danger: true,
                  onPressed: onKick,
                  width: 58,
                  height: 28,
                ),
            ],
          ),
        ),
      ),
    );
  }
}
