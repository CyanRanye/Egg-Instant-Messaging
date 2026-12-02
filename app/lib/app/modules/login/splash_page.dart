import 'package:get/get.dart';
import 'package:material_ui/material_ui.dart';

import '../../config/api_config.dart';
import '../../data/services/auth_service.dart';
import '../../data/services/avatar_store.dart';
import '../../data/services/session_service.dart';
import '../../routes/app_routes.dart';
import '../login/login_page.dart';

/// 启动过渡页：对标 Web 端 Loging.vue 的信件投递问候（静态版）——
/// 背景渐变与问候语随时间段切换，无纸飞机动画、无进度条。
/// 有本地凭证时静默续期后进主页，否则进登录页（并在本页预热登录页首帧）。
class SplashPage extends StatefulWidget {
  const SplashPage({super.key});

  @override
  State<SplashPage> createState() => _SplashPageState();
}

/// 时间段主题：与 Loging.vue 的 THEMES / getGreeting() 逐字对齐。
class _SplashTheme {
  const _SplashTheme({
    required this.greeting,
    required this.message,
    required this.background,
    required this.labelColor,
    required this.sloganColor,
  });

  final String greeting;
  final String message;
  final List<Color> background;

  /// 深色夜景主题下徽标标签 / 标语要换浅色，白底信纸文字恒用深色。
  final Color labelColor;
  final Color sloganColor;
}

_SplashTheme _themeFor(int hour) {
  // 浅色主题共用深灰文字，夜航主题用浅蓝灰，避免"深底深字"看不清。
  const darkText = Color(0xFF2D3748);
  const grayText = Color(0xFF718096);
  const nightText = Color(0xFFCBD5E1);
  const nightGray = Color(0xFF94A3B8);

  if (hour >= 6 && hour < 8) {
    return _SplashTheme(
      greeting: '一封晨信',
      message: '晨光里，第一缕消息正在路上',
      background: const [Color(0xFFFFF7ED), Color(0xFFFEF3E8)],
      labelColor: darkText,
      sloganColor: grayText,
    );
  }
  if (hour < 11.5) {
    return _SplashTheme(
      greeting: '整装待发',
      message: '您的消息已打包完毕，马上送达',
      background: const [Color(0xFFE0F2FE), Color(0xFFF8FAFC)],
      labelColor: darkText,
      sloganColor: grayText,
    );
  }
  if (hour < 13.67) {
    return _SplashTheme(
      greeting: '午间速递',
      message: '趁着午休，把好消息送到您手上',
      background: const [Color(0xFFE0F2FE), Color(0xFFF8FAFC)],
      labelColor: darkText,
      sloganColor: grayText,
    );
  }
  if (hour < 17) {
    return _SplashTheme(
      greeting: '午后信使',
      message: '快递员正在赶路，请稍候片刻',
      background: const [Color(0xFFE0F2FE), Color(0xFFF8FAFC)],
      labelColor: darkText,
      sloganColor: grayText,
    );
  }
  if (hour < 19) {
    return _SplashTheme(
      greeting: '晚风来信',
      message: '晚霞已就位，信件即将抵达',
      background: const [Color(0xFFFEF3C7), Color(0xFFFED7AA)],
      labelColor: darkText,
      sloganColor: grayText,
    );
  }
  if (hour < 22) {
    return _SplashTheme(
      greeting: '星夜邮差',
      message: '月光下的投递，马上就到',
      background: const [Color(0xFF0F172A), Color(0xFF1E1B4B)],
      labelColor: nightText,
      sloganColor: nightGray,
    );
  }
  return _SplashTheme(
    greeting: '夜航信使',
    message: '夜深了，这封信会轻轻落在您枕边',
    background: const [Color(0xFF0F172A), Color(0xFF1E1B4B)],
    labelColor: nightText,
    sloganColor: nightGray,
  );
}

class _SplashPageState extends State<SplashPage>
    with SingleTickerProviderStateMixin {
  final AuthService _auth = AuthService();

  late final AnimationController _entry;
  bool _leaving = false;

  /// 预热中的目标页。决定去向是登录页时，把它先挂在 Offstage 里构建一遍：
  /// 字体加载、图片解码、输入框首帧布局这些开销都在启动页展示窗口内完成，
  /// 真正切页时几乎是热启动 —— 冷启动进登录页卡顿、首次拉起键盘卡顿
  /// 都是这笔首帧开销造成的。
  Widget? _prewarm;

  late final _SplashTheme _theme = _themeFor(DateTime.now().hour);

  @override
  void initState() {
    super.initState();
    // 入场：信纸整体轻柔上浮淡入，一次就位，不循环。
    _entry = AnimationController(
      vsync: this,
      duration: const Duration(milliseconds: 600),
    )..forward();
    _bootstrap();
  }

  @override
  void dispose() {
    _entry.dispose();
    super.dispose();
  }

  Future<void> _bootstrap() async {
    final startedAt = DateTime.now();
    var loggedIn = false;
    try {
      // 网关地址探测放在这里：有缓存时是同步命中，没有缓存才扫网段。
      await ApiConfig.initialize();
      await SessionService.instance.init();
      AvatarStore.instance.load();
      loggedIn = await _auth.trySilentLogin();
      loggedIn = loggedIn || SessionService.instance.isLoggedIn;
    } catch (_) {
      // 静默登录异常不应阻断启动流程，按未登录处理。
      loggedIn = SessionService.instance.isLoggedIn;
    }

    // 最短展示时长，防止续期过快导致启动页"闪一下"。
    const minShow = Duration(milliseconds: 900);
    final elapsed = DateTime.now().difference(startedAt);
    if (elapsed < minShow) {
      await Future<void>.delayed(minShow - elapsed);
    }
    if (!mounted) return;

    // 去向是登录页：趁启动页还挂着，先把登录页完整构建一遍（Offstage 不可见），
    // 等两帧让它的布局与绘制管线真正跑过，切页时不再有首帧尖峰。
    if (!loggedIn) {
      setState(() => _prewarm = const LoginPage(prewarm: true));
      await WidgetsBinding.instance.endOfFrame;
      await WidgetsBinding.instance.endOfFrame;
      if (!mounted) return;
    }

    if (!mounted) return;
    setState(() => _leaving = true);
    // 淡出动画 170ms：多等一帧，确保背景完全消失后再切页。
    await Future<void>.delayed(const Duration(milliseconds: 280));
    if (!mounted) return;
    // 收掉可能残留的键盘（静默登录时若输入框曾获焦，键盘不会随路由自动消失）
    FocusManager.instance.primaryFocus?.unfocus();
    // 先摘掉预热页再切路由：避免切页帧里同时存在两份登录页构建工作。
    if (_prewarm != null) {
      setState(() => _prewarm = null);
      await WidgetsBinding.instance.endOfFrame;
      if (!mounted) return;
    }
    Get.offAllNamed(
      loggedIn ? AppRoutes.main : AppRoutes.login,
      arguments: null,
    );
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: AnimatedOpacity(
        duration: const Duration(milliseconds: 170),
        curve: Curves.easeOut,
        opacity: _leaving ? 0 : 1,
        child: DecoratedBox(
          decoration: BoxDecoration(
            gradient: LinearGradient(
              begin: Alignment.topCenter,
              end: Alignment.bottomCenter,
              colors: _theme.background,
            ),
          ),
          child: Stack(
            children: [
              // 预热的目标页：Offstage 不参与绘制，但 build/layout 已真实执行。
              if (_prewarm != null) Offstage(child: _prewarm!),
              SafeArea(
                child: Center(
                  child: FadeTransition(
                    opacity: CurvedAnimation(
                      parent: _entry,
                      curve: Curves.easeOut,
                    ),
                    child: SlideTransition(
                      position: Tween<Offset>(
                        begin: const Offset(0, 0.04),
                        end: Offset.zero,
                      ).animate(
                        CurvedAnimation(
                          parent: _entry,
                          curve: Curves.easeOutCubic,
                        ),
                      ),
                      child: _scene(),
                    ),
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  /// 信件投递场景的静态移动版：发件人徽标 → 信纸问候 → 标语。
  Widget _scene() {
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 28),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          _senderBadge(),
          const SizedBox(height: 34),
          _letterCard(),
          const SizedBox(height: 26),
          _slogan(),
        ],
      ),
    );
  }

  /// 发件人：蓝色徽标 + "EIM即时通讯"（对应 Loging.vue 的 .sender）。
  Widget _senderBadge() {
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        Container(
          width: 46,
          height: 46,
          decoration: BoxDecoration(
            borderRadius: BorderRadius.circular(14),
            gradient: const LinearGradient(
              begin: Alignment.topLeft,
              end: Alignment.bottomRight,
              colors: [Color(0xFF4299E1), Color(0xFF3182CE)],
            ),
            boxShadow: const [
              BoxShadow(
                color: Color(0x594299E1),
                blurRadius: 20,
                offset: Offset(0, 8),
              ),
            ],
          ),
          alignment: Alignment.center,
          child: const Text(
            'EIM',
            style: TextStyle(
              fontSize: 14,
              fontWeight: FontWeight.w800,
              color: Colors.white,
              letterSpacing: 0.5,
            ),
          ),
        ),
        const SizedBox(width: 10),
        Text(
          'EIM即时通讯',
          style: TextStyle(
            fontSize: 14,
            fontWeight: FontWeight.w600,
            color: _theme.labelColor,
          ),
        ),
      ],
    );
  }

  /// 信纸：随时间段变化的问候语（对应 .letter / .letter-title / .letter-text）。
  Widget _letterCard() {
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.fromLTRB(24, 22, 24, 20),
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(16),
        boxShadow: const [
          BoxShadow(
            color: Color(0x292D3748),
            blurRadius: 44,
            offset: Offset(0, 18),
          ),
        ],
      ),
      child: Column(
        children: [
          Text(
            _theme.greeting,
            style: const TextStyle(
              fontSize: 13,
              fontWeight: FontWeight.w600,
              letterSpacing: 2,
              color: Color(0xFFA0AEC0),
            ),
          ),
          const SizedBox(height: 10),
          Text(
            _theme.message,
            textAlign: TextAlign.center,
            style: const TextStyle(
              fontSize: 20,
              fontWeight: FontWeight.w800,
              height: 1.5,
              color: Color(0xFF2D3748),
            ),
          ),
        ],
      ),
    );
  }

  /// 标语（对应 .slogan）。
  Widget _slogan() {
    return Text(
      '让消息零距离 · 使沟通更高效',
      style: TextStyle(
        fontSize: 13.5,
        fontWeight: FontWeight.w500,
        letterSpacing: 2,
        color: _theme.sloganColor,
      ),
    );
  }
}
