import 'dart:io';
import 'dart:math' as math;

import 'package:image_picker/image_picker.dart';
import 'package:material_ui/material_ui.dart';

import '../../data/models/contact_models.dart';
import '../../data/services/contacts_service.dart';
import '../../theme/app_theme.dart';
import '../../widgets/eim_avatar.dart';
import 'widgets/contacts_common.dart';

/// 创建群聊：群头像 + 群资料 + 邀请好友三块，对标 Web 端
/// `ContactsAndGroups.vue` 的「创建新群聊」弹窗。
///
/// 与 Web 端一致的两个细节：
/// 1. 头像本地先预览，**建群成功拿到群 ID 之后**才上传 —— 没有群 ID 就没有
///    可挂载的对象，先传必然失败。
/// 2. 好友按 12 人一页展示，选中状态跨页保留。
class CreateGroupPage extends StatefulWidget {
  const CreateGroupPage({super.key});

  @override
  State<CreateGroupPage> createState() => _CreateGroupPageState();
}

class _CreateGroupPageState extends State<CreateGroupPage> {
  static const int _invitePageSize = 12;

  final ContactsService _service = ContactsService();
  final TextEditingController _name = TextEditingController();
  final TextEditingController _description = TextEditingController();
  final TextEditingController _search = TextEditingController();

  bool _loading = true;
  bool _submitting = false;
  String? _error;
  List<ContactUser> _friends = const [];

  /// 已选中成员，保持点击顺序（Web 端用数组 push）。
  final List<String> _selected = <String>[];

  String _query = '';
  int _page = 1;

  /// 本地选好的群头像，建群成功后才上传。
  String? _avatarPath;

  @override
  void initState() {
    super.initState();
    _loadFriends();
  }

  @override
  void dispose() {
    _name.dispose();
    _description.dispose();
    _search.dispose();
    super.dispose();
  }

  Future<void> _loadFriends() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    // 后端单页上限 50，这里连续取 4 页（最多 200 位好友）用于勾选。
    final collected = <ContactUser>[];
    String? error;
    for (var page = 1; page <= 4; page++) {
      final result = await _service.contactList(page: page, size: 50);
      if (!result.isOk) {
        error = result.message;
        break;
      }
      collected.addAll(result.data?.items ?? const []);
      if (result.data?.hasMore != true) break;
    }
    if (!mounted) return;
    setState(() {
      _loading = false;
      _friends = collected;
      _error = error;
    });
  }

  List<ContactUser> get _filteredFriends {
    final query = _query.trim().toLowerCase();
    final result = query.isEmpty
        ? List<ContactUser>.from(_friends)
        : _friends
              .where(
                (f) =>
                    f.username.toLowerCase().contains(query) ||
                    f.displayName.toLowerCase().contains(query),
              )
              .toList();
    result.sort((a, b) => a.username.compareTo(b.username));
    return result;
  }

  int get _pageCount =>
      math.max(1, (_filteredFriends.length / _invitePageSize).ceil());

  List<ContactUser> get _pagedFriends {
    final all = _filteredFriends;
    final start = (_page - 1) * _invitePageSize;
    if (start >= all.length) return const [];
    return all.sublist(start, math.min(start + _invitePageSize, all.length));
  }

  void _toggle(String username) {
    setState(() {
      if (!_selected.remove(username)) _selected.add(username);
    });
  }

  Future<void> _pickAvatar() async {
    final picked = await ImagePicker().pickImage(
      source: ImageSource.gallery,
      maxWidth: 1024,
      maxHeight: 1024,
      imageQuality: 88,
    );
    if (picked == null || !mounted) return;
    setState(() => _avatarPath = picked.path);
  }

  Future<void> _submit() async {
    final name = _name.text.trim();
    if (name.isEmpty) {
      showContactsToast(context, '请输入群聊名称');
      return;
    }
    if (name.characters.length > 30) {
      showContactsToast(context, '群聊名称不能超过 30 个字符');
      return;
    }
    if (_description.text.characters.length > 500) {
      showContactsToast(context, '群聊介绍不能超过 500 个字符');
      return;
    }
    setState(() => _submitting = true);
    final result = await _service.createGroup(
      name: name,
      description: _description.text,
      members: _selected,
    );
    if (!mounted) return;
    if (!result.isOk || result.data == null) {
      setState(() => _submitting = false);
      showContactsToast(context, result.message);
      return;
    }

    final group = result.data!;
    // 头像必须等群建好再传：拿到 groupId 才知道挂到哪个群上。
    if (_avatarPath != null && group.id > 0) {
      final upload = await _service.uploadGroupAvatar(group.id, _avatarPath!);
      if (!mounted) return;
      if (!upload.isOk) {
        setState(() => _submitting = false);
        showContactsToast(context, '群聊已创建，但头像上传失败：${upload.message}');
        Navigator.of(context).pop(group);
        return;
      }
    }
    if (!mounted) return;
    setState(() => _submitting = false);
    showContactsToast(context, '群聊创建成功');
    Navigator.of(context).pop(group);
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppTheme.background,
      appBar: AppBar(title: const Text('创建群聊')),
      body: _loading
          ? const Center(
              child: SizedBox(
                width: 22,
                height: 22,
                child: CircularProgressIndicator(strokeWidth: 2.2),
              ),
            )
          : ListView(
              padding: const EdgeInsets.fromLTRB(12, 12, 12, 20),
              children: [
                _avatarCard(),
                const SizedBox(height: 10),
                _infoCard(),
                const SizedBox(height: 10),
                _inviteCard(),
              ],
            ),
      bottomNavigationBar: _footer(),
    );
  }

  // ── 群头像 ──────────────────────────────────────────────────────────

  Widget _avatarCard() {
    final letterSource = _name.text.trim().isEmpty ? '群' : _name.text.trim();
    return _Card(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const _CardTitle('群头像'),
          const SizedBox(height: 14),
          Center(
            child: GestureDetector(
              onTap: _submitting ? null : _pickAvatar,
              behavior: HitTestBehavior.opaque,
              child: Stack(
                clipBehavior: Clip.none,
                children: [
                  Container(
                    width: 88,
                    height: 88,
                    decoration: const BoxDecoration(
                      color: Color(0xFFEFF5FF),
                      shape: BoxShape.circle,
                    ),
                    clipBehavior: Clip.antiAlias,
                    alignment: Alignment.center,
                    child: _avatarPath != null
                        ? Image.file(
                            File(_avatarPath!),
                            width: 88,
                            height: 88,
                            fit: BoxFit.cover,
                          )
                        : Text(
                            letterSource.characters.first.toUpperCase(),
                            style: const TextStyle(
                              fontSize: 34,
                              fontWeight: FontWeight.w600,
                              color: AppTheme.primary,
                            ),
                          ),
                  ),
                  Positioned(
                    right: -2,
                    bottom: -2,
                    child: Container(
                      width: 28,
                      height: 28,
                      decoration: BoxDecoration(
                        color: AppTheme.primary,
                        shape: BoxShape.circle,
                        border: Border.all(color: Colors.white, width: 2.5),
                      ),
                      child: const Icon(
                        Icons.photo_camera_outlined,
                        size: 14,
                        color: Colors.white,
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ),
          const SizedBox(height: 12),
          const Text(
            '点击上传，支持 JPG / PNG / WEBP；创建后可在「群设置」里更换',
            textAlign: TextAlign.center,
            style: TextStyle(
              fontSize: 11.5,
              height: 1.5,
              color: Color(0xFFA6B2C6),
            ),
          ),
        ],
      ),
    );
  }

  // ── 群资料 ──────────────────────────────────────────────────────────

  Widget _infoCard() {
    return _Card(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const _CardTitle('群资料'),
          const SizedBox(height: 14),
          const _FieldLabel('群聊名称'),
          TextField(
            controller: _name,
            maxLength: 30,
            enabled: !_submitting,
            style: const TextStyle(fontSize: 14),
            // 首字母头像跟随群名变化，和 Web 端一致。
            onChanged: (_) => setState(() {}),
            decoration: const InputDecoration(
              hintText: '输入群聊名称',
              counterText: '',
            ),
          ),
          const SizedBox(height: 14),
          const _FieldLabel('群聊介绍（可选）'),
          TextField(
            controller: _description,
            maxLength: 500,
            maxLines: 4,
            enabled: !_submitting,
            style: const TextStyle(fontSize: 13.5, height: 1.6),
            onChanged: (_) => setState(() {}),
            decoration: const InputDecoration(
              hintText: '介绍一下这个群是做什么的',
              counterText: '',
              alignLabelWithHint: true,
            ),
          ),
          Align(
            alignment: Alignment.centerRight,
            child: Text(
              '${_description.text.characters.length}/500',
              style: const TextStyle(fontSize: 11, color: Color(0xFFB4BFD2)),
            ),
          ),
        ],
      ),
    );
  }

  // ── 邀请好友 ────────────────────────────────────────────────────────

  Widget _inviteCard() {
    final friends = _pagedFriends;
    final total = _filteredFriends.length;
    return _Card(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              const _CardTitle('邀请好友入群'),
              const SizedBox(width: 8),
              if (_selected.isNotEmpty) ContactsTag('已选 ${_selected.length}'),
              const Spacer(),
              Text(
                '共 $total 位',
                style: const TextStyle(
                  fontSize: 11.5,
                  color: Color(0xFF9AA8BF),
                ),
              ),
            ],
          ),
          const SizedBox(height: 12),
          ContactsSearchField(
            controller: _search,
            hintText: '搜索好友',
            onChanged: (value) => setState(() {
              _query = value;
              _page = 1;
            }),
          ),
          const SizedBox(height: 12),
          if (_error != null)
            ContactsErrorBox(message: _error!, onRetry: _loadFriends)
          else if (_friends.isEmpty)
            const _EmptyBox(icon: Icons.people_outline, text: '还没有好友可以邀请')
          else if (friends.isEmpty)
            const _EmptyBox(icon: Icons.search_off, text: '没有匹配的好友')
          else ...[
            GridView.builder(
              shrinkWrap: true,
              padding: EdgeInsets.zero,
              physics: const NeverScrollableScrollPhysics(),
              itemCount: friends.length,
              gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
                crossAxisCount: 2,
                mainAxisSpacing: 8,
                crossAxisSpacing: 8,
                mainAxisExtent: 66,
              ),
              itemBuilder: (context, index) {
                final friend = friends[index];
                return _InviteeCard(
                  friend: friend,
                  selected: _selected.contains(friend.username),
                  onTap: () => _toggle(friend.username),
                );
              },
            ),
            if (_pageCount > 1) ...[const SizedBox(height: 10), _pager()],
          ],
          if (_selected.isNotEmpty) ...[
            const SizedBox(height: 12),
            _selectedStrip(),
          ],
        ],
      ),
    );
  }

  Widget _pager() {
    final canPrev = _page > 1;
    final canNext = _page < _pageCount;
    return Row(
      mainAxisAlignment: MainAxisAlignment.center,
      children: [
        _pagerButton(
          icon: Icons.chevron_left,
          enabled: canPrev,
          onTap: () => setState(() => _page -= 1),
        ),
        Padding(
          padding: const EdgeInsets.symmetric(horizontal: 10),
          child: Text(
            '$_page / $_pageCount',
            style: const TextStyle(fontSize: 12.5, color: Color(0xFF6B7A99)),
          ),
        ),
        _pagerButton(
          icon: Icons.chevron_right,
          enabled: canNext,
          onTap: () => setState(() => _page += 1),
        ),
      ],
    );
  }

  Widget _pagerButton({
    required IconData icon,
    required bool enabled,
    required VoidCallback onTap,
  }) {
    return GestureDetector(
      onTap: enabled ? onTap : null,
      behavior: HitTestBehavior.opaque,
      child: Container(
        width: 30,
        height: 30,
        decoration: BoxDecoration(
          color: enabled ? const Color(0xFFEFF5FF) : const Color(0xFFF4F6FA),
          borderRadius: BorderRadius.circular(9),
        ),
        child: Icon(
          icon,
          size: 18,
          color: enabled ? AppTheme.primary : const Color(0xFFC2CCDE),
        ),
      ),
    );
  }

  /// 已选成员的横向头像条：翻页后仍能看到自己选过谁，点一下取消。
  Widget _selectedStrip() {
    return SizedBox(
      height: 58,
      child: ListView.separated(
        scrollDirection: Axis.horizontal,
        itemCount: _selected.length,
        separatorBuilder: (_, _) => const SizedBox(width: 10),
        itemBuilder: (context, index) {
          final username = _selected[index];
          final friend = _friendOf(username);
          return GestureDetector(
            onTap: () => _toggle(username),
            behavior: HitTestBehavior.opaque,
            child: SizedBox(
              width: 44,
              child: Column(
                children: [
                  Stack(
                    clipBehavior: Clip.none,
                    children: [
                      EimAvatar(
                        name: friend?.displayName ?? username,
                        avatar: friend?.avatar,
                        size: 40,
                      ),
                      Positioned(
                        right: -2,
                        top: -2,
                        child: Container(
                          width: 15,
                          height: 15,
                          decoration: const BoxDecoration(
                            color: Color(0xFFF5334B),
                            shape: BoxShape.circle,
                          ),
                          child: const Icon(
                            Icons.close,
                            size: 10,
                            color: Colors.white,
                          ),
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 3),
                  Text(
                    friend?.displayName ?? username,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(
                      fontSize: 10,
                      color: Color(0xFF9AA8BF),
                    ),
                  ),
                ],
              ),
            ),
          );
        },
      ),
    );
  }

  ContactUser? _friendOf(String username) {
    for (final friend in _friends) {
      if (friend.username == username) return friend;
    }
    return null;
  }

  // ── 底部操作栏 ──────────────────────────────────────────────────────

  Widget _footer() {
    return Container(
      decoration: const BoxDecoration(
        color: Colors.white,
        border: Border(top: BorderSide(color: Color(0xFFE9EDF3), width: 0.5)),
      ),
      child: SafeArea(
        top: false,
        child: Padding(
          padding: const EdgeInsets.fromLTRB(14, 10, 14, 10),
          child: Row(
            children: [
              Expanded(
                flex: 2,
                child: SizedBox(
                  height: 44,
                  child: OutlinedButton(
                    onPressed: _submitting
                        ? null
                        : () => Navigator.of(context).pop(),
                    style: OutlinedButton.styleFrom(
                      side: const BorderSide(color: Color(0xFFDCE3EE)),
                      foregroundColor: const Color(0xFF6B7A99),
                      shape: RoundedRectangleBorder(
                        borderRadius: BorderRadius.circular(10),
                      ),
                    ),
                    child: const Text(
                      '取消',
                      style: TextStyle(
                        fontSize: 14,
                        fontWeight: FontWeight.w500,
                      ),
                    ),
                  ),
                ),
              ),
              const SizedBox(width: 10),
              Expanded(
                flex: 3,
                child: SizedBox(
                  height: 44,
                  child: ElevatedButton(
                    onPressed: _submitting ? null : _submit,
                    style: ElevatedButton.styleFrom(
                      backgroundColor: AppTheme.primary,
                      disabledBackgroundColor: const Color(0xFFBFD2FF),
                      elevation: 0,
                      shape: RoundedRectangleBorder(
                        borderRadius: BorderRadius.circular(10),
                      ),
                    ),
                    child: _submitting
                        ? const SizedBox(
                            width: 16,
                            height: 16,
                            child: CircularProgressIndicator(
                              strokeWidth: 2,
                              color: Colors.white,
                            ),
                          )
                        : const Text(
                            '创建群聊',
                            style: TextStyle(
                              fontSize: 14.5,
                              fontWeight: FontWeight.w600,
                            ),
                          ),
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

// ── 通用小件 ──────────────────────────────────────────────────────────

class _Card extends StatelessWidget {
  const _Card({required this.child});

  final Widget child;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.fromLTRB(16, 14, 16, 16),
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(16),
        border: Border.all(color: const Color(0xFFE9EDF3)),
      ),
      child: child,
    );
  }
}

class _CardTitle extends StatelessWidget {
  const _CardTitle(this.text);

  final String text;

  @override
  Widget build(BuildContext context) {
    return Text(
      text,
      style: const TextStyle(
        fontSize: 13.5,
        fontWeight: FontWeight.w600,
        color: AppTheme.textPrimary,
      ),
    );
  }
}

class _FieldLabel extends StatelessWidget {
  const _FieldLabel(this.text);

  final String text;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 6),
      child: Text(
        text,
        style: const TextStyle(
          fontSize: 12.5,
          fontWeight: FontWeight.w500,
          color: Color(0xFF4A5A78),
        ),
      ),
    );
  }
}

class _EmptyBox extends StatelessWidget {
  const _EmptyBox({required this.icon, required this.text});

  final IconData icon;
  final String text;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 26),
      child: Column(
        children: [
          Icon(icon, size: 40, color: AppTheme.divider),
          const SizedBox(height: 10),
          Text(
            text,
            style: const TextStyle(fontSize: 12.5, color: Color(0xFFA6B2C6)),
          ),
        ],
      ),
    );
  }
}

/// 成员卡片：头像 + 昵称 + 在线状态，右侧勾选圈，对标 Web 的
/// `cag-entity-card.selectable`。
class _InviteeCard extends StatelessWidget {
  const _InviteeCard({
    required this.friend,
    required this.selected,
    required this.onTap,
  });

  final ContactUser friend;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return GestureDetector(
      onTap: onTap,
      behavior: HitTestBehavior.opaque,
      child: AnimatedContainer(
        duration: const Duration(milliseconds: 120),
        padding: const EdgeInsets.fromLTRB(10, 9, 8, 9),
        decoration: BoxDecoration(
          color: selected ? const Color(0xFFF2F7FF) : const Color(0xFFF8FAFD),
          borderRadius: BorderRadius.circular(12),
          border: Border.all(
            color: selected ? AppTheme.primary : const Color(0xFFEDF1F7),
            width: selected ? 1.2 : 1,
          ),
        ),
        child: Row(
          children: [
            EimAvatar(
              name: friend.displayName,
              avatar: friend.avatar,
              size: 36,
              online: friend.online,
            ),
            const SizedBox(width: 9),
            Expanded(
              child: Column(
                mainAxisAlignment: MainAxisAlignment.center,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    friend.displayName,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(
                      fontSize: 13,
                      fontWeight: FontWeight.w500,
                      color: AppTheme.textPrimary,
                    ),
                  ),
                  const SizedBox(height: 2),
                  Text(
                    friend.online ? '在线' : '离线',
                    style: TextStyle(
                      fontSize: 10.5,
                      color: friend.online
                          ? const Color(0xFF22C55E)
                          : const Color(0xFFA6B2C6),
                    ),
                  ),
                ],
              ),
            ),
            const SizedBox(width: 4),
            Container(
              width: 18,
              height: 18,
              decoration: BoxDecoration(
                color: selected ? AppTheme.primary : Colors.white,
                borderRadius: BorderRadius.circular(6),
                border: Border.all(
                  color: selected ? AppTheme.primary : const Color(0xFFC2CCDE),
                  width: 1.3,
                ),
              ),
              child: selected
                  ? const Icon(Icons.check, size: 12, color: Colors.white)
                  : null,
            ),
          ],
        ),
      ),
    );
  }
}
