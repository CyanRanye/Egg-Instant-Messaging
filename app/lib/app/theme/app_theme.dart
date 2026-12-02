import 'package:material_ui/material_ui.dart';

/// 与 Vue 端一致的简约白 + 蓝主题。
///
/// 重要：本项目页面用的是 `package:material_ui/material_ui.dart`
/// （Flutter 新版把 Material 从 flutter/material 拆出的独立包），
/// 它的 ThemeData / Theme 与 `package:flutter/material.dart` 是**两套互不相通**
/// 的类型和 InheritedWidget。
///
/// 之前的主题写成了 flutter/material 的 ThemeData，再交给 GetMaterialApp 的
/// `theme:`，结果页面侧的 material_ui 组件根本读不到，全部回退到 Material 3
/// 默认主题（surface = #FEF7FF，就是那层"发紫的白"）。
/// 所以这里必须用 material_ui 的 ThemeData，并由 MaterialApp 的 builder 注入。
///
/// 另外，这里**不使用** `ColorScheme.fromSeed`：种子算法会把中性色算成带紫色相
/// 的灰（surface #FAF8FF、surfaceContainerLow #F4F3FA），一律改为显式色板。
class AppTheme {
  AppTheme._();

  /// 品牌蓝：与 Web 登录页 AuthPanel 的 --accent 一致。
  static const Color primary = Color(0xFF2F6BFF);
  static const Color primaryDark = Color(0xFF2559E0);

  /// 页面底色：对齐 Web 端 MainLayout 的 #f7f8fa，中性冷灰白，不带蓝/紫色相。
  static const Color background = Color(0xFFF7F8FA);

  /// 卡片 / 输入框 / 面板 / 弹层底色。
  static const Color surface = Color(0xFFFFFFFF);

  static const Color textPrimary = Color(0xFF1F2430);
  static const Color textSecondary = Color(0xFF6B7A99);
  static const Color divider = Color(0xFFE9EDF3);

  /// 显式色板：中性色全部收敛到白/灰，只有 primary 系是蓝色。
  static const ColorScheme scheme = ColorScheme(
    brightness: Brightness.light,
    primary: primary,
    onPrimary: Colors.white,
    primaryContainer: Color(0xFFE7EFFF),
    onPrimaryContainer: primaryDark,
    secondary: Color(0xFF4B6FA8),
    onSecondary: Colors.white,
    secondaryContainer: Color(0xFFEAF1FF),
    onSecondaryContainer: Color(0xFF163C7A),
    error: Color(0xFFD93F3F),
    onError: Colors.white,
    errorContainer: Color(0xFFFDECEC),
    onErrorContainer: Color(0xFF8C1D18),
    surface: surface,
    onSurface: textPrimary,
    onSurfaceVariant: textSecondary,
    surfaceDim: Color(0xFFE3E6EC),
    surfaceBright: surface,
    // 下面几个表面层级在 M3 组件（弹层、卡片、列表容器）里被大量引用，
    // 这里固定为白/中性灰，避免出现偏紫的底。
    surfaceContainerLowest: surface,
    surfaceContainerLow: background,
    surfaceContainer: Color(0xFFF2F4F7),
    surfaceContainerHigh: Color(0xFFEBEEF3),
    surfaceContainerHighest: Color(0xFFE5E9EF),
    outline: Color(0xFFC7CED9),
    outlineVariant: divider,
    shadow: Color(0xFF000000),
    scrim: Color(0xFF000000),
    inverseSurface: Color(0xFF2A2F3A),
    onInverseSurface: Color(0xFFF5F7FA),
    inversePrimary: Color(0xFF9DBAFF),
  );

  /// 主题只构建一次。
  ///
  /// 之前这里是个 getter，`GetMaterialApp.builder` 每次重建都会现算一份新的
  /// ThemeData：新实例会让 Theme 这个 InheritedWidget 认为数据变了，
  /// 于是键盘弹出、路由切换时整棵树都要跟着重建，体感就是"卡"。
  static final ThemeData light = _buildLight();

  static ThemeData _buildLight() {
    return ThemeData(
      useMaterial3: true,
      colorScheme: scheme,
      scaffoldBackgroundColor: background,
      canvasColor: surface,
      dividerColor: divider,
      // InkSparkle 需要运行时编译 shader，低端机上点按会明显掉帧；
      // 波纹溅射效果对这套简约白蓝 UI 也没有加成。
      splashFactory: InkRipple.splashFactory,
      // Android 默认的 ZoomPageTransitionsBuilder 会把「新页面 + 底下的页面」
      // 一起缩放：进入时 0.85→1，退出时再缩回去。手势返回时整层都在缩小，
      // 手感很"飘"。换成 M3 的横向淡入淡出，只有新页面平移淡入，
      // 底层页面完全不动，这才是"新内容盖上来"而不是"整层被替换"。
      pageTransitionsTheme: const PageTransitionsTheme(
        builders: {
          TargetPlatform.android: FadeForwardsPageTransitionsBuilder(),
        },
      ),
      appBarTheme: const AppBarThemeData(
        backgroundColor: surface,
        foregroundColor: textPrimary,
        elevation: 0,
        scrolledUnderElevation: 0,
        surfaceTintColor: Colors.transparent,
        centerTitle: true,
        titleTextStyle: TextStyle(
          fontSize: 17,
          fontWeight: FontWeight.w600,
          color: textPrimary,
        ),
      ),
      cardTheme: CardThemeData(
        color: surface,
        elevation: 0,
        surfaceTintColor: Colors.transparent,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(12),
          side: const BorderSide(color: divider),
        ),
      ),
      inputDecorationTheme: InputDecorationThemeData(
        filled: true,
        // 浅灰蓝底 + 细灰边框。聚焦时不放大边框也不变蓝 —— 对齐群成员搜索框
        // （ContactsSearchField）的观感：始终是浅灰填充 + 灰色细描边，
        // 之前聚焦时品牌蓝 1.5px 描边被用户明确要求去掉（"蓝色大边框"）。
        fillColor: const Color(0xFFF4F6FA),
        isDense: true,
        contentPadding: const EdgeInsets.symmetric(
          horizontal: 14,
          vertical: 13,
        ),
        border: OutlineInputBorder(
          borderRadius: BorderRadius.circular(12),
          borderSide: const BorderSide(color: divider),
        ),
        enabledBorder: OutlineInputBorder(
          borderRadius: BorderRadius.circular(12),
          borderSide: const BorderSide(color: divider),
        ),
        focusedBorder: OutlineInputBorder(
          borderRadius: BorderRadius.circular(12),
          borderSide: const BorderSide(color: divider),
        ),
        errorBorder: OutlineInputBorder(
          borderRadius: BorderRadius.circular(12),
          borderSide: const BorderSide(color: Color(0xFFD93F3F)),
        ),
        focusedErrorBorder: OutlineInputBorder(
          borderRadius: BorderRadius.circular(12),
          borderSide: const BorderSide(color: Color(0xFFD93F3F), width: 1.5),
        ),
        hintStyle: const TextStyle(
          color: Color(0xFFA6B2C6),
          fontSize: 13.5,
          fontWeight: FontWeight.w400,
        ),
        errorStyle: const TextStyle(fontSize: 11.5),
      ),
      // 注意：minimumSize 的宽度是 infinity，目的是让表单里的按钮自动撑满一行。
      // 代价是**任何放在 Row 里、且不是 Expanded 子节点的 ElevatedButton**
      // 都会拿到无约束宽度 + minWidth=infinity，直接把这行（乃至整页）的
      // 布局搞崩（页面表现就是整屏空白，日志里也未必有异常）。
      // 这类按钮必须自己显式给 minimumSize / fixedSize，参见广场 header 的发帖按钮。
      elevatedButtonTheme: ElevatedButtonThemeData(
        style: ElevatedButton.styleFrom(
          backgroundColor: primary,
          foregroundColor: Colors.white,
          minimumSize: const Size(double.infinity, 46),
          shape: RoundedRectangleBorder(
            borderRadius: BorderRadius.circular(10),
          ),
          textStyle: const TextStyle(fontSize: 15, fontWeight: FontWeight.w600),
        ),
      ),
      // 弹层默认底色在 M3 下取 surfaceContainerLow，这里统一改白。
      bottomSheetTheme: const BottomSheetThemeData(
        backgroundColor: surface,
        modalBackgroundColor: surface,
        surfaceTintColor: Colors.transparent,
        elevation: 0,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.vertical(top: Radius.circular(16)),
        ),
      ),
      dialogTheme: const DialogThemeData(
        backgroundColor: surface,
        surfaceTintColor: Colors.transparent,
        elevation: 0,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.all(Radius.circular(14)),
        ),
      ),
      snackBarTheme: const SnackBarThemeData(
        backgroundColor: Color(0xFF2A2F3A),
        contentTextStyle: TextStyle(fontSize: 13, color: Colors.white),
        behavior: SnackBarBehavior.floating,
        elevation: 3,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.all(Radius.circular(10)),
        ),
      ),
      dividerTheme: const DividerThemeData(
        color: divider,
        thickness: 1,
        space: 1,
      ),
      listTileTheme: const ListTileThemeData(
        textColor: textPrimary,
        iconColor: textSecondary,
        tileColor: Colors.transparent,
      ),
      textSelectionTheme: const TextSelectionThemeData(
        cursorColor: primary,
        selectionColor: Color(0x332F6BFF),
        selectionHandleColor: primary,
      ),
      progressIndicatorTheme: const ProgressIndicatorThemeData(color: primary),
      bottomNavigationBarTheme: const BottomNavigationBarThemeData(
        backgroundColor: surface,
        selectedItemColor: primary,
        unselectedItemColor: textSecondary,
        selectedLabelStyle: TextStyle(
          fontSize: 11,
          fontWeight: FontWeight.w500,
        ),
        unselectedLabelStyle: TextStyle(fontSize: 11),
        type: BottomNavigationBarType.fixed,
        elevation: 0,
      ),
    );
  }
}
