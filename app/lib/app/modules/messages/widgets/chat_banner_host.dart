import 'package:get/get.dart';
import 'package:material_ui/material_ui.dart';

import '../../../data/services/chat_hub.dart';
import '../../../data/services/secret_chat_service.dart';
import '../../../theme/app_theme.dart';
import '../../../widgets/eim_avatar.dart';
import '../../secret_chat/secret_chat_page.dart';
import '../messages_page.dart';

/// 全局在线消息横幅的宿主。
///
/// 挂在 `GetMaterialApp.builder` 里，因此**任何页面**收到私聊消息都能弹出来，
/// 不需要每个页面各自实现一遍。它是覆盖层而不是新路由，
/// 所以不会破坏「整个 App 不叠加弹窗层级」的约束。
///
/// App 被杀死后不推送 —— 这里只处理进程活着时的在线提醒，没有离线通道。
class ChatBannerHost extends StatefulWidget {
  const ChatBannerHost({super.key, required this.child});

  final Widget child;

  @override
  State<ChatBannerHost> createState() => _ChatBannerHostState();
}

class _ChatBannerHostState extends State<ChatBannerHost> {
  final ChatHub _hub = ChatHub.instance;
  final SecretChatService _secret = SecretChatService.instance;
  ChatBanner? _data;
  bool _secretVisible = false;

  @override
  void initState() {
    super.initState();
    _hub.banner.addListener(_onBanner);
    _secret.popupVisible.addListener(_onSecretPopup);
  }

  @override
  void dispose() {
    _hub.banner.removeListener(_onBanner);
    _secret.popupVisible.removeListener(_onSecretPopup);
    super.dispose();
  }

  void _onBanner() {
    if (!mounted) return;
    setState(() => _data = _hub.banner.value);
  }

  void _onSecretPopup() {
    if (!mounted) return;
    setState(() => _secretVisible = _secret.popupVisible.value);
  }

  void _openSecret() {
    _secret.dismissPopup();
    try {
      Get.until((route) => route.isFirst);
    } catch (_) {
      // 已经在主壳，直接进入密聊页
    }
    Get.to(() => const SecretChatPage());
  }

  Future<void> _open(ChatBanner banner) async {
    _hub.dismissBanner();
    // 先把压在栈上的页面收回到主壳（例如从资料页点进来的），
    // 再切到消息 tab 打开会话，保证用户点完就能看到聊天内容。
    try {
      Get.until((route) => route.isFirst);
    } catch (_) {
      // 没有可回收的页面，继续走后面的逻辑
    }
    ChatNavigator.openPrivate(username: banner.username, title: banner.title);
  }

  @override
  Widget build(BuildContext context) {
    final banner = _data;
    final visible = banner != null;
    return Stack(
      children: [
        widget.child,
        Positioned(
          left: 0,
          right: 0,
          top: 0,
          child: SafeArea(
            bottom: false,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                IgnorePointer(
                  ignoring: !visible,
                  child: AnimatedSlide(
                    duration: const Duration(milliseconds: 240),
                    curve: Curves.easeOutCubic,
                    offset: visible ? Offset.zero : const Offset(0, -1.2),
                    child: AnimatedOpacity(
                      duration: const Duration(milliseconds: 180),
                      opacity: visible ? 1 : 0,
                      child: Padding(
                        padding: const EdgeInsets.fromLTRB(10, 8, 10, 0),
                        child: banner == null
                            ? const SizedBox(height: 0)
                            : _bannerCard(banner),
                      ),
                    ),
                  ),
                ),
                IgnorePointer(
                  ignoring: !_secretVisible,
                  child: AnimatedSlide(
                    duration: const Duration(milliseconds: 240),
                    curve: Curves.easeOutCubic,
                    offset: _secretVisible
                        ? Offset.zero
                        : const Offset(0, -1.2),
                    child: AnimatedOpacity(
                      duration: const Duration(milliseconds: 180),
                      opacity: _secretVisible ? 1 : 0,
                      child: Padding(
                        padding: const EdgeInsets.fromLTRB(10, 8, 10, 0),
                        child: _secretVisible
                            ? _secretCard()
                            : const SizedBox(height: 0),
                      ),
                    ),
                  ),
                ),
              ],
            ),
          ),
        ),
      ],
    );
  }

  /// 密聊提示：固定文案，不暴露发送者与消息内容，防止截图泄露。
  Widget _secretCard() {
    return GestureDetector(
      onTap: _openSecret,
      child: Container(
        padding: const EdgeInsets.fromLTRB(12, 10, 12, 10),
        decoration: BoxDecoration(
          color: Colors.white,
          borderRadius: BorderRadius.circular(14),
          boxShadow: const [
            BoxShadow(
              color: Color(0x2A1E3A5F),
              blurRadius: 20,
              offset: Offset(0, 6),
            ),
          ],
        ),
        child: Row(
          children: [
            Container(
              width: 38,
              height: 38,
              decoration: const BoxDecoration(
                color: Color(0xFFEFF4FF),
                shape: BoxShape.circle,
              ),
              child: const Icon(
                Icons.lock_outline,
                size: 19,
                color: AppTheme.primary,
              ),
            ),
            const SizedBox(width: 10),
            const Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                mainAxisSize: MainAxisSize.min,
                children: [
                  Text(
                    '密聊',
                    style: TextStyle(
                      fontSize: 13.5,
                      fontWeight: FontWeight.w600,
                      color: AppTheme.textPrimary,
                    ),
                  ),
                  SizedBox(height: 3),
                  Text(
                    '有新的密聊消息',
                    style: TextStyle(
                      fontSize: 12.5,
                      color: AppTheme.textSecondary,
                    ),
                  ),
                ],
              ),
            ),
            const SizedBox(width: 6),
            Container(
              padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
              decoration: BoxDecoration(
                color: const Color(0xFFEFF4FF),
                borderRadius: BorderRadius.circular(7),
              ),
              child: const Text(
                '查看',
                style: TextStyle(
                  fontSize: 11,
                  color: AppTheme.primary,
                  fontWeight: FontWeight.w500,
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _bannerCard(ChatBanner banner) {
    return GestureDetector(
      onTap: () => _open(banner),
      onVerticalDragEnd: (details) {
        // 上滑收起，和系统通知的手感一致
        if (details.primaryVelocity != null && details.primaryVelocity! < 0) {
          _hub.dismissBanner();
        }
      },
      child: Container(
        padding: const EdgeInsets.fromLTRB(12, 10, 12, 10),
        decoration: BoxDecoration(
          color: Colors.white,
          borderRadius: BorderRadius.circular(14),
          boxShadow: const [
            BoxShadow(
              color: Color(0x2A1E3A5F),
              blurRadius: 20,
              offset: Offset(0, 6),
            ),
          ],
        ),
        child: Row(
          children: [
            EimAvatar(name: banner.title, avatar: banner.avatar, size: 38),
            const SizedBox(width: 10),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                mainAxisSize: MainAxisSize.min,
                children: [
                  Row(
                    children: [
                      Expanded(
                        child: Text(
                          banner.title,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: const TextStyle(
                            fontSize: 13.5,
                            fontWeight: FontWeight.w600,
                            color: AppTheme.textPrimary,
                          ),
                        ),
                      ),
                      Text(
                        '刚刚',
                        style: TextStyle(
                          fontSize: 10,
                          color: AppTheme.textSecondary.withValues(alpha: 0.8),
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 3),
                  Text(
                    banner.content.isEmpty ? '[消息]' : banner.content,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(
                      fontSize: 12.5,
                      color: AppTheme.textSecondary,
                    ),
                  ),
                ],
              ),
            ),
            const SizedBox(width: 6),
            Container(
              padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
              decoration: BoxDecoration(
                color: const Color(0xFFEFF4FF),
                borderRadius: BorderRadius.circular(7),
              ),
              child: const Text(
                '查看',
                style: TextStyle(
                  fontSize: 11,
                  color: AppTheme.primary,
                  fontWeight: FontWeight.w500,
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
