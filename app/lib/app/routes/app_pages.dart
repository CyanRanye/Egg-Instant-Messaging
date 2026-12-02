import 'package:get/get.dart';
import 'package:material_ui/material_ui.dart';

import '../modules/login/login_page.dart';
import '../modules/login/splash_page.dart';
import '../modules/main/main_page.dart';
import 'app_routes.dart';

class AppPages {
  AppPages._();

  static final pages = <GetPage>[
    GetPage(
      name: AppRoutes.splash,
      page: () => const SplashPage(),
      transition: Transition.fadeIn,
      transitionDuration: const Duration(milliseconds: 240),
    ),
    GetPage(
      name: AppRoutes.login,
      page: () => const LoginPage(),
      transition: Transition.fadeIn,
      transitionDuration: const Duration(milliseconds: 320),
      curve: Curves.easeOutCubic,
    ),
    GetPage(
      name: AppRoutes.main,
      page: () => const MainPage(),
      transition: Transition.fadeIn,
      transitionDuration: const Duration(milliseconds: 320),
      curve: Curves.easeOutCubic,
    ),
  ];
}
