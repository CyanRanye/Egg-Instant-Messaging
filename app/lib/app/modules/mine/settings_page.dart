import 'package:material_ui/material_ui.dart';
import 'package:permission_handler/permission_handler.dart';

import '../../data/services/app_preferences.dart';
import '../../data/services/dnd_service.dart';
import '../../theme/app_theme.dart';

/// 设置：叠在当前页之上，不新开一层整页路由（与账号与安全页同模式）。
///
/// 本期只有「权限管理」：文件读取 / 定位 / 麦克风 / 摄像头。
/// 每项显示当前授权状态，点击重新申请；被永久拒绝的项引导去系统设置。
Future<void> showSettingsSheet(BuildContext context) {
  return showModalBottomSheet<void>(
    context: context,
    isScrollControlled: true,
    backgroundColor: Colors.transparent,
    barrierColor: const Color(0x7A0F172A),
    builder: (_) => const _SettingsSheet(),
  );
}

/// 一个权限项的展示模型。
class _PermissionItem {
  const _PermissionItem({
    required this.icon,
    required this.title,
    required this.hint,
    required this.loadStatus,
    required this.request,
  });

  final IconData icon;
  final String title;
  final String hint;
  final Future<PermissionStatus> Function() loadStatus;
  final Future<PermissionStatus> Function() request;
}

class _SettingsSheet extends StatefulWidget {
  const _SettingsSheet();

  @override
  State<_SettingsSheet> createState() => _SettingsSheetState();
}

class _SettingsSheetState extends State<_SettingsSheet> {
  // Android 13+ 读图走 photos，老版本走 storage —— 两者任一授权即算可用。
  static const _readFiles = [
    Permission.photos,
    Permission.storage,
  ];

  final List<_PermissionItem> _items = [
    _PermissionItem(
      icon: Icons.folder_outlined,
      title: '文件读取',
      hint: '发送图片、视频与文件时需要',
      loadStatus: _loadFilesStatus,
      request: _requestFiles,
    ),
    _PermissionItem(
      icon: Icons.location_on_outlined,
      title: '定位',
      hint: '位置消息与附近功能时需要',
      loadStatus: () async => Permission.location.status,
      request: () => Permission.location.request(),
    ),
    _PermissionItem(
      icon: Icons.mic_none_outlined,
      title: '麦克风',
      hint: '语音消息与语音通话时需要',
      loadStatus: () async => Permission.microphone.status,
      request: () => Permission.microphone.request(),
    ),
    _PermissionItem(
      icon: Icons.photo_camera_outlined,
      title: '摄像头',
      hint: '拍摄照片与视频通话时需要',
      loadStatus: () async => Permission.camera.status,
      request: () => Permission.camera.request(),
    ),
  ];

  final Map<int, PermissionStatus> _statuses = {};

  bool _remoteLoginAlert = true;
  bool _defaultDnd = false;

  @override
  void initState() {
    super.initState();
    _remoteLoginAlert = AppPreferences.instance.remoteLoginAlert;
    _defaultDnd = AppPreferences.instance.defaultDnd;
    _refreshAll();
  }

  static Future<PermissionStatus> _loadFilesStatus() async {
    for (final p in _readFiles) {
      final s = await p.status;
      if (s.isGranted || s.isLimited) return s;
    }
    return (await _readFiles.first.status);
  }

  static Future<PermissionStatus> _requestFiles() async {
    PermissionStatus best = PermissionStatus.denied;
    for (final p in _readFiles) {
      final s = await p.request();
      if (s.isGranted || s.isLimited) return s;
      if (s.isPermanentlyDenied) best = s;
    }
    return best;
  }

  Future<void> _refreshAll() async {
    for (var i = 0; i < _items.length; i++) {
      _statuses[i] = await _items[i].loadStatus();
    }
    if (mounted) setState(() {});
  }

  Future<void> _onTapItem(int index) async {
    final item = _items[index];
    var status = await item.request();
    // 永久拒绝的系统弹窗不会再出现：直接带去应用设置页
    if (status.isPermanentlyDenied) {
      await openAppSettings();
      status = await item.loadStatus();
    }
    if (!mounted) return;
    setState(() => _statuses[index] = status);
    if (status.isGranted || status.isLimited) {
      ScaffoldMessenger.maybeOf(context)?.showSnackBar(
        SnackBar(
          behavior: SnackBarBehavior.floating,
          backgroundColor: const Color(0xFF16324F),
          content: Text('${item.title}权限已开启'),
          duration: const Duration(seconds: 2),
        ),
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    final maxHeight = MediaQuery.sizeOf(context).height * 0.86;
    return ConstrainedBox(
      constraints: BoxConstraints(maxHeight: maxHeight),
      child: Container(
        decoration: const BoxDecoration(
          color: AppTheme.background,
          borderRadius: BorderRadius.vertical(top: Radius.circular(18)),
        ),
        clipBehavior: Clip.antiAlias,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Container(
              width: 36,
              height: 4,
              margin: const EdgeInsets.only(top: 10, bottom: 8),
              decoration: BoxDecoration(
                color: const Color(0xFFE2E8F0),
                borderRadius: BorderRadius.circular(2),
              ),
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(18, 0, 8, 8),
              child: Row(
                children: [
                  const Text(
                    '设置',
                    style: TextStyle(
                      fontSize: 16,
                      fontWeight: FontWeight.w600,
                      color: AppTheme.textPrimary,
                    ),
                  ),
                  const Spacer(),
                  IconButton(
                    tooltip: '关闭',
                    onPressed: () => Navigator.of(context).pop(),
                    icon: const Icon(Icons.close, size: 20),
                    color: AppTheme.textSecondary,
                  ),
                ],
              ),
            ),
            Flexible(
              child: SingleChildScrollView(
                padding: const EdgeInsets.fromLTRB(14, 0, 14, 18),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    const Padding(
                      padding: EdgeInsets.fromLTRB(4, 6, 4, 8),
                      child: Text(
                        '通用设置',
                        style: TextStyle(
                          fontSize: 12.5,
                          fontWeight: FontWeight.w600,
                          color: AppTheme.textSecondary,
                        ),
                      ),
                    ),
                    _toggleTile(
                      icon: Icons.travel_explore_outlined,
                      title: '异地登录通知',
                      hint: '在其他设备登录同一账号时提醒你',
                      value: _remoteLoginAlert,
                      onChanged: (value) {
                        setState(() => _remoteLoginAlert = value);
                        AppPreferences.instance.setRemoteLoginAlert(value);
                      },
                    ),
                    _toggleTile(
                      icon: Icons.notifications_off_outlined,
                      title: '默认勿扰模式',
                      hint: '登录后自动开启勿扰，本次手动关闭后不再拉回',
                      value: _defaultDnd,
                      onChanged: (value) {
                        setState(() => _defaultDnd = value);
                        AppPreferences.instance.setDefaultDnd(value);
                        // 立即生效：开启时若当前未在勿扰，顺手拉起；
                        // 关闭只影响下次登录，不打断当前会话的勿扰状态。
                        if (value && !DndService.instance.enabled) {
                          DndService.instance.toggle();
                        }
                      },
                    ),
                    const Padding(
                      padding: EdgeInsets.fromLTRB(4, 14, 4, 8),
                      child: Text(
                        '权限管理',
                        style: TextStyle(
                          fontSize: 12.5,
                          fontWeight: FontWeight.w600,
                          color: AppTheme.textSecondary,
                        ),
                      ),
                    ),
                    for (var i = 0; i < _items.length; i++)
                      _permissionTile(i, _items[i]),
                    Padding(
                      padding: const EdgeInsets.fromLTRB(4, 10, 4, 0),
                      child: Text(
                        '拒绝的权限不影响聊天等基础功能；需要对应能力时也可以'
                        '在使用时再次申请，或点击对应条目跳转系统设置开启。',
                        style: TextStyle(
                          fontSize: 11.5,
                          height: 1.6,
                          color: Colors.grey.withValues(alpha: 0.9),
                        ),
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }

  /// 通用设置的开关项（异地登录通知 / 默认勿扰）。
  Widget _toggleTile({
    required IconData icon,
    required String title,
    required String hint,
    required bool value,
    required ValueChanged<bool> onChanged,
  }) {
    return Container(
      margin: const EdgeInsets.only(bottom: 8),
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(12),
        border: Border.all(color: const Color(0xFFEDF1F7)),
      ),
      child: ListTile(
        onTap: () => onChanged(!value),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
        leading: Container(
          width: 38,
          height: 38,
          decoration: const BoxDecoration(
            color: Color(0xFFEFF4FF),
            shape: BoxShape.circle,
          ),
          child: Icon(icon, size: 20, color: AppTheme.primary),
        ),
        title: Text(
          title,
          style: const TextStyle(
            fontSize: 14.5,
            fontWeight: FontWeight.w500,
            color: AppTheme.textPrimary,
          ),
        ),
        subtitle: Padding(
          padding: const EdgeInsets.only(top: 2),
          child: Text(
            hint,
            style: const TextStyle(fontSize: 11.5, color: AppTheme.textSecondary),
          ),
        ),
        trailing: Switch(
          value: value,
          onChanged: onChanged,
          activeThumbColor: AppTheme.primary,
        ),
      ),
    );
  }

  Widget _permissionTile(int index, _PermissionItem item) {
    final status = _statuses[index];
    final granted = status == null
        ? null
        : (status.isGranted || status.isLimited);
    final permanentlyDenied = status?.isPermanentlyDenied ?? false;
    final statusText = granted == null
        ? '检查中...'
        : granted
            ? '已授权'
            : permanentlyDenied
                ? '已被拒绝，去系统设置开启'
                : '未授权';
    final statusColor = granted == null
        ? AppTheme.textSecondary
        : granted
            ? const Color(0xFF2BB656)
            : permanentlyDenied
                ? const Color(0xFFE5A13B)
                : const Color(0xFF98A6BF);

    return Container(
      margin: const EdgeInsets.only(bottom: 8),
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(12),
        border: Border.all(color: const Color(0xFFEDF1F7)),
      ),
      child: ListTile(
        onTap: granted == true ? null : () => _onTapItem(index),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
        leading: Container(
          width: 38,
          height: 38,
          decoration: const BoxDecoration(
            color: Color(0xFFEFF4FF),
            shape: BoxShape.circle,
          ),
          child: Icon(item.icon, size: 20, color: AppTheme.primary),
        ),
        title: Text(
          item.title,
          style: const TextStyle(
            fontSize: 14.5,
            fontWeight: FontWeight.w500,
            color: AppTheme.textPrimary,
          ),
        ),
        subtitle: Padding(
          padding: const EdgeInsets.only(top: 2),
          child: Text(
            item.hint,
            style: const TextStyle(fontSize: 11.5, color: AppTheme.textSecondary),
          ),
        ),
        trailing: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Text(statusText, style: TextStyle(fontSize: 12, color: statusColor)),
            if (granted != true) ...[
              const SizedBox(width: 4),
              const Icon(Icons.chevron_right, size: 18, color: Color(0xFFB7C3D6)),
            ],
          ],
        ),
      ),
    );
  }
}
