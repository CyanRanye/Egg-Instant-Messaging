import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../data/models/contact_models.dart';
import '../../data/services/contacts_service.dart';
import '../../theme/app_theme.dart';
import '../../widgets/eim_avatar.dart';
import 'group_join_requests_page.dart';
import 'group_members_page.dart';
import 'widgets/contacts_common.dart';

/// 加入群聊：按群名/群号搜索，提交入群申请。
class JoinGroupPage extends StatefulWidget {
  const JoinGroupPage({super.key});

  @override
  State<JoinGroupPage> createState() => _JoinGroupPageState();
}

class _JoinGroupPageState extends State<JoinGroupPage> {
  final ContactsService _service = ContactsService();
  final TextEditingController _search = TextEditingController();

  Timer? _debounce;
  bool _searching = false;
  String _query = '';
  String? _error;
  List<GroupSummary> _groups = const [];
  final Set<int> _applied = <int>{};
  final Set<int> _busy = <int>{};
  bool _changed = false;

  @override
  void dispose() {
    _debounce?.cancel();
    _search.dispose();
    super.dispose();
  }

  void _onQueryChanged(String value) {
    _debounce?.cancel();
    setState(() => _query = value.trim());
    if (value.trim().isEmpty) {
      setState(() => _groups = const []);
      return;
    }
    _debounce = Timer(const Duration(milliseconds: 350), _runSearch);
  }

  Future<void> _runSearch() async {
    final query = _query.trim();
    if (query.isEmpty) return;
    setState(() {
      _searching = true;
      _error = null;
    });
    final result = await _service.searchGroups(query: query, size: 30);
    if (!mounted) return;
    setState(() {
      _searching = false;
      if (result.isOk) {
        _groups = result.data?.items ?? const [];
      } else {
        _error = result.message;
        _groups = const [];
      }
    });
  }

  Future<void> _apply(GroupSummary group) async {
    if (_busy.contains(group.id)) return;
    setState(() => _busy.add(group.id));
    final result = await _service.joinGroup(group.id);
    if (!mounted) return;
    setState(() => _busy.remove(group.id));
    if (result.isOk) {
      setState(() {
        _applied.add(group.id);
        _changed = true;
      });
      showContactsToast(context, '入群申请已提交，等待群主审核');
    } else {
      showContactsToast(context, result.message);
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
          title: const Text('加入群聊'),
          actions: [
            TextButton(
              onPressed: () => Navigator.of(context).push(
                MaterialPageRoute(
                  builder: (_) => const GroupJoinRequestsPage.mine(),
                ),
              ),
              child: const Text(
                '我的申请',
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
                hintText: '搜索群名称或群号',
                autofocus: true,
                onChanged: _onQueryChanged,
                onSubmitted: (_) => _runSearch(),
                onClear: () => setState(() {
                  _query = '';
                  _groups = const [];
                }),
              ),
            ),
            Expanded(
              child: _searching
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
                        ContactsErrorBox(message: _error!, onRetry: _runSearch),
                      ],
                    )
                  : _query.isEmpty
                  ? const EimEmptyState(
                      icon: Icons.group_add_outlined,
                      title: '搜索并加入群聊',
                      hint: '输入群名称或群号，向群主提交入群申请',
                    )
                  : _groups.isEmpty
                  ? const EimEmptyState(
                      icon: Icons.search_off,
                      title: '没有找到相关群聊',
                      hint: '换个关键词试试',
                    )
                  : ListView.builder(
                      itemCount: _groups.length,
                      itemBuilder: (context, index) {
                        final group = _groups[index];
                        return _GroupResultTile(
                          group: group,
                          busy: _busy.contains(group.id),
                          applied: _applied.contains(group.id),
                          onApply: () => _apply(group),
                          onOpen: () => Navigator.of(context).push(
                            MaterialPageRoute(
                              builder: (_) => GroupMembersPage(
                                groupId: group.id,
                                groupName: group.name,
                                memberCount: group.totalMembers,
                              ),
                            ),
                          ),
                        );
                      },
                    ),
            ),
          ],
        ),
      ),
    );
  }
}

class _GroupResultTile extends StatelessWidget {
  const _GroupResultTile({
    required this.group,
    required this.busy,
    required this.applied,
    required this.onApply,
    required this.onOpen,
  });

  final GroupSummary group;
  final bool busy;
  final bool applied;
  final VoidCallback onApply;
  final VoidCallback onOpen;

  @override
  Widget build(BuildContext context) {
    Widget action;
    if (applied) {
      action = const ContactsTag('已申请', color: Color(0xFF9AA8BF));
    } else if (group.isFull) {
      action = const ContactsTag('已满员', color: Color(0xFF9AA8BF));
    } else if (busy) {
      action = const SizedBox(
        width: 16,
        height: 16,
        child: CircularProgressIndicator(strokeWidth: 2),
      );
    } else {
      action = ContactsButton(
        label: '申请加入',
        primary: true,
        onPressed: onApply,
        width: 76,
        height: 30,
      );
    }

    return Material(
      color: Colors.white,
      child: InkWell(
        onTap: onOpen,
        child: Container(
          padding: const EdgeInsets.fromLTRB(16, 11, 16, 11),
          decoration: const BoxDecoration(
            border: Border(
              bottom: BorderSide(color: AppTheme.divider, width: 0.5),
            ),
          ),
          child: Row(
            children: [
              EimAvatar(
                name: group.name,
                avatar: group.avatar,
                size: 44,
                isGroup: true,
              ),
              const SizedBox(width: 14),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      group.name,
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
                      '${group.totalMembers} 人 · 群主 ${group.ownerDisplayName}',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        fontSize: 11.5,
                        color: Color(0xFF9AA8BF),
                      ),
                    ),
                    if (group.description.isNotEmpty) ...[
                      const SizedBox(height: 2),
                      Text(
                        group.description,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(
                          fontSize: 11.5,
                          color: Color(0xFFB4BFD2),
                        ),
                      ),
                    ],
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
