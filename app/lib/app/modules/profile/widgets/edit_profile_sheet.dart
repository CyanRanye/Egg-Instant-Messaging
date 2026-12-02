import 'package:material_ui/material_ui.dart';

import '../../../data/models/profile_model.dart';
import '../../../data/services/avatar_store.dart';
import '../../../data/services/profile_service.dart';
import '../../../theme/app_theme.dart';
import '../profile_meta.dart';

/// 打开「编辑资料」弹窗。保存成功后返回最新的资料，取消返回 null。
Future<MyProfile?> showEditProfileSheet(
  BuildContext context,
  MyProfile profile,
) {
  return showModalBottomSheet<MyProfile>(
    context: context,
    isScrollControlled: true,
    backgroundColor: Colors.transparent,
    builder: (_) => _EditProfileSheet(profile: profile),
  );
}

class _EditProfileSheet extends StatefulWidget {
  const _EditProfileSheet({required this.profile});

  final MyProfile profile;

  @override
  State<_EditProfileSheet> createState() => _EditProfileSheetState();
}

class _EditProfileSheetState extends State<_EditProfileSheet> {
  final ProfileService _service = ProfileService();

  late final TextEditingController _nickname = TextEditingController(
    text: widget.profile.nickname,
  );
  late final TextEditingController _age = TextEditingController(
    text: widget.profile.age > 0 ? '${widget.profile.age}' : '',
  );
  late final TextEditingController _phone = TextEditingController(
    text: widget.profile.phone,
  );
  late final TextEditingController _email = TextEditingController(
    text: widget.profile.email,
  );
  late final TextEditingController _bio = TextEditingController(
    text: widget.profile.bio,
  );

  late String _gender = widget.profile.gender.isEmpty
      ? 'SECRET'
      : widget.profile.gender;
  late String _region = widget.profile.region;

  String _nicknameError = '';
  String _phoneError = '';
  String _emailError = '';
  bool _saving = false;

  @override
  void dispose() {
    _nickname.dispose();
    _age.dispose();
    _phone.dispose();
    _email.dispose();
    _bio.dispose();
    super.dispose();
  }

  Future<void> _pickRegion() async {
    final picked = await showModalBottomSheet<String>(
      context: context,
      backgroundColor: Colors.transparent,
      isScrollControlled: true,
      builder: (ctx) => _RegionPicker(current: _region),
    );
    if (picked == null) return;
    setState(() => _region = picked);
  }

  Future<void> _save() async {
    if (_saving) return;
    setState(() {
      _nicknameError = '';
      _phoneError = '';
      _emailError = '';
    });

    final nickname = _nickname.text.trim();
    if (nickname.isEmpty) {
      setState(() => _nicknameError = '昵称不能为空');
      return;
    }
    if (nickname.runes.length > 36) {
      setState(() => _nicknameError = '昵称最多 36 个字符');
      return;
    }
    final phone = _phone.text.trim();
    if (phone.isNotEmpty && !kPhonePattern.hasMatch(phone)) {
      setState(() => _phoneError = '请输入有效的手机号码');
      return;
    }
    final email = _email.text.trim();
    if (email.isNotEmpty && !kEmailPattern.hasMatch(email)) {
      setState(() => _emailError = '请输入有效的邮箱地址');
      return;
    }
    final ageText = _age.text.trim();
    int? age;
    if (ageText.isNotEmpty) {
      age = int.tryParse(ageText);
      if (age == null || age < 1 || age > 120) {
        _toast('年龄需为 1 - 120 的整数');
        return;
      }
    }
    final bio = _bio.text.trim();
    if (containsUnsafeMarkup(bio) ||
        containsUnsafeMarkup(_region) ||
        containsUnsafeMarkup(phone) ||
        containsUnsafeMarkup(email)) {
      _toast('内容包含不安全的字符');
      return;
    }

    setState(() => _saving = true);
    final result = await _service.updateProfile(
      nickname: nickname,
      gender: _gender,
      age: age,
      region: _region,
      phone: phone,
      email: email,
      bio: bio,
    );
    if (!mounted) return;
    setState(() => _saving = false);

    if (!result.isOk) {
      final message = result.message;
      if (message.contains('邮箱')) {
        setState(() => _emailError = message);
      }
      _toast(message.isEmpty ? '保存失败' : message);
      return;
    }

    final updated = widget.profile.copyWith(
      nickname: nickname,
      gender: _gender,
      age: age ?? 0,
      region: _region,
      phone: phone,
      email: email,
      bio: bio,
    );
    await AvatarStore.instance.applyProfileLocally(updated);
    if (!mounted) return;
    Navigator.of(context).pop(updated);
  }

  void _toast(String message) {
    if (!mounted) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(message)));
  }

  @override
  Widget build(BuildContext context) {
    return Container(
      decoration: const BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.vertical(top: Radius.circular(18)),
      ),
      clipBehavior: Clip.antiAlias,
      constraints: BoxConstraints(
        maxHeight: MediaQuery.sizeOf(context).height * 0.86,
      ),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          _handle(),
          _header(),
          const Divider(height: 0.5, color: Color(0xFFE9EDF3)),
          Flexible(
            child: ListView(
              padding: const EdgeInsets.fromLTRB(18, 16, 18, 8),
              children: [
                _FieldBlock(
                  label: '昵称',
                  error: _nicknameError,
                  hintWidget: _NicknameHint(controller: _nickname),
                  child: TextField(
                    controller: _nickname,
                    maxLength: 36,
                    style: const TextStyle(fontSize: 14),
                    decoration: const InputDecoration(
                      hintText: '给自己取一个好听的名字吧~',
                      counterText: '',
                    ),
                  ),
                ),
                  const SizedBox(height: 14),
                  Row(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Expanded(
                        child: _FieldBlock(
                          label: '性别',
                          hint: ' ',
                          child: _GenderSelector(
                            value: _gender,
                            onChanged: (value) =>
                                setState(() => _gender = value),
                          ),
                        ),
                      ),
                      const SizedBox(width: 12),
                      Expanded(
                        child: _FieldBlock(
                          label: '年龄',
                          hint: ' ',
                          child: TextField(
                            controller: _age,
                            keyboardType: TextInputType.number,
                            maxLength: 3,
                            style: const TextStyle(fontSize: 14),
                            decoration: const InputDecoration(
                              hintText: '年龄',
                              counterText: '',
                            ),
                          ),
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 14),
                  _FieldBlock(
                    label: '手机号',
                    error: _phoneError,
                    child: TextField(
                      controller: _phone,
                      keyboardType: TextInputType.phone,
                      maxLength: 11,
                      style: const TextStyle(fontSize: 14),
                      decoration: const InputDecoration(
                        hintText: '11 位手机号码',
                        counterText: '',
                      ),
                    ),
                  ),
                  const SizedBox(height: 14),
                  _FieldBlock(
                    label: '地区',
                    hint: ' ',
                    child: GestureDetector(
                      behavior: HitTestBehavior.opaque,
                      onTap: _pickRegion,
                      child: Container(
                        height: 44,
                        padding: const EdgeInsets.symmetric(horizontal: 14),
                        decoration: BoxDecoration(
                          color: const Color(0xFFF4F6FA),
                          borderRadius: BorderRadius.circular(12),
                          border: Border.all(color: const Color(0xFFE6E9F0)),
                        ),
                        child: Row(
                          children: [
                            Expanded(
                              child: Text(
                                _region.isEmpty ? '请选择省份' : _region,
                                style: TextStyle(
                                  fontSize: 14,
                                  color: _region.isEmpty
                                      ? const Color(0xFFA6B2C6)
                                      : AppTheme.textPrimary,
                                ),
                              ),
                            ),
                            const Icon(
                              Icons.keyboard_arrow_down,
                              size: 18,
                              color: Color(0xFF9AA8BF),
                            ),
                          ],
                        ),
                      ),
                    ),
                  ),
                  const SizedBox(height: 14),
                  _FieldBlock(
                    label: '邮箱（登录凭证）',
                    error: _emailError,
                    child: TextField(
                      controller: _email,
                      keyboardType: TextInputType.emailAddress,
                      style: const TextStyle(fontSize: 14),
                      decoration: const InputDecoration(hintText: '您的邮箱地址'),
                    ),
                  ),
                  const SizedBox(height: 14),
                  _FieldBlock(
                    label: '个人简介',
                    hint: ' ',
                    child: TextField(
                      controller: _bio,
                      maxLines: 4,
                      maxLength: 200,
                      style: const TextStyle(fontSize: 14, height: 1.5),
                      decoration: const InputDecoration(
                        hintText: '介绍一下自己吧...',
                        counterText: '',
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
                        : () => Navigator.of(context).pop(),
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
                  child: ElevatedButton(
                    onPressed: _saving ? null : _save,
                    style: ElevatedButton.styleFrom(
                      minimumSize: const Size(0, 44),
                      backgroundColor: AppTheme.primary,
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
                            '保存更改',
                            style: TextStyle(
                              fontSize: 14,
                              fontWeight: FontWeight.w600,
                            ),
                          ),
                  ),
                ),
              ],
            ),
          ),
          // 键盘抬升占位：viewInsets 订阅只落在这一个小部件上，
          // 键盘动画每帧不再整弹窗重建（与修改密码弹窗同款处理）。
          const _SheetKeyboardSpacer(),
        ],
      ),
    );
  }

  Widget _handle() {
    return Container(
      width: 36,
      height: 4,
      margin: const EdgeInsets.only(top: 10, bottom: 6),
      decoration: BoxDecoration(
        color: const Color(0xFFE2E8F0),
        borderRadius: BorderRadius.circular(2),
      ),
    );
  }

  Widget _header() {
    return Padding(
      padding: const EdgeInsets.fromLTRB(18, 4, 10, 10),
      child: Row(
        children: [
          const Icon(Icons.edit_outlined, size: 17, color: AppTheme.primary),
          const SizedBox(width: 7),
          const Text(
            '编辑资料',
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
    );
  }
}

/// 表单块：标签 + 控件 + 提示 / 错误。
class _FieldBlock extends StatelessWidget {
  const _FieldBlock({
    required this.label,
    required this.child,
    this.hint,
    this.hintWidget,
    this.error,
  });

  final String label;
  final Widget child;

  /// 静态提示文案；与 [hintWidget] 二选一。
  final String? hint;

  /// 动态提示（如昵称字数）：用独立小部件，避免整弹窗跟着输入重建。
  final Widget? hintWidget;
  final String? error;

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          label,
          style: const TextStyle(
            fontSize: 12.5,
            fontWeight: FontWeight.w500,
            color: Color(0xFF4A5A78),
          ),
        ),
        const SizedBox(height: 6),
        child,
        if (error != null && error!.isNotEmpty)
          Padding(
            padding: const EdgeInsets.only(top: 5),
            child: Text(
              error!,
              style: const TextStyle(fontSize: 11.5, color: Color(0xFFE5484D)),
            ),
          )
        else if (hintWidget != null)
          Padding(
            padding: const EdgeInsets.only(top: 5),
            child: hintWidget!,
          )
        else if (hint != null && hint!.trim().isNotEmpty)
          Padding(
            padding: const EdgeInsets.only(top: 5),
            child: Text(
              hint!,
              style: const TextStyle(fontSize: 11, color: Color(0xFFA6B2C6)),
            ),
          ),
      ],
    );
  }
}

/// 昵称字数实时提示：监听昵称控制器，输入时只重建这一行文字。
class _NicknameHint extends StatefulWidget {
  const _NicknameHint({required this.controller});

  final TextEditingController controller;

  @override
  State<_NicknameHint> createState() => _NicknameHintState();
}

class _NicknameHintState extends State<_NicknameHint> {
  @override
  void initState() {
    super.initState();
    widget.controller.addListener(_onChanged);
  }

  @override
  void didUpdateWidget(_NicknameHint oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.controller != widget.controller) {
      oldWidget.controller.removeListener(_onChanged);
      widget.controller.addListener(_onChanged);
    }
  }

  @override
  void dispose() {
    widget.controller.removeListener(_onChanged);
    super.dispose();
  }

  void _onChanged() {
    if (mounted) setState(() {});
  }

  @override
  Widget build(BuildContext context) {
    final length = widget.controller.text.trim().runes.length;
    return Text(
      '最多 36 个字符（$length/36），不限语言；账户号注册后不可修改',
      style: const TextStyle(fontSize: 11, color: Color(0xFFA6B2C6)),
    );
  }
}

/// 底部弹窗通用键盘占位：viewInsets 订阅收缩到这一小块，
/// 键盘动画期间弹窗主体不重建（与修改密码弹窗同款）。
class _SheetKeyboardSpacer extends StatelessWidget {
  const _SheetKeyboardSpacer();

  @override
  Widget build(BuildContext context) {
    final bottom = MediaQuery.viewInsetsOf(context).bottom;
    return SizedBox(height: bottom, width: double.infinity);
  }
}

/// 性别三选一。
class _GenderSelector extends StatelessWidget {
  const _GenderSelector({required this.value, required this.onChanged});

  final String value;
  final ValueChanged<String> onChanged;

  static const _options = <String, String>{
    'SECRET': '保密',
    'MALE': '男',
    'FEMALE': '女',
  };

  @override
  Widget build(BuildContext context) {
    return Container(
      height: 44,
      padding: const EdgeInsets.all(3),
      decoration: BoxDecoration(
        color: const Color(0xFFF4F6FA),
        borderRadius: BorderRadius.circular(12),
        border: Border.all(color: const Color(0xFFE6E9F0)),
      ),
      child: Row(
        children: [
          for (final entry in _options.entries)
            Expanded(
              child: GestureDetector(
                behavior: HitTestBehavior.opaque,
                onTap: () => onChanged(entry.key),
                child: AnimatedContainer(
                  duration: const Duration(milliseconds: 150),
                  curve: Curves.easeOut,
                  decoration: BoxDecoration(
                    color: value == entry.key
                        ? Colors.white
                        : Colors.transparent,
                    borderRadius: BorderRadius.circular(9),
                    boxShadow: value == entry.key
                        ? const [
                            BoxShadow(
                              color: Color(0x14707A90),
                              blurRadius: 5,
                              offset: Offset(0, 1),
                            ),
                          ]
                        : null,
                  ),
                  child: Center(
                    child: Text(
                      entry.value,
                      style: TextStyle(
                        fontSize: 12.5,
                        fontWeight: value == entry.key
                            ? FontWeight.w600
                            : FontWeight.w400,
                        color: value == entry.key
                            ? AppTheme.primary
                            : const Color(0xFF7C879B),
                      ),
                    ),
                  ),
                ),
              ),
            ),
        ],
      ),
    );
  }
}

/// 省份选择器。
class _RegionPicker extends StatelessWidget {
  const _RegionPicker({required this.current});

  final String current;

  @override
  Widget build(BuildContext context) {
    return FractionallySizedBox(
      heightFactor: 0.72,
      child: Container(
        decoration: const BoxDecoration(
          color: Colors.white,
          borderRadius: BorderRadius.vertical(top: Radius.circular(18)),
        ),
        clipBehavior: Clip.antiAlias,
        child: Column(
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
            const Padding(
              padding: EdgeInsets.only(bottom: 8),
              child: Text(
                '选择地区',
                style: TextStyle(
                  fontSize: 15,
                  fontWeight: FontWeight.w600,
                  color: AppTheme.textPrimary,
                ),
              ),
            ),
            const Divider(height: 0.5, color: Color(0xFFE9EDF3)),
            Expanded(
              child: ListView.builder(
                itemCount: kProfileRegions.length,
                itemBuilder: (context, index) {
                  final region = kProfileRegions[index];
                  final selected = region == current;
                  return InkWell(
                    onTap: () => Navigator.of(context).pop(region),
                    child: Container(
                      height: 46,
                      padding: const EdgeInsets.symmetric(horizontal: 18),
                      decoration: const BoxDecoration(
                        border: Border(
                          bottom: BorderSide(
                            color: Color(0xFFF1F4F9),
                            width: 0.5,
                          ),
                        ),
                      ),
                      child: Row(
                        children: [
                          Expanded(
                            child: Text(
                              region,
                              style: TextStyle(
                                fontSize: 13.5,
                                color: selected
                                    ? AppTheme.primary
                                    : AppTheme.textPrimary,
                                fontWeight: selected
                                    ? FontWeight.w600
                                    : FontWeight.w400,
                              ),
                            ),
                          ),
                          if (selected)
                            const Icon(
                              Icons.check,
                              size: 16,
                              color: AppTheme.primary,
                            ),
                        ],
                      ),
                    ),
                  );
                },
              ),
            ),
          ],
        ),
      ),
    );
  }
}
