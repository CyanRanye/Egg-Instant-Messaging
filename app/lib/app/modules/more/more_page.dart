import 'package:material_ui/material_ui.dart';

import '../../theme/app_theme.dart';
import '../location/location_share_page.dart';
import '../plaza/plaza_page.dart';
import '../scan/scan_page.dart';
import '../secret_chat/secret_chat_page.dart';
import '../world/world_chat_page.dart';
import 'expand_match_page.dart';

/// 「更多」页：原广场页签的位置，作为 App 功能入口集合。
///
/// 每个入口都带图标，点击后进入对应的二级页面（世界大厅、广场等）。
/// 世界大厅是独立长连接页面，离开即断开，详见 [WorldChatPage]。
class MorePage extends StatelessWidget {
  const MorePage({super.key});

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppTheme.background,
      appBar: AppBar(title: const Text('更多')),
      body: ListView(
        physics: const AlwaysScrollableScrollPhysics(),
        padding: const EdgeInsets.fromLTRB(14, 12, 14, 24),
        children: [
          _section(
            context,
            title: '工具',
            items: [
              _MoreItem(
                icon: Icons.qr_code_scanner_rounded,
                color: const Color(0xFF2F6BFF),
                label: '扫一扫',
                hint: '扫码登录电脑端，本机会退出登录',
                onTap: () => _push(context, const ScanPage()),
              ),
            ],
          ),
          const SizedBox(height: 6),
          _section(
            context,
            title: '沟通与内容',
            items: [
              _MoreItem(
                icon: Icons.person_add_alt_1_rounded,
                color: const Color(0xFF7A5AF8),
                label: '扩列',
                hint: '3 分钟认识新朋友，结束后可加好友',
                onTap: () => _push(context, const ExpandMatchPage()),
              ),
              _MoreItem(
                icon: Icons.lock_outline_rounded,
                color: const Color(0xFF5B6A86),
                label: '密聊',
                hint: '阅后即焚的会话列表，30 秒自动销毁',
                onTap: () => _push(context, const SecretChatPage()),
              ),
              _MoreItem(
                icon: Icons.public_rounded,
                color: const Color(0xFF1A73E8),
                label: '世界大厅',
                hint: '全服实时聊天，IP 属地可见',
                onTap: () => _push(context, const WorldChatPage()),
              ),
              _MoreItem(
                icon: Icons.explore_outlined,
                color: const Color(0xFF17A673),
                label: '广场',
                hint: '公开帖、平台公告与好友动态',
                onTap: () => _push(context, const PlazaPage(showBack: true)),
              ),
              _MoreItem(
                icon: Icons.location_on_outlined,
                color: const Color(0xFFE0820B),
                label: '位置共享',
                hint: '与好友实时共享位置',
                onTap: () => _push(context, const LocationSharePage()),
              ),
            ],
          ),
        ],
      ),
    );
  }

  void _push(BuildContext context, Widget page) {
    Navigator.of(context).push(MaterialPageRoute(builder: (_) => page));
  }

  Widget _section(
    BuildContext context, {
    required String title,
    required List<_MoreItem> items,
  }) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(4, 2, 4, 8),
          child: Text(
            title,
            style: const TextStyle(
              fontSize: 12.5,
              fontWeight: FontWeight.w600,
              color: Color(0xFF8C99B0),
            ),
          ),
        ),
        Container(
          decoration: BoxDecoration(
            color: Colors.white,
            borderRadius: BorderRadius.circular(16),
            border: Border.all(color: AppTheme.divider),
          ),
          clipBehavior: Clip.antiAlias,
          child: Column(
            children: [
              for (var i = 0; i < items.length; i++) ...[
                if (i > 0)
                  const Divider(
                    height: 0.5,
                    indent: 58,
                    color: Color(0xFFF1F4F9),
                  ),
                _tile(items[i]),
              ],
            ],
          ),
        ),
      ],
    );
  }

  Widget _tile(_MoreItem item) {
    return Material(
      color: Colors.white,
      child: InkWell(
        onTap: item.onTap,
        child: Padding(
          padding: const EdgeInsets.fromLTRB(14, 13, 14, 13),
          child: Row(
            children: [
              Container(
                width: 32,
                height: 32,
                decoration: BoxDecoration(
                  color: item.color.withValues(alpha: 0.1),
                  borderRadius: BorderRadius.circular(9),
                ),
                child: Icon(item.icon, size: 17, color: item.color),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      item.label,
                      style: const TextStyle(
                        fontSize: 14.5,
                        fontWeight: FontWeight.w500,
                        color: AppTheme.textPrimary,
                      ),
                    ),
                    const SizedBox(height: 2),
                    Text(
                      item.hint,
                      style: const TextStyle(
                        fontSize: 11.5,
                        color: Color(0xFFA6B2C6),
                      ),
                    ),
                  ],
                ),
              ),
              const Icon(
                Icons.chevron_right,
                size: 18,
                color: Color(0xFFC2CCDE),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// 一个功能入口的描述。
class _MoreItem {
  const _MoreItem({
    required this.icon,
    required this.color,
    required this.label,
    required this.hint,
    required this.onTap,
  });

  final IconData icon;
  final Color color;
  final String label;
  final String hint;
  final VoidCallback onTap;
}
