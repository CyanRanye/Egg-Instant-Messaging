import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../data/models/contact_models.dart';
import '../../data/services/contacts_service.dart';
import '../../theme/app_theme.dart';
import '../../widgets/eim_avatar.dart';
import 'widgets/contacts_common.dart';

/// 新的朋友：我在 Web 端对应的「好友请求」列表，可接受或拒绝。
class FriendRequestsPage extends StatefulWidget {
  const FriendRequestsPage({super.key});

  @override
  State<FriendRequestsPage> createState() => _FriendRequestsPageState();
}

class _FriendRequestsPageState extends State<FriendRequestsPage> {
  final ContactsService _service = ContactsService();

  bool _loading = true;
  String? _error;
  List<FriendRequestItem> _requests = const [];
  final Set<int> _busy = <int>{};
  final Map<String, String> _avatars = <String, String>{};
  bool _changed = false;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    final result = await _service.friendRequests();
    if (!mounted) return;
    setState(() {
      _loading = false;
      if (result.isOk) {
        _requests = result.data ?? const [];
        for (final request in _requests) {
          final avatar = request.avatar.isNotEmpty
              ? request.avatar
              : ContactsService.cachedAvatarOf(request.fromUser);
          if (avatar != null && avatar.isNotEmpty) {
            _avatars[request.fromUser] = avatar;
          }
        }
      } else {
        _error = result.message;
      }
    });
    _loadMissingAvatars();
  }

  /// 后端已批量返回头像；老版本后端或缺头像时按账户号补齐，命中全局缓存不发请求。
  void _loadMissingAvatars() {
    for (final request in _requests) {
      final username = request.fromUser;
      if (username.isEmpty || _avatars.containsKey(username)) continue;
      unawaited(_fetchAvatar(username));
    }
  }

  Future<void> _fetchAvatar(String username) async {
    final path = await _service.avatarOf(username);
    if (!mounted || path.isEmpty) return;
    setState(() => _avatars[username] = path);
  }

  Future<void> _handle(FriendRequestItem item, bool accept) async {
    if (_busy.contains(item.requestId)) return;
    setState(() => _busy.add(item.requestId));
    final result = await _service.handleFriendRequest(
      item.requestId,
      accept: accept,
    );
    if (!mounted) return;
    setState(() => _busy.remove(item.requestId));
    if (!result.isOk) {
      showContactsToast(context, result.message);
      return;
    }
    setState(() {
      _requests = _requests
          .where((r) => r.requestId != item.requestId)
          .toList(growable: false);
      _changed = true;
    });
    showContactsToast(context, accept ? '已添加为好友' : '已拒绝该请求');
  }

  @override
  Widget build(BuildContext context) {
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (didPop, _) {
        if (didPop) return;
        Navigator.of(context).pop(_changed);
      },
      child: Scaffold(
        backgroundColor: AppTheme.background,
        appBar: AppBar(title: const Text('新的朋友')),
        body: _loading
            ? const Center(
                child: SizedBox(
                  width: 22,
                  height: 22,
                  child: CircularProgressIndicator(strokeWidth: 2.2),
                ),
              )
            : _error != null
            ? ListView(
                children: [ContactsErrorBox(message: _error!, onRetry: _load)],
              )
            : _requests.isEmpty
            ? const EimEmptyState(
                icon: Icons.notifications_off_outlined,
                title: '暂无好友请求',
                hint: '对方申请添加你为好友后会显示在这里',
              )
            : RefreshIndicator(
                onRefresh: _load,
                color: AppTheme.primary,
                child: ListView.separated(
                  physics: const AlwaysScrollableScrollPhysics(),
                  itemCount: _requests.length,
                  separatorBuilder: (_, _) => const Divider(
                    height: 1,
                    indent: 72,
                    color: AppTheme.divider,
                  ),
                  itemBuilder: (context, index) {
                    final item = _requests[index];
                    return _RequestTile(
                      item: item,
                      avatar: _avatars[item.fromUser] ?? item.avatar,
                      busy: _busy.contains(item.requestId),
                      onAccept: () => _handle(item, true),
                      onReject: () => _handle(item, false),
                    );
                  },
                ),
              ),
      ),
    );
  }
}

class _RequestTile extends StatelessWidget {
  const _RequestTile({
    required this.item,
    required this.avatar,
    required this.busy,
    required this.onAccept,
    required this.onReject,
  });

  final FriendRequestItem item;
  final String avatar;
  final bool busy;
  final VoidCallback onAccept;
  final VoidCallback onReject;

  @override
  Widget build(BuildContext context) {
    return Container(
      color: Colors.white,
      padding: const EdgeInsets.fromLTRB(16, 12, 12, 12),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          EimAvatar(name: item.displayName, avatar: avatar, size: 42),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  item.displayName,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(
                    fontSize: 14.5,
                    fontWeight: FontWeight.w500,
                    color: AppTheme.textPrimary,
                  ),
                ),
                const SizedBox(height: 3),
                const Text(
                  '请求添加你为好友',
                  style: TextStyle(fontSize: 12, color: AppTheme.textSecondary),
                ),
                const SizedBox(height: 2),
                Text(
                  formatContactsTime(item.createdAt),
                  style: const TextStyle(
                    fontSize: 11,
                    color: Color(0xFFB4BFD2),
                  ),
                ),
              ],
            ),
          ),
          const SizedBox(width: 8),
          if (busy)
            const Padding(
              padding: EdgeInsets.symmetric(horizontal: 18, vertical: 6),
              child: SizedBox(
                width: 16,
                height: 16,
                child: CircularProgressIndicator(strokeWidth: 2),
              ),
            )
          else
            Column(
              children: [
                ContactsButton(
                  label: '接受',
                  primary: true,
                  onPressed: onAccept,
                  width: 62,
                ),
                const SizedBox(height: 6),
                ContactsButton(label: '拒绝', onPressed: onReject, width: 62),
              ],
            ),
        ],
      ),
    );
  }
}
