import 'package:material_ui/material_ui.dart';

import '../../../data/services/profile_service.dart';
import '../../../theme/app_theme.dart';
import '../profile_meta.dart';

/// 打开「修改密码」弹窗。修改成功返回 true。
Future<bool> showChangePasswordSheet(BuildContext context) async {
  final result = await showModalBottomSheet<bool>(
    context: context,
    isScrollControlled: true,
    backgroundColor: Colors.transparent,
    builder: (_) => const _ChangePasswordSheet(),
  );
  return result ?? false;
}

class _ChangePasswordSheet extends StatefulWidget {
  const _ChangePasswordSheet();

  @override
  State<_ChangePasswordSheet> createState() => _ChangePasswordSheetState();
}

class _ChangePasswordSheetState extends State<_ChangePasswordSheet> {
  final ProfileService _service = ProfileService();

  final _oldCtrl = TextEditingController();
  final _newCtrl = TextEditingController();
  final _confirmCtrl = TextEditingController();

  bool _obscureOld = true;
  bool _obscureNew = true;
  bool _saving = false;
  String _error = '';

  @override
  void dispose() {
    _oldCtrl.dispose();
    _newCtrl.dispose();
    _confirmCtrl.dispose();
    super.dispose();
  }

  bool _canSubmitNow() =>
      !_saving &&
      _oldCtrl.text.trim().isNotEmpty &&
      PasswordChecks.of(_newCtrl.text, _confirmCtrl.text).allOk;

  Future<void> _submit() async {
    if (!_canSubmitNow()) return;
    setState(() {
      _saving = true;
      _error = '';
    });
    final result = await _service.changePassword(
      oldPassword: _oldCtrl.text,
      newPassword: _newCtrl.text,
    );
    if (!mounted) return;
    setState(() => _saving = false);
    if (!result.isOk) {
      setState(
        () => _error = result.message.isEmpty ? '修改密码失败' : result.message,
      );
      return;
    }
    Navigator.of(context).pop(true);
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
                  Icons.lock_outline,
                  size: 17,
                  color: AppTheme.primary,
                ),
                const SizedBox(width: 7),
                const Text(
                  '修改密码',
                  style: TextStyle(
                    fontSize: 15,
                    fontWeight: FontWeight.w600,
                    color: AppTheme.textPrimary,
                  ),
                ),
                const Spacer(),
                IconButton(
                  onPressed: () => Navigator.of(context).pop(false),
                  icon: const Icon(Icons.close, size: 19),
                  color: AppTheme.textSecondary,
                ),
              ],
            ),
          ),
          const Divider(height: 0.5, color: Color(0xFFE9EDF3)),
          Flexible(
            child: ListView(
              shrinkWrap: true,
              padding: const EdgeInsets.fromLTRB(18, 16, 18, 8),
              children: [
                _label('原密码'),
                _passwordField(
                  controller: _oldCtrl,
                  hint: '请输入当前密码',
                  obscure: _obscureOld,
                  onToggle: () => setState(() => _obscureOld = !_obscureOld),
                ),
                const SizedBox(height: 14),
                _label('新密码'),
                _passwordField(
                  controller: _newCtrl,
                  hint: '包含大小写字母和数字，至少 8 位',
                  obscure: _obscureNew,
                  onToggle: () => setState(() => _obscureNew = !_obscureNew),
                ),
                // 强度校验区独立成小部件：每敲一个字符只重建它自己，
                // 不再 setState 整个弹窗（之前每个按键都全量 rebuild，
                // 弹窗内容一多就明显卡）。
                _LiveChecks(newCtrl: _newCtrl, confirmCtrl: _confirmCtrl),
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
          const Divider(height: 0.5, color: Color(0xFFE9EDF3)),
          Padding(
            padding: const EdgeInsets.fromLTRB(18, 12, 18, 16),
            child: Row(
              children: [
                Expanded(
                  child: OutlinedButton(
                    onPressed: _saving
                        ? null
                        : () => Navigator.of(context).pop(false),
                    style: OutlinedButton.styleFrom(
                      minimumSize: const Size(0, 44),
                      foregroundColor: AppTheme.textSecondary,
                      side: const BorderSide(color: Color(0xFFDBE3EF)),
                      shape: RoundedRectangleBorder(
                        borderRadius: BorderRadius.circular(10),
                      ),
                    ),
                    child: const Text('取消', style: TextStyle(fontSize: 14)),
                  ),
                ),
                const SizedBox(width: 12),
                Expanded(
                  flex: 2,
                  child: ListenableBuilder(
                    listenable: Listenable.merge([
                      _oldCtrl,
                      _newCtrl,
                      _confirmCtrl,
                    ]),
                    builder: (context, _) {
                      final enabled = _canSubmitNow();
                      return ElevatedButton(
                        onPressed: enabled ? _submit : null,
                        style: ElevatedButton.styleFrom(
                          minimumSize: const Size(0, 44),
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
                      );
                    },
                  ),
                ),
              ],
            ),
          ),
          // 键盘抬升占位：Scaffold 未关闭 resize，底部弹窗靠这段高度顶到键盘上。
          // 放在最后一格且只在这里读 viewInsets —— 键盘动画每帧只重建
          // 这个 SizedBox，弹窗其余子树（输入框/校验区/按钮）完全不参与。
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

  Widget _passwordField({
    required TextEditingController controller,
    required String hint,
    required bool obscure,
    required VoidCallback onToggle,
  }) {
    return TextField(
      controller: controller,
      obscureText: obscure,
      style: const TextStyle(fontSize: 14),
      decoration: InputDecoration(
        hintText: hint,
        suffixIcon: IconButton(
          onPressed: onToggle,
          icon: Icon(
            obscure ? Icons.visibility_off : Icons.visibility,
            size: 17,
            color: const Color(0xFF9AA6BA),
          ),
        ),
      ),
    );
  }
}

/// 实时密码校验区：强度四项检查 + 强度文案 + 确认新密码输入框 + 一致性检查。
/// 监听两个控制器，只有输入变化时重建这一小块。
class _LiveChecks extends StatefulWidget {
  const _LiveChecks({required this.newCtrl, required this.confirmCtrl});

  final TextEditingController newCtrl;
  final TextEditingController confirmCtrl;

  @override
  State<_LiveChecks> createState() => _LiveChecksState();
}

class _LiveChecksState extends State<_LiveChecks> {
  @override
  void initState() {
    super.initState();
    widget.newCtrl.addListener(_onChanged);
    widget.confirmCtrl.addListener(_onChanged);
  }

  @override
  void didUpdateWidget(_LiveChecks oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.newCtrl != widget.newCtrl) {
      oldWidget.newCtrl.removeListener(_onChanged);
      widget.newCtrl.addListener(_onChanged);
    }
    if (oldWidget.confirmCtrl != widget.confirmCtrl) {
      oldWidget.confirmCtrl.removeListener(_onChanged);
      widget.confirmCtrl.addListener(_onChanged);
    }
  }

  @override
  void dispose() {
    widget.newCtrl.removeListener(_onChanged);
    widget.confirmCtrl.removeListener(_onChanged);
    super.dispose();
  }

  void _onChanged() {
    if (mounted) setState(() {});
  }

  @override
  Widget build(BuildContext context) {
    final checks = PasswordChecks.of(
      widget.newCtrl.text,
      widget.confirmCtrl.text,
    );
    final newPassword = widget.newCtrl.text;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        const SizedBox(height: 10),
        Wrap(
          spacing: 14,
          runSpacing: 6,
          children: [
            _check('至少 8 个字符', checks.lengthOk),
            _check('包含大写字母', checks.uppercase),
            _check('包含小写字母', checks.lowercase),
            _check('包含至少 1 位数字', checks.number),
          ],
        ),
        if (newPassword.isNotEmpty)
          Padding(
            padding: const EdgeInsets.only(top: 8),
            child: Text(
              PasswordChecks.strengthLabel(newPassword),
              style: TextStyle(
                fontSize: 11.5,
                fontWeight: FontWeight.w600,
                color: PasswordChecks.strengthColor(newPassword),
              ),
            ),
          ),
        const SizedBox(height: 14),
        Padding(
          padding: const EdgeInsets.only(bottom: 6),
          child: Text(
            '确认新密码',
            style: const TextStyle(
              fontSize: 12.5,
              fontWeight: FontWeight.w500,
              color: Color(0xFF4A5A78),
            ),
          ),
        ),
        TextField(
          controller: widget.confirmCtrl,
          obscureText: true,
          style: const TextStyle(fontSize: 14),
          decoration: const InputDecoration(
            hintText: '再次输入新密码',
          ),
        ),
        const SizedBox(height: 8),
        _check('两次输入一致', checks.match),
      ],
    );
  }

  Widget _check(String text, bool pass) {
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        Icon(
          pass ? Icons.check_circle : Icons.cancel,
          size: 11,
          color: pass ? const Color(0xFF15A34A) : const Color(0xFFCBD5E1),
        ),
        const SizedBox(width: 4),
        Text(
          text,
          style: TextStyle(
            fontSize: 11.5,
            color: pass ? const Color(0xFF15A34A) : const Color(0xFFA6B2C6),
          ),
        ),
      ],
    );
  }
}

/// 底部弹窗通用键盘占位：把 viewInsets 的订阅范围收缩到这一小块，
/// 键盘动画期间弹窗主体不重建（对齐登录页 _KeyboardInsetSpacer 的做法）。
class _SheetKeyboardSpacer extends StatelessWidget {
  const _SheetKeyboardSpacer();

  @override
  Widget build(BuildContext context) {
    final bottom = MediaQuery.viewInsetsOf(context).bottom;
    return SizedBox(height: bottom, width: double.infinity);
  }
}
