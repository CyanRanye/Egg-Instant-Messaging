import 'package:material_ui/material_ui.dart';

import '../../data/models/contact_models.dart';
import '../../data/services/contacts_service.dart';
import '../../theme/app_theme.dart';
import '../../widgets/eim_avatar.dart';
import 'create_group_page.dart';
import 'group_members_page.dart';
import 'group_settings_page.dart';
import '../messages/messages_page.dart';
import 'widgets/contacts_common.dart';

/// 我管理的群聊：只有群主能进入，可管理成员、群设置、解散。
class ManagedGroupsPage extends StatefulWidget {
  const ManagedGroupsPage({super.key});

  @override
  State<ManagedGroupsPage> createState() => _ManagedGroupsPageState();
}

class _ManagedGroupsPageState extends State<ManagedGroupsPage> {
  final ContactsService _service = ContactsService();

  final List<GroupSummary> _groups = [];
  bool _loading = true;
  bool _loadingMore = false;
  bool _hasMore = false;
  int _page = 1;
  String? _error;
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
      _page = 1;
    });
    final result = await _service.managedGroups(page: 1);
    if (!mounted) return;
    setState(() {
      _loading = false;
      if (result.isOk) {
        _groups
          ..clear()
          ..addAll(result.data?.items ?? const []);
        _hasMore = result.data?.hasMore ?? false;
        _page = 1;
      } else {
        _error = result.message;
      }
    });
  }

  Future<void> _loadMore() async {
    if (_loadingMore || !_hasMore) return;
    setState(() => _loadingMore = true);
    final next = _page + 1;
    final result = await _service.managedGroups(page: next);
    if (!mounted) return;
    setState(() {
      _loadingMore = false;
      if (result.isOk) {
        _groups.addAll(result.data?.items ?? const []);
        _hasMore = result.data?.hasMore ?? false;
        _page = next;
      }
    });
  }

  Future<void> _open(Widget page) async {
    final changed = await Navigator.of(context)
        .push<bool>(MaterialPageRoute(builder: (_) => page));
    if (changed == true) {
      _changed = true;
      await _load();
    }
  }

  Future<void> _actions(GroupSummary group) async {
    final choice = await showContactsActionSheet(
      context,
      ['进入群聊', '查看群成员', '群设置', '解散群聊'],
      dangerFlags: [false, false, false, true],
    );
    if (choice == null || !mounted) return;
    switch (choice) {
      case 0:
        ChatNavigator.openGroup(
          groupId: group.id,
          name: group.name,
          avatar: group.avatar,
          memberCount: group.totalMembers,
        );
      case 1:
        _open(
          GroupMembersPage(
            groupId: group.id,
            groupName: group.name,
            isOwner: true,
            memberCount: group.totalMembers,
          ),
        );
      case 2:
        _open(GroupSettingsPage(group: group));
      case 3:
        final ok = await showContactsConfirm(
          context,
          title: '解散群聊',
          content: '解散后「${group.name}」的成员关系与聊天记录都会被清除，且不可恢复。',
          confirmText: '解散',
          danger: true,
        );
        if (!ok || !mounted) return;
        final result = await _service.leaveGroup(group.id);
        if (!mounted) return;
        if (result.isOk) {
          showContactsToast(context, '群聊已解散');
          _changed = true;
          await _load();
        } else {
          showContactsToast(context, result.message);
        }
    }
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
        appBar: AppBar(
          title: const Text('我管理的群聊'),
          actions: [
            IconButton(
              tooltip: '创建群聊',
              onPressed: () async {
                final created = await Navigator.of(context).push<GroupSummary>(
                  MaterialPageRoute(builder: (_) => const CreateGroupPage()),
                );
                if (created != null && mounted) {
                  _changed = true;
                  await _load();
                }
              },
              icon: const Icon(Icons.add_circle_outline, size: 21),
            ),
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
            : _error != null
            ? ListView(
                children: [ContactsErrorBox(message: _error!, onRetry: _load)],
              )
            : _groups.isEmpty
            ? const EimEmptyState(
                icon: Icons.workspace_premium_outlined,
                title: '还没有创建任何群聊',
                hint: '点击右上角「+」创建一个群聊',
              )
            : RefreshIndicator(
                onRefresh: _load,
                color: AppTheme.primary,
                child: ListView.builder(
                  physics: const AlwaysScrollableScrollPhysics(),
                  itemCount: _groups.length + 1,
                  itemBuilder: (context, index) {
                    if (index == _groups.length) {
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
                        return Center(
                          child: TextButton(
                            onPressed: _loadMore,
                            child: const Text(
                              '加载更多',
                              style: TextStyle(fontSize: 13),
                            ),
                          ),
                        );
                      }
                      return const SizedBox(height: 20);
                    }
                    final group = _groups[index];
                    return ContactsGroupTile(
                      name: group.name,
                      avatar: group.avatar,
                      memberCount: group.totalMembers,
                      ownerName: group.ownerDisplayName,
                      description: group.description,
                      isOwner: true,
                      onTap: () => _open(
                        GroupMembersPage(
                          groupId: group.id,
                          groupName: group.name,
                          isOwner: true,
                          memberCount: group.totalMembers,
                        ),
                      ),
                      trailing: IconButton(
                        onPressed: () => _actions(group),
                        icon: const Icon(
                          Icons.more_horiz,
                          size: 20,
                          color: Color(0xFF9AA8BF),
                        ),
                        visualDensity: VisualDensity.compact,
                      ),
                    );
                  },
                ),
              ),
      ),
    );
  }
}
