import 'dart:async';

import 'package:get/get.dart';
import 'package:material_ui/material_ui.dart';

import '../../data/services/app_info_service.dart';
import '../../data/services/app_update_service.dart';
import '../../data/services/auth_service.dart';
import '../../data/services/chat_session.dart';
import '../../data/services/avatar_store.dart';
import '../../data/services/session_service.dart';
import '../../routes/app_routes.dart';
import '../../theme/app_theme.dart';
import '../../widgets/avatar_uploader.dart';
import '../../widgets/eim_avatar.dart';
import '../profile/my_profile_page.dart';
import '../profile/widgets/level_titles_sheet.dart';
import '../profile/widgets/profile_widgets.dart';
import 'settings_page.dart';

/// 我的：资料卡（封面 + 头像 + 等级 + 标签 + 签名 + 概览）+ 功能菜单。
class MinePage extends StatefulWidget {
  const MinePage({super.key});

  @override
  State<MinePage> createState() => _MinePageState();
}

class _MinePageState extends State<MinePage> {
  bool _uploadingAvatar = false;
  bool _checkingUpdate = false;
  String _appVersion = '';

  @override
  void initState() {
    super.initState();
    unawaited(
      AppInfoService.instance.getVersion().then((version) {
        if (mounted) setState(() => _appVersion = version);
      }),
    );
  }

  void _toast(String message) {
    if (!mounted) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(message)));
  }

  Future<void> _checkUpdate() async {
    setState(() => _checkingUpdate = true);
    AppUpdateInfo? info;
    try {
      info = await AppUpdateService.instance.check();
    } finally {
      if (mounted) setState(() => _checkingUpdate = false);
    }
    if (!mounted) return;
    if (info == null) {
      _toast('检查更新失败，请稍后重试');
      return;
    }
    final update = info;
    if (update.latest) {
      _toast('当前已是最新版本');
      return;
    }

    final confirmed = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: Text('发现新版本 ${update.latestVersion ?? ''}'),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            if ((update.notes ?? '').isNotEmpty) ...[
              Text(
                update.notes!,
                style: const TextStyle(fontSize: 13, height: 1.6),
              ),
              const SizedBox(height: 10),
            ],
            Text(
              '安装包大小：${_formatBytes(update.fileSize)}',
              style: const TextStyle(
                fontSize: 12.5,
                color: AppTheme.textSecondary,
              ),
            ),
            const SizedBox(height: 6),
            const Text(
              '下载完成后请在通知栏点击安装。',
              style: TextStyle(fontSize: 12, color: Color(0xFF9AA6BC)),
            ),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(ctx).pop(false),
            child: const Text(
              '取消',
              style: TextStyle(color: AppTheme.textSecondary),
            ),
          ),
          TextButton(
            onPressed: () => Navigator.of(ctx).pop(true),
            child: const Text(
              '立即更新',
              style: TextStyle(
                color: AppTheme.primary,
                fontWeight: FontWeight.w600,
              ),
            ),
          ),
        ],
      ),
    );
    if (confirmed == true) {
      await _startUpdateDownload(update);
    }
  }

  Future<void> _startUpdateDownload(AppUpdateInfo info) async {
    int? taskId;
    try {
      taskId = await AppUpdateService.instance.startDownload(info);
    } on UpdateDownloadException catch (e) {
      _toast(e.message);
      return;
    }
    if (taskId == null) {
      _toast('下载启动失败');
      return;
    }
    final id = taskId;
    if (!mounted) return;

    var progress = 0.0;
    var received = 0;
    var total = info.fileSize;
    var statusText = '正在准备下载…';
    var finished = false;
    Timer? poller;

    final success = await showDialog<bool>(
      context: context,
      barrierDismissible: false,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setLocal) {
          poller ??= Timer.periodic(const Duration(milliseconds: 500), (
            _,
          ) async {
            final status = await AppUpdateService.instance.query(id);
            if (!ctx.mounted) {
              poller?.cancel();
              poller = null;
              return;
            }
            if (status == null) return;
            setLocal(() {
              received = status.received;
              if (status.total > 0) total = status.total;
              progress = status.progress ?? 0;
              if (status.isSuccess) {
                statusText = '下载完成';
                finished = true;
              } else if (status.isFailed) {
                statusText = '下载失败（${status.reason}）';
                finished = true;
              } else {
                statusText = '正在下载 ${(progress * 100).toStringAsFixed(0)}%';
              }
            });
            if (finished) {
              poller?.cancel();
              poller = null;
              if (ctx.mounted) {
                Navigator.of(ctx).pop(status.isSuccess);
              }
            }
          });

          return AlertDialog(
            title: const Text('下载更新'),
            content: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                LinearProgressIndicator(value: total > 0 ? progress : null),
                const SizedBox(height: 12),
                Text(
                  total > 0
                      ? '$statusText · ${_formatBytes(received)} / ${_formatBytes(total)}'
                      : statusText,
                  style: const TextStyle(
                    fontSize: 12.5,
                    color: AppTheme.textSecondary,
                  ),
                ),
              ],
            ),
            actions: [
              TextButton(
                onPressed: () async {
                  await AppUpdateService.instance.cancel(id);
                  poller?.cancel();
                  poller = null;
                  if (ctx.mounted) Navigator.of(ctx).pop(false);
                },
                child: const Text(
                  '取消下载',
                  style: TextStyle(color: AppTheme.textSecondary),
                ),
              ),
            ],
          );
        },
      ),
    );
    poller?.cancel();
    if (!mounted) return;
    if (success == true) {
      _toast('安装包已下载，请在通知栏点击安装');
    } else {
      _toast('已取消下载');
    }
  }

  String _formatBytes(int bytes) {
    if (bytes <= 0) return '未知大小';
    const units = ['B', 'KB', 'MB', 'GB'];
    var size = bytes.toDouble();
    var index = 0;
    while (size >= 1024 && index < units.length - 1) {
      size /= 1024;
      index++;
    }
    return '${size.toStringAsFixed(index == 0 ? 0 : 1)} ${units[index]}';
  }

  Future<void> _changeAvatar() async {
    if (_uploadingAvatar) return;
    setState(() => _uploadingAvatar = true);
    final result = await pickAndUploadAvatar();
    if (!mounted) return;
    setState(() => _uploadingAvatar = false);
    if (result == null) return;
    if (result.isOk) {
      _toast('头像已更新');
    } else {
      _toast(result.message.isEmpty ? '头像上传失败' : result.message);
    }
  }

  Future<void> _openProfile() async {
    await Navigator.of(context)
        .push(MaterialPageRoute(builder: (_) => const MyProfilePage()));
    // 资料页可能改了头像/昵称，回来后同步一次服务端数据。
    if (!mounted) return;
    await AvatarStore.instance.refresh();
  }

  Future<void> _logout() async {
    final ok = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        backgroundColor: Colors.white,
        surfaceTintColor: Colors.transparent,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(14),
          side: const BorderSide(color: Color(0xFFE9EDF3)),
        ),
        title: const Text(
          '退出登录',
          style: TextStyle(fontSize: 16, fontWeight: FontWeight.w600),
        ),
        content: const Text(
          '退出后需要重新输入密码才能登录。',
          style: TextStyle(fontSize: 13.5, height: 1.6),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(ctx).pop(false),
            child: const Text(
              '取消',
              style: TextStyle(color: AppTheme.textSecondary),
            ),
          ),
          TextButton(
            onPressed: () => Navigator.of(ctx).pop(true),
            child: const Text(
              '退出',
              style: TextStyle(
                color: Color(0xFFE5484D),
                fontWeight: FontWeight.w600,
              ),
            ),
          ),
        ],
      ),
    );
    if (ok != true) return;
    // 先通知服务端登出：此时在线状态还在，服务端才能确认是权威设备并清掉
    // 勿扰标记；若先关长连接，online 键可能已被 markOffline 删除，登出会被跳过。
    await AuthService().logoutOnServer();
    // 再断开聊天长连接并清掉本地会话状态，最后清凭证：
    // 顺序反了会让「退出登录」后连接还用旧 token 继续跑一轮重连。
    await ChatSession.instance.stop();
    await AuthService().localLogout();
    await AvatarStore.instance.clear();
    Get.offAllNamed(AppRoutes.login);
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppTheme.background,
      appBar: AppBar(title: const Text('我的')),
      body: RefreshIndicator(
        color: AppTheme.primary,
        onRefresh: AvatarStore.instance.refresh,
        child: ListView(
          physics: const AlwaysScrollableScrollPhysics(),
          padding: const EdgeInsets.fromLTRB(14, 12, 14, 24),
          children: [
            AnimatedBuilder(
              animation: AvatarStore.instance,
              builder: (context, _) => _profileCard(),
            ),
            const SizedBox(height: 12),
            _menuGroup(),
            const SizedBox(height: 12),
            _logoutButton(),
          ],
        ),
      ),
    );
  }

  Widget _profileCard() {
    final store = AvatarStore.instance;
    final profile = store.profile;
    final username = profile?.username.isNotEmpty == true
        ? profile!.username
        : (store.username.isNotEmpty
              ? store.username
              : (SessionService.instance.currentUsername ??
                    SessionService.instance.rememberedUsername ??
                    ''));
    final name = profile?.displayName.isNotEmpty == true
        ? profile!.displayName
        : (store.displayName.isNotEmpty ? store.displayName : username);

    if (profile == null) {
      // 首屏还没拿到资料时用缓存字段占位，避免整块空白。
      return ProfileCard(
        padding: const EdgeInsets.fromLTRB(16, 18, 16, 18),
        child: Row(
          children: [
            EimAvatar(name: name, avatar: store.avatar, size: 56),
            const SizedBox(width: 14),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    name.isEmpty ? '未登录' : name,
                    style: const TextStyle(
                      fontSize: 16,
                      fontWeight: FontWeight.w600,
                      color: AppTheme.textPrimary,
                    ),
                  ),
                  const SizedBox(height: 5),
                  Text(
                    username.isEmpty ? '账户号 --' : '账户号 $username',
                    style: const TextStyle(
                      fontSize: 12,
                      color: Color(0xFF9AA8BF),
                    ),
                  ),
                ],
              ),
            ),
            if (store.refreshing)
              const SizedBox(
                width: 16,
                height: 16,
                child: CircularProgressIndicator(strokeWidth: 2),
              )
            else
              const Icon(
                Icons.chevron_right,
                size: 19,
                color: Color(0xFFC2CCDE),
              ),
          ],
        ),
      );
    }

    // 只保留头像换装，不再整卡可点进资料页 —— 入口统一收到下方「个人资料」菜单。
    return Column(
      children: [
        ProfileHero(
          name: name,
          username: username,
          avatar: profile.avatar,
          gender: profile.gender,
          age: profile.age,
          level: profile.level,
          region: profile.region,
          titleName: profile.titleName,
          titleColor: profile.titleColor,
          ipRegion: profile.ipRegion,
          onAvatarTap: _changeAvatar,
          uploadingAvatar: _uploadingAvatar,
          onTitleTap: profile.level > 0
              ? () => showLevelTitlesSheet(context, profile.level)
              : null,
        ),
      ],
    );
  }

  Widget _menuGroup() {
    return Container(
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(16),
        border: Border.all(color: const Color(0xFFE9EDF3)),
      ),
      clipBehavior: Clip.antiAlias,
      child: Column(
        children: [
          _menuTile(
            icon: Icons.person_outline,
            label: '个人资料',
            hint: '资料、头像与作品',
            onTap: _openProfile,
          ),
          _divider(),
          _menuTile(
            icon: Icons.settings_outlined,
            label: '设置',
            hint: '权限管理等',
            onTap: () => showSettingsSheet(context),
          ),
          _divider(),
          _menuTile(
            icon: Icons.system_update_outlined,
            label: '检查更新',
            hint: _checkingUpdate
                ? '检查中…'
                : (_appVersion.isEmpty ? '读取中…' : 'v$_appVersion'),
            onTap: () {
              if (!_checkingUpdate) unawaited(_checkUpdate());
            },
          ),
        ],
      ),
    );
  }

  Widget _divider() =>
      const Divider(height: 0.5, indent: 52, color: Color(0xFFF1F4F9));

  Widget _menuTile({
    required IconData icon,
    required String label,
    required VoidCallback onTap,
    String? hint,
  }) {
    return Material(
      color: Colors.white,
      child: InkWell(
        onTap: onTap,
        child: Padding(
          padding: const EdgeInsets.fromLTRB(16, 13, 14, 13),
          child: Row(
            children: [
              Container(
                width: 30,
                height: 30,
                decoration: BoxDecoration(
                  color: const Color(0xFFEFF5FF),
                  borderRadius: BorderRadius.circular(9),
                ),
                child: Icon(icon, size: 16, color: AppTheme.primary),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Text(
                  label,
                  style: const TextStyle(
                    fontSize: 14.5,
                    fontWeight: FontWeight.w500,
                    color: AppTheme.textPrimary,
                  ),
                ),
              ),
              if (hint != null)
                Text(
                  hint,
                  style: const TextStyle(
                    fontSize: 11.5,
                    color: Color(0xFFA6B2C6),
                  ),
                ),
              const SizedBox(width: 4),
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

  Widget _logoutButton() {
    return Material(
      color: Colors.white,
      borderRadius: BorderRadius.circular(16),
      clipBehavior: Clip.antiAlias,
      child: InkWell(
        onTap: _logout,
        child: Container(
          height: 48,
          alignment: Alignment.center,
          decoration: BoxDecoration(
            borderRadius: BorderRadius.circular(16),
            border: Border.all(color: const Color(0xFFE9EDF3)),
          ),
          child: const Text(
            '退出登录',
            style: TextStyle(
              fontSize: 14.5,
              fontWeight: FontWeight.w500,
              color: Color(0xFFE5484D),
            ),
          ),
        ),
      ),
    );
  }
}
