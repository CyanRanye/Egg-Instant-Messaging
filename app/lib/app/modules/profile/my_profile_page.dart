import 'package:image_picker/image_picker.dart';
import 'package:material_ui/material_ui.dart';

import '../../data/models/profile_model.dart';
import '../../data/services/avatar_store.dart';
import '../../data/services/profile_service.dart';
import '../../theme/app_theme.dart';
import '../../widgets/avatar_uploader.dart';
import '../../widgets/eim_avatar.dart';
import 'widgets/change_password_sheet.dart';
import 'widgets/edit_profile_sheet.dart';
import 'widgets/level_titles_sheet.dart';
import 'widgets/profile_widgets.dart';

/// 个人资料：全面对标 Web 端 `Profile.vue`。
///
/// 结构：封面身份卡 → 个性签名 → 等级进度 → 概览统计 → 资料项 → 作品墙，
/// 底部浮动操作栏提供「编辑资料 / 修改密码 / 更换头像」。
class MyProfilePage extends StatefulWidget {
  const MyProfilePage({super.key});

  @override
  State<MyProfilePage> createState() => _MyProfilePageState();
}

class _MyProfilePageState extends State<MyProfilePage> {
  final ProfileService _service = ProfileService();

  MyProfile _profile = const MyProfile();
  bool _loading = true;
  bool _banned = false;
  bool _uploadingAvatar = false;
  bool _uploadingWorks = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    final cached = AvatarStore.instance.profile;
    if (cached != null) {
      _profile = cached;
      _loading = false;
    }
    _load();
  }

  Future<void> _load() async {
    if (mounted) setState(() => _error = null);
    final result = await _service.getMyProfile();
    if (!mounted) return;
    if (result.isOk && result.data != null) {
      setState(() {
        _profile = result.data!;
        _loading = false;
      });
      await AvatarStore.instance.applyProfileLocally(result.data!);
      _refreshBanState();
    } else {
      setState(() {
        _loading = false;
        _error = result.message;
      });
    }
  }

  Future<void> _refreshBanState() async {
    final username = _profile.username;
    if (username.isEmpty) return;
    final banned = await _service.checkBanned(username);
    if (!mounted) return;
    setState(() => _banned = banned);
  }

  void _toast(String message) {
    if (!mounted) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(message)));
  }

  Future<void> _changeAvatar() async {
    if (_uploadingAvatar) return;
    setState(() => _uploadingAvatar = true);
    final result = await pickAndUploadAvatar();
    if (!mounted) return;
    setState(() => _uploadingAvatar = false);
    if (result == null) return;
    if (result.isOk && result.data != null) {
      setState(() => _profile = _profile.copyWith(avatar: result.data));
      _toast('头像已更新');
    } else {
      _toast(result.message.isEmpty ? '头像上传失败' : result.message);
    }
  }

  Future<void> _openEdit() async {
    final updated = await showEditProfileSheet(context, _profile);
    if (updated == null || !mounted) return;
    setState(() => _profile = updated);
    _toast('资料已更新');
  }

  Future<void> _openChangePassword() async {
    final ok = await showChangePasswordSheet(context);
    if (ok && mounted) _toast('密码修改成功');
  }

  Future<void> _uploadWorks() async {
    if (_uploadingWorks) return;
    List<XFile> picked;
    try {
      picked = await ImagePicker().pickMultiImage(
        maxWidth: 1600,
        maxHeight: 1600,
        imageQuality: 88,
      );
    } catch (e) {
      _toast('无法打开相册：$e');
      return;
    }
    if (picked.isEmpty) return;

    setState(() => _uploadingWorks = true);
    var failed = 0;
    for (final file in picked) {
      final result = await _service.uploadWork(file.path);
      if (!result.isOk) failed++;
    }
    if (!mounted) return;
    setState(() => _uploadingWorks = false);

    if (failed == 0) {
      _toast('已上传 ${picked.length} 个作品');
    } else if (failed == picked.length) {
      _toast('作品上传失败');
    } else {
      _toast('${picked.length - failed} 个作品上传成功，$failed 个失败');
    }
    await _load();
  }

  Future<void> _deleteWork(int index) async {
    if (index < 0 || index >= _profile.works.length) return;
    final work = _profile.works[index];
    final ok = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        backgroundColor: Colors.white,
        surfaceTintColor: Colors.transparent,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(14),
          side: const BorderSide(color: ProfileMetrics.line),
        ),
        title: const Text(
          '删除作品',
          style: TextStyle(fontSize: 16, fontWeight: FontWeight.w600),
        ),
        content: const Text(
          '确定要删除这个作品吗？此操作不可撤销。',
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
              '确定删除',
              style: TextStyle(
                color: Color(0xFFE5484D),
                fontWeight: FontWeight.w600,
              ),
            ),
          ),
        ],
      ),
    );
    if (ok != true || !mounted) return;

    final result = await _service.deleteWork(work.id);
    if (!mounted) return;
    if (!result.isOk) {
      _toast(result.message.isEmpty ? '删除作品失败' : result.message);
      return;
    }
    setState(() {
      _profile = _profile.copyWith(
        works: _profile.works.where((item) => item.id != work.id).toList(),
      );
    });
    _toast('作品已删除');
  }

  void _previewWork(int index) {
    if (index < 0 || index >= _profile.works.length) return;
    final work = _profile.works[index];
    showDialog<void>(
      context: context,
      barrierColor: const Color(0xCC0F172A),
      builder: (ctx) => GestureDetector(
        onTap: () => Navigator.of(ctx).pop(),
        child: InteractiveViewer(
          maxScale: 4,
          child: Image.network(
            resolveUploadUrl(work.path),
            fit: BoxFit.contain,
            errorBuilder: (_, _, _) => const Center(
              child: Text('图片加载失败', style: TextStyle(color: Colors.white)),
            ),
          ),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppTheme.background,
      appBar: AppBar(
        title: const Text('个人资料'),
        actions: [
          IconButton(
            tooltip: '刷新',
            onPressed: _load,
            icon: const Icon(Icons.refresh, size: 20),
          ),
          const SizedBox(width: 4),
        ],
      ),
      body: Stack(
        children: [
          if (_loading)
            const Center(
              child: SizedBox(
                width: 22,
                height: 22,
                child: CircularProgressIndicator(strokeWidth: 2.2),
              ),
            )
          else
            RefreshIndicator(
              onRefresh: _load,
              color: AppTheme.primary,
              child: ListView(
                physics: const AlwaysScrollableScrollPhysics(),
                padding: const EdgeInsets.fromLTRB(14, 12, 14, 108),
                children: [
                  if (_error != null) _errorBanner(),
                  if (_banned) _banBanner(),
                  _hero(),
                  const SizedBox(height: 12),
                  _bioCard(),
                  const SizedBox(height: 12),
                  _overviewCard(),
                  const SizedBox(height: 12),
                  _detailsCard(),
                  const SizedBox(height: 12),
                  _worksCard(),
                ],
              ),
            ),
          Positioned(left: 0, right: 0, bottom: 0, child: _dock()),
        ],
      ),
    );
  }

  Widget _hero() {
    return ProfileHero(
      name: _profile.displayName,
      username: _profile.username,
      avatar: _profile.avatar,
      gender: _profile.gender,
      age: _profile.age,
      level: _profile.level,
      region: _profile.region,
      titleName: _profile.titleName,
      titleColor: _profile.titleColor,
      ipRegion: _profile.ipRegion,
      banned: _banned,
      onAvatarTap: _changeAvatar,
      uploadingAvatar: _uploadingAvatar,
      onTitleTap: _profile.level > 0
          ? () => showLevelTitlesSheet(context, _profile.level)
          : null,
    );
  }

  Widget _bioCard() {
    final bio = _profile.bio.trim();
    return ProfileCard(
      padding: const EdgeInsets.fromLTRB(16, 14, 16, 14),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const ProfileSectionTitle(
            title: '个性签名',
            icon: Icons.format_quote_outlined,
          ),
          const SizedBox(height: 8),
          Text(
            bio.isEmpty ? '这个人很懒，什么都没留下...' : bio,
            style: TextStyle(
              fontSize: 13,
              height: 1.7,
              color: bio.isEmpty
                  ? const Color(0xFFA6B2C6)
                  : const Color(0xFF51617E),
            ),
          ),
          if (_profile.level > 0) ...[
            const SizedBox(height: 14),
            ProfileLevelBar(
              level: _profile.level,
              titleName: _profile.titleName,
            ),
          ],
        ],
      ),
    );
  }

  Widget _overviewCard() {
    return ProfileCard(
      padding: const EdgeInsets.symmetric(vertical: 14),
      child: ProfileStats(
        worksCount: _profile.worksCount,
        level: _profile.level,
        joinText: _profile.joinYearMonth,
      ),
    );
  }

  Widget _detailsCard() {
    final tiles = <Widget>[
      if (_profile.region.isNotEmpty)
        ProfileInfoTile(
          icon: Icons.place_outlined,
          label: '地区',
          text: _profile.region,
        ),
      if (_profile.phone.isNotEmpty)
        ProfileInfoTile(
          icon: Icons.phone_outlined,
          label: '手机号',
          text: _profile.phone,
        ),
      if (_profile.email.isNotEmpty)
        ProfileInfoTile(
          icon: Icons.mail_outline,
          label: '邮箱',
          text: _profile.email,
        ),
      if (_profile.joinFullText.isNotEmpty)
        ProfileInfoTile(
          icon: Icons.event_outlined,
          label: '注册时间',
          text: _profile.joinFullText.replaceFirst('加入于 ', ''),
        ),
      if (_profile.ipRegion.isNotEmpty)
        ProfileInfoTile(
          icon: Icons.public,
          label: 'IP 属地',
          text: _profile.ipRegion,
        ),
    ];

    return ProfileCard(
      padding: const EdgeInsets.fromLTRB(16, 14, 16, 6),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const ProfileSectionTitle(title: '详细资料', icon: Icons.badge_outlined),
          const SizedBox(height: 12),
          if (tiles.isEmpty)
            const Padding(
              padding: EdgeInsets.only(bottom: 12),
              child: Text(
                '还没有填写更多资料，点击下方「编辑资料」补充吧',
                style: TextStyle(fontSize: 12.5, color: Color(0xFFA6B2C6)),
              ),
            )
          else
            for (var i = 0; i < tiles.length; i++)
              Padding(
                padding: const EdgeInsets.only(bottom: 12),
                child: tiles[i],
              ),
        ],
      ),
    );
  }

  Widget _worksCard() {
    final works = _profile.works.map((work) => work.path).toList();
    return ProfileCard(
      padding: const EdgeInsets.fromLTRB(16, 14, 16, 16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          ProfileSectionTitle(
            title: '作品',
            icon: Icons.photo_library_outlined,
            trailing: Container(
              padding: const EdgeInsets.symmetric(horizontal: 7, vertical: 1),
              decoration: BoxDecoration(
                color: const Color(0xFFEAF1FF),
                borderRadius: BorderRadius.circular(999),
              ),
              child: Text(
                '${works.length}',
                style: const TextStyle(
                  fontSize: 10.5,
                  fontWeight: FontWeight.w600,
                  color: AppTheme.primary,
                ),
              ),
            ),
          ),
          const SizedBox(height: 12),
          if (works.isEmpty)
            const ProfileEmptyHint(
              text: '还没有作品，上传第一个吧',
              icon: Icons.inbox_outlined,
            )
          else
            ProfileWorksGrid(
              works: works,
              onDelete: _deleteWork,
              onOpen: _previewWork,
            ),
          const SizedBox(height: 12),
          GestureDetector(
            onTap: _uploadWorks,
            behavior: HitTestBehavior.opaque,
            child: Container(
              height: 42,
              decoration: BoxDecoration(
                color: _uploadingWorks
                    ? const Color(0xFFF4F6FA)
                    : const Color(0xFFF7FAFF),
                borderRadius: BorderRadius.circular(12),
                border: Border.all(
                  color: const Color(0xFFCBDFFF),
                  style: BorderStyle.solid,
                ),
              ),
              child: Row(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  if (_uploadingWorks)
                    const SizedBox(
                      width: 14,
                      height: 14,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    )
                  else
                    const Icon(
                      Icons.add_photo_alternate_outlined,
                      size: 16,
                      color: AppTheme.primary,
                    ),
                  const SizedBox(width: 6),
                  Text(
                    _uploadingWorks ? '上传中…' : '上传作品',
                    style: const TextStyle(
                      fontSize: 12.5,
                      fontWeight: FontWeight.w500,
                      color: AppTheme.primary,
                    ),
                  ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }

  Widget _dock() {
    return Container(
      padding: EdgeInsets.fromLTRB(
        14,
        10,
        14,
        10 + MediaQuery.paddingOf(context).bottom,
      ),
      decoration: const BoxDecoration(
        gradient: LinearGradient(
          begin: Alignment.topCenter,
          end: Alignment.bottomCenter,
          colors: [Color(0x00F7F8FA), Color(0xFFF7F8FA)],
        ),
      ),
      child: Container(
        height: 54,
        decoration: BoxDecoration(
          color: Colors.white,
          borderRadius: BorderRadius.circular(999),
          border: Border.all(color: ProfileMetrics.line),
          boxShadow: const [
            BoxShadow(
              color: Color(0x142F6BFF),
              blurRadius: 20,
              offset: Offset(0, 8),
            ),
          ],
        ),
        child: Row(
          children: [
            Expanded(
              child: _dockButton(
                icon: Icons.edit_outlined,
                label: '编辑资料',
                onTap: _openEdit,
                primary: true,
              ),
            ),
            _dockSep(),
            Expanded(
              child: _dockButton(
                icon: Icons.lock_outline,
                label: '修改密码',
                onTap: _openChangePassword,
              ),
            ),
            _dockSep(),
            Expanded(
              child: _dockButton(
                icon: Icons.photo_camera_outlined,
                label: '更换头像',
                onTap: _changeAvatar,
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _dockSep() =>
      Container(width: 0.5, height: 18, color: ProfileMetrics.line);

  Widget _dockButton({
    required IconData icon,
    required String label,
    required VoidCallback onTap,
    bool primary = false,
  }) {
    final color = primary ? AppTheme.primary : const Color(0xFF334B73);
    return InkWell(
      onTap: onTap,
      borderRadius: BorderRadius.circular(999),
      child: Row(
        mainAxisAlignment: MainAxisAlignment.center,
        children: [
          Icon(icon, size: 15, color: color),
          const SizedBox(width: 5),
          Text(
            label,
            style: TextStyle(
              fontSize: 12.5,
              fontWeight: primary ? FontWeight.w600 : FontWeight.w500,
              color: color,
            ),
          ),
        ],
      ),
    );
  }

  Widget _banBanner() {
    return Container(
      margin: const EdgeInsets.only(bottom: 10),
      padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
      decoration: BoxDecoration(
        color: const Color(0xFFFEF2F2),
        borderRadius: BorderRadius.circular(12),
        border: Border.all(color: const Color(0xFFFCA5A5)),
      ),
      child: const Row(
        children: [
          Icon(Icons.block, size: 15, color: Color(0xFFB91C1C)),
          SizedBox(width: 8),
          Text(
            '该账号已被封禁，部分功能不可用',
            style: TextStyle(fontSize: 12.5, color: Color(0xFFB91C1C)),
          ),
        ],
      ),
    );
  }

  Widget _errorBanner() {
    return Container(
      margin: const EdgeInsets.only(bottom: 10),
      padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
      decoration: BoxDecoration(
        color: const Color(0xFFFFF4F4),
        borderRadius: BorderRadius.circular(12),
        border: Border.all(color: const Color(0xFFFBD9DA)),
      ),
      child: Row(
        children: [
          const Icon(Icons.info_outline, size: 15, color: Color(0xFFE5484D)),
          const SizedBox(width: 8),
          Expanded(
            child: Text(
              _error!,
              style: const TextStyle(fontSize: 12.5, color: Color(0xFFB4232A)),
            ),
          ),
          TextButton(
            onPressed: _load,
            style: TextButton.styleFrom(
              minimumSize: const Size(0, 26),
              padding: const EdgeInsets.symmetric(horizontal: 8),
              tapTargetSize: MaterialTapTargetSize.shrinkWrap,
            ),
            child: const Text('重试', style: TextStyle(fontSize: 12.5)),
          ),
        ],
      ),
    );
  }
}
