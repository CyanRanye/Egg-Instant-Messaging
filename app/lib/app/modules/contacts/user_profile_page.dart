import 'package:material_ui/material_ui.dart';

import '../../data/models/contact_models.dart';
import '../../data/services/avatar_store.dart';
import '../../data/services/contacts_service.dart';
import '../../data/services/session_service.dart';
import '../../theme/app_theme.dart';
import '../../widgets/eim_avatar.dart';
import '../messages/messages_page.dart';
import '../profile/my_profile_page.dart';
import '../profile/widgets/profile_widgets.dart';
import 'widgets/contacts_common.dart';

/// 与当前用户的关系：决定详情页出现哪些操作按钮。
enum UserRelation {
  /// 就是自己：只能看资料 / 编辑资料，不能加好友、拉黑、删除。
  self,

  /// 已经是好友：可以发消息、删除好友、拉黑。
  friend,

  /// 陌生人：只能发送好友申请。
  stranger,

  /// 黑名单里的人。
  blocked,

  /// 调用方也不知道，进页面后再向后端 / 通讯录确认。
  unknown,
}

/// 详细资料页：展示对方的完整资料，并按真实关系给操作入口。
class UserProfilePage extends StatefulWidget {
  const UserProfilePage({
    super.key,
    required this.username,
    this.nickname = '',
    this.avatar = '',
    this.online,
    this.relation = UserRelation.unknown,
  });

  final String username;
  final String nickname;
  final String avatar;
  final bool? online;

  /// 调用方已知的关系（好友列表传 friend，搜索结果按标记传），
  /// 传 unknown 时由页面自己确认。
  final UserRelation relation;

  @override
  State<UserProfilePage> createState() => _UserProfilePageState();
}

class _UserProfilePageState extends State<UserProfilePage> {
  final ContactsService _service = ContactsService();

  bool _loading = true;
  bool _sendingRequest = false;
  String? _error;
  UserProfile? _profile;
  UserRelation _relation = UserRelation.unknown;
  bool _requestSent = false;
  bool _changed = false;

  String get _currentUsername {
    final session = SessionService.instance.currentUsername;
    if (session != null && session.isNotEmpty) return session;
    return AvatarStore.instance.username;
  }

  @override
  void initState() {
    super.initState();
    _relation = widget.relation;
    _load();
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    final result = await _service.profile(widget.username);
    if (!mounted) return;
    setState(() {
      _loading = false;
      if (result.isOk) {
        _profile = result.data;
      } else {
        _error = result.message;
      }
    });
    await _resolveRelation();
  }

  /// 关系判定优先级：自己 > 后端返回的关系字段 > 调用方提示 > 查通讯录。
  Future<void> _resolveRelation() async {
    final profile = _profile;
    if (widget.username == _currentUsername && _currentUsername.isNotEmpty) {
      if (mounted) setState(() => _relation = UserRelation.self);
      return;
    }
    if (profile != null && profile.isSelf) {
      if (mounted) setState(() => _relation = UserRelation.self);
      return;
    }
    if (_relation == UserRelation.friend || _relation == UserRelation.blocked) {
      return;
    }
    if (profile != null && profile.hasRelationInfo) {
      if (mounted) {
        setState(() {
          _relation = profile.isFriend
              ? UserRelation.friend
              : UserRelation.stranger;
        });
      }
      return;
    }
    final isFriend = await _service.isFriend(widget.username);
    if (!mounted) return;
    setState(() {
      _relation = isFriend ? UserRelation.friend : UserRelation.stranger;
    });
  }

  String get _displayName {
    final profile = _profile;
    if (profile != null && profile.displayName.isNotEmpty) {
      return profile.displayName;
    }
    return widget.nickname.isNotEmpty ? widget.nickname : widget.username;
  }

  void _toast(String message) {
    if (!mounted) return;
    showContactsToast(context, message);
  }

  Future<void> _block() async {
    final ok = await showContactsConfirm(
      context,
      title: '拉黑用户',
      content: '拉黑后「$_displayName」会从好友列表移除，且不能再给你发消息。',
      confirmText: '拉黑',
      danger: true,
    );
    if (ok != true || !mounted) return;
    final result = await _service.blockContact(widget.username);
    if (!mounted) return;
    if (result.isOk) {
      _changed = true;
      Navigator.of(context).pop(true);
    } else {
      _toast(result.message);
    }
  }

  Future<void> _delete() async {
    final ok = await showContactsConfirm(
      context,
      title: '删除好友',
      content: '删除后「$_displayName」将从你的通讯录中移除，对方不会收到通知。',
      confirmText: '删除',
      danger: true,
    );
    if (ok != true || !mounted) return;
    final result = await _service.deleteContact(widget.username);
    if (!mounted) return;
    if (result.isOk) {
      _changed = true;
      Navigator.of(context).pop(true);
    } else {
      _toast(result.message);
    }
  }

  Future<void> _sendRequest() async {
    if (_sendingRequest || _requestSent) return;
    setState(() => _sendingRequest = true);
    final result = await _service.sendFriendRequest(widget.username);
    if (!mounted) return;
    setState(() => _sendingRequest = false);
    if (result.isOk) {
      setState(() => _requestSent = true);
      _toast('好友申请已发送');
    } else {
      _toast(result.message);
    }
  }

  @override
  Widget build(BuildContext context) {
    final showFriendMenu = _relation == UserRelation.friend;
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (didPop, _) {
        if (didPop) return;
        Navigator.of(context).pop(_changed);
      },
      child: Scaffold(
        backgroundColor: AppTheme.background,
        appBar: AppBar(
          title: const Text('详细资料'),
          actions: [
            if (showFriendMenu)
              IconButton(
                tooltip: '更多',
                onPressed: () async {
                  final choice = await showContactsActionSheet(
                    context,
                    ['发消息', '拉黑', '删除好友'],
                    dangerFlags: [false, true, true],
                  );
                  if (choice == 0) {
                    ChatNavigator.openPrivate(
                      username: widget.username,
                      title: _displayName,
                      avatar: _profile?.avatar ?? widget.avatar,
                    );
                  }
                  if (choice == 1) await _block();
                  if (choice == 2) await _delete();
                },
                icon: const Icon(Icons.more_horiz, size: 21),
              ),
            const SizedBox(width: 4),
          ],
        ),
        body: _loading
            ? const Center(
                child: SizedBox(
                  width: 22,
                  height: 22,
                  child: CircularProgressIndicator(strokeWidth: 2.2),
                ),
              )
            : Stack(
                children: [
                  ListView(
                    padding: const EdgeInsets.fromLTRB(14, 12, 14, 92),
                    children: [
                      if (_error != null)
                        ContactsErrorBox(message: _error!, onRetry: _load),
                      _hero(),
                      const SizedBox(height: 12),
                      _bioCard(),
                      const SizedBox(height: 12),
                      _overviewCard(),
                      const SizedBox(height: 12),
                      _detailsCard(),
                      const SizedBox(height: 12),
                      _worksCard(),
                    ],
                  ),
                  Positioned(left: 0, right: 0, bottom: 0, child: _actionBar()),
                ],
              ),
      ),
    );
  }

  Widget _hero() {
    final profile = _profile;
    return ProfileHero(
      name: _displayName,
      username: widget.username,
      avatar: profile?.avatar.isNotEmpty == true
          ? profile!.avatar
          : widget.avatar,
      gender: profile?.gender ?? '',
      age: profile?.age ?? 0,
      level: profile?.level ?? 0,
      region: profile?.region ?? '',
      titleName: profile?.titleName ?? '',
      titleColor: profile?.titleColor ?? '',
      ipRegion: profile?.ipRegion ?? '',
      onAvatarTap: null,
    );
  }

  Widget _bioCard() {
    final bio = _profile?.bio.trim() ?? '';
    final level = _profile?.level ?? 0;
    return ProfileCard(
      padding: const EdgeInsets.fromLTRB(16, 14, 16, 14),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const ProfileSectionTitle(
            title: '个性签名',
            icon: Icons.format_quote_outlined,
          ),
          const SizedBox(height: 8),
          Text(
            bio.isEmpty ? '这个人很懒，什么都没留下...' : bio,
            style: TextStyle(
              fontSize: 13,
              height: 1.7,
              color: bio.isEmpty
                  ? const Color(0xFFA6B2C6)
                  : const Color(0xFF51617E),
            ),
          ),
          if (level > 0) ...[
            const SizedBox(height: 14),
            ProfileLevelBar(level: level, titleName: _profile?.titleName ?? ''),
          ],
        ],
      ),
    );
  }

  Widget _overviewCard() {
    final profile = _profile;
    final joinMonth = () {
      final parsed = DateTime.tryParse(profile?.joinDate.trim() ?? '');
      if (parsed == null) return '';
      return '${parsed.year}-${parsed.month.toString().padLeft(2, '0')}';
    }();
    return ProfileCard(
      padding: const EdgeInsets.symmetric(vertical: 14),
      child: ProfileStats(
        worksCount: profile?.works.length ?? 0,
        level: profile?.level ?? 0,
        joinText: joinMonth,
      ),
    );
  }

  Widget _detailsCard() {
    final profile = _profile;
    final rows = <Widget>[
      ProfileInfoTile(
        icon: Icons.alternate_email,
        label: '账户号',
        text: widget.username,
      ),
      if (profile != null && profile.gender.isNotEmpty)
        ProfileInfoTile(
          icon: Icons.wc_outlined,
          label: '性别',
          text: profile.genderText,
        ),
      if (profile != null && profile.age > 0)
        ProfileInfoTile(
          icon: Icons.cake_outlined,
          label: '年龄',
          text: '${profile.age} 岁',
        ),
      if (profile != null && profile.region.isNotEmpty)
        ProfileInfoTile(
          icon: Icons.place_outlined,
          label: '地区',
          text: profile.region,
        ),
      // 手机号 / 邮箱：与 Web 端 Profile.vue 的详细信息区一致，
      // 后端 profile 接口为空时（用户没绑定）自动隐藏。
      if (profile != null && profile.phone.isNotEmpty)
        ProfileInfoTile(
          icon: Icons.phone_outlined,
          label: '手机号',
          text: profile.phone,
        ),
      if (profile != null && profile.email.isNotEmpty)
        ProfileInfoTile(
          icon: Icons.mail_outline,
          label: '邮箱',
          text: profile.email,
        ),
      if (profile != null && profile.ipRegion.isNotEmpty)
        ProfileInfoTile(
          icon: Icons.public,
          label: 'IP 属地',
          text: profile.ipRegion,
        ),
      if (profile != null && profile.level > 0)
        ProfileInfoTile(
          icon: Icons.military_tech_outlined,
          label: '等级头衔',
          text: profile.titleName.isEmpty
              ? 'LV${profile.level}'
              : 'LV${profile.level} · ${profile.titleName}',
        ),
      if (widget.online != null)
        ProfileInfoTile(
          icon: Icons.circle,
          label: '在线状态',
          text: widget.online! ? '在线' : '离线',
        ),
      if (profile != null && profile.joinFullText.isNotEmpty)
        ProfileInfoTile(
          icon: Icons.event_outlined,
          label: '注册时间',
          text: profile.joinDayText,
        ),
    ];

    return ProfileCard(
      padding: const EdgeInsets.fromLTRB(16, 14, 16, 6),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const ProfileSectionTitle(title: '详细资料', icon: Icons.badge_outlined),
          const SizedBox(height: 12),
          for (var i = 0; i < rows.length; i++)
            Padding(padding: const EdgeInsets.only(bottom: 12), child: rows[i]),
        ],
      ),
    );
  }

  Widget _worksCard() {
    final works = _profile?.works ?? const <String>[];
    return ProfileCard(
      padding: const EdgeInsets.fromLTRB(16, 14, 16, 16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          ProfileSectionTitle(
            title: '作品',
            icon: Icons.photo_library_outlined,
            trailing: Text(
              '${works.length}',
              style: const TextStyle(
                fontSize: 11.5,
                fontWeight: FontWeight.w600,
                color: AppTheme.primary,
              ),
            ),
          ),
          const SizedBox(height: 12),
          // 与 Vue 端一致：作品区始终展示，空态用文案区分"自己 / 他人"。
          if (works.isEmpty)
            ProfileEmptyHint(
              icon: Icons.photo_library_outlined,
              text: _relation == UserRelation.self
                  ? '还没有作品，去「个人资料」上传第一个吧'
                  : 'TA 还没有发布作品',
            )
          else
            ProfileWorksGrid(
              works: works,
              onOpen: (index) {
                showDialog<void>(
                  context: context,
                  barrierColor: const Color(0xCC0F172A),
                  builder: (ctx) => GestureDetector(
                    onTap: () => Navigator.of(ctx).pop(),
                    child: InteractiveViewer(
                      maxScale: 4,
                      child: Image.network(
                        resolveUploadUrl(works[index]),
                        fit: BoxFit.contain,
                        errorBuilder: (_, _, _) => const Center(
                          child: Text(
                            '图片加载失败',
                            style: TextStyle(color: Colors.white),
                          ),
                        ),
                      ),
                    ),
                  ),
                );
              },
            ),
        ],
      ),
    );
  }

  /// 底部操作栏：按关系渲染，绝不出现"自己给自己发消息 / 拉黑自己"。
  Widget _actionBar() {
    final relation = _relation;
    final actions = <Widget>[];

    if (relation == UserRelation.self) {
      actions.add(
        _primaryButton(
          icon: Icons.edit_outlined,
          label: '编辑我的资料',
          onTap: () async {
            await Navigator.of(context)
                .push(MaterialPageRoute(builder: (_) => const MyProfilePage()));
            if (mounted) _changed = true;
          },
        ),
      );
    } else if (relation == UserRelation.friend) {
      actions.add(
        _primaryButton(
          icon: Icons.chat_bubble_outline,
          label: '发消息',
          onTap: () => ChatNavigator.openPrivate(
            username: widget.username,
            title: _displayName,
            avatar: _profile?.avatar ?? widget.avatar,
          ),
        ),
      );
      actions.add(const SizedBox(width: 10));
      actions.add(
        Expanded(
          child: _outlineButton(
            label: '删除好友',
            color: const Color(0xFFE5484D),
            onTap: _delete,
          ),
        ),
      );
    } else if (relation == UserRelation.blocked) {
      actions.add(
        Expanded(
          child: _outlineButton(
            label: '解除拉黑',
            color: AppTheme.primary,
            onTap: () async {
              final result = await _service.unblockContact(widget.username);
              if (!mounted) return;
              if (result.isOk) {
                _toast('已解除拉黑');
                setState(() {
                  _relation = UserRelation.stranger;
                  _changed = true;
                });
              } else {
                _toast(result.message);
              }
            },
          ),
        ),
      );
    } else {
      actions.add(
        _primaryButton(
          icon: _requestSent ? Icons.check : Icons.person_add_alt_1_outlined,
          label: _requestSent ? '好友申请已发送' : '添加好友',
          onTap: _requestSent ? null : _sendRequest,
          busy: _sendingRequest,
        ),
      );
    }

    return Container(
      padding: EdgeInsets.fromLTRB(
        16,
        10,
        16,
        10 + MediaQuery.paddingOf(context).bottom,
      ),
      decoration: const BoxDecoration(
        color: Colors.white,
        border: Border(top: BorderSide(color: Color(0xFFE9EDF3), width: 0.5)),
      ),
      child: Row(children: actions),
    );
  }

  Widget _primaryButton({
    required IconData icon,
    required String label,
    required VoidCallback? onTap,
    bool busy = false,
  }) {
    return Expanded(
      child: SizedBox(
        height: 42,
        child: ElevatedButton.icon(
          onPressed: busy ? null : onTap,
          style: ElevatedButton.styleFrom(
            backgroundColor: AppTheme.primary,
            disabledBackgroundColor: const Color(0xFFBFD2FF),
            shape: RoundedRectangleBorder(
              borderRadius: BorderRadius.circular(10),
            ),
          ),
          icon: busy
              ? const SizedBox(
                  width: 14,
                  height: 14,
                  child: CircularProgressIndicator(
                    strokeWidth: 2,
                    color: Colors.white,
                  ),
                )
              : Icon(icon, size: 16),
          label: Text(
            label,
            style: const TextStyle(fontSize: 14, fontWeight: FontWeight.w600),
          ),
        ),
      ),
    );
  }

  Widget _outlineButton({
    required String label,
    required Color color,
    required VoidCallback onTap,
  }) {
    return SizedBox(
      height: 42,
      child: OutlinedButton(
        onPressed: onTap,
        style: OutlinedButton.styleFrom(
          foregroundColor: color,
          side: BorderSide(color: color.withValues(alpha: 0.45)),
          shape: RoundedRectangleBorder(
            borderRadius: BorderRadius.circular(10),
          ),
        ),
        child: Text(
          label,
          style: const TextStyle(fontSize: 13.5, fontWeight: FontWeight.w500),
        ),
      ),
    );
  }
}
