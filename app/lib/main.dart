import 'dart:async';
import 'dart:io';

// ignore_for_file: deprecated_member_use
import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart' as legacy;
import 'package:flutter/services.dart';
import 'package:get/get.dart';
import 'package:get_storage/get_storage.dart';
import 'package:material_ui/material_ui.dart';

import 'app/config/api_config.dart';
import 'app/data/services/api_client.dart';
import 'app/data/services/app_lifecycle_service.dart';
import 'app/data/services/chat_session.dart';
import 'app/data/services/public_ip_service.dart';
import 'app/data/services/session_service.dart';
import 'app/data/services/token_keeper.dart';
import 'app/modules/messages/widgets/chat_banner_host.dart';
import 'app/modules/messages/widgets/voice_call_overlay.dart';
import 'app/routes/app_pages.dart';
import 'app/routes/app_routes.dart';
import 'app/theme/app_theme.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  // 全局前后台观察者：退到后台时拉起前台服务，保住聊天 WebSocket。
  AppLifecycleService.instance.attach();
  if (kDebugMode || kProfileMode) {
    HttpOverrides.global = _DevHttpOverrides();
  }
  // 扫描收敛到启动页内部执行，首帧立即渲染
  await GetStorage.init();
  ApiConfig.restoreCachedHost();
  _bindSessionExpiry();
  // 公网出口 IP 预热：广场的 IP 属地靠它上报给后端
  // 有 24h 缓存时零开销；没有则后台拉一次，绝不阻塞首帧。
  PublicIpService.instance.warmUp();
  unawaited(
    SystemChrome.setPreferredOrientations([
      DeviceOrientation.portraitUp,
      DeviceOrientation.portraitDown,
    ]),
  );
  runApp(const EimApp());
}

/// 会话彻底失效（refreshToken 被服务端明确拒绝 / 被顶号）时的收尾动作：
/// 清掉本地凭证并回到登录页，避免用户停在一个永远 401 的页面里。
/// 原因带上，登录页会用弹窗显式提示（与 Web 端顶号弹窗对齐）。
void _bindSessionExpiry() {
  ApiClient.onSessionExpired = (String reason) {
    // 关键：完整拆除聊天/语音长连接并复位 ChatSession。
    // 之前只清凭证 + 跳登录页，ChatSession._started 仍为 true，重新登录后
    // start() 直接短路返回 —— 语音信令 WS 不会重建，Web 打过来永远「对方不在线」。
    unawaited(ChatSession.instance.stop());
    SessionService.instance.clear();
    SessionService.instance.sessionNotice = reason.isEmpty
        ? '登录状态已过期，请重新登录'
        : reason;
    if (Get.currentRoute == AppRoutes.login) return;
    Get.offAllNamed(AppRoutes.login);
  };
  // 提前续期：AccessToken 只有 30 分钟，靠定时检查 + 回前台补一次
  TokenKeeper.instance.start();
}

/// 仅在 debug 生效：接受自签名证书。release 保持系统默认校验。
class _DevHttpOverrides extends HttpOverrides {
  @override
  HttpClient createHttpClient(SecurityContext? context) {
    return super.createHttpClient(context)
      ..badCertificateCallback = (cert, host, port) => true;
  }
}

class EimApp extends StatelessWidget {
  const EimApp({super.key});

  @override
  Widget build(BuildContext context) {
    return GetMaterialApp(
      title: 'EIM即时通讯平台',
      debugShowCheckedModeBanner: false,
      theme: legacy.ThemeData(
        useMaterial3: true,
        scaffoldBackgroundColor: const Color(0xFFF7F8FA),
        colorScheme: legacy.ColorScheme.fromSeed(
          seedColor: AppTheme.primary,
          brightness: Brightness.light,
        ),
        pageTransitionsTheme: const legacy.PageTransitionsTheme(
          builders: {
            TargetPlatform.android: legacy.FadeForwardsPageTransitionsBuilder(),
          },
        ),
      ),
      // 页面用的是 material_ui 包，它的 Theme 与 flutter/material 的不是同一个
      // 注意这里取的是缓存的 ThemeData 实例：如果在 builder 里现算，
      // 每次 MediaQuery 变化（比如键盘弹出）都会生成一个新实例，
      // Theme 的 updateShouldNotify 判定为"变了"，整棵树被迫重建。
      //
      // ChatBannerHost 挂在 builder 层：任意页面收到私聊消息都能弹顶部横幅，
      // 它是覆盖层而不是新路由，不会给页面栈增加层级。
      builder: (context, child) => Theme(
        data: AppTheme.light,
        // 页面使用的是 material_ui 包，它的 ScaffoldMessenger 与
        // GetMaterialApp 内置的 flutter/material ScaffoldMessenger 是两套类型。
        // 不在这里补一个 material_ui 的 ScaffoldMessenger，页面里调用
        // ScaffoldMessenger.of(context) 会直接抛「No ScaffoldMessenger widget found」。
        child: ScaffoldMessenger(
          child: VoiceCallOverlay(
            child: ChatBannerHost(child: child ?? const SizedBox.shrink()),
          ),
        ),
      ),
      localizationsDelegates: const [GlobalMaterialLocalizations.delegate],
      initialRoute: AppRoutes.splash,
      getPages: AppPages.pages,
    );
  }
}
