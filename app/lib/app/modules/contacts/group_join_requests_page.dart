import 'package:material_ui/material_ui.dart';

import '../../data/models/contact_models.dart';
import '../../data/services/contacts_service.dart';
import '../../theme/app_theme.dart';
import '../../widgets/eim_avatar.dart';
import 'widgets/contacts_common.dart';

/// 入群申请页的两种形态。
enum GroupJoinRequestMode {
  /// 我提交的申请（可取消）。
  mine,

  /// 待我审核的申请（我管理的群，可接受/拒绝）。
  pending,
}

/// 入群申请列表。
class GroupJoinRequestsPage extends StatefulWidget {
  const GroupJoinRequestsPage({super.key}) : mode = GroupJoinRequestMode.mine;

  const GroupJoinRequestsPage.mine({super.key})
    : mode = GroupJoinRequestMode.mine;

  const GroupJoinRequestsPage.pending({super.key})
    : mode = GroupJoinRequestMode.pending;

  final GroupJoinRequestMode mode;

  @override
  State<GroupJoinRequestsPage> createState() => _GroupJoinRequestsPageState();
}

class _GroupJoinRequestsPageState extends State<GroupJoinRequestsPage> {
  final ContactsService _service = ContactsService();

  bool _loading = true;
  String? _error;
  List<GroupJoinRequestItem> _items = const [];
  final Set<int> _busy = <int>{};
  bool _changed = false;

  bool get _isMine => widget.mode == GroupJoinRequestMode.mine;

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
    final result = _isMine
        ? await _service.myGroupRequests()
        : await _service.pendingGroupRequests();
    if (!mounted) return;
    setState(() {
      _loading = false;
      if (result.isOk) {
        _items = result.data ?? const [];
      } else {
        _error = result.message;
      }
    });
  }

  Future<void> _cancel(GroupJoinRequestItem item) async {
    final ok = await showContactsConfirm(
      context,
      title: '取消申请',
      content: '确定取消加入「${item.groupName}」的申请吗？',
      confirmText: '取消申请',
      danger: true,
    );
    if (!ok || !mounted) return;
    setState(() => _busy.add(item.id));
    final result = await _service.cancelJoinRequest(item.id);
    if (!mounted) return;
    setState(() => _busy.remove(item.id));
    if (result.isOk) {
      showContactsToast(context, '已取消申请');
      setState(() {
        _items = _items.where((r) => r.id != item.id).toList(growable: false);
        _changed = true;
      });
    } else {
      showContactsToast(context, result.message);
    }
  }

  Future<void> _handle(GroupJoinRequestItem item, bool accept) async {
    setState(() => _busy.add(item.id));
    final result = await _service.handleJoinRequest(item.id, accept: accept);
    if (!mounted) return;
    setState(() => _busy.remove(item.id));
    if (result.isOk) {
      showContactsToast(context, accept ? '已通过申请' : '已拒绝申请');
      setState(() {
        _items = _items.where((r) => r.id != item.id).toList(growable: false);
        _changed = true;
      });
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
        appBar: AppBar(title: Text(_isMine ? '我的申请' : '待处理申请')),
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
            : _items.isEmpty
            ? EimEmptyState(
                icon: Icons.inbox_outlined,
                title: _isMine ? '没有待处理的申请' : '暂无需要审核的申请',
                hint: _isMine ? '在「加入群聊」提交的申请会显示在这里' : '有人申请加入你管理的群聊时会显示在这里',
              )
            : RefreshIndicator(
                onRefresh: _load,
                color: AppTheme.primary,
                child: ListView.separated(
                  physics: const AlwaysScrollableScrollPhysics(),
                  itemCount: _items.length,
                  separatorBuilder: (_, _) => const Divider(
                    height: 1,
                    indent: 72,
                    color: AppTheme.divider,
                  ),
                  itemBuilder: (context, index) {
                    final item = _items[index];
                    return _RequestCard(
                      item: item,
                      isMine: _isMine,
                      busy: _busy.contains(item.id),
                      onCancel: () => _cancel(item),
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

class _RequestCard extends StatelessWidget {
  const _RequestCard({
    required this.item,
    required this.isMine,
    required this.busy,
    required this.onCancel,
    required this.onAccept,
    required this.onReject,
  });

  final GroupJoinRequestItem item;
  final bool isMine;
  final bool busy;
  final VoidCallback onCancel;
  final VoidCallback onAccept;
  final VoidCallback onReject;

  @override
  Widget build(BuildContext context) {
    final title = isMine
        ? item.groupName
        : '${item.applicantDisplayName} 申请加入 ${item.groupName}';
    final subtitle = isMine
        ? '群主：${item.groupOwnerDisplayName}'
        : '申请时间：${formatContactsTime(item.createdAt)}';

    return Container(
      color: Colors.white,
      padding: const EdgeInsets.fromLTRB(16, 12, 16, 12),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          if (isMine)
            EimAvatar(
              name: item.groupName,
              avatar: item.groupAvatar,
              size: 42,
              isGroup: true,
            )
          else
            EimAvatar(name: item.applicantDisplayName, size: 42),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  title,
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(
                    fontSize: 14,
                    height: 1.4,
                    fontWeight: FontWeight.w500,
                    color: AppTheme.textPrimary,
                  ),
                ),
                const SizedBox(height: 3),
                Text(
                  subtitle,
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
          if (busy)
            const Padding(
              padding: EdgeInsets.symmetric(horizontal: 12, vertical: 6),
              child: SizedBox(
                width: 16,
                height: 16,
                child: CircularProgressIndicator(strokeWidth: 2),
              ),
            )
          else if (isMine)
            ContactsButton(
              label: '取消申请',
              danger: true,
              onPressed: onCancel,
              width: 76,
              height: 30,
            )
          else
            Column(
              children: [
                ContactsButton(
                  label: '接受',
                  primary: true,
                  onPressed: onAccept,
                  width: 62,
                  height: 30,
                ),
                const SizedBox(height: 6),
                ContactsButton(
                  label: '拒绝',
                  onPressed: onReject,
                  width: 62,
                  height: 30,
                ),
              ],
            ),
        ],
      ),
    );
  }
}
