import 'dart:async';

import 'package:flutter/gestures.dart';
import 'package:get/get.dart';
import 'package:material_ui/material_ui.dart';

import '../captcha/captcha_page.dart';
import '../../data/services/auth_service.dart';
import '../../data/services/captcha_service.dart';
import '../../data/services/session_service.dart';
import '../../routes/app_routes.dart';

/// 登录页配色：与 Web 端 AuthPanel.vue 的 CSS 变量保持一致。
class _L {
  _L._();

  static const Color accent = Color(0xFF2F6BFF);
  static const Color accentSoft = Color(0xFFF0F5FF);
  static const Color text = Color(0xFF1F2430);
  static const Color text2 = Color(0xFF8A91A0);
  static const Color text3 = Color(0xFFADB3C0);
  static const Color formText = Color(0xFF5B6270);
  static const Color line = Color(0xFFEDEFF3);
  static const Color inputLine = Color(0xFFE6E9F0);
  static const Color inputFill = Color(0xFFFAFBFC);
  static const Color placeholder = Color(0xFFB9BFCB);
  static const Color success = Color(0xFF15A34A);
  static const Color danger = Color(0xFFE5484D);
}

class LoginController extends GetxController {
  LoginController() : _auth = AuthService();

  static const int modePassword = 0;
  static const int modeEmail = 1;
  static const int modeRegister = 2;

  final AuthService _auth;

  final mode = modePassword.obs;
  final loading = false.obs;
  final sendingCode = false.obs;
  final message = ''.obs;
  final messageIsSuccess = false.obs;
  final obscure = true.obs;
  final agreed = false.obs;
  final rememberMe = false.obs;
  final captchaVerified = false.obs;
  final Rx<CaptchaResult?> captcha = Rx<CaptchaResult?>(null);
  final countdown = 0.obs;

  /// 时间段问候语（与 Web 端 getGreeting() 一致）
  final greeting = '欢迎回来'.obs;
  final subtitle = '我们已为您准备好一切'.obs;

  final account = ''.obs;
  final password = ''.obs;
  final nickname = ''.obs;
  final confirmPassword = ''.obs;
  final emailCode = ''.obs;

  final accountCtrl = TextEditingController();
  final passwordCtrl = TextEditingController();
  final nicknameCtrl = TextEditingController();
  final confirmCtrl = TextEditingController();
  final codeCtrl = TextEditingController();

  Timer? _timer;

  // ---- 校验规则：与 Web 端 AuthPanel.vue 对齐 ----
  static final RegExp _chinese = RegExp(r'[\u4e00-\u9fa5]');
  static final RegExp _forbidden = RegExp(r'''['"\\;<>=\-#*/|&$`^{}?+=%\s]''');
  static final RegExp _dangerousChars = RegExp(r'''["'<>;]''');
  static final RegExp _usernameAllowed = RegExp(r'^[A-Za-z0-9_]+$');
  static final RegExp _sqlKeyword = RegExp(
    r'\b(select|insert|update|delete|drop|alter|create|exec|execute|union|where|and|or|not|null|having|group by|order by|from|into|values|set|table|database|schema|procedure|function|trigger|view|index|constraint|foreign key|primary key)\b',
    caseSensitive: false,
  );
  static final RegExp _unsafeKeyword = RegExp(
    r'\b(select|insert|update|delete|drop|union|or|and|exec|execute|truncate|create|alter|shutdown|waitfor|delay|char|convert|cast|null|set|from|where|xp_\w*)\b',
    caseSensitive: false,
  );

  @override
  void onInit() {
    super.onInit();
    final remembered = SessionService.instance.rememberedUsername;
    if (remembered != null && remembered.isNotEmpty) {
      accountCtrl.text = remembered;
      account.value = remembered;
      rememberMe.value = true;
    }
    agreed.value = SessionService.instance.agreedToTerms;
    _setGreeting();
  }

  @override
  void onClose() {
    _timer?.cancel();
    accountCtrl.dispose();
    passwordCtrl.dispose();
    nicknameCtrl.dispose();
    confirmCtrl.dispose();
    codeCtrl.dispose();
    super.onClose();
  }

  void _setGreeting() {
    final now = DateTime.now();
    final hour = now.hour + now.minute / 60.0;
    late final String g;
    late final String s;
    if (hour >= 6 && hour < 8) {
      g = '晨光熹微';
      s = '今天也是元气满满的一天呢~';
    } else if (hour >= 8 && hour < 11.5) {
      g = '上午好';
      s = '消息已整装待发，随时准备为您传递';
    } else if (hour >= 11.5 && hour < 13.67) {
      g = '中午好';
      s = '午休时间，别忘了回复重要消息';
    } else if (hour >= 13.67 && hour < 17) {
      g = '下午好';
      s = '高效沟通可以事半功倍，已为您准备好一切';
    } else if (hour >= 17 && hour < 19) {
      g = '傍晚好';
      s = '忙碌了一天，和朋友分享今日趣事吧';
    } else if (hour >= 19 && hour < 22) {
      g = '晚上好';
      s = '夜晚的时光，最适合和重要的人聊聊天了~';
    } else {
      g = '夜深了';
      s = '早点休息对身体更好哦';
    }
    greeting.value = g;
    subtitle.value = s;
  }

  void switchMode(int value) {
    if (mode.value == value) return;
    mode.value = value;
    message.value = '';
    emailCode.value = '';
    // 验证码是一次性的，切换登录方式后必须重新获取
    captcha.value = null;
    captchaVerified.value = false;
    codeCtrl.clear();
  }

  void setAgreed(bool value) {
    agreed.value = value;
    unawaited(SessionService.instance.setAgreedToTerms(value));
  }

  /// 输入时剔除中文（与 Web filterInput/filterPassword 一致），
  /// 其余字符在提交时统一做合法性校验并给出提示，避免静默吞字符导致密码对不上。
  void onAccountChanged(String value) {
    final filtered = value.replaceAll(_chinese, '');
    if (filtered != value) {
      accountCtrl.value = TextEditingValue(
        text: filtered,
        selection: TextSelection.collapsed(offset: filtered.length),
      );
    }
    account.value = filtered;
  }

  void onPasswordChanged(String value) {
    final filtered = value.replaceAll(_chinese, '');
    if (filtered != value) {
      passwordCtrl.value = TextEditingValue(
        text: filtered,
        selection: TextSelection.collapsed(offset: filtered.length),
      );
    }
    password.value = filtered;
  }

  void onEmailCodeChanged(String value) {
    final filtered = value
        .replaceAll(RegExp(r'\D'), '')
        .substring(0, value.length > 6 ? 6 : value.length);
    if (filtered != value) {
      codeCtrl.value = TextEditingValue(
        text: filtered,
        selection: TextSelection.collapsed(offset: filtered.length),
      );
    }
    emailCode.value = filtered;
  }

  void onUsernameRegisterChanged(String value) {
    final filtered = value.replaceAll(_chinese, '');
    if (filtered.length > 20) {
      final clipped = filtered.substring(0, 20);
      accountCtrl.value = TextEditingValue(
        text: clipped,
        selection: TextSelection.collapsed(offset: clipped.length),
      );
      account.value = clipped;
      _fail('账户号最多 20 个字符');
      return;
    }
    if (filtered != value) {
      accountCtrl.value = TextEditingValue(
        text: filtered,
        selection: TextSelection.collapsed(offset: filtered.length),
      );
    }
    account.value = filtered;
    if (filtered.isEmpty || _usernameAllowed.hasMatch(filtered)) {
      message.value = '';
    } else {
      _fail('账户号只能使用字母、数字和下划线');
    }
  }

  void onNicknameChanged(String value) {
    if (value.runes.length > 36) {
      final clipped = String.fromCharCodes(value.runes.take(36));
      nicknameCtrl.value = TextEditingValue(
        text: clipped,
        selection: TextSelection.collapsed(offset: clipped.length),
      );
      nickname.value = clipped;
      _fail('昵称最多 36 个字符');
      return;
    }
    nickname.value = value;
  }

  void _ok(String text) {
    message.value = text;
    messageIsSuccess.value = true;
  }

  void _fail(String text) {
    message.value = text;
    messageIsSuccess.value = false;
  }

  static String? validateCredential(String value, String label) {
    if (_chinese.hasMatch(value)) return '$label不能包含中文';
    if (_forbidden.hasMatch(value)) {
      return "$label包含非法字符（如：' \" ; < > 等）";
    }
    if (_sqlKeyword.hasMatch(value)) return '$label检测到可疑关键词';
    return null;
  }

  bool get hasUpper => password.value.contains(RegExp(r'[A-Z]'));
  bool get hasLower => password.value.contains(RegExp(r'[a-z]'));
  bool get hasDigit => password.value.contains(RegExp(r'\d'));
  bool get lengthOk => password.value.length >= 8;
  bool get confirmOk =>
      confirmPassword.value == password.value && password.value.isNotEmpty;
  bool get registerValid =>
      account.value.trim().isNotEmpty &&
      nickname.value.trim().runes.length <= 36 &&
      lengthOk &&
      hasUpper &&
      hasLower &&
      hasDigit &&
      !_unsafeKeyword.hasMatch(password.value) &&
      confirmOk;

  Future<void> openCaptcha() async {
    final result = await Get.to<CaptchaResult>(() => const CaptchaPage());
    if (result != null && result.isValid) {
      captcha.value = result;
      captchaVerified.value = true;
      _ok('安全验证通过');
    }
  }

  void startCountdown() {
    _timer?.cancel();
    countdown.value = 60;
    _timer = Timer.periodic(const Duration(seconds: 1), (timer) {
      countdown.value--;
      if (countdown.value <= 0) timer.cancel();
    });
  }

  Future<void> sendCode() async {
    if (countdown.value > 0 || sendingCode.value) return;
    final u = account.value.trim();
    if (u.isEmpty) {
      _fail('请先输入账户号');
      return;
    }
    final credentialError = validateCredential(u, '账户号');
    if (credentialError != null) {
      _fail(credentialError);
      return;
    }
    sendingCode.value = true;
    final result = await _auth.sendEmailCode(u);
    sendingCode.value = false;
    if (result.isOk) {
      startCountdown();
      _ok(result.message.isEmpty ? '验证码已发送到您的邮箱' : result.message);
    } else {
      _fail(result.message);
    }
  }

  /// 登录前的纯校验（不依赖任何服务，便于回归测试）。
  /// 关键：空密码必须在发请求前拦截，否则后端会按密码错误累计次数并锁号。
  static String? validateLoginInput(String rawAccount, String rawPassword) {
    final u = rawAccount.trim();
    final p = rawPassword;
    if (u.isEmpty) return '请输入账户号';
    if (p.trim().isEmpty) return '请输入密码';
    final uError = validateCredential(u, '账户号');
    if (uError != null) return uError;
    final pError = validateCredential(p, '密码');
    if (pError != null) return pError;
    return null;
  }

  bool _validateCredentials() {
    final error = validateLoginInput(account.value, password.value);
    if (error != null) {
      _fail(error);
      return false;
    }
    return true;
  }

  bool _validateEmail() {
    final u = account.value.trim();
    if (u.isEmpty) {
      _fail('请输入账户号');
      return false;
    }
    final uError = validateCredential(u, '账户号');
    if (uError != null) {
      _fail(uError);
      return false;
    }
    if (emailCode.value.trim().length != 6) {
      _fail('请输入完整的6位验证码');
      return false;
    }
    return true;
  }

  bool _validateRegister() {
    final u = account.value.trim();
    if (u.isEmpty) {
      _fail('请输入账户号');
      return false;
    }
    if (u.runes.length > 20) {
      _fail('账户号最多 20 个字符');
      return false;
    }
    if (!_usernameAllowed.hasMatch(u) || _chinese.hasMatch(u)) {
      _fail('账户号不能包含中文，只能使用字母、数字和下划线');
      return false;
    }
    if (_unsafeKeyword.hasMatch(u)) {
      _fail('账户号包含不安全字符');
      return false;
    }
    if (nickname.value.trim().runes.length > 36) {
      _fail('昵称最多 36 个字符');
      return false;
    }
    if (_unsafeKeyword.hasMatch(password.value)) {
      _fail('密码包含不安全字符');
      return false;
    }
    if (_dangerousChars.hasMatch(password.value)) {
      _fail('密码不能包含引号、尖括号或分号');
      return false;
    }
    if (!registerValid) {
      _fail('请满足所有密码要求');
      return false;
    }
    return true;
  }

  Future<bool> _ensureAgreementAndCaptcha() async {
    if (!agreed.value) {
      _fail('请先阅读并同意《用户协议》和《隐私政策》');
      return false;
    }
    if (!captchaVerified.value) {
      await openCaptcha();
      if (!captchaVerified.value) return false;
    }
    return true;
  }

  bool _checkingOnline = false;

  /// 登录前检查账号是否已在其他设备在线。
  ///
  /// 若在线且设备不同，让用户确认是否顶号；确认后由登录接口的
  /// userOnline 自动踢掉旧设备（与 Web 端交互一致）。
  /// 查询失败不阻断登录，避免网络抖动导致完全无法登录。
  Future<bool> _confirmKickOtherDevice() async {
    if (_checkingOnline) return false;
    _checkingOnline = true;
    try {
      final result = await _auth.checkOnline(account.value);
      if (!result.isOk || result.data == null) return true;
      final data = result.data!;
      if (data['isOnline'] != true) return true;

      final remoteDevice = data['deviceId']?.toString();
      final localDevice = SessionService.instance.deviceId;
      // 本机上一会话未正常登出（deviceId 相同），直接登录即可，不必顶自己
      if (remoteDevice == null || remoteDevice == localDevice) return true;

      final hostContext = Get.context;
      if (hostContext == null || !hostContext.mounted) return true;
      final confirmed = await showDialog<bool>(
        context: hostContext,
        barrierDismissible: false,
        builder: (ctx) => AlertDialog(
          backgroundColor: Colors.white,
          surfaceTintColor: Colors.transparent,
          shape: RoundedRectangleBorder(
            borderRadius: BorderRadius.circular(16),
            side: const BorderSide(color: _L.line),
          ),
          titlePadding: const EdgeInsets.fromLTRB(22, 20, 22, 8),
          contentPadding: const EdgeInsets.fromLTRB(22, 0, 22, 6),
          actionsPadding: const EdgeInsets.fromLTRB(16, 0, 16, 12),
          title: const Text(
            '该账号已在其他设备登录',
            style: TextStyle(
              fontSize: 16,
              fontWeight: FontWeight.w600,
              color: _L.text,
            ),
          ),
          content: const Text(
            '强制登录将使另一设备的会话下线。若非本人操作，建议登录后尽快修改密码。是否继续？',
            style: TextStyle(fontSize: 13, height: 1.6, color: _L.formText),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.of(ctx).pop(false),
              style: TextButton.styleFrom(foregroundColor: _L.text2),
              child: const Text('取消'),
            ),
            TextButton(
              onPressed: () => Navigator.of(ctx).pop(true),
              style: TextButton.styleFrom(
                foregroundColor: Colors.white,
                backgroundColor: _L.accent,
                padding: const EdgeInsets.symmetric(
                  horizontal: 16,
                  vertical: 8,
                ),
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(8),
                ),
              ),
              child: const Text('强制登录'),
            ),
          ],
        ),
      );
      if (confirmed != true) {
        _fail('已取消登录');
        return false;
      }
      return true;
    } catch (_) {
      return true;
    } finally {
      _checkingOnline = false;
    }
  }

  Future<void> _doPasswordLogin() async {
    loading.value = true;
    try {
      var result = await _auth.login(
        username: account.value,
        password: password.value,
        captcha: captcha.value,
        remember: rememberMe.value,
      );
      if (result.code == 428) {
        // 答案已被服务端消费：丢弃旧结果，换一张后重试一次
        captcha.value = null;
        captchaVerified.value = false;
        await openCaptcha();
        if (!captchaVerified.value) return;
        result = await _auth.login(
          username: account.value,
          password: password.value,
          captcha: captcha.value,
          remember: rememberMe.value,
        );
      }
      if (!result.isOk) {
        _fail(result.message.isEmpty ? '登录失败' : result.message);
        return;
      }
      _ok('登录成功，正在连接服务器...');
      await Future<void>.delayed(const Duration(milliseconds: 420));
      _prepareLeaveLogin();
      Get.offAllNamed(AppRoutes.main);
    } catch (_) {
      _fail('网络错误，请稍后重试');
    } finally {
      loading.value = false;
    }
  }

  /// 离开登录页前收掉键盘和可能残留的协议 BottomSheet ——
  /// 否则首次登录进主页面时，底部会留下一块半屏白色层（键盘/弹层残影）。
  void _prepareLeaveLogin() {
    FocusManager.instance.primaryFocus?.unfocus();
    final ctx = Get.context;
    // 只关协议弹层这类 overlay 路由，不动登录页本身（Get.isBottomSheetOpen
    // 同时覆盖 Get.bottomSheet 与 Flutter 原生 showModalBottomSheet）。
    if (ctx != null && ctx.mounted && Get.isBottomSheetOpen == true) {
      try {
        Navigator.of(ctx, rootNavigator: true).pop();
      } catch (_) {}
    }
    WidgetsBinding.instance.addPostFrameCallback((_) {
      FocusManager.instance.primaryFocus?.unfocus();
    });
  }

  Future<void> _doEmailLogin() async {
    loading.value = true;
    try {
      var result = await _auth.emailLogin(
        username: account.value,
        code: emailCode.value,
        captcha: captcha.value,
        remember: rememberMe.value,
      );
      if (result.code == 428) {
        captcha.value = null;
        captchaVerified.value = false;
        await openCaptcha();
        if (!captchaVerified.value) return;
        result = await _auth.emailLogin(
          username: account.value,
          code: emailCode.value,
          captcha: captcha.value,
          remember: rememberMe.value,
        );
      }
      if (!result.isOk) {
        _fail(result.message.isEmpty ? '登录失败' : result.message);
        return;
      }
      _ok('登录成功，正在连接服务器...');
      await Future<void>.delayed(const Duration(milliseconds: 420));
      _prepareLeaveLogin();
      Get.offAllNamed(AppRoutes.main);
    } catch (_) {
      _fail('网络错误，请稍后重试');
    } finally {
      loading.value = false;
    }
  }

  Future<void> _doRegister() async {
    loading.value = true;
    try {
      final username = account.value.trim();
      final result = await _auth.register(
        username: username,
        password: password.value,
        nickname: nickname.value.trim(),
      );
      if (!result.isOk) {
        _fail(result.message.isEmpty ? '注册失败' : result.message);
        return;
      }
      // 与 Web 端一致：成功后预填账户号并丝滑切回登录
      accountCtrl.text = username;
      account.value = username;
      passwordCtrl.clear();
      confirmCtrl.clear();
      password.value = '';
      confirmPassword.value = '';
      _ok('注册成功，正在切换到登录...');
      await Future<void>.delayed(const Duration(milliseconds: 700));
      switchMode(modePassword);
      _ok('注册成功，请登录');
    } catch (_) {
      _fail('网络错误，请稍后重试');
    } finally {
      loading.value = false;
    }
  }

  Future<void> submit() async {
    if (loading.value) return;
    final context = Get.context;
    if (context != null) FocusScope.of(context).unfocus();
    message.value = '';

    if (mode.value == modePassword) {
      if (!_validateCredentials()) return;
      // 先判断是否需要在其他设备上顶号，再走人机验证，避免用户取消后白做验证
      if (!await _confirmKickOtherDevice()) return;
      if (!await _ensureAgreementAndCaptcha()) return;
      await _doPasswordLogin();
    } else if (mode.value == modeRegister) {
      if (!_validateRegister()) return;
      if (!agreed.value) {
        _fail('请先阅读并同意《用户协议》和《隐私政策》');
        return;
      }
      await _doRegister();
    } else {
      if (!_validateEmail()) return;
      if (!await _ensureAgreementAndCaptcha()) return;
      await _doEmailLogin();
    }
  }
}

class LoginPage extends StatefulWidget {
  const LoginPage({super.key, this.prewarm = false});

  /// 启动页预热模式：页面在 Splash 的 Offstage 里先构建一遍，
  /// 把字体、图片解码与输入框首帧开销摊进启动窗口；此模式下
  /// 不弹「下线提醒」（真实登录页弹出时再弹，避免预构建阶段就出弹窗）。
  final bool prewarm;

  @override
  State<LoginPage> createState() => _LoginPageState();
}

class _LoginPageState extends State<LoginPage> with TickerProviderStateMixin {
  static const String _prewarmTag = 'login-prewarm';

  late final LoginController c;
  late final AnimationController _entry;
  Offset _inFrom = const Offset(0, 0.05);

  @override
  void initState() {
    super.initState();
    // 预热实例用独立 tag：与真实页面的 controller 完全隔离，
    // 无论如何销毁顺序都不会把对方注册的 controller 删掉。
    c = Get.put(LoginController(), tag: widget.prewarm ? _prewarmTag : null);
    _entry = AnimationController(
      vsync: this,
      duration: const Duration(milliseconds: 460),
    );
    unawaited(_entry.forward());
    // 被顶号 / 会话过期被送回登录页时，像 Web 端一样显式弹窗告知原因。
    // 帧后弹：此时登录页刚被 offAll 换上来，直接弹会拿不到挂载好的 context。
    // 预热构建（挂在 Splash 的 Offstage 里）跳过，弹窗留给真实页面。
    if (!widget.prewarm) {
      WidgetsBinding.instance.addPostFrameCallback((_) => _showSessionNotice());
    }
  }

  void _showSessionNotice() {
    final notice = SessionService.instance.sessionNotice;
    if (notice == null || notice.isEmpty || !mounted) return;
    SessionService.instance.sessionNotice = null;
    showDialog<void>(
      context: context,
      barrierDismissible: false,
      builder: (dialogContext) => AlertDialog(
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(16)),
        title: Row(
          children: const [
            Icon(Icons.phonelink_erase_outlined, color: Color(0xFFE5484D)),
            SizedBox(width: 8),
            Text('下线提醒', style: TextStyle(fontSize: 17)),
          ],
        ),
        content: Text(
          notice,
          style: const TextStyle(fontSize: 14.5, height: 1.5),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(dialogContext).pop(),
            child: const Text('我知道了'),
          ),
        ],
      ),
    );
  }

  @override
  void dispose() {
    _entry.dispose();
    Get.delete<LoginController>(tag: widget.prewarm ? _prewarmTag : null);
    super.dispose();
  }

  void _switchTo(int value) {
    if (value == c.mode.value) return;
    final previous = c.mode.value;
    if ((previous == LoginController.modePassword &&
            value == LoginController.modeEmail) ||
        (previous == LoginController.modeEmail &&
            value == LoginController.modePassword)) {
      _inFrom = value == LoginController.modeEmail
          ? const Offset(0.06, 0)
          : const Offset(-0.06, 0);
    } else {
      _inFrom = const Offset(0, 0.05);
    }
    c.switchMode(value);
  }

  @override
  Widget build(BuildContext context) {
    // 键盘不再压缩整页：键盘动画每帧只改 viewInsets，由底部的
    // _KeyboardInsetSpacer 独自消化。LayoutBuilder 的约束全程不变，
    // 整棵卡片子树在键盘动画期间既不重建也不重排 —— 这正是之前
    // "一拉键盘就卡"的主要原因（每帧全页 rebuild + reflow）。
    return Scaffold(
      resizeToAvoidBottomInset: false,
      backgroundColor: Colors.white,
      body: SafeArea(
        child: LayoutBuilder(
          builder: (context, constraints) {
            final wide = constraints.maxWidth >= 600;

            final content = FadeTransition(
              opacity: CurvedAnimation(parent: _entry, curve: Curves.easeOut),
              child: SlideTransition(
                position:
                    Tween<Offset>(
                      begin: const Offset(0, 0.035),
                      end: Offset.zero,
                    ).animate(
                      CurvedAnimation(parent: _entry, curve: Curves.easeOutCubic),
                    ),
                child: _card(context, fullBleed: !wide),
              ),
            );

            if (wide) {
              // 平板/桌面：保留居中卡片与蓝色渐变背景
              return DecoratedBox(
                decoration: const BoxDecoration(
                  gradient: LinearGradient(
                    begin: Alignment.topCenter,
                    end: Alignment.bottomCenter,
                    colors: [
                      Color(0xFFFFFFFF),
                      Color(0xFFEFF8FF),
                      Color(0xFFEAF6FF),
                    ],
                  ),
                ),
                child: SingleChildScrollView(
                  padding: const EdgeInsets.symmetric(vertical: 24),
                  child: Column(
                    children: [
                      Center(
                        child: ConstrainedBox(
                          constraints: const BoxConstraints(maxWidth: 440),
                          child: content,
                        ),
                      ),
                      const _KeyboardInsetSpacer(),
                    ],
                  ),
                ),
              );
            }

            // 手机：整页平铺白底，无外边距、无圆角、无投影，内容超长时才滚动
            return ColoredBox(
              color: Colors.white,
              child: SingleChildScrollView(
                child: ConstrainedBox(
                  constraints:
                      BoxConstraints(minHeight: constraints.maxHeight),
                  child: Column(
                    children: [content, const _KeyboardInsetSpacer()],
                  ),
                ),
              ),
            );
          },
        ),
      ),
    );
  }

  Widget _card(BuildContext context, {required bool fullBleed}) {
    return Container(
      width: double.infinity,
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: fullBleed ? BorderRadius.zero : BorderRadius.circular(20),
        border: fullBleed ? null : Border.all(color: _L.line),
        boxShadow: fullBleed
            ? null
            : const [
                BoxShadow(
                  color: Color(0x14172B44),
                  blurRadius: 36,
                  offset: Offset(0, 18),
                ),
              ],
      ),
      clipBehavior: fullBleed ? Clip.none : Clip.antiAlias,
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          _brandHeader(),
          // 只让真正依赖响应式状态的小部件重建，避免每次按键重排整页。
          RepaintBoundary(child: _body(context)),
        ],
      ),
    );
  }

  /// 品牌区：居中标识 + 名称，像 Web 登录页那样简洁，不做功能介绍。
  Widget _brandHeader() {
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.fromLTRB(22, 28, 22, 20),
      decoration: const BoxDecoration(
        gradient: LinearGradient(
          begin: Alignment.topCenter,
          end: Alignment.bottomCenter,
          colors: [Color(0xFFF7FAFF), Colors.white],
        ),
      ),
      child: Column(
        children: [
          Container(
            width: 54,
            height: 54,
            padding: const EdgeInsets.all(7),
            decoration: BoxDecoration(
              color: Colors.white,
              borderRadius: BorderRadius.circular(16),
              border: Border.all(color: const Color(0xFFE9F1FD)),
              boxShadow: const [
                BoxShadow(
                  color: Color(0x142F6BFF),
                  blurRadius: 18,
                  offset: Offset(0, 8),
                ),
              ],
            ),
            clipBehavior: Clip.antiAlias,
            child: Image.asset(
              'assets/app_icon.png',
              fit: BoxFit.contain,
              // 按目标尺寸解码，避免首帧解析整张大图。
              cacheWidth: 162,
            ),
          ),
          const SizedBox(height: 12),
          const Text(
            'EIM',
            style: TextStyle(
              fontSize: 17,
              fontWeight: FontWeight.w700,
              letterSpacing: 1.4,
              color: _L.text,
            ),
          ),
          const SizedBox(height: 4),
          const Text(
            '即时通讯平台',
            style: TextStyle(
              fontSize: 11,
              letterSpacing: 3.2,
              color: Color(0xFF9AA6BA),
            ),
          ),
        ],
      ),
    );
  }

  Widget _body(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.fromLTRB(22, 20, 22, 20),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Obx(_segment),
          const SizedBox(height: 18),
          Obx(_heading),
          const SizedBox(height: 18),
          // 面板只在切换登录方式时重建；输入内容不会触发整块重排。
          Obx(() {
            final mode = c.mode.value;
            return AnimatedSize(
              duration: const Duration(milliseconds: 260),
              curve: Curves.easeOutCubic,
              alignment: Alignment.topCenter,
              child: AnimatedSwitcher(
                duration: const Duration(milliseconds: 220),
                switchInCurve: Curves.easeOutCubic,
                switchOutCurve: Curves.easeInCubic,
                layoutBuilder: (currentChild, previousChildren) => Stack(
                  alignment: Alignment.topCenter,
                  children: [...previousChildren, ?currentChild],
                ),
                transitionBuilder: (child, animation) => FadeTransition(
                  opacity: animation,
                  child: SlideTransition(
                    position: Tween<Offset>(
                      begin: _inFrom,
                      end: Offset.zero,
                    ).animate(animation),
                    child: child,
                  ),
                ),
                child: _panel(context, mode),
              ),
            );
          }),
        ],
      ),
    );
  }

  /// 顶部分段选择器：三等分、白底滑块、无回弹过冲。
  Widget _segment() {
    const labels = ['密码登录', '邮箱登录', '注册'];
    final index = c.mode.value;
    return LayoutBuilder(
      builder: (context, constraints) {
        const padding = 4.0;
        final itemWidth = (constraints.maxWidth - padding * 2) / labels.length;
        return Container(
          height: 44,
          padding: const EdgeInsets.all(padding),
          decoration: BoxDecoration(
            color: const Color(0xFFF2F4F8),
            borderRadius: BorderRadius.circular(12),
            border: Border.all(color: const Color(0xFFE9EDF3)),
          ),
          child: Stack(
            children: [
              AnimatedPositioned(
                duration: const Duration(milliseconds: 240),
                curve: Curves.easeOutCubic,
                left: index * itemWidth,
                top: 0,
                width: itemWidth,
                height: 36,
                child: DecoratedBox(
                  decoration: BoxDecoration(
                    color: Colors.white,
                    borderRadius: BorderRadius.circular(9),
                    boxShadow: const [
                      BoxShadow(
                        color: Color(0x14707A90),
                        blurRadius: 6,
                        offset: Offset(0, 2),
                      ),
                    ],
                  ),
                ),
              ),
              Row(
                children: [
                  for (var i = 0; i < labels.length; i++)
                    Expanded(
                      child: GestureDetector(
                        behavior: HitTestBehavior.opaque,
                        onTap: () => _switchTo(i),
                        child: Center(
                          child: AnimatedDefaultTextStyle(
                            duration: const Duration(milliseconds: 180),
                            curve: Curves.easeOut,
                            style: TextStyle(
                              fontSize: 13,
                              height: 1.1,
                              color: index == i
                                  ? _L.accent
                                  : const Color(0xFF7C879B),
                              fontWeight: index == i
                                  ? FontWeight.w600
                                  : FontWeight.w500,
                            ),
                            child: Text(labels[i]),
                          ),
                        ),
                      ),
                    ),
                ],
              ),
            ],
          ),
        );
      },
    );
  }

  Widget _heading() {
    final mode = c.mode.value;
    final title = mode == LoginController.modeRegister
        ? '创建账号'
        : mode == LoginController.modeEmail
        ? '邮箱登录'
        : c.greeting.value;
    final sub = mode == LoginController.modeRegister
        ? '注册即可开始您的即时通讯之旅'
        : mode == LoginController.modeEmail
        ? '使用邮箱验证码登录，无需记忆密码'
        : c.subtitle.value;

    return AnimatedSwitcher(
      duration: const Duration(milliseconds: 260),
      switchInCurve: Curves.easeOutCubic,
      layoutBuilder: (currentChild, previousChildren) => Stack(
        alignment: Alignment.topLeft,
        children: [...previousChildren, ?currentChild],
      ),
      transitionBuilder: (child, animation) => FadeTransition(
        opacity: animation,
        child: SlideTransition(
          position: Tween<Offset>(
            begin: const Offset(0, 0.15),
            end: Offset.zero,
          ).animate(animation),
          child: child,
        ),
      ),
      child: Column(
        key: ValueKey<int>(mode),
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            title,
            style: const TextStyle(
              fontSize: 21,
              fontWeight: FontWeight.w700,
              color: _L.text,
              letterSpacing: 0.3,
            ),
          ),
          const SizedBox(height: 5),
          Text(sub, style: const TextStyle(fontSize: 12.5, color: _L.text2)),
        ],
      ),
    );
  }

  Widget _panel(BuildContext context, int mode) {
    if (mode == LoginController.modeRegister) {
      return _registerPanel(context);
    }
    if (mode == LoginController.modeEmail) {
      return _emailPanel(context);
    }
    return _passwordPanel(context);
  }

  Widget _passwordPanel(BuildContext context) {
    return Column(
      key: const ValueKey<int>(LoginController.modePassword),
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _AuthField(
          label: '账户号',
          hint: '请输入账户号或邮箱',
          icon: Icons.person_outline,
          controller: c.accountCtrl,
          onChanged: c.onAccountChanged,
        ),
        const SizedBox(height: 14),
        Obx(
          () => _AuthField(
            label: '密码',
            hint: '请输入密码',
            icon: Icons.lock_outline,
            controller: c.passwordCtrl,
            onChanged: c.onPasswordChanged,
            obscureText: c.obscure.value,
            suffix: _obscureButton(),
          ),
        ),
        const SizedBox(height: 14),
        Obx(() => _captchaBar()),
        const SizedBox(height: 14),
        Obx(() => _agreementRow(context)),
        const SizedBox(height: 8),
        Obx(() => _rememberRow()),
        const SizedBox(height: 20),
        Obx(() => _submitButton('登 录')),
        Obx(() => _messageBox()),
      ],
    );
  }

  Widget _emailPanel(BuildContext context) {
    return Column(
      key: const ValueKey<int>(LoginController.modeEmail),
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _AuthField(
          label: '账户号',
          hint: '请输入账户号',
          icon: Icons.person_outline,
          controller: c.accountCtrl,
          onChanged: c.onAccountChanged,
        ),
        const SizedBox(height: 14),
        // 注意：这里不能再用 Obx 包住整个 _AuthField。
        // 外层 Obx 的 builder 里没有任何 .value 读取（倒计时在下一层的
        // suffix Obx 里），GetX 会直接抛「improper use of a GetX」红屏。
        _AuthField(
          label: '验证码',
          hint: '请输入6位验证码',
          icon: Icons.shield_outlined,
          controller: c.codeCtrl,
          onChanged: c.onEmailCodeChanged,
          keyboardType: TextInputType.number,
          maxLength: 6,
          // 只有倒计时按钮需要跟着 countdown 重建。
          suffix: Obx(() => _codeButton()),
        ),
        const SizedBox(height: 14),
        Obx(() => _captchaBar()),
        const SizedBox(height: 14),
        Obx(() => _agreementRow(context)),
        const SizedBox(height: 8),
        Obx(() => _rememberRow()),
        const SizedBox(height: 20),
        Obx(() => _submitButton('登 录')),
        Obx(() => _messageBox()),
      ],
    );
  }

  Widget _registerPanel(BuildContext context) {
    return Column(
      key: const ValueKey<int>(LoginController.modeRegister),
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _AuthField(
          label: '账户号',
          hint: '字母、数字、下划线，注册后不可修改',
          icon: Icons.person_outline,
          controller: c.accountCtrl,
          onChanged: c.onUsernameRegisterChanged,
        ),
        const SizedBox(height: 14),
        _AuthField(
          label: '昵称',
          hint: '最多 36 个字符（可留空）',
          icon: Icons.badge_outlined,
          controller: c.nicknameCtrl,
          onChanged: c.onNicknameChanged,
        ),
        const SizedBox(height: 14),
        Obx(
          () => _AuthField(
            label: '密码',
            hint: '请输入密码',
            icon: Icons.lock_outline,
            controller: c.passwordCtrl,
            onChanged: c.onPasswordChanged,
            obscureText: c.obscure.value,
            suffix: _obscureButton(),
          ),
        ),
        const SizedBox(height: 14),
        _AuthField(
          label: '确认密码',
          hint: '请再次输入密码',
          icon: Icons.lock_reset_outlined,
          controller: c.confirmCtrl,
          onChanged: (v) => c.confirmPassword.value = v,
          obscureText: true,
        ),
        const SizedBox(height: 12),
        Obx(() => _requirements()),
        const SizedBox(height: 14),
        Obx(() => _agreementRow(context)),
        const SizedBox(height: 18),
        Obx(() => _submitButton('立即注册')),
        Obx(() => _messageBox()),
      ],
    );
  }

  Widget _obscureButton() {
    return SizedBox(
      width: 34,
      height: 34,
      child: IconButton(
        padding: EdgeInsets.zero,
        constraints: const BoxConstraints(),
        splashRadius: 18,
        tooltip: c.obscure.value ? '显示密码' : '隐藏密码',
        onPressed: () => c.obscure.value = !c.obscure.value,
        icon: Icon(
          c.obscure.value ? Icons.visibility_off : Icons.visibility,
          size: 17,
          color: const Color(0xFF9AA6BA),
        ),
      ),
    );
  }

  Widget _codeButton() {
    final waiting = c.countdown.value > 0;
    return Container(
      width: 96,
      height: 32,
      margin: const EdgeInsets.only(right: 6),
      child: TextButton(
        onPressed: waiting || c.sendingCode.value ? null : c.sendCode,
        style: TextButton.styleFrom(
          backgroundColor: waiting ? const Color(0xFFF1F3F7) : _L.accentSoft,
          foregroundColor: waiting ? _L.text3 : _L.accent,
          padding: EdgeInsets.zero,
          shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(8)),
        ),
        child: Text(
          c.sendingCode.value
              ? '发送中...'
              : waiting
              ? '${c.countdown.value}s'
              : '发送验证码',
          style: const TextStyle(fontSize: 11.5, fontWeight: FontWeight.w600),
        ),
      ),
    );
  }

  Widget _captchaBar() {
    final verified = c.captchaVerified.value;
    return AnimatedContainer(
      duration: const Duration(milliseconds: 220),
      height: 44,
      padding: const EdgeInsets.symmetric(horizontal: 14),
      decoration: BoxDecoration(
        color: verified ? const Color(0xFFF1FBF4) : const Color(0xFFF7FAFF),
        borderRadius: BorderRadius.circular(10),
        border: Border.all(
          color: verified ? const Color(0xFFBBE6C9) : const Color(0xFFDBE6FF),
        ),
      ),
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: verified ? null : c.openCaptcha,
        child: Row(
          children: [
            AnimatedSwitcher(
              duration: const Duration(milliseconds: 220),
              child: Icon(
                verified ? Icons.check_circle : Icons.swipe_right,
                key: ValueKey<bool>(verified),
                size: 18,
                color: verified ? _L.success : _L.accent,
              ),
            ),
            const SizedBox(width: 10),
            Expanded(
              child: Text(
                verified ? '图形验证码已填写' : '点击填写图形验证码',
                style: TextStyle(
                  fontSize: 12.5,
                  color: verified ? _L.success : _L.accent,
                  fontWeight: FontWeight.w500,
                ),
              ),
            ),
            if (!verified)
              const Icon(Icons.chevron_right, size: 16, color: _L.accent),
          ],
        ),
      ),
    );
  }

  Widget _agreementRow(BuildContext context) {
    return Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        SizedBox(
          width: 18,
          height: 18,
          child: Checkbox(
            value: c.agreed.value,
            onChanged: (value) => c.setAgreed(value ?? false),
            activeColor: _L.accent,
            checkColor: Colors.white,
            visualDensity: VisualDensity.compact,
            materialTapTargetSize: MaterialTapTargetSize.shrinkWrap,
            side: const BorderSide(color: _L.placeholder, width: 1.2),
          ),
        ),
        const SizedBox(width: 7),
        Expanded(
          child: _AgreementText(
            onUser: () => _showTerms(context, 'user'),
            onPrivacy: () => _showTerms(context, 'privacy'),
          ),
        ),
      ],
    );
  }

  Widget _rememberRow() {
    return Row(
      children: [
        SizedBox(
          width: 18,
          height: 18,
          child: Checkbox(
            value: c.rememberMe.value,
            onChanged: (value) => c.rememberMe.value = value ?? false,
            activeColor: _L.accent,
            checkColor: Colors.white,
            visualDensity: VisualDensity.compact,
            materialTapTargetSize: MaterialTapTargetSize.shrinkWrap,
            side: const BorderSide(color: _L.placeholder, width: 1.2),
          ),
        ),
        const SizedBox(width: 7),
        const Text('记住账号', style: TextStyle(fontSize: 12, color: _L.formText)),
      ],
    );
  }

  Widget _requirements() {
    final rules = <MapEntry<String, bool>>[
      MapEntry('至少8个字符', c.lengthOk),
      MapEntry('包含大写字母', c.hasUpper),
      MapEntry('包含小写字母', c.hasLower),
      MapEntry('包含至少1位数字', c.hasDigit),
      MapEntry('两次密码一致', c.confirmOk),
    ];
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
      decoration: BoxDecoration(
        color: _L.inputFill,
        borderRadius: BorderRadius.circular(12),
        border: Border.all(color: _L.line),
      ),
      child: Column(
        children: [
          for (var i = 0; i < rules.length; i += 2)
            Padding(
              padding: EdgeInsets.only(bottom: i + 2 < rules.length ? 7 : 0),
              child: Row(
                children: [
                  Expanded(child: _requirement(rules[i])),
                  if (i + 2 < rules.length)
                    Expanded(child: _requirement(rules[i + 1])),
                  if (i + 2 >= rules.length) const Expanded(child: SizedBox()),
                ],
              ),
            ),
        ],
      ),
    );
  }

  Widget _requirement(MapEntry<String, bool> rule) {
    // 这里刻意不用 AnimatedDefaultTextStyle：它是随每次输入触发的隐式动画，
    // 打字时每秒十几次重启动画只会把主线程压满。
    return Row(
      children: [
        Icon(
          rule.value ? Icons.check_circle : Icons.circle,
          size: 10,
          color: rule.value ? _L.success : _L.text3,
        ),
        const SizedBox(width: 6),
        Expanded(
          child: Text(
            rule.key,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: TextStyle(
              fontSize: 11.5,
              color: rule.value ? _L.success : _L.text3,
            ),
          ),
        ),
      ],
    );
  }

  Widget _submitButton(String label) {
    final canSubmit =
        !c.loading.value &&
        !c.sendingCode.value &&
        (c.mode.value != LoginController.modeRegister ||
            (c.registerValid && c.agreed.value));
    return AnimatedContainer(
      duration: const Duration(milliseconds: 200),
      height: 44,
      decoration: BoxDecoration(
        borderRadius: BorderRadius.circular(10),
        color: canSubmit ? _L.accent : const Color(0xFFBFD2FF),
        boxShadow: canSubmit
            ? const [
                BoxShadow(
                  color: Color(0x3D2F6BFF),
                  blurRadius: 16,
                  offset: Offset(0, 6),
                ),
              ]
            : [],
      ),
      child: Material(
        color: Colors.transparent,
        child: InkWell(
          borderRadius: BorderRadius.circular(10),
          onTap: canSubmit ? c.submit : null,
          child: Center(
            child: c.loading.value
                ? const SizedBox(
                    width: 18,
                    height: 18,
                    child: CircularProgressIndicator(
                      strokeWidth: 2,
                      color: Colors.white,
                    ),
                  )
                : Text(
                    label,
                    style: const TextStyle(
                      fontSize: 14,
                      fontWeight: FontWeight.w600,
                      color: Colors.white,
                      letterSpacing: 1.2,
                    ),
                  ),
          ),
        ),
      ),
    );
  }

  Widget _messageBox() {
    return AnimatedSwitcher(
      duration: const Duration(milliseconds: 240),
      transitionBuilder: (child, animation) => FadeTransition(
        opacity: animation,
        child: SlideTransition(
          position: Tween<Offset>(
            begin: const Offset(0, -0.15),
            end: Offset.zero,
          ).animate(animation),
          child: child,
        ),
      ),
      child: c.message.value.isEmpty
          ? const SizedBox.shrink(key: ValueKey<String>('empty'))
          : Container(
              key: ValueKey<String>(c.message.value),
              margin: const EdgeInsets.only(top: 12),
              padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 9),
              decoration: BoxDecoration(
                color: c.messageIsSuccess.value
                    ? const Color(0xFFEDFAF1)
                    : const Color(0xFFFFF2F2),
                borderRadius: BorderRadius.circular(10),
              ),
              child: Text(
                c.message.value,
                textAlign: TextAlign.center,
                style: TextStyle(
                  fontSize: 12.5,
                  color: c.messageIsSuccess.value ? _L.success : _L.danger,
                ),
              ),
            ),
    );
  }

  /// 用户协议 / 隐私政策：完整搬自 Web 端 TermsModal.vue。
  void _showTerms(BuildContext context, String initialTab) {
    showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      backgroundColor: Colors.transparent,
      enableDrag: true,
      builder: (_) => _TermsSheet(initialTab: initialTab),
    );
  }
}

/// 协议弹窗：双 Tab 切换 + 滚动阅读
class _TermsSheet extends StatefulWidget {
  const _TermsSheet({required this.initialTab});

  final String initialTab;

  @override
  State<_TermsSheet> createState() => _TermsSheetState();
}

class _TermsSheetState extends State<_TermsSheet> {
  late String _activeTab;

  @override
  void initState() {
    super.initState();
    _activeTab = widget.initialTab;
  }

  @override
  Widget build(BuildContext context) {
    return FractionallySizedBox(
      heightFactor: 0.82,
      child: Container(
        decoration: const BoxDecoration(
          color: Colors.white,
          borderRadius: BorderRadius.vertical(top: Radius.circular(16)),
        ),
        clipBehavior: Clip.antiAlias,
        child: Column(
          children: [
            Container(
              width: 36,
              height: 4,
              margin: const EdgeInsets.only(top: 10),
              decoration: BoxDecoration(
                color: const Color(0xFFE2E8F0),
                borderRadius: BorderRadius.circular(2),
              ),
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(22, 12, 16, 0),
              child: Row(
                children: [
                  Expanded(
                    child: Text(
                      _activeTab == 'user' ? '用户协议' : '隐私政策',
                      style: const TextStyle(
                        fontSize: 16,
                        fontWeight: FontWeight.w600,
                        color: Color(0xFF1E293B),
                      ),
                    ),
                  ),
                  IconButton(
                    icon: const Icon(Icons.close, size: 19),
                    color: _L.text2,
                    onPressed: () => Navigator.of(context).pop(),
                  ),
                ],
              ),
            ),
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 16),
              child: Row(
                children: [
                  for (final tab in ['user', 'privacy'])
                    Expanded(
                      child: GestureDetector(
                        behavior: HitTestBehavior.opaque,
                        onTap: () {
                          if (_activeTab != tab) {
                            setState(() => _activeTab = tab);
                          }
                        },
                        child: AnimatedContainer(
                          duration: const Duration(milliseconds: 200),
                          padding: const EdgeInsets.symmetric(vertical: 11),
                          decoration: BoxDecoration(
                            border: Border(
                              bottom: BorderSide(
                                color: _activeTab == tab
                                    ? _L.accent
                                    : Colors.transparent,
                                width: 2,
                              ),
                            ),
                          ),
                          child: AnimatedDefaultTextStyle(
                            duration: const Duration(milliseconds: 200),
                            style: TextStyle(
                              fontSize: 13,
                              fontWeight: _activeTab == tab
                                  ? FontWeight.w600
                                  : FontWeight.w400,
                              color: _activeTab == tab
                                  ? _L.accent
                                  : _L.formText,
                            ),
                            child: Text(
                              tab == 'user' ? '用户协议' : '隐私政策',
                              textAlign: TextAlign.center,
                            ),
                          ),
                        ),
                      ),
                    ),
                ],
              ),
            ),
            Expanded(
              child: SingleChildScrollView(
                padding: const EdgeInsets.fromLTRB(20, 16, 20, 28),
                child: _TermsDocument(
                  markdown: _activeTab == 'user'
                      ? _TermsText.userAgreement
                      : _TermsText.privacyPolicy,
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

/// 协议文本渲染：支持 ## 标题与 **加粗** 行内标记。
class _TermsDocument extends StatelessWidget {
  const _TermsDocument({required this.markdown});

  final String markdown;

  @override
  Widget build(BuildContext context) {
    final blocks = <Widget>[];
    var first = true;
    for (final raw in markdown.split('\n')) {
      final line = raw.trim();
      if (line.isEmpty) continue;
      if (line.startsWith('## ')) {
        blocks.add(
          Padding(
            padding: EdgeInsets.only(top: first ? 0 : 18, bottom: 8),
            child: Text(
              line.substring(3),
              textAlign: first ? TextAlign.center : TextAlign.left,
              style: TextStyle(
                fontSize: first ? 16 : 13.5,
                fontWeight: FontWeight.w600,
                color: const Color(0xFF1E293B),
              ),
            ),
          ),
        );
        first = false;
      } else {
        blocks.add(
          Padding(
            padding: const EdgeInsets.symmetric(vertical: 3),
            child: _richParagraph(line),
          ),
        );
      }
    }
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: blocks,
    );
  }

  static Widget _richParagraph(String text) {
    final spans = <InlineSpan>[];
    final regex = RegExp(r'\*\*(.*?)\*\*');
    var cursor = 0;
    for (final match in regex.allMatches(text)) {
      if (match.start > cursor) {
        spans.add(TextSpan(text: text.substring(cursor, match.start)));
      }
      spans.add(
        TextSpan(
          text: match.group(1),
          style: const TextStyle(
            fontWeight: FontWeight.w600,
            color: Color(0xFF1E293B),
          ),
        ),
      );
      cursor = match.end;
    }
    if (cursor < text.length) spans.add(TextSpan(text: text.substring(cursor)));
    return RichText(
      text: TextSpan(
        style: const TextStyle(
          fontSize: 12.5,
          height: 1.75,
          color: Color(0xFF334155),
        ),
        children: spans,
      ),
    );
  }
}

class _AgreementText extends StatefulWidget {
  const _AgreementText({required this.onUser, required this.onPrivacy});

  final VoidCallback onUser;
  final VoidCallback onPrivacy;

  @override
  State<_AgreementText> createState() => _AgreementTextState();
}

class _AgreementTextState extends State<_AgreementText> {
  late final TapGestureRecognizer _user = TapGestureRecognizer()
    ..onTap = widget.onUser;
  late final TapGestureRecognizer _privacy = TapGestureRecognizer()
    ..onTap = widget.onPrivacy;

  @override
  void dispose() {
    _user.dispose();
    _privacy.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Text.rich(
      TextSpan(
        style: const TextStyle(
          fontSize: 11.5,
          color: _L.formText,
          height: 1.55,
        ),
        children: [
          const TextSpan(text: '我已阅读并同意'),
          TextSpan(
            text: '《用户协议》',
            style: const TextStyle(color: _L.accent),
            recognizer: _user,
          ),
          const TextSpan(text: '和'),
          TextSpan(
            text: '《隐私政策》',
            style: const TextStyle(color: _L.accent),
            recognizer: _privacy,
          ),
        ],
      ),
    );
  }
}

class _AuthField extends StatefulWidget {
  const _AuthField({
    required this.label,
    required this.hint,
    required this.icon,
    required this.controller,
    required this.onChanged,
    this.obscureText = false,
    this.keyboardType = TextInputType.text,
    this.maxLength,
    this.suffix,
  });

  final String label;
  final String hint;
  final IconData icon;
  final TextEditingController controller;
  final ValueChanged<String> onChanged;
  final bool obscureText;
  final TextInputType keyboardType;
  final int? maxLength;
  final Widget? suffix;

  @override
  State<_AuthField> createState() => _AuthFieldState();
}

class _AuthFieldState extends State<_AuthField> {
  final FocusNode _focus = FocusNode();

  @override
  void initState() {
    super.initState();
    _focus.addListener(() => setState(() {}));
  }

  @override
  void dispose() {
    _focus.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final focused = _focus.hasFocus;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        AnimatedDefaultTextStyle(
          duration: const Duration(milliseconds: 160),
          style: TextStyle(
            fontSize: 12.5,
            fontWeight: FontWeight.w500,
            color: focused ? _L.accent : _L.formText,
          ),
          child: Text(widget.label),
        ),
        const SizedBox(height: 7),
        AnimatedContainer(
          duration: const Duration(milliseconds: 160),
          curve: Curves.easeOut,
          height: 48,
          decoration: BoxDecoration(
            color: focused ? Colors.white : const Color(0xFFF4F6FA),
            borderRadius: BorderRadius.circular(12),
            border: Border.all(
              color: focused ? _L.accent : _L.inputLine,
              width: focused ? 1.5 : 1,
            ),
            // 聚焦时一圈很淡的品牌色光晕，替代默认的硬描边。
            boxShadow: focused
                ? const [
                    BoxShadow(
                      color: Color(0x1A2F6BFF),
                      blurRadius: 0,
                      spreadRadius: 3,
                    ),
                  ]
                : null,
          ),
          child: Row(
            children: [
              const SizedBox(width: 13),
              Icon(
                widget.icon,
                size: 17,
                color: focused ? _L.accent : const Color(0xFF9AA6BA),
              ),
              const SizedBox(width: 9),
              Expanded(
                child: TextField(
                  controller: widget.controller,
                  focusNode: _focus,
                  onChanged: widget.onChanged,
                  obscureText: widget.obscureText,
                  keyboardType: widget.keyboardType,
                  maxLength: widget.maxLength,
                  textInputAction: TextInputAction.next,
                  textAlignVertical: TextAlignVertical.center,
                  cursorColor: _L.accent,
                  cursorWidth: 1.6,
                  style: const TextStyle(
                    fontSize: 14,
                    height: 1.2,
                    color: _L.text,
                  ),
                  decoration: InputDecoration(
                    hintText: widget.hint,
                    hintStyle: const TextStyle(
                      fontSize: 13.5,
                      color: _L.placeholder,
                      fontWeight: FontWeight.w400,
                    ),
                    counterText: '',
                    isDense: true,
                    border: InputBorder.none,
                    enabledBorder: InputBorder.none,
                    focusedBorder: InputBorder.none,
                    contentPadding: EdgeInsets.zero,
                  ),
                ),
              ),
              if (widget.suffix != null) ...[
                widget.suffix!,
                const SizedBox(width: 4),
              ] else
                const SizedBox(width: 12),
            ],
          ),
        ),
      ],
    );
  }
}

/// 协议全文（与 Web 端 TermsModal.vue 保持一致）
class _TermsText {
  _TermsText._();

  static const String userAgreement = '''
## EIM即时通讯平台用户协议
欢迎使用 EIM 即时通讯平台（以下简称"本平台"）。在使用本平台服务前，请您仔细阅读并充分理解本协议的全部内容。您勾选同意并完成登录，即视为您已阅读并同意接受本协议的全部条款。
## 一、服务说明
本平台为用户提供即时通讯（私聊、群聊、世界频道）、音视频通话、直播、文件传输、社区互动等功能。平台有权根据业务发展需要，对服务内容进行增加、调整或变更。
## 二、账号注册与安全
1. 用户应提供真实、准确、完整的注册信息，并对账号下的所有行为承担法律责任。
2. 用户应妥善保管账号密码及登录凭证，不得转让、出借账号；因保管不善导致的损失由用户自行承担。
3. 如发现账号存在安全风险或异常登录，平台有权采取限制登录、冻结账号等措施以保障账号安全。
## 三、用户行为规范
用户在使用本平台过程中，不得从事以下行为：
1. 发布、传播违反法律法规、公序良俗的内容，包括但不限于色情低俗、暴力恐怖、谣言、诈骗、赌博等信息；
2. 侵犯他人知识产权、隐私权、名誉权等合法权益；
3. 实施网络攻击、恶意刷屏、发送垃圾信息等扰乱平台秩序的行为；
4. 利用平台从事任何违法犯罪活动或为违法犯罪活动提供帮助。
平台有权对违规账号视情节采取警告、禁言、封禁等措施，并保留追究法律责任的权利。
## 四、知识产权
平台所提供服务的软件、界面设计、商标等知识产权归平台所有；用户在平台发布的原创内容，其知识产权归用户本人所有，但用户授权平台在平台范围内进行展示与传播。
## 五、隐私保护
平台高度重视用户个人信息保护，具体收集、使用、存储规则详见《隐私政策》。用户登录即表示同意平台按照《隐私政策》处理相关个人信息。
## 六、免责声明
1. 因不可抗力、系统维护、网络故障、第三方服务中断等原因导致的服务暂停或数据丢失，平台不承担相应责任；
2. 用户之间因交流内容产生的纠纷，由双方自行解决，平台将依法提供必要协助。
## 七、协议变更与终止
平台有权根据法律法规变化或业务需要修订本协议，修订后的协议将在平台内公布。用户继续使用服务即视为接受修订后的协议。平台有权在用户严重违约时终止提供服务并注销账号。
本协议自用户勾选同意之日起生效。
''';

  static const String privacyPolicy = '''
## EIM即时通讯平台隐私政策
本隐私政策旨在向您说明，在使用 EIM 即时通讯平台（以下简称"本平台"）的过程中，我们如何收集、使用、存储和保护您的个人信息。请您仔细阅读并充分理解本政策的内容。
## 一、我们收集的信息
1. **账号信息**：您在注册时提供的用户名、密码（加密存储）、邮箱、手机号、头像、年龄、性别等个人资料信息。
2. **设备信息**：为保障账号安全与识别异常登录，我们可能收集设备标识等信息。
3. **IP 地址信息**：您登录、注册或发送公开消息时，我们会获取您的 IP 地址，用于以下用途：
　　（1）依据《互联网用户账号信息管理规定》等法律法规的要求，在公开频道、评论等场景展示您的**IP 属地（仅省级区域）**；
　　（2）安全风控：检测异常登录、防范恶意注册与网络攻击。
4. **消息内容**：您发送的聊天消息、上传的图片与文件，用于实现消息收发与存储。
## 二、信息的使用
1. 提供、维护和改进平台功能（消息收发、群组、音视频、文件传输等）；
2. 依据法律法规要求展示 IP 属地等必要信息；
3. 安全保障与风险控制（异常登录检测、违规内容治理、账号封禁）；
4. 在法律允许的范围内，用于改进产品体验与开展安全研究。
## 三、IP 属地的展示与保护
1. 平台仅在**省级粒度**展示 IP 属地（如"广西"），**不会公开展示您的完整 IP 地址**；
2. 私聊、群聊等非公开场景的消息属地展示，同样仅显示省级信息；
3. 您的 IP 地址仅在平台服务器内部用于查询属地与安全风控，**不会向任何第三方提供**，亦不用于广告定向等商业用途；
4. 属地查询基于本地离线数据库完成，查询过程不向外部服务发送您的 IP 地址。
## 四、信息的存储
1. 您的账号与消息数据存储于平台服务器（境内），并采取加密等安全措施；
2. 登录属地信息仅临时缓存，定期自动清理；
3. 我们仅在实现本政策所述目的所必需的期限内保留您的个人信息，超出期限后将予以删除或匿名化处理。
## 五、信息的共享与披露
1. 我们不会向任何第三方出售您的个人信息；
2. 仅在以下情形下可能共享或披露：获得您的明确同意；依据法律法规、司法或行政机关的要求；为维护平台合法权益或公共安全所必需。
## 六、您的权利
1. 您有权查询、更正您的个人资料信息；
2. 您有权注销账号，注销后我们将依法删除或匿名化处理您的个人信息（法律法规要求保留的除外）；
3. 如您对本政策或个人信息处理有任何疑问，可通过平台客服渠道联系我们。
## 七、未成年人保护
本平台主要面向成年人提供服务。若您是未满 18 周岁的未成年人，请在监护人陪同下阅读本政策，并在监护人同意后使用本平台。
## 八、政策更新
本政策可能适时更新。重大变更将在平台内显著位置公布。您继续使用本平台服务，即视为接受更新后的政策。
本政策自您勾选同意之日起生效。
''';
}

/// 键盘高度占位。独立小部件的用意：Scaffold 已关闭 resizeToAvoidBottomInset，
/// 键盘动画每帧只重建/重排这一个 SizedBox，登录页其余子树完全不参与。
class _KeyboardInsetSpacer extends StatelessWidget {
  const _KeyboardInsetSpacer();

  @override
  Widget build(BuildContext context) {
    final bottom = MediaQuery.viewInsetsOf(context).bottom;
    return SizedBox(height: bottom, width: double.infinity);
  }
}
