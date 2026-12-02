import 'package:material_ui/material_ui.dart';

import '../../data/models/expand_models.dart';
import '../../data/services/profile_service.dart';
import '../../theme/app_theme.dart';
import '../../widgets/eim_avatar.dart';
import '../contacts/user_profile_page.dart';
import '../contacts/widgets/contacts_common.dart';
import 'expand_match_controller.dart';

/// 扩列：真实身份 3 分钟限时匹配。
///
/// 与 Web 端功能对齐：随机 / 按地区匹配、排队位置、昵称头像展示、
/// 3 分钟倒计时、结束后查看资料与申请加好友、本地临时历史记录。
///
/// App 端刻意保持简单：不做流程介绍和装饰动画，只保留必要状态与操作。
class ExpandMatchPage extends StatefulWidget {
  const ExpandMatchPage({super.key});

  @override
  State<ExpandMatchPage> createState() => _ExpandMatchPageState();
}

class _ExpandMatchPageState extends State<ExpandMatchPage> {
  late final ExpandMatchController _controller;
  final ProfileService _profileService = ProfileService();
  final TextEditingController _input = TextEditingController();

  bool _regionMode = false;
  String? _expectRegion;
  bool _overseas = false;
  bool _leaving = false;

  static const List<String> _provinces = <String>[
    '北京',
    '天津',
    '河北',
    '山西',
    '内蒙古',
    '辽宁',
    '吉林',
    '黑龙江',
    '上海',
    '江苏',
    '浙江',
    '安徽',
    '福建',
    '江西',
    '山东',
    '河南',
    '湖北',
    '湖南',
    '广东',
    '广西',
    '海南',
    '重庆',
    '四川',
    '贵州',
    '云南',
    '西藏',
    '陕西',
    '甘肃',
    '青海',
    '宁夏',
    '新疆',
    '中国台湾',
    '中国香港',
    '中国澳门',
  ];

  @override
  void initState() {
    super.initState();
    _controller = ExpandMatchController(onToast: _toast);
    _controller.addListener(_onControllerChanged);
    _loadMyRegion();
  }

  @override
  void dispose() {
    _controller.removeListener(_onControllerChanged);
    // dispose 内部会关闭 WebSocket、取消定时器并清空历史记录，
    // 满足「临时保存、离开页面即清除」。
    _controller.dispose();
    _input.dispose();
    super.dispose();
  }

  void _onControllerChanged() {
    if (!mounted) return;
    setState(() {});
  }

  void _toast(String message) {
    if (!mounted) return;
    showContactsToast(context, message);
  }

  Future<void> _loadMyRegion() async {
    final result = await _profileService.getMyProfile();
    if (!mounted || !result.isOk) return;
    final region = result.data?.ipRegion ?? '';
    if (region.isNotEmpty && !_provinces.contains(region)) {
      setState(() {
        _overseas = true;
        _regionMode = false;
        _expectRegion = null;
      });
    }
  }

  void _startMatch() {
    if (_regionMode && (_expectRegion == null || _expectRegion!.isEmpty)) {
      _toast('请选择想匹配的地区');
      return;
    }
    _controller.start(expectRegion: _regionMode ? _expectRegion : null);
  }

  Future<void> _confirmLeave(ExpandPhase phase) async {
    if (_leaving) return;
    _leaving = true;
    final searching = phase == ExpandPhase.searching;
    final ok = await showContactsConfirm(
      context,
      title: searching ? '取消匹配' : '结束聊天',
      content: searching ? '离开后将从匹配队列中移除，确定离开吗？' : '离开后本次聊天会立即结束，对方会收到提示。',
      confirmText: '确定离开',
      danger: true,
    );
    _leaving = false;
    if (ok == true && mounted) Navigator.of(context).pop();
  }

  @override
  Widget build(BuildContext context) {
    final phase = _controller.phase;
    return PopScope(
      canPop: phase == ExpandPhase.idle || phase == ExpandPhase.ended,
      onPopInvokedWithResult: (didPop, _) {
        if (didPop) return;
        _confirmLeave(phase);
      },
      child: Scaffold(
        backgroundColor: AppTheme.background,
        appBar: AppBar(
          title: const Text('扩列'),
          actions: [
            if (phase == ExpandPhase.idle || phase == ExpandPhase.ended)
              IconButton(
                tooltip: '历史匹配用户',
                onPressed: _openHistorySheet,
                icon: const Icon(Icons.history_rounded, size: 21),
              ),
            const SizedBox(width: 4),
          ],
        ),
        body: switch (phase) {
          ExpandPhase.idle => _buildIdle(),
          ExpandPhase.searching => _buildSearching(),
          ExpandPhase.chatting => _buildChat(),
          ExpandPhase.ended => _buildEnded(),
        },
      ),
    );
  }

  // ── 空闲：匹配设置 + 历史 ──────────────────────────────────────────

  Widget _buildIdle() {
    return ListView(
      padding: const EdgeInsets.fromLTRB(14, 12, 14, 24),
      children: [
        _card(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const Text(
                '匹配方式',
                style: TextStyle(
                  fontSize: 13,
                  fontWeight: FontWeight.w600,
                  color: AppTheme.textPrimary,
                ),
              ),
              const SizedBox(height: 10),
              Row(
                children: [
                  Expanded(
                    child: _modeTile(
                      label: '随机匹配',
                      icon: Icons.shuffle_rounded,
                      selected: !_regionMode,
                      onTap: () => setState(() {
                        _regionMode = false;
                        _expectRegion = null;
                      }),
                    ),
                  ),
                  const SizedBox(width: 10),
                  Expanded(
                    child: _modeTile(
                      label: '按地区',
                      icon: Icons.location_on_outlined,
                      selected: _regionMode,
                      onTap: _overseas
                          ? null
                          : () => setState(() => _regionMode = true),
                    ),
                  ),
                ],
              ),
              if (_overseas) ...[
                const SizedBox(height: 12),
                _hintBox('检测到海外 IP，当前仅支持随机匹配'),
              ] else if (_regionMode) ...[
                const SizedBox(height: 12),
                _regionPicker(),
              ],
              const SizedBox(height: 18),
              SizedBox(
                width: double.infinity,
                child: ElevatedButton(
                  onPressed:
                      _regionMode &&
                          (_expectRegion == null || _expectRegion!.isEmpty)
                      ? null
                      : _startMatch,
                  child: const Text('开始扩列'),
                ),
              ),
            ],
          ),
        ),
        const SizedBox(height: 14),
        _historyCard(),
      ],
    );
  }

  Widget _modeTile({
    required String label,
    required IconData icon,
    required bool selected,
    required VoidCallback? onTap,
  }) {
    final disabled = onTap == null;
    final color = selected
        ? AppTheme.primary
        : (disabled ? AppTheme.divider : AppTheme.textSecondary);
    return InkWell(
      onTap: onTap,
      borderRadius: BorderRadius.circular(12),
      child: Container(
        padding: const EdgeInsets.symmetric(vertical: 14),
        decoration: BoxDecoration(
          color: selected
              ? AppTheme.primary.withValues(alpha: 0.08)
              : AppTheme.background,
          borderRadius: BorderRadius.circular(12),
          border: Border.all(
            color: selected ? AppTheme.primary : AppTheme.divider,
            width: selected ? 1.2 : 1,
          ),
        ),
        child: Column(
          children: [
            Icon(icon, size: 20, color: color),
            const SizedBox(height: 6),
            Text(
              label,
              style: TextStyle(
                fontSize: 13,
                fontWeight: selected ? FontWeight.w600 : FontWeight.w500,
                color: color,
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _regionPicker() {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 12),
      decoration: BoxDecoration(
        color: AppTheme.background,
        borderRadius: BorderRadius.circular(10),
        border: Border.all(color: AppTheme.divider),
      ),
      child: DropdownButtonHideUnderline(
        child: DropdownButton<String>(
          value: _expectRegion,
          isExpanded: true,
          hint: const Text(
            '选择想匹配的地区',
            style: TextStyle(fontSize: 13.5, color: AppTheme.textSecondary),
          ),
          icon: const Icon(
            Icons.keyboard_arrow_down_rounded,
            color: AppTheme.textSecondary,
          ),
          items: _provinces
              .map(
                (province) => DropdownMenuItem<String>(
                  value: province,
                  child: Text(
                    province,
                    style: const TextStyle(
                      fontSize: 13.5,
                      color: AppTheme.textPrimary,
                    ),
                  ),
                ),
              )
              .toList(),
          onChanged: (value) => setState(() => _expectRegion = value),
        ),
      ),
    );
  }

  Widget _historyCard() {
    final history = _controller.history;
    return _card(
      padding: EdgeInsets.zero,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 10, 10, 6),
            child: Row(
              children: [
                const Expanded(
                  child: Text(
                    '历史匹配用户',
                    style: TextStyle(
                      fontSize: 13,
                      fontWeight: FontWeight.w600,
                      color: AppTheme.textPrimary,
                    ),
                  ),
                ),
                if (history.isNotEmpty)
                  TextButton(
                    onPressed: _controller.clearHistory,
                    child: const Text(
                      '清空',
                      style: TextStyle(
                        fontSize: 12,
                        color: AppTheme.textSecondary,
                      ),
                    ),
                  ),
              ],
            ),
          ),
          if (history.isEmpty)
            const Padding(
              padding: EdgeInsets.fromLTRB(16, 10, 16, 22),
              child: Row(
                children: [
                  Icon(
                    Icons.history_rounded,
                    size: 22,
                    color: Color(0xFFC2CCDE),
                  ),
                  SizedBox(width: 10),
                  Text(
                    '还没有匹配记录',
                    style: TextStyle(
                      fontSize: 12.5,
                      color: AppTheme.textSecondary,
                    ),
                  ),
                ],
              ),
            )
          else
            ListView.separated(
              shrinkWrap: true,
              physics: const NeverScrollableScrollPhysics(),
              padding: const EdgeInsets.only(bottom: 6),
              itemCount: history.length,
              separatorBuilder: (_, _) => const Divider(
                height: 0.5,
                indent: 64,
                color: Color(0xFFF1F4F9),
              ),
              itemBuilder: (context, index) => _historyTile(history[index]),
            ),
        ],
      ),
    );
  }

  Widget _historyTile(ExpandHistoryEntry entry) {
    return InkWell(
      onTap: () => _openProfile(entry.partner),
      child: Padding(
        padding: const EdgeInsets.fromLTRB(16, 10, 12, 10),
        child: Row(
          children: [
            EimAvatar(name: entry.displayName, avatar: entry.avatar, size: 38),
            const SizedBox(width: 10),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    entry.displayName,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(
                      fontSize: 14,
                      fontWeight: FontWeight.w500,
                      color: AppTheme.textPrimary,
                    ),
                  ),
                  const SizedBox(height: 2),
                  Text(
                    '${entry.region.isEmpty ? '未知属地' : entry.region} · ${_formatClock(entry.matchedAt)}',
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(
                      fontSize: 11.5,
                      color: AppTheme.textSecondary,
                    ),
                  ),
                ],
              ),
            ),
            const Icon(Icons.chevron_right, size: 18, color: Color(0xFFC2CCDE)),
          ],
        ),
      ),
    );
  }

  void _openHistorySheet() {
    final history = _controller.history;
    if (history.isEmpty) {
      _toast('还没有匹配记录');
      return;
    }
    showModalBottomSheet<void>(
      context: context,
      backgroundColor: Colors.white,
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(18)),
      ),
      builder: (sheetContext) {
        return SafeArea(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              Padding(
                padding: const EdgeInsets.fromLTRB(16, 12, 10, 4),
                child: Row(
                  children: [
                    const Expanded(
                      child: Text(
                        '历史匹配用户',
                        style: TextStyle(
                          fontSize: 14.5,
                          fontWeight: FontWeight.w600,
                          color: AppTheme.textPrimary,
                        ),
                      ),
                    ),
                    TextButton(
                      onPressed: () {
                        _controller.clearHistory();
                        Navigator.of(sheetContext).pop();
                      },
                      child: const Text(
                        '清空',
                        style: TextStyle(
                          fontSize: 12,
                          color: AppTheme.textSecondary,
                        ),
                      ),
                    ),
                  ],
                ),
              ),
              Flexible(
                child: ListView.separated(
                  shrinkWrap: true,
                  padding: const EdgeInsets.only(bottom: 8),
                  itemCount: history.length,
                  separatorBuilder: (_, _) => const Divider(
                    height: 0.5,
                    indent: 66,
                    color: Color(0xFFF1F4F9),
                  ),
                  itemBuilder: (context, index) {
                    final entry = history[index];
                    return ListTile(
                      leading: EimAvatar(
                        name: entry.displayName,
                        avatar: entry.avatar,
                        size: 38,
                      ),
                      title: Text(
                        entry.displayName,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(
                          fontSize: 14,
                          fontWeight: FontWeight.w500,
                          color: AppTheme.textPrimary,
                        ),
                      ),
                      subtitle: Text(
                        '${entry.region.isEmpty ? '未知属地' : entry.region} · ${_formatClock(entry.matchedAt)}',
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(
                          fontSize: 11.5,
                          color: AppTheme.textSecondary,
                        ),
                      ),
                      trailing: const Icon(
                        Icons.chevron_right,
                        size: 18,
                        color: Color(0xFFC2CCDE),
                      ),
                      onTap: () {
                        Navigator.of(sheetContext).pop();
                        _openProfile(entry.partner);
                      },
                    );
                  },
                ),
              ),
            ],
          ),
        );
      },
    );
  }

  // ── 搜索中 ────────────────────────────────────────────────────────

  Widget _buildSearching() {
    return Center(
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 28),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            const SizedBox(
              width: 30,
              height: 30,
              child: CircularProgressIndicator(strokeWidth: 2.4),
            ),
            const SizedBox(height: 18),
            const Text(
              '正在寻找新朋友',
              style: TextStyle(
                fontSize: 15.5,
                fontWeight: FontWeight.w600,
                color: AppTheme.textPrimary,
              ),
            ),
            const SizedBox(height: 8),
            ValueListenableBuilder<int>(
              valueListenable: _controller.waitSeconds,
              builder: (context, seconds, _) {
                return ValueListenableBuilder<int>(
                  valueListenable: _controller.queueAhead,
                  builder: (context, ahead, _) {
                    final prefix = ahead >= 0 ? '前方还有 $ahead 人' : '已进入匹配池';
                    return Text(
                      '$prefix · 已等待 ${_formatWait(seconds)}',
                      textAlign: TextAlign.center,
                      style: const TextStyle(
                        fontSize: 12.5,
                        color: AppTheme.textSecondary,
                      ),
                    );
                  },
                );
              },
            ),
            const SizedBox(height: 24),
            OutlinedButton(
              onPressed: _controller.cancel,
              child: const Text('取消匹配'),
            ),
          ],
        ),
      ),
    );
  }

  // ── 聊天中 ────────────────────────────────────────────────────────

  Widget _buildChat() {
    final partner = _controller.partner;
    final messages = _controller.messages;
    return Column(
      children: [
        Container(
          color: Colors.white,
          padding: const EdgeInsets.fromLTRB(14, 10, 10, 10),
          child: Row(
            children: [
              EimAvatar(
                name: partner?.displayName ?? '对方',
                avatar: partner?.avatar,
                size: 40,
              ),
              const SizedBox(width: 10),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      partner?.displayName ?? '对方',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        fontSize: 14.5,
                        fontWeight: FontWeight.w600,
                        color: AppTheme.textPrimary,
                      ),
                    ),
                    const SizedBox(height: 2),
                    Text(
                      (partner?.region.isNotEmpty ?? false)
                          ? '来自 ${partner!.region}'
                          : '属地未知',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        fontSize: 11.5,
                        color: AppTheme.textSecondary,
                      ),
                    ),
                  ],
                ),
              ),
              ValueListenableBuilder<int>(
                valueListenable: _controller.timeLeft,
                builder: (context, left, _) {
                  final urgent = left <= 30;
                  return Container(
                    padding: const EdgeInsets.symmetric(
                      horizontal: 9,
                      vertical: 5,
                    ),
                    decoration: BoxDecoration(
                      color: urgent
                          ? const Color(0xFFFFF1EF)
                          : AppTheme.background,
                      borderRadius: BorderRadius.circular(999),
                    ),
                    child: Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Icon(
                          Icons.timer_outlined,
                          size: 13,
                          color: urgent
                              ? const Color(0xFFD64533)
                              : AppTheme.primary,
                        ),
                        const SizedBox(width: 4),
                        Text(
                          _formatDuration(left),
                          style: TextStyle(
                            fontSize: 12.5,
                            fontWeight: FontWeight.w600,
                            color: urgent
                                ? const Color(0xFFD64533)
                                : AppTheme.primary,
                          ),
                        ),
                      ],
                    ),
                  );
                },
              ),
              const SizedBox(width: 4),
              TextButton(
                onPressed: _controller.endChat,
                child: const Text(
                  '结束',
                  style: TextStyle(fontSize: 13, color: Color(0xFFD64533)),
                ),
              ),
            ],
          ),
        ),
        Expanded(
          child: ListView.builder(
            reverse: true,
            padding: const EdgeInsets.fromLTRB(14, 12, 14, 12),
            itemCount: messages.length,
            itemBuilder: (context, index) {
              final message = messages[messages.length - 1 - index];
              return _messageBubble(message, partner);
            },
          ),
        ),
        _composer(),
      ],
    );
  }

  Widget _messageBubble(ExpandChatMessage message, ExpandPartner? partner) {
    if (message.system) {
      return Center(
        child: Container(
          margin: const EdgeInsets.symmetric(vertical: 6),
          padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 6),
          decoration: BoxDecoration(
            color: const Color(0xFFEFF4FF),
            borderRadius: BorderRadius.circular(999),
          ),
          child: Text(
            message.text,
            textAlign: TextAlign.center,
            style: const TextStyle(fontSize: 11.5, color: AppTheme.primary),
          ),
        ),
      );
    }

    final mine = message.mine;
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 5),
      child: Row(
        mainAxisAlignment: mine
            ? MainAxisAlignment.end
            : MainAxisAlignment.start,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          if (!mine) ...[
            EimAvatar(
              name: partner?.displayName ?? '对方',
              avatar: partner?.avatar,
              size: 30,
            ),
            const SizedBox(width: 8),
          ],
          Flexible(
            child: Container(
              constraints: BoxConstraints(
                maxWidth: MediaQuery.sizeOf(context).width * 0.68,
              ),
              padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 9),
              decoration: BoxDecoration(
                color: mine ? AppTheme.primary : Colors.white,
                border: mine ? null : Border.all(color: AppTheme.divider),
                borderRadius: BorderRadius.only(
                  topLeft: const Radius.circular(12),
                  topRight: const Radius.circular(12),
                  bottomLeft: Radius.circular(mine ? 12 : 4),
                  bottomRight: Radius.circular(mine ? 4 : 12),
                ),
              ),
              child: Text(
                message.text,
                style: TextStyle(
                  fontSize: 14,
                  height: 1.5,
                  color: mine ? Colors.white : AppTheme.textPrimary,
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }

  Widget _composer() {
    return SafeArea(
      top: false,
      child: Container(
        decoration: const BoxDecoration(
          color: Colors.white,
          border: Border(top: BorderSide(color: AppTheme.divider)),
        ),
        padding: const EdgeInsets.fromLTRB(12, 8, 12, 8),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.end,
          children: [
            Expanded(
              child: TextField(
                controller: _input,
                minLines: 1,
                maxLines: 4,
                textInputAction: TextInputAction.send,
                onSubmitted: (_) => _send(),
                style: const TextStyle(fontSize: 14),
                decoration: InputDecoration(
                  hintText: '说点什么吧…',
                  hintStyle: const TextStyle(
                    fontSize: 13.5,
                    color: AppTheme.textSecondary,
                  ),
                  filled: true,
                  fillColor: AppTheme.background,
                  isDense: true,
                  contentPadding: const EdgeInsets.symmetric(
                    horizontal: 14,
                    vertical: 10,
                  ),
                  border: OutlineInputBorder(
                    borderRadius: BorderRadius.circular(10),
                    borderSide: BorderSide.none,
                  ),
                ),
              ),
            ),
            const SizedBox(width: 8),
            ElevatedButton(
              onPressed: _send,
              style: ElevatedButton.styleFrom(
                minimumSize: const Size(42, 42),
                fixedSize: const Size(42, 42),
                padding: EdgeInsets.zero,
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(10),
                ),
              ),
              child: const Icon(Icons.send_rounded, size: 18),
            ),
          ],
        ),
      ),
    );
  }

  void _send() {
    if (_controller.sendMessage(_input.text)) {
      _input.clear();
    }
  }

  // ── 已结束 ────────────────────────────────────────────────────────

  Widget _buildEnded() {
    final partner = _controller.partner;
    final username = partner?.username ?? '';
    final sending = _controller.isFriendSending(username);
    final sent = _controller.isFriendSent(username);

    return Center(
      child: SingleChildScrollView(
        padding: const EdgeInsets.all(24),
        child: _card(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              EimAvatar(
                name: partner?.displayName ?? '对方',
                avatar: partner?.avatar,
                size: 72,
              ),
              const SizedBox(height: 12),
              Text(
                partner?.displayName ?? '对方',
                style: const TextStyle(
                  fontSize: 17,
                  fontWeight: FontWeight.w600,
                  color: AppTheme.textPrimary,
                ),
              ),
              const SizedBox(height: 6),
              Text(
                _endReasonText(),
                textAlign: TextAlign.center,
                style: const TextStyle(
                  fontSize: 12.5,
                  height: 1.5,
                  color: AppTheme.textSecondary,
                ),
              ),
              if (partner != null) ...[
                const SizedBox(height: 4),
                Text(
                  partner.region.isEmpty
                      ? partner.username
                      : '${partner.username} · ${partner.region}',
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(
                    fontSize: 11.5,
                    color: AppTheme.textSecondary,
                  ),
                ),
              ],
              const SizedBox(height: 20),
              Row(
                children: [
                  Expanded(
                    child: OutlinedButton(
                      onPressed: partner == null
                          ? null
                          : () => _openProfile(partner),
                      child: const Text('查看资料'),
                    ),
                  ),
                  const SizedBox(width: 10),
                  Expanded(
                    child: ElevatedButton(
                      onPressed: partner == null || sending || sent
                          ? null
                          : () => _controller.addFriend(username),
                      child: Text(
                        sending
                            ? '发送中…'
                            : sent
                            ? '申请已发送'
                            : '加好友',
                      ),
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 6),
              TextButton(
                onPressed: _controller.reset,
                child: const Text('再匹配一次'),
              ),
            ],
          ),
        ),
      ),
    );
  }

  String _endReasonText() {
    switch (_controller.endReason) {
      case 'timeout':
        return '3 分钟聊天时间已到，聊得来就加个好友吧';
      case 'partner':
        return '对方结束了本次聊天';
      case 'closed':
        return '连接已断开，本次聊天结束';
      default:
        return '你结束了本次聊天';
    }
  }

  void _openProfile(ExpandPartner partner) {
    if (partner.username.isEmpty) return;
    Navigator.of(context).push(
      MaterialPageRoute(
        builder: (_) => UserProfilePage(
          username: partner.username,
          nickname: partner.displayName,
          avatar: partner.avatar,
        ),
      ),
    );
  }

  // ── 通用 ──────────────────────────────────────────────────────────

  Widget _card({
    required Widget child,
    EdgeInsetsGeometry padding = const EdgeInsets.all(16),
  }) {
    return Container(
      padding: padding,
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(16),
        border: Border.all(color: AppTheme.divider),
      ),
      child: child,
    );
  }

  Widget _hintBox(String text) {
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 9),
      decoration: BoxDecoration(
        color: const Color(0xFFFFF8F6),
        borderRadius: BorderRadius.circular(10),
        border: Border.all(color: const Color(0xFFFFD9CF)),
      ),
      child: Text(
        text,
        style: const TextStyle(fontSize: 12, color: Color(0xFFD64533)),
      ),
    );
  }

  String _formatDuration(int seconds) {
    final safe = seconds < 0 ? 0 : seconds;
    final minutes = safe ~/ 60;
    final remain = safe % 60;
    return '$minutes:${remain.toString().padLeft(2, '0')}';
  }

  String _formatWait(int seconds) {
    if (seconds < 60) return '$seconds 秒';
    return '${seconds ~/ 60} 分 ${seconds % 60} 秒';
  }

  String _formatClock(DateTime time) {
    final hour = time.hour.toString().padLeft(2, '0');
    final minute = time.minute.toString().padLeft(2, '0');
    return '$hour:$minute';
  }
}
