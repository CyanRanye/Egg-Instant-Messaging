import 'package:material_ui/material_ui.dart';

import '../../data/models/contact_models.dart';
import '../../data/services/contacts_service.dart';
import '../../theme/app_theme.dart';
import '../../widgets/eim_avatar.dart';
import 'widgets/contacts_common.dart';

/// 黑名单：查看已拉黑用户并解除。
class BlacklistPage extends StatefulWidget {
  const BlacklistPage({super.key});

  @override
  State<BlacklistPage> createState() => _BlacklistPageState();
}

class _BlacklistPageState extends State<BlacklistPage> {
  final ContactsService _service = ContactsService();

  bool _loading = true;
  String? _error;
  List<ContactUser> _users = const [];
  final Set<String> _busy = <String>{};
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
    final result = await _service.blacklist();
    if (!mounted) return;
    setState(() {
      _loading = false;
      if (result.isOk) {
        _users = result.data ?? const [];
      } else {
        _error = result.message;
      }
    });
  }

  Future<void> _unblock(ContactUser user) async {
    final ok = await showContactsConfirm(
      context,
      title: '解除拉黑',
      content: '解除后「${user.displayName}」可以重新向你发送好友申请与消息。',
      confirmText: '解除',
    );
    if (!ok || !mounted) return;
    setState(() => _busy.add(user.username));
    final result = await _service.unblockContact(user.username);
    if (!mounted) return;
    setState(() => _busy.remove(user.username));
    if (result.isOk) {
      showContactsToast(context, '已解除拉黑');
      setState(() {
        _users = _users
            .where((u) => u.username != user.username)
            .toList(growable: false);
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
        appBar: AppBar(title: const Text('黑名单')),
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
            : _users.isEmpty
            ? const EimEmptyState(
                icon: Icons.shield_outlined,
                title: '黑名单为空',
                hint: '被拉黑的用户不会给你发消息',
              )
            : RefreshIndicator(
                onRefresh: _load,
                color: AppTheme.primary,
                child: ListView.separated(
                  physics: const AlwaysScrollableScrollPhysics(),
                  itemCount: _users.length,
                  separatorBuilder: (_, _) => const Divider(
                    height: 1,
                    indent: 72,
                    color: AppTheme.divider,
                  ),
                  itemBuilder: (context, index) {
                    final user = _users[index];
                    final busy = _busy.contains(user.username);
                    return Container(
                      color: Colors.white,
                      padding: const EdgeInsets.fromLTRB(16, 10, 16, 10),
                      child: Row(
                        children: [
                          EimAvatar(
                            name: user.displayName,
                            avatar: user.avatar,
                            size: 42,
                            dimmed: true,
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
                                const Text(
                                  '已拉黑',
                                  style: TextStyle(
                                    fontSize: 11.5,
                                    color: Color(0xFF9AA8BF),
                                  ),
                                ),
                              ],
                            ),
                          ),
                          if (busy)
                            const SizedBox(
                              width: 16,
                              height: 16,
                              child: CircularProgressIndicator(strokeWidth: 2),
                            )
                          else
                            ContactsButton(
                              label: '解除',
                              onPressed: () => _unblock(user),
                              width: 62,
                            ),
                        ],
                      ),
                    );
                  },
                ),
              ),
      ),
    );
  }
}
