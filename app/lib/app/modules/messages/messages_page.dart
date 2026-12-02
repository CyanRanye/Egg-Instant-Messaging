import 'dart:async';

import 'package:get/get.dart';
import 'package:material_ui/material_ui.dart';

import '../../data/models/chat_models.dart';
import '../../data/services/chat_sound.dart';
import '../../data/services/conversation_store.dart';
import '../../data/services/dnd_service.dart';
import '../../data/services/voice_call_service.dart';
import '../../theme/app_theme.dart';
import '../../widgets/eim_avatar.dart';
import 'chat_page.dart';
import 'widgets/swipe_action.dart';

/// 消息首页：私聊 + 群聊会话聚合在一个列表里。
///
/// 交互对齐微信：
///  - 行左滑露出「置顶 / 删除」，一次只能开一行；
///  - 删除只是把会话从列表移走（聊天记录不动），新消息一到自动回到列表；
///  - 置顶、免打扰是纯本地状态，落 GetStorage，不走服务端。
///
/// 打开会话时**不新开页面**：列表与聊天窗口在同一个 Scaffold 内切换，
/// 这是整个 App 的硬性约束，避免弹窗层级堆叠。
class MessagesPage extends StatefulWidget {
  const MessagesPage({super.key, this.onChatStateChanged});

  /// 进入/退出聊天窗口时通知外层（主壳据此隐藏底部导航栏）。
  final ValueChanged<bool>? onChatStateChanged;

  @override
  State<MessagesPage> createState() => MessagesPageState();
}

class MessagesPageState extends State<MessagesPage> {
  final ConversationStore _store = ConversationStore.instance;
  final TextEditingController _search = TextEditingController();

  ChatTarget? _active;

  /// 当前展开操作的那一行（保证同时只开一行）。
  String? _openKey;

  bool _searching = false;
  String _keyword = '';
  bool _soundPanel = false;

  @override
  void initState() {
    super.initState();
    _store.loadLocal();
    ChatSoundService.instance.load();
    unawaited(_store.refresh());
    _store.addListener(_onStoreChanged);
  }

  @override
  void dispose() {
    _store.removeListener(_onStoreChanged);
    _search.dispose();
    super.dispose();
  }

  void _onStoreChanged() {
    if (mounted) setState(() {});
  }

  /// 供外部（全局横幅 / 通讯录「发消息」）打开一个会话。
  void openChat(ChatTarget target) {
    setState(() {
      _active = target;
      _openKey = null;
    });
    widget.onChatStateChanged?.call(true);
    unawaited(_store.markRead(target.key));
  }

  /// 关闭当前会话，返回列表。返回 true 表示确实关掉了一个会话。
  bool closeChat() {
    if (_active == null) return false;
    setState(() => _active = null);
    widget.onChatStateChanged?.call(false);
    unawaited(_store.refresh());
    return true;
  }

  bool get hasActiveChat => _active != null;

  @override
  Widget build(BuildContext context) {
    final active = _active;
    return Scaffold(
      backgroundColor: AppTheme.background,
      body: SafeArea(
        bottom: false,
        child: AnimatedSwitcher(
          duration: const Duration(milliseconds: 220),
          transitionBuilder: (child, animation) {
            final slide = Tween<Offset>(
              begin: const Offset(0.06, 0),
              end: Offset.zero,
            ).animate(CurvedAnimation(parent: animation, curve: Curves.easeOut));
            return FadeTransition(
              opacity: animation,
              child: SlideTransition(position: slide, child: child),
            );
          },
          child: active == null
              ? _listView(key: const ValueKey('list'))
              : ChatPage(
                  key: ValueKey('chat-${active.key}'),
                  target: active,
                  embedded: true,
                  onClose: closeChat,
                ),
        ),
      ),
    );
  }

  Widget _listView({required Key key}) {
    final items = _store.items;
    final filtered = _keyword.isEmpty
        ? items
        : items
              .where(
                (item) =>
                    item.title.toLowerCase().contains(_keyword) ||
                    item.preview.toLowerCase().contains(_keyword),
              )
              .toList();

    return Stack(
      key: key,
      children: [
        Column(
          children: [
            _header(items),
            if (_searching) _searchBar(),
            Expanded(
              child: RefreshIndicator(
                color: AppTheme.primary,
                onRefresh: _store.refresh,
                child: filtered.isEmpty
                    ? _emptyView()
                    : ListView.builder(
                        padding: const EdgeInsets.only(bottom: 12),
                        itemCount: filtered.length,
                        itemBuilder: (context, index) {
                          final item = filtered[index];
                          return _conversationTile(item, index > 0);
                        },
                      ),
              ),
            ),
          ],
        ),
        if (_soundPanel) _soundPanelView(),
      ],
    );
  }

  Widget _header(List<ConversationItem> items) {
    final unread = items.fold<int>(0, (sum, item) => sum + item.unread);
    return Container(
      color: Colors.white,
      padding: const EdgeInsets.fromLTRB(16, 6, 8, 8),
      child: Row(
        children: [
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                const Text(
                  '消息',
                  style: TextStyle(
                    fontSize: 20,
                    fontWeight: FontWeight.w700,
                    color: AppTheme.textPrimary,
                    height: 1.2,
                  ),
                ),
                const SizedBox(height: 1),
                Text(
                  unread > 0 ? '$unread 条未读' : '私聊与群聊会话',
                  style: const TextStyle(
                    fontSize: 11,
                    color: AppTheme.textSecondary,
                  ),
                ),
              ],
            ),
          ),
          if (unread > 0)
            GestureDetector(
              onTap: () => unawaited(_store.markAllRead()),
              child: Container(
                margin: const EdgeInsets.only(right: 4),
                padding: const EdgeInsets.symmetric(
                  horizontal: 10,
                  vertical: 6,
                ),
                decoration: BoxDecoration(
                  color: const Color(0xFFEFF4FF),
                  borderRadius: BorderRadius.circular(8),
                ),
                child: const Text(
                  '一键已读',
                  style: TextStyle(
                    fontSize: 11.5,
                    color: AppTheme.primary,
                    fontWeight: FontWeight.w500,
                  ),
                ),
              ),
            ),
          IconButton(
            tooltip: '搜索',
            onPressed: () => setState(() {
              _searching = !_searching;
              if (!_searching) {
                _search.clear();
                _keyword = '';
              }
            }),
            icon: Icon(
              _searching ? Icons.close : Icons.search,
              size: 20,
            ),
            color: AppTheme.textSecondary,
          ),
          Obx(() {
            final dnd = DndService.instance.enabledRx.value;
            return IconButton(
              tooltip: dnd ? '关闭勿扰模式' : '开启勿扰模式',
              onPressed: () => unawaited(() async {
                final next = await DndService.instance.toggle();
                await VoiceCallService.instance.onDndChanged(next);
              }()),
              icon: Icon(
                dnd ? Icons.dark_mode : Icons.dark_mode_outlined,
                size: 20,
              ),
              color: dnd ? AppTheme.primary : AppTheme.textSecondary,
            );
          }),
          IconButton(
            tooltip: '消息提示音',
            onPressed: () => setState(() => _soundPanel = !_soundPanel),
            icon: Icon(
              ChatSoundService.instance.enabled
                  ? Icons.volume_up_outlined
                  : Icons.volume_off_outlined,
              size: 20,
            ),
            color: _soundPanel ? AppTheme.primary : AppTheme.textSecondary,
          ),
        ],
      ),
    );
  }

  Widget _searchBar() {
    return Container(
      color: Colors.white,
      padding: const EdgeInsets.fromLTRB(12, 0, 12, 10),
      child: Container(
        height: 36,
        padding: const EdgeInsets.symmetric(horizontal: 10),
        decoration: BoxDecoration(
          color: const Color(0xFFF4F6FA),
          borderRadius: BorderRadius.circular(9),
        ),
        child: Row(
          children: [
            const Icon(Icons.search, size: 16, color: Color(0xFF98A6BF)),
            const SizedBox(width: 6),
            Expanded(
              child: TextField(
                controller: _search,
                autofocus: true,
                style: const TextStyle(fontSize: 13),
                decoration: const InputDecoration(
                  isDense: true,
                  border: InputBorder.none,
                  hintText: '搜索会话',
                  hintStyle: TextStyle(fontSize: 13, color: Color(0xFFAFB9CB)),
                  contentPadding: EdgeInsets.symmetric(vertical: 9),
                ),
                onChanged: (value) =>
                    setState(() => _keyword = value.trim().toLowerCase()),
              ),
            ),
          ],
        ),
      ),
    );
  }

  /// 声音设置：从顶部展开的页面内面板，不用弹窗。
  Widget _soundPanelView() {
    final service = ChatSoundService.instance;
    return Positioned(
      left: 12,
      right: 12,
      top: 58,
      child: GestureDetector(
        onTap: () {},
        child: Container(
          decoration: BoxDecoration(
            color: Colors.white,
            borderRadius: BorderRadius.circular(14),
            boxShadow: const [
              BoxShadow(
                color: Color(0x1F1E3A5F),
                blurRadius: 22,
                offset: Offset(0, 8),
              ),
            ],
          ),
          padding: const EdgeInsets.fromLTRB(14, 12, 14, 6),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                children: [
                  const Expanded(
                    child: Text(
                      '消息通知声音',
                      style: TextStyle(
                        fontSize: 13,
                        fontWeight: FontWeight.w600,
                        color: AppTheme.textPrimary,
                      ),
                    ),
                  ),
                  GestureDetector(
                    onTap: () => setState(() => _soundPanel = false),
                    child: const Icon(
                      Icons.close,
                      size: 16,
                      color: AppTheme.textSecondary,
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 4),
              for (final tone in ChatSoundTone.values)
                InkWell(
                  onTap: () async {
                    await service.setTone(tone);
                    if (mounted) setState(() {});
                  },
                  child: Padding(
                    padding: const EdgeInsets.symmetric(vertical: 7),
                    child: Row(
                      children: [
                        Icon(
                          service.tone == tone
                              ? Icons.radio_button_checked
                              : Icons.radio_button_unchecked,
                          size: 16,
                          color: service.tone == tone
                              ? AppTheme.primary
                              : const Color(0xFFB8C2D4),
                        ),
                        const SizedBox(width: 8),
                        Expanded(
                          child: Text(
                            tone.label,
                            style: TextStyle(
                              fontSize: 13,
                              color: service.tone == tone
                                  ? AppTheme.textPrimary
                                  : AppTheme.textSecondary,
                            ),
                          ),
                        ),
                        if (tone != ChatSoundTone.off)
                          GestureDetector(
                            onTap: () => unawaited(service.preview(tone)),
                            child: const Padding(
                              padding: EdgeInsets.symmetric(
                                horizontal: 6,
                                vertical: 3,
                              ),
                              child: Icon(
                                Icons.play_circle_outline,
                                size: 16,
                                color: AppTheme.primary,
                              ),
                            ),
                          ),
                      ],
                    ),
                  ),
                ),
              const Padding(
                padding: EdgeInsets.only(bottom: 6),
                child: Text(
                  '群聊消息在 App 内不响提示音',
                  style: TextStyle(fontSize: 10.5, color: Color(0xFFA6B0C3)),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _emptyView() {
    return ListView(
      physics: const AlwaysScrollableScrollPhysics(),
      children: [
        const SizedBox(height: 90),
        Center(
          child: Column(
            children: [
              Icon(
                _keyword.isEmpty ? Icons.forum_outlined : Icons.search_off,
                size: 46,
                color: const Color(0xFFC9D3E3),
              ),
              const SizedBox(height: 10),
              Text(
                _keyword.isEmpty ? '暂无会话' : '没有匹配的会话',
                style: const TextStyle(
                  fontSize: 13.5,
                  color: AppTheme.textSecondary,
                ),
              ),
              const SizedBox(height: 4),
              Text(
                _keyword.isEmpty ? '从通讯录找好友或群聊开始聊天' : '换个关键词试试',
                style: const TextStyle(
                  fontSize: 11.5,
                  color: Color(0xFFA6B0C3),
                ),
              ),
            ],
          ),
        ),
      ],
    );
  }

  Widget _conversationTile(ConversationItem item, bool showTopBorder) {
    final key = item.key;
    return SwipeActionTile(
      isOpen: _openKey == key,
      onOpen: () => setState(() => _openKey = key),
      onClose: () => setState(() => _openKey = null),
      actions: [
        SwipeAction(
          label: item.pinned ? '取消置顶' : '置顶',
          icon: item.pinned ? Icons.push_pin : Icons.push_pin_outlined,
          color: const Color(0xFF4C8DFF),
          onTap: () => unawaited(_store.togglePin(key)),
        ),
        SwipeAction(
          label: '删除',
          icon: Icons.delete_outline,
          color: const Color(0xFFE5484D),
          onTap: () => unawaited(_store.hide(key)),
        ),
      ],
      child: Material(
        color: item.pinned ? const Color(0xFFF5F8FF) : Colors.white,
        child: InkWell(
          onTap: () => openChat(ChatTarget.fromConversation(item)),
          onLongPress: () => setState(
            () => _openKey = _openKey == key ? null : key,
          ),
          child: Row(
            children: [
              Expanded(
                child: Container(
                  padding: const EdgeInsets.fromLTRB(14, 10, 12, 10),
                  decoration: BoxDecoration(
                    border: Border(
                      bottom: BorderSide(
                        color: item.pinned
                            ? const Color(0xFFE7EEFC)
                            : const Color(0xFFF1F4F9),
                        width: 0.8,
                      ),
                    ),
                  ),
                  child: Row(
                    children: [
                      _avatar(item),
                      const SizedBox(width: 11),
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Row(
                              children: [
                                Expanded(
                                  child: Text(
                                    item.title,
                                    maxLines: 1,
                                    overflow: TextOverflow.ellipsis,
                                    style: const TextStyle(
                                      fontSize: 14.8,
                                      fontWeight: FontWeight.w600,
                                      color: AppTheme.textPrimary,
                                      height: 1.2,
                                    ),
                                  ),
                                ),
                                const SizedBox(width: 6),
                                Text(
                                  formatConversationTime(item.time),
                                  style: const TextStyle(
                                    fontSize: 10.5,
                                    color: Color(0xFFA6B0C3),
                                  ),
                                ),
                              ],
                            ),
                            const SizedBox(height: 5),
                            Row(
                              children: [
                                Expanded(
                                  child: Text(
                                    item.preview.isEmpty
                                        ? '暂无消息'
                                        : item.preview,
                                    maxLines: 1,
                                    overflow: TextOverflow.ellipsis,
                                    style: const TextStyle(
                                      fontSize: 12.5,
                                      color: AppTheme.textSecondary,
                                      height: 1.2,
                                    ),
                                  ),
                                ),
                                if (item.muted)
                                  const Padding(
                                    padding: EdgeInsets.only(left: 4),
                                    child: Icon(
                                      Icons.notifications_off_outlined,
                                      size: 13,
                                      color: Color(0xFFB0BACD),
                                    ),
                                  ),
                                if (item.unread > 0)
                                  Container(
                                    margin: const EdgeInsets.only(left: 6),
                                    constraints: const BoxConstraints(
                                      minWidth: 17,
                                      minHeight: 17,
                                    ),
                                    padding: const EdgeInsets.symmetric(
                                      horizontal: 5,
                                    ),
                                    decoration: BoxDecoration(
                                      color: const Color(0xFFF04438),
                                      borderRadius: BorderRadius.circular(9),
                                    ),
                                    alignment: Alignment.center,
                                    child: Text(
                                      item.unread > 99
                                          ? '99+'
                                          : '${item.unread}',
                                      style: const TextStyle(
                                        fontSize: 10,
                                        color: Colors.white,
                                        fontWeight: FontWeight.w600,
                                        height: 1.1,
                                      ),
                                    ),
                                  ),
                              ],
                            ),
                          ],
                        ),
                      ),
                    ],
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _avatar(ConversationItem item) {
    if (item.isGroup) {
      return Stack(
        children: [
          EimAvatar(
            name: item.title,
            avatar: item.avatar,
            size: 44,
            isGroup: true,
            borderRadius: BorderRadius.circular(12),
          ),
          if (item.pinned)
            Positioned(
              right: -2,
              top: -2,
              child: Container(
                width: 13,
                height: 13,
                decoration: const BoxDecoration(
                  color: Color(0xFF4C8DFF),
                  shape: BoxShape.circle,
                ),
                child: const Icon(
                  Icons.push_pin,
                  size: 8,
                  color: Colors.white,
                ),
              ),
            ),
        ],
      );
    }
    return Stack(
      children: [
        EimAvatar(
          name: item.title,
          avatar: item.avatar,
          size: 44,
          online: item.online ? true : null,
        ),
        if (item.pinned)
          Positioned(
            right: -1,
            top: -1,
            child: Container(
              width: 13,
              height: 13,
              decoration: const BoxDecoration(
                color: Color(0xFF4C8DFF),
                shape: BoxShape.circle,
              ),
              child: const Icon(Icons.push_pin, size: 8, color: Colors.white),
            ),
          ),
      ],
    );
  }
}

/// 从任意地方打开会话的统一入口。
///
/// 优先在消息 tab 内**复用**现有页面（切 tab + 内嵌聊天），
/// 拿不到主壳时才退化成独立页面 —— 避免为了跳转硬塞一层弹窗。
class ChatNavigator {
  ChatNavigator._();

  static MessagesPageState? Function()? resolveMessages;
  static void Function()? switchToMessagesTab;

  /// 从弹出页面回到主壳：用户可能在资料页 / 群设置页点「发消息」，
  /// 先把栈上的页面收掉，再切到消息 tab，点完立刻能看到聊天内容。
  static void _backToShell() {
    try {
      Get.until((route) => route.isFirst);
    } catch (_) {
      // 没有可回收的页面（已经在主壳），直接继续
    }
  }

  static void openPrivate({
    required String username,
    String title = '',
    String avatar = '',
    int? contactId,
  }) {
    final target = ChatTarget(
      kind: ChatKind.private,
      username: username,
      title: title.isEmpty ? username : title,
      avatar: avatar,
      contactId: contactId,
    );
    _backToShell();
    final state = resolveMessages?.call();
    if (state != null) {
      switchToMessagesTab?.call();
      state.openChat(target);
    }
  }

  static void openGroup({
    required int groupId,
    required String name,
    String avatar = '',
    int memberCount = 0,
  }) {
    final target = ChatTarget(
      kind: ChatKind.group,
      groupId: groupId,
      title: name,
      avatar: avatar,
      memberCount: memberCount,
    );
    _backToShell();
    final state = resolveMessages?.call();
    if (state != null) {
      switchToMessagesTab?.call();
      state.openChat(target);
    }
  }
}
