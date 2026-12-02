import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../data/models/contact_models.dart';
import '../../data/services/contacts_service.dart';
import '../../data/services/session_service.dart';
import '../../theme/app_theme.dart';
import '../../widgets/eim_avatar.dart';
import 'friend_requests_page.dart';
import 'user_profile_page.dart';
import 'widgets/contacts_common.dart';

/// 添加好友：搜索用户（账户号 / 昵称）+ 推荐用户「换一批」。
class AddFriendPage extends StatefulWidget {
  const AddFriendPage({super.key});

  @override
  State<AddFriendPage> createState() => _AddFriendPageState();
}

class _AddFriendPageState extends State<AddFriendPage> {
  final ContactsService _service = ContactsService();
  final TextEditingController _search = TextEditingController();

  Timer? _debounce;

  bool _searching = false;
  bool _loadingRecommend = true;
  String? _error;
  String _query = '';

  List<ContactUser> _results = const [];
  List<ContactUser> _recommend = const [];
  int? _seed;

  /// 已发出的申请（本地置灰，避免重复点击）。
  final Set<String> _sent = <String>{};
  final Set<String> _busy = <String>{};
  bool _changed = false;

  /// 搜索接口不返回头像时，按账户号补拉一次并缓存，避免同一个人反复请求。
  final Map<String, String> _avatarCache = <String, String>{};

  String get _currentUsername =>
      SessionService.instance.currentUsername ??
      SessionService.instance.rememberedUsername ??
      '';

  @override
  void initState() {
    super.initState();
    _loadRecommend();
  }

  @override
  void dispose() {
    _debounce?.cancel();
    _search.dispose();
    super.dispose();
  }

  Future<void> _loadRecommend({bool nextBatch = false}) async {
    setState(() {
      _loadingRecommend = true;
      _error = null;
    });
    final result = await _service.recommendUsers(
      currentUsername: _currentUsername,
      seed: nextBatch ? _seed : null,
    );
    if (!mounted) return;
    setState(() {
      _loadingRecommend = false;
      if (result.isOk) {
        _recommend = result.data?.users ?? const [];
        _seed = result.data?.seed;
      } else {
        _error = result.message;
      }
    });
  }

  void _onQueryChanged(String value) {
    _debounce?.cancel();
    setState(() => _query = value.trim());
    if (value.trim().isEmpty) {
      setState(() => _results = const []);
      return;
    }
    _debounce = Timer(const Duration(milliseconds: 350), _runSearch);
  }

  Future<void> _runSearch() async {
    final query = _query.trim();
    if (query.isEmpty) return;
    setState(() => _searching = true);
    final result = await _service.searchUsers(query: query, size: 30);
    if (!mounted) return;
    final items = result.isOk
        ? (result.data?.items ?? const <ContactUser>[])
        : const <ContactUser>[];
    setState(() {
      _searching = false;
      if (result.isOk) {
        _results = items;
      } else {
        _results = const [];
        showContactsToast(context, result.message);
      }
    });
    if (result.isOk) unawaited(_enrichAvatars(query, items));
  }

  /// 搜索接口只回账户号 / 昵称等基础字段，头像要单独补。
  /// 只处理当前页、且限制并发，避免一次搜索打出几十个请求。
  Future<void> _enrichAvatars(String query, List<ContactUser> items) async {
    final missing = items
        .where(
          (user) =>
              user.avatar.isEmpty && !_avatarCache.containsKey(user.username),
        )
        .map((user) => user.username)
        .take(12)
        .toList();
    if (missing.isEmpty) {
      _applyAvatarCache();
      return;
    }
    await Future.wait(
      missing.map((username) async {
        final avatar = await _service.avatarOf(username);
        if (avatar.isNotEmpty) _avatarCache[username] = avatar;
      }),
    );
    if (!mounted || _query.trim() != query) return;
    _applyAvatarCache();
  }

  void _applyAvatarCache() {
    if (_avatarCache.isEmpty) return;
    setState(() {
      _results = _results
          .map(
            (user) =>
                user.avatar.isEmpty && _avatarCache.containsKey(user.username)
                ? user.copyWith(avatar: _avatarCache[user.username])
                : user,
          )
          .toList();
    });
  }

  Future<void> _sendRequest(ContactUser user) async {
    if (_busy.contains(user.username) || _sent.contains(user.username)) return;
    setState(() => _busy.add(user.username));
    final result = await _service.sendFriendRequest(user.username);
    if (!mounted) return;
    setState(() => _busy.remove(user.username));
    if (result.isOk) {
      setState(() {
        _sent.add(user.username);
        _changed = true;
      });
      showContactsToast(context, '好友申请已发送');
    } else {
      showContactsToast(context, result.message);
    }
  }

  Future<void> _openRequests() async {
    final changed = await Navigator.of(
      context,
    ).push<bool>(MaterialPageRoute(builder: (_) => const FriendRequestsPage()));
    if (changed == true && mounted) {
      _changed = true;
      if (_query.isNotEmpty) _runSearch();
    }
  }

  void _openProfile(ContactUser user) {
    Navigator.of(context).push(
      MaterialPageRoute(
        builder: (_) => UserProfilePage(
          username: user.username,
          nickname: user.displayName,
          avatar: user.avatar,
          online: user.online ? true : null,
          // 搜索结果自带关系标记，直接透传，避免详情页把陌生人当成好友。
          relation: user.isCurrentUser
              ? UserRelation.self
              : (user.isFriend ? UserRelation.friend : UserRelation.stranger),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final showSearch = _query.isNotEmpty;
    final list = showSearch ? _results : _recommend;

    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (didPop, _) {
        if (didPop) return;
        Navigator.of(context).pop(_changed);
      },
      child: Scaffold(
        backgroundColor: AppTheme.background,
        appBar: AppBar(
          title: const Text('添加好友'),
          actions: [
            TextButton(
              onPressed: _openRequests,
              child: const Text(
                '新的朋友',
                style: TextStyle(fontSize: 13, color: AppTheme.primary),
              ),
            ),
          ],
        ),
        body: Column(
          children: [
            Container(
              color: Colors.white,
              padding: const EdgeInsets.fromLTRB(16, 10, 16, 10),
              child: ContactsSearchField(
                controller: _search,
                hintText: '搜索账户号或昵称',
                onChanged: _onQueryChanged,
                onSubmitted: (_) => _runSearch(),
                onClear: () => setState(() {
                  _query = '';
                  _results = const [];
                }),
              ),
            ),
            Expanded(
              child: (_searching || (!showSearch && _loadingRecommend))
                  ? const Center(
                      child: SizedBox(
                        width: 22,
                        height: 22,
                        child: CircularProgressIndicator(strokeWidth: 2.2),
                      ),
                    )
                  : _error != null && !showSearch
                  ? ListView(
                      children: [
                        ContactsErrorBox(
                          message: _error!,
                          onRetry: () => _loadRecommend(),
                        ),
                      ],
                    )
                  : list.isEmpty
                  ? EimEmptyState(
                      icon: showSearch
                          ? Icons.search_off
                          : Icons.person_search_outlined,
                      title: showSearch ? '没有找到相关用户' : '暂无推荐用户',
                      hint: showSearch ? '换个账户号或昵称再试试' : '稍后再试试，或直接搜索账户号添加',
                    )
                  : ListView.builder(
                      itemCount: list.length + 1,
                      itemBuilder: (context, index) {
                        if (index == list.length) {
                          return _listFooter(showSearch);
                        }
                        final user = list[index];
                        return _UserResultTile(
                          user: user,
                          busy: _busy.contains(user.username),
                          sent: _sent.contains(user.username),
                          onAdd: () => _sendRequest(user),
                          onOpen: () => _openProfile(user),
                          onOpenRequests: _openRequests,
                        );
                      },
                    ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _listFooter(bool showSearch) {
    if (showSearch) {
      return const Padding(
        padding: EdgeInsets.fromLTRB(20, 18, 20, 28),
        child: Text(
          '搜索结果按账户号排序，未找到时可尝试完整账户号',
          textAlign: TextAlign.center,
          style: TextStyle(fontSize: 11.5, color: Color(0xFFB4BFD2)),
        ),
      );
    }
    return Padding(
      padding: const EdgeInsets.fromLTRB(20, 14, 20, 28),
      child: Center(
        child: TextButton.icon(
          onPressed: _loadingRecommend
              ? null
              : () => _loadRecommend(nextBatch: true),
          icon: const Icon(Icons.refresh, size: 16),
          label: const Text('换一批', style: TextStyle(fontSize: 13)),
          style: TextButton.styleFrom(foregroundColor: AppTheme.primary),
        ),
      ),
    );
  }
}

class _UserResultTile extends StatelessWidget {
  const _UserResultTile({
    required this.user,
    required this.busy,
    required this.sent,
    required this.onAdd,
    required this.onOpen,
    required this.onOpenRequests,
  });

  final ContactUser user;
  final bool busy;
  final bool sent;
  final VoidCallback onAdd;
  final VoidCallback onOpen;
  final VoidCallback onOpenRequests;

  @override
  Widget build(BuildContext context) {
    Widget action;
    if (user.isCurrentUser) {
      action = const ContactsTag('自己', color: Color(0xFF9AA8BF));
    } else if (user.isFriend) {
      action = const ContactsTag('已是好友', color: Color(0xFF22C55E));
    } else if (sent || user.requestPending) {
      action = const ContactsTag('已申请', color: Color(0xFF9AA8BF));
    } else if (user.requestedMe) {
      action = ContactsButton(
        label: '去处理',
        onPressed: onOpenRequests,
        width: 62,
      );
    } else if (busy) {
      action = const SizedBox(
        width: 16,
        height: 16,
        child: CircularProgressIndicator(strokeWidth: 2),
      );
    } else {
      action = ContactsButton(
        label: '添加',
        primary: true,
        onPressed: onAdd,
        width: 62,
      );
    }

    return Material(
      color: Colors.white,
      child: InkWell(
        onTap: onOpen,
        child: Container(
          padding: const EdgeInsets.fromLTRB(16, 10, 16, 10),
          decoration: const BoxDecoration(
            border: Border(
              bottom: BorderSide(color: AppTheme.divider, width: 0.5),
            ),
          ),
          child: Row(
            children: [
              EimAvatar(
                name: user.displayName,
                avatar: user.avatar,
                size: 42,
                online: user.isFriend ? user.online : null,
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      user.displayName,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        fontSize: 14.5,
                        fontWeight: FontWeight.w500,
                        color: AppTheme.textPrimary,
                      ),
                    ),
                    const SizedBox(height: 3),
                    Text(
                      user.username,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        fontSize: 11.5,
                        color: Color(0xFF9AA8BF),
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(width: 8),
              action,
            ],
          ),
        ),
      ),
    );
  }
}
