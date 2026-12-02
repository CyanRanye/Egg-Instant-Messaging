import 'dart:io';

import 'package:image_picker/image_picker.dart';
import 'package:material_ui/material_ui.dart';

import '../../data/models/contact_models.dart';
import '../../data/services/contacts_service.dart';
import '../../theme/app_theme.dart';
import '../../widgets/eim_avatar.dart';
import 'group_members_page.dart';
import 'widgets/contacts_common.dart';

/// 群设置：群头像、群介绍、群机器人「小悠」、退出/解散。
///
/// 后端当前只开放「群介绍」与「群头像」的修改，且都要求群主身份。
class GroupSettingsPage extends StatefulWidget {
  const GroupSettingsPage({super.key, required this.group});

  final GroupSummary group;

  @override
  State<GroupSettingsPage> createState() => _GroupSettingsPageState();
}

class _GroupSettingsPageState extends State<GroupSettingsPage> {
  final ContactsService _service = ContactsService();
  final TextEditingController _description = TextEditingController();

  GroupBotInfo? _bot;
  bool _loadingBot = true;
  bool _savingDesc = false;
  bool _uploadingAvatar = false;
  String? _avatarPath;
  bool _changed = false;

  @override
  void initState() {
    super.initState();
    _description.text = widget.group.description;
    _loadBot();
  }

  @override
  void dispose() {
    _description.dispose();
    super.dispose();
  }

  Future<void> _loadBot() async {
    setState(() => _loadingBot = true);
    final result = await _service.groupBotInfo(widget.group.id);
    if (!mounted) return;
    setState(() {
      _loadingBot = false;
      if (result.isOk) _bot = result.data;
    });
  }

  Future<void> _pickAvatar() async {
    if (!widget.group.isOwner || _uploadingAvatar) return;
    final picked = await ImagePicker().pickImage(
      source: ImageSource.gallery,
      maxWidth: 512,
      maxHeight: 512,
      imageQuality: 88,
    );
    if (picked == null || !mounted) return;
    setState(() => _uploadingAvatar = true);
    final result = await _service.uploadGroupAvatar(
      widget.group.id,
      picked.path,
    );
    if (!mounted) return;
    setState(() {
      _uploadingAvatar = false;
      if (result.isOk) {
        _avatarPath = picked.path;
        _changed = true;
      }
    });
    if (result.isOk) {
      showContactsToast(context, '群头像已更新');
    } else {
      showContactsToast(context, result.message);
    }
  }

  Future<void> _saveDescription() async {
    final text = _description.text.trim();
    if (text == widget.group.description.trim()) {
      showContactsToast(context, '没有需要保存的修改');
      return;
    }
    setState(() => _savingDesc = true);
    final result = await _service.updateGroupInfo(
      widget.group.id,
      description: text,
    );
    if (!mounted) return;
    setState(() => _savingDesc = false);
    if (result.isOk) {
      _changed = true;
      showContactsToast(context, '群介绍已更新');
    } else {
      showContactsToast(context, result.message);
    }
  }

  Future<void> _toggleBot(bool enable) async {
    final result = enable
        ? await _service.enableGroupBot(widget.group.id)
        : await _service.removeGroupBot(widget.group.id);
    if (!mounted) return;
    if (result.isOk) {
      showContactsToast(context, enable ? '小悠已开启' : '小悠已移除');
      await _loadBot();
    } else {
      showContactsToast(context, result.message);
    }
  }

  Future<void> _leave() async {
    final isOwner = widget.group.isOwner;
    final ok = await showContactsConfirm(
      context,
      title: isOwner ? '解散群聊' : '退出群聊',
      content: isOwner
          ? '解散后「${widget.group.name}」的成员关系与聊天记录都会被清除，且不可恢复。'
          : '退出后你将不再收到「${widget.group.name}」的消息。',
      confirmText: isOwner ? '解散' : '退出',
      danger: true,
    );
    if (!ok || !mounted) return;
    final result = await _service.leaveGroup(widget.group.id);
    if (!mounted) return;
    if (result.isOk) {
      showContactsToast(context, isOwner ? '群聊已解散' : '已退出群聊');
      Navigator.of(context).pop(true);
    } else {
      showContactsToast(context, result.message);
    }
  }

  @override
  Widget build(BuildContext context) {
    final group = widget.group;
    final bot = _bot;

    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (didPop, _) {
        if (didPop) return;
        Navigator.of(context).pop(_changed);
      },
      child: Scaffold(
        backgroundColor: AppTheme.background,
        appBar: AppBar(title: const Text('群设置')),
        body: ListView(
          children: [
            _avatarHeader(),
            const SizedBox(height: 10),
            _descriptionCard(),
            const SizedBox(height: 10),
            _botCard(bot),
            const SizedBox(height: 10),
            Container(
              color: Colors.white,
              child: Column(
                children: [
                  ContactsEntryTile(
                    icon: Icons.groups_outlined,
                    title: '查看群成员',
                    subtitle: '共 ${group.totalMembers} 人',
                    onTap: () => Navigator.of(context).push(
                      MaterialPageRoute(
                        builder: (_) => GroupMembersPage(
                          groupId: group.id,
                          groupName: group.name,
                          isOwner: group.isOwner,
                          memberCount: group.totalMembers,
                        ),
                      ),
                    ),
                  ),
                  const Divider(height: 1, indent: 62, color: AppTheme.divider),
                  ContactsEntryTile(
                    icon: Icons.info_outline,
                    title: '群主',
                    subtitle: '${group.ownerDisplayName}（${group.owner}）',
                    iconColor: const Color(0xFFF6A609),
                    showChevron: false,
                  ),
                ],
              ),
            ),
            const SizedBox(height: 22),
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 16),
              child: SizedBox(
                height: 44,
                child: ElevatedButton(
                  onPressed: _leave,
                  style: ElevatedButton.styleFrom(
                    backgroundColor: const Color(0xFFFFF3F3),
                    foregroundColor: const Color(0xFFE5484D),
                    elevation: 0,
                  ),
                  child: Text(group.isOwner ? '解散群聊' : '退出群聊'),
                ),
              ),
            ),
            const SizedBox(height: 28),
          ],
        ),
      ),
    );
  }

  Widget _avatarHeader() {
    final group = widget.group;
    return Container(
      color: Colors.white,
      padding: const EdgeInsets.fromLTRB(20, 18, 20, 18),
      child: Row(
        children: [
          GestureDetector(
            onTap: _pickAvatar,
            child: Stack(
              children: [
                if (_avatarPath != null)
                  ClipRRect(
                    borderRadius: BorderRadius.circular(12),
                    child: Image.file(
                      File(_avatarPath!),
                      width: 64,
                      height: 64,
                      fit: BoxFit.cover,
                    ),
                  )
                else
                  EimAvatar(
                    name: group.name,
                    avatar: group.avatar,
                    size: 64,
                    isGroup: true,
                  ),
                if (group.isOwner)
                  Positioned(
                    right: -2,
                    bottom: -2,
                    child: Container(
                      width: 22,
                      height: 22,
                      decoration: BoxDecoration(
                        color: AppTheme.primary,
                        shape: BoxShape.circle,
                        border: Border.all(color: Colors.white, width: 2),
                      ),
                      child: _uploadingAvatar
                          ? const Padding(
                              padding: EdgeInsets.all(4),
                              child: CircularProgressIndicator(
                                strokeWidth: 1.6,
                                color: Colors.white,
                              ),
                            )
                          : const Icon(
                              Icons.camera_alt,
                              size: 11,
                              color: Colors.white,
                            ),
                    ),
                  ),
              ],
            ),
          ),
          const SizedBox(width: 16),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Row(
                  children: [
                    Flexible(
                      child: Text(
                        group.name,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(
                          fontSize: 17,
                          fontWeight: FontWeight.w600,
                          color: AppTheme.textPrimary,
                        ),
                      ),
                    ),
                    if (group.isOwner) ...[
                      const SizedBox(width: 6),
                      const ContactsTag('群主', color: Color(0xFFF6A609)),
                    ],
                  ],
                ),
                const SizedBox(height: 4),
                Text(
                  '群号 ${group.id} · ${group.totalMembers} 人',
                  style: const TextStyle(
                    fontSize: 12.5,
                    color: AppTheme.textSecondary,
                  ),
                ),
                if (group.isOwner) ...[
                  const SizedBox(height: 4),
                  const Text(
                    '点击头像可更换群头像',
                    style: TextStyle(fontSize: 11, color: Color(0xFFB4BFD2)),
                  ),
                ],
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _descriptionCard() {
    return Container(
      color: Colors.white,
      padding: const EdgeInsets.fromLTRB(16, 14, 16, 14),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              const Text(
                '群介绍',
                style: TextStyle(
                  fontSize: 14,
                  fontWeight: FontWeight.w600,
                  color: AppTheme.textPrimary,
                ),
              ),
              const Spacer(),
              Text(
                '${_description.text.characters.length}/500',
                style: const TextStyle(fontSize: 11, color: Color(0xFFB4BFD2)),
              ),
            ],
          ),
          const SizedBox(height: 8),
          TextField(
            controller: _description,
            enabled: widget.group.isOwner,
            maxLines: 4,
            maxLength: 500,
            style: const TextStyle(fontSize: 13, height: 1.6),
            decoration: const InputDecoration(
              hintText: '介绍一下这个群，方便新成员了解',
              counterText: '',
            ),
            onChanged: (_) => setState(() {}),
          ),
          if (widget.group.isOwner) ...[
            const SizedBox(height: 10),
            SizedBox(
              width: double.infinity,
              height: 38,
              child: ElevatedButton(
                onPressed: _savingDesc ? null : _saveDescription,
                child: _savingDesc
                    ? const SizedBox(
                        width: 16,
                        height: 16,
                        child: CircularProgressIndicator(
                          strokeWidth: 2,
                          color: Colors.white,
                        ),
                      )
                    : const Text('保存群介绍'),
              ),
            ),
          ],
        ],
      ),
    );
  }

  Widget _botCard(GroupBotInfo? bot) {
    return Container(
      color: Colors.white,
      padding: const EdgeInsets.fromLTRB(16, 14, 16, 16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              const Icon(
                Icons.smart_toy_outlined,
                size: 18,
                color: AppTheme.primary,
              ),
              const SizedBox(width: 6),
              Text(
                bot?.roleName.isNotEmpty == true ? bot!.roleName : '小悠',
                style: const TextStyle(
                  fontSize: 14,
                  fontWeight: FontWeight.w600,
                  color: AppTheme.textPrimary,
                ),
              ),
              const Spacer(),
              if (_loadingBot)
                const SizedBox(
                  width: 14,
                  height: 14,
                  child: CircularProgressIndicator(strokeWidth: 2),
                )
              else if (widget.group.isOwner)
                Switch.adaptive(
                  value: bot?.enabled == true,
                  activeTrackColor: AppTheme.primary,
                  onChanged: (bot?.enabled == true || bot?.canEnable == true)
                      ? _toggleBot
                      : null,
                ),
            ],
          ),
          const SizedBox(height: 6),
          Text(
            _loadingBot ? '正在获取状态…' : (bot?.statusText ?? '暂无状态信息'),
            style: const TextStyle(
              fontSize: 12,
              height: 1.6,
              color: AppTheme.textSecondary,
            ),
          ),
          if (bot != null && bot.enabled && bot.cooldownSeconds > 0) ...[
            const SizedBox(height: 4),
            Text(
              '召唤冷却 ${bot.cooldownSeconds} 秒，需群成员达到 ${bot.minGroupMembers} 人',
              style: const TextStyle(fontSize: 11, color: Color(0xFFB4BFD2)),
            ),
          ],
        ],
      ),
    );
  }
}
