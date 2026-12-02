import 'package:material_ui/material_ui.dart';

import '../../data/models/profile_model.dart';
import '../../data/services/avatar_store.dart';
import '../../data/services/profile_service.dart';
import '../../theme/app_theme.dart';
import 'profile_meta.dart';
import 'widgets/change_password_sheet.dart';

/// 账号与安全：叠在当前页之上，不新开一层整页路由。
///
/// 内容只有两行 + 一段说明，做成整页会白付一次转场代价：用户看到的是
/// "整层被替换"，返回时整层再缩回去，手感很飘。底部弹层复用当前层级，
/// 背景只压一层遮罩，视觉上就是"从底下浮上来一块面板"。
Future<void> showAccountSecuritySheet(BuildContext context) {
  return showModalBottomSheet<void>(
    context: context,
    isScrollControlled: true,
    backgroundColor: Colors.transparent,
    barrierColor: const Color(0x7A0F172A),
    builder: (_) => const _AccountSecuritySheet(),
  );
}

class _AccountSecuritySheet extends StatelessWidget {
  const _AccountSecuritySheet();

  @override
  Widget build(BuildContext context) {
    // 上限压在 86% 屏高：内容少时贴着内容走，键盘弹出也不会顶到状态栏。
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
                    '账号与安全',
                    style: TextStyle(
                      fontSize: 16,
                      fontWeight: FontWeight.w600,
                      color: AppTheme.textPrimary,
                    ),
                  ),
                  const Spacer(),
                  IconButton(
                    onPressed: () => Navigator.of(context).pop(),
                    icon: const Icon(Icons.close, size: 19),
                    color: AppTheme.textSecondary,
                  ),
                ],
              ),
            ),
            const Divider(height: 0.5, color: Color(0xFFE9EDF3)),
            // Flexible + 可滚动内容：内容少于上限时贴着内容高度，多了就在面板内滚。
            const Flexible(child: AccountSecurityPage()),
          ],
        ),
      ),
    );
  }
}

/// 账号与安全：当前只开放「修改密码」与「修改邮箱」。
class AccountSecurityPage extends StatefulWidget {
  const AccountSecurityPage({super.key});

  @override
  State<AccountSecurityPage> createState() => _AccountSecurityPageState();
}

class _AccountSecurityPageState extends State<AccountSecurityPage> {
  final ProfileService _service = ProfileService();

  MyProfile _profile = const MyProfile();
  bool _loading = true;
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
    setState(() {
      _loading = false;
      if (result.isOk && result.data != null) {
        _profile = result.data!;
      } else {
        _error = result.message;
      }
    });
  }

  void _toast(String message) {
    if (!mounted) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(message)));
  }

  Future<void> _changePassword() async {
    final ok = await showChangePasswordSheet(context);
    if (ok && mounted) _toast('密码修改成功');
  }

  Future<void> _changeEmail() async {
    final updated = await showModalBottomSheet<MyProfile>(
      context: context,
      isScrollControlled: true,
      backgroundColor: Colors.transparent,
      builder: (_) => _ChangeEmailSheet(profile: _profile),
    );
    if (updated == null || !mounted) return;
    setState(() => _profile = updated);
    await AvatarStore.instance.applyProfileLocally(updated);
    _toast('邮箱修改成功');
  }

  @override
  Widget build(BuildContext context) {
    // 只负责内容：由 [showAccountSecuritySheet] 包成底部面板，不再自带
    // Scaffold / AppBar，避免"面板里再套一层页面"的层级嵌套。
    return SingleChildScrollView(
      padding: const EdgeInsets.fromLTRB(14, 14, 14, 24),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        mainAxisSize: MainAxisSize.min,
        children: [
          if (_error != null)
            Container(
              margin: const EdgeInsets.only(bottom: 12),
              padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
              decoration: BoxDecoration(
                color: const Color(0xFFFFF4F4),
                borderRadius: BorderRadius.circular(12),
                border: Border.all(color: const Color(0xFFFBD9DA)),
              ),
              child: Row(
                children: [
                  const Icon(
                    Icons.info_outline,
                    size: 15,
                    color: Color(0xFFE5484D),
                  ),
                  const SizedBox(width: 8),
                  Expanded(
                    child: Text(
                      _error!,
                      style: const TextStyle(
                        fontSize: 12.5,
                        color: Color(0xFFB4232A),
                      ),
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
            ),
          Container(
            decoration: BoxDecoration(
              color: Colors.white,
              borderRadius: BorderRadius.circular(16),
              border: Border.all(color: const Color(0xFFE9EDF3)),
            ),
            clipBehavior: Clip.antiAlias,
            child: Column(
              children: [
                _row(
                  icon: Icons.lock_outline,
                  title: '登录密码',
                  subtitle: '定期修改密码可以更好地保护账号安全',
                  value: '已设置',
                  onTap: _changePassword,
                ),
                const Divider(
                  height: 0.5,
                  indent: 52,
                  color: Color(0xFFF1F4F9),
                ),
                _row(
                  icon: Icons.mail_outline,
                  title: '邮箱',
                  subtitle: '用于登录、找回账号与接收安全通知',
                  value: _loading
                      ? '加载中…'
                      : (_profile.email.isEmpty ? '未绑定' : _profile.email),
                  onTap: _loading ? null : _changeEmail,
                ),
              ],
            ),
          ),
          const SizedBox(height: 12),
          const Padding(
            padding: EdgeInsets.symmetric(horizontal: 4),
            child: Text(
              '修改邮箱需要先验证当前密码，邮箱同时作为登录凭证，请使用本人常用邮箱。',
              style: TextStyle(
                fontSize: 11.5,
                height: 1.6,
                color: Color(0xFFA6B2C6),
              ),
            ),
          ),
          const SizedBox(height: 16),
          Container(
            padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 14),
            decoration: BoxDecoration(
              color: Colors.white,
              borderRadius: BorderRadius.circular(16),
              border: Border.all(color: const Color(0xFFE9EDF3)),
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                const Text(
                  '账户号',
                  style: TextStyle(
                    fontSize: 12,
                    fontWeight: FontWeight.w600,
                    color: Color(0xFF9AA8BF),
                  ),
                ),
                const SizedBox(height: 6),
                Text(
                  _profile.username.isEmpty ? '--' : _profile.username,
                  style: const TextStyle(
                    fontSize: 14,
                    fontWeight: FontWeight.w500,
                    color: AppTheme.textPrimary,
                  ),
                ),
                const SizedBox(height: 6),
                const Text(
                  '账户号注册后不可修改',
                  style: TextStyle(fontSize: 11.5, color: Color(0xFFA6B2C6)),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _row({
    required IconData icon,
    required String title,
    required String subtitle,
    required String value,
    VoidCallback? onTap,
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
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Row(
                      children: [
                        Text(
                          title,
                          style: const TextStyle(
                            fontSize: 14.5,
                            fontWeight: FontWeight.w500,
                            color: AppTheme.textPrimary,
                          ),
                        ),
                        const SizedBox(width: 8),
                        Flexible(
                          child: Text(
                            value,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: const TextStyle(
                              fontSize: 12,
                              color: Color(0xFF6B7A99),
                            ),
                          ),
                        ),
                      ],
                    ),
                    const SizedBox(height: 3),
                    Text(
                      subtitle,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        fontSize: 11.5,
                        color: Color(0xFFA6B2C6),
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(width: 6),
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

/// 修改邮箱：新邮箱 + 当前密码二次验证。
class _ChangeEmailSheet extends StatefulWidget {
  const _ChangeEmailSheet({required this.profile});

  final MyProfile profile;

  @override
  State<_ChangeEmailSheet> createState() => _ChangeEmailSheetState();
}

class _ChangeEmailSheetState extends State<_ChangeEmailSheet> {
  final ProfileService _service = ProfileService();
  final _emailCtrl = TextEditingController();
  final _passwordCtrl = TextEditingController();

  bool _obscure = true;
  bool _saving = false;
  String _error = '';

  @override
  void dispose() {
    _emailCtrl.dispose();
    _passwordCtrl.dispose();
    super.dispose();
  }

  bool get _canSubmit =>
      !_saving &&
      _emailCtrl.text.trim().isNotEmpty &&
      _passwordCtrl.text.trim().isNotEmpty;

  Future<void> _submit() async {
    if (!_canSubmit) return;
    final email = _emailCtrl.text.trim();
    if (!kEmailPattern.hasMatch(email)) {
      setState(() => _error = '请输入有效的邮箱地址');
      return;
    }
    if (email == widget.profile.email) {
      setState(() => _error = '新邮箱与当前邮箱相同');
      return;
    }

    setState(() {
      _saving = true;
      _error = '';
    });

    // 先验密码，避免拿到别人的登录态后直接改绑邮箱。
    final verified = await _service.verifyPassword(
      username: widget.profile.username,
      password: _passwordCtrl.text,
    );
    if (!verified.isOk) {
      if (!mounted) return;
      setState(() {
        _saving = false;
        _error = verified.message.isEmpty ? '密码验证失败' : verified.message;
      });
      return;
    }

    final result = await _service.updateEmail(email);
    if (!mounted) return;
    setState(() => _saving = false);
    if (!result.isOk) {
      setState(
        () => _error = result.message.isEmpty ? '邮箱修改失败' : result.message,
      );
      return;
    }
    Navigator.of(context).pop(widget.profile.copyWith(email: email));
  }

  @override
  Widget build(BuildContext context) {
    return Container(
      decoration: const BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.vertical(top: Radius.circular(18)),
      ),
      clipBehavior: Clip.antiAlias,
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Container(
            width: 36,
            height: 4,
            margin: const EdgeInsets.only(top: 10, bottom: 6),
            decoration: BoxDecoration(
              color: const Color(0xFFE2E8F0),
              borderRadius: BorderRadius.circular(2),
            ),
          ),
          Padding(
            padding: const EdgeInsets.fromLTRB(18, 4, 10, 10),
            child: Row(
              children: [
                const Icon(
                  Icons.mail_outline,
                  size: 17,
                  color: AppTheme.primary,
                ),
                const SizedBox(width: 7),
                const Text(
                  '修改邮箱',
                  style: TextStyle(
                    fontSize: 15,
                    fontWeight: FontWeight.w600,
                    color: AppTheme.textPrimary,
                  ),
                ),
                const Spacer(),
                IconButton(
                  onPressed: () => Navigator.of(context).pop(),
                  icon: const Icon(Icons.close, size: 19),
                  color: AppTheme.textSecondary,
                ),
              ],
            ),
          ),
          const Divider(height: 0.5, color: Color(0xFFE9EDF3)),
          Padding(
            padding: const EdgeInsets.fromLTRB(18, 16, 18, 10),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                _label('当前邮箱'),
                Text(
                  widget.profile.email.isEmpty ? '未绑定' : widget.profile.email,
                  style: const TextStyle(
                    fontSize: 13.5,
                    color: Color(0xFF6B7A99),
                  ),
                ),
                const SizedBox(height: 14),
                _label('新邮箱'),
                TextField(
                  controller: _emailCtrl,
                  keyboardType: TextInputType.emailAddress,
                  style: const TextStyle(fontSize: 14),
                  decoration: const InputDecoration(hintText: '请输入新的邮箱地址'),
                ),
                const SizedBox(height: 14),
                _label('当前密码'),
                TextField(
                  controller: _passwordCtrl,
                  obscureText: _obscure,
                  style: const TextStyle(fontSize: 14),
                  decoration: InputDecoration(
                    hintText: '请输入当前登录密码',
                    suffixIcon: IconButton(
                      onPressed: () => setState(() => _obscure = !_obscure),
                      icon: Icon(
                        _obscure ? Icons.visibility_off : Icons.visibility,
                        size: 17,
                        color: const Color(0xFF9AA6BA),
                      ),
                    ),
                  ),
                ),
                if (_error.isNotEmpty)
                  Padding(
                    padding: const EdgeInsets.only(top: 10),
                    child: Text(
                      _error,
                      style: const TextStyle(
                        fontSize: 12,
                        color: Color(0xFFE5484D),
                      ),
                    ),
                  ),
              ],
            ),
          ),
          const SizedBox(height: 6),
          Padding(
            padding: const EdgeInsets.fromLTRB(18, 8, 18, 16),
            child: SizedBox(
              width: double.infinity,
              height: 44,
              // 按钮可用态只跟随两个输入框：每个按键只重建按钮本身，
              // 不再 setState 整个弹窗。
              child: ListenableBuilder(
                listenable: Listenable.merge([_emailCtrl, _passwordCtrl]),
                builder: (context, _) => ElevatedButton(
                  onPressed: _canSubmit ? _submit : null,
                  style: ElevatedButton.styleFrom(
                    backgroundColor: AppTheme.primary,
                    disabledBackgroundColor: const Color(0xFFBFD2FF),
                    shape: RoundedRectangleBorder(
                      borderRadius: BorderRadius.circular(10),
                    ),
                  ),
                  child: _saving
                      ? const SizedBox(
                          width: 16,
                          height: 16,
                          child: CircularProgressIndicator(
                            strokeWidth: 2,
                            color: Colors.white,
                          ),
                        )
                      : const Text(
                          '确认修改',
                          style: TextStyle(
                            fontSize: 14,
                            fontWeight: FontWeight.w600,
                          ),
                        ),
                ),
              ),
            ),
          ),
          // 键盘抬升占位：viewInsets 订阅只落在这个小部件上，
          // 键盘动画每帧不再整弹窗重建。
          const _SheetKeyboardSpacer(),
        ],
      ),
    );
  }

  Widget _label(String text) {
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

/// 键盘抬升占位：viewInsets 订阅收缩到这一小块，键盘动画期间弹窗主体不重建。
class _SheetKeyboardSpacer extends StatelessWidget {
  const _SheetKeyboardSpacer();

  @override
  Widget build(BuildContext context) {
    final bottom = MediaQuery.viewInsetsOf(context).bottom;
    return SizedBox(height: bottom, width: double.infinity);
  }
}
