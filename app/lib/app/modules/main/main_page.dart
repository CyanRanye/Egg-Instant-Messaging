import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../contacts/contacts_page.dart';
import '../messages/messages_page.dart';
import '../mine/mine_page.dart';
import '../more/more_page.dart';
import '../../data/services/avatar_store.dart';
import '../../data/services/chat_hub.dart';
import '../../data/services/chat_session.dart';
import '../../data/services/conversation_store.dart';
import '../../data/services/secret_chat_service.dart';
import '../../data/services/system_notification_service.dart';
import '../../theme/app_theme.dart';

/// 应用主壳：首页即消息页，底部四个 tab。
class MainPage extends StatefulWidget {
  const MainPage({super.key});

  @override
  State<MainPage> createState() => MainPageState();
}

class MainPageState extends State<MainPage> with WidgetsBindingObserver {
  int _index = 0;

  final GlobalKey<ContactsPageState> _contactsKey =
      GlobalKey<ContactsPageState>();

  /// 已访问过的 tab。
  ///
  /// IndexedStack 会把 children 全部构建并参与 layout，只是不绘制。
  /// 4 个页面同时 initState，等于启动瞬间并发发出通讯录、群列表、好友申请、
  /// 我的资料等一串请求，JSON 解析全压在主 isolate 上 —— 表现就是
  /// "首屏出来了但点什么都要顿一下"。只构建访问过的那个，其余用空占位。
  final Set<int> _visited = <int>{0};

  final GlobalKey<MessagesPageState> _messagesKey =
      GlobalKey<MessagesPageState>();

  /// 正在聊天窗口里：隐藏底部导航栏（微信式，避免聊天区域被挤窄）。
  bool _chatting = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    // 默认就在消息页：私聊消息不再弹顶部横幅。
    ChatHub.instance.setBannerSuppressed(_index == 0);
    // 先用本地缓存渲染头像/昵称，再向服务端要最新资料。
    AvatarStore.instance.load();
    AvatarStore.instance.refresh();
    // 建立聊天长连接（幂等）：私聊一条连接就能收全部会话的消息，
    // 所以放在主壳建一次，而不是每个会话各建一条。
    ChatSession.instance.start();
    // Android 13+ 通知权限：离开 App 后靠系统通知栏提醒新消息。
    unawaited(SystemNotificationService.instance.ensurePermission());
    // 让「点横幅 / 通讯录发消息」能找到消息页并切过来。
    ChatNavigator.resolveMessages = () => _messagesKey.currentState;
    ChatNavigator.switchToMessagesTab = () => _select(0);
    ConversationStore.instance.addListener(_onConversationsChanged);
  }

  void _onConversationsChanged() {
    if (!mounted) return;
    // 推迟到帧后：消息页 initState 里同步调 refresh()，refresh 开头就会
    // notifyListeners —— 此时整棵主壳还在 build，直接 setState 会抛
    // 「setState() called during build」。
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) setState(() {});
    });
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    ConversationStore.instance.removeListener(_onConversationsChanged);
    if (ChatNavigator.resolveMessages != null) {
      ChatNavigator.resolveMessages = null;
      ChatNavigator.switchToMessagesTab = null;
    }
    super.dispose();
  }

  /// App 回到前台：通讯录页如果正在显示，静默拉一次最新数据。
  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state != AppLifecycleState.resumed) return;
    // 后台挂起后长连接可能早已断开：回前台立即补一次，不等退避计时器。
    ChatSession.instance.ensureAlive();
    SecretChatService.instance.ensureAlive();
    if (_index == 1) {
      _contactsKey.currentState?.refresh();
    }
  }

  /// 供外部调用：切到某个 tab。
  void _select(int index) {
    if (index == _index) {
      // 已在该 Tab 时再点一次：通讯录手动刷新一次，方便用户立即看到最新数据。
      if (index == 1) _contactsKey.currentState?.refresh();
      return;
    }
    final wasVisited = _visited.contains(index);
    // 离开消息 tab 时关闭聊天窗口，避免底部栏在别的 tab 也消失
    if (_index == 0 && _chatting) {
      _messagesKey.currentState?.closeChat();
    }
    setState(() {
      _index = index;
      _visited.add(index);
    });
    // 消息页（含聊天窗口）不显示全局消息横幅；其它 tab 恢复。
    ChatHub.instance.setBannerSuppressed(index == 0);
    // 通讯录已构建过：每次切回来都静默刷新，避免只认冷启动那一次数据。
    if (index == 1 && wasVisited) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        _contactsKey.currentState?.refresh();
      });
    }
  }

  /// 返回上一级：聊天窗口优先关闭会话，否则交给系统返回。
  bool handleBack() {
    final messages = _messagesKey.currentState;
    if (_index == 0 && messages != null && messages.hasActiveChat) {
      messages.closeChat();
      return true;
    }
    if (_index != 0) {
      setState(() => _index = 0);
      return true;
    }
    return false;
  }

  @override
  Widget build(BuildContext context) {
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (didPop, _) {
        if (didPop) return;
        if (handleBack()) return;
        // 已经在消息页且没有打开的会话：交给系统处理（退出 App）
        Navigator.of(context).maybePop();
      },
      child: Scaffold(
        backgroundColor: Colors.white,
        body: IndexedStack(
          index: _index,
          children: [
            MessagesPage(
              key: _messagesKey,
              onChatStateChanged: (chatting) {
                if (mounted && _chatting != chatting) {
                  setState(() => _chatting = chatting);
                }
              },
            ),
            _visited.contains(1)
                ? ContactsPage(key: _contactsKey)
                : const SizedBox.shrink(),
            _visited.contains(2) ? const MorePage() : const SizedBox.shrink(),
            _visited.contains(3) ? const MinePage() : const SizedBox.shrink(),
          ],
        ),
        bottomNavigationBar: _chatting
            ? null
            : _BottomNav(
                currentIndex: _index,
                onTap: _select,
                unread: _unread(),
              ),
      ),
    );
  }

  int _unread() {
    // 监听会话未读总数；ChangeNotifier 变化时重绘底部角标。
    return ConversationStore.instance.totalUnread;
  }
}

/// QQ 式底部导航：统一小线性图标，选中只变色、不放大、无位移动效。
/// 白底 + 顶部分隔线 + 极淡上投影，和页面底色明确分层。
class _BottomNav extends StatelessWidget {
  const _BottomNav({
    required this.currentIndex,
    required this.onTap,
    this.unread = 0,
  });

  final int currentIndex;
  final ValueChanged<int> onTap;

  /// 消息 tab 的未读总数。
  final int unread;

  static const _inactive = Color(0xFF93A1B8);

  @override
  Widget build(BuildContext context) {
    return Container(
      decoration: const BoxDecoration(
        color: Colors.white,
        border: Border(top: BorderSide(color: Color(0xFFDCE8F7), width: 1)),
        boxShadow: [
          BoxShadow(
            color: Color(0x0F1E3A5F),
            blurRadius: 14,
            offset: Offset(0, -4),
          ),
        ],
      ),
      child: SafeArea(
        top: false,
        child: SizedBox(
          height: 56,
          child: Row(
            children: [
              _item(Icons.chat_bubble_outline, '消息', 0, badge: unread),
              _item(Icons.people_outline, '通讯录', 1),
              _item(Icons.widgets_outlined, '更多', 2),
              _item(Icons.person_outline, '我的', 3),
            ],
          ),
        ),
      ),
    );
  }

  Widget _item(IconData icon, String label, int index, {int badge = 0}) {
    final active = currentIndex == index;
    final color = active ? AppTheme.primary : _inactive;
    return Expanded(
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: () => onTap(index),
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            Stack(
              clipBehavior: Clip.none,
              children: [
                Icon(icon, size: 21, color: color),
                if (badge > 0)
                  Positioned(
                    right: -9,
                    top: -5,
                    child: Container(
                      constraints: const BoxConstraints(
                        minWidth: 14,
                        minHeight: 14,
                      ),
                      padding: const EdgeInsets.symmetric(horizontal: 4),
                      decoration: BoxDecoration(
                        color: const Color(0xFFF04438),
                        borderRadius: BorderRadius.circular(7),
                      ),
                      alignment: Alignment.center,
                      child: Text(
                        badge > 99 ? '99+' : '$badge',
                        style: const TextStyle(
                          fontSize: 9,
                          height: 1.1,
                          color: Colors.white,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                    ),
                  ),
              ],
            ),
            const SizedBox(height: 3),
            Text(
              label,
              style: TextStyle(
                fontSize: 10.5,
                height: 1.1,
                color: color,
                fontWeight: active ? FontWeight.w600 : FontWeight.w400,
              ),
            ),
          ],
        ),
      ),
    );
  }
}
