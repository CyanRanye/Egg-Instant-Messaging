import 'package:get/get.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mobile_scanner/mobile_scanner.dart';
import 'package:permission_handler/permission_handler.dart';

import '../../data/services/auth_service.dart';
import '../../data/services/avatar_store.dart';
import '../../data/services/chat_session.dart';
import '../../data/services/qr_login_service.dart';
import '../../routes/app_routes.dart';
import '../../theme/app_theme.dart';

/// 扫一扫：扫描电脑端登录二维码并授权设备交接。
///
/// 交互顺序刻意做成「先说明、再申请系统权限」：
/// 直接弹系统授权框时用户不知道摄像头要用来干什么，拒绝率会明显更高。
class ScanPage extends StatefulWidget {
  const ScanPage({super.key});

  @override
  State<ScanPage> createState() => _ScanPageState();
}

class _ScanPageState extends State<ScanPage> {
  final MobileScannerController _controller = MobileScannerController(
    detectionSpeed: DetectionSpeed.noDuplicates,
    facing: CameraFacing.back,
  );
  final QrLoginService _qr = QrLoginService();

  bool _cameraReady = false;
  bool _busy = false;
  bool _torchOn = false;
  String? _hint;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) => _bootstrap());
  }

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  /// 权限入口：已授权直接进扫码；未授权先说明用途，再触发系统授权框。
  Future<void> _bootstrap() async {
    final status = await Permission.camera.status;
    if (status.isGranted) {
      if (mounted) setState(() => _cameraReady = true);
      return;
    }

    final agreed = await _confirmCameraUsage();
    if (!mounted) return;
    if (agreed != true) {
      Navigator.of(context).maybePop();
      return;
    }

    final result = await Permission.camera.request();
    if (!mounted) return;
    if (result.isGranted) {
      setState(() => _cameraReady = true);
      return;
    }

    if (result.isPermanentlyDenied) {
      await _showPermissionBlocked();
      if (mounted) Navigator.of(context).maybePop();
      return;
    }

    setState(() {
      _hint = '未获得摄像头权限，无法扫描二维码';
    });
  }

  Future<bool?> _confirmCameraUsage() {
    return showDialog<bool>(
      context: context,
      barrierDismissible: false,
      builder: (dialogContext) => AlertDialog(
        surfaceTintColor: Colors.transparent,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(16),
          side: const BorderSide(color: AppTheme.divider),
        ),
        icon: const Icon(Icons.photo_camera_outlined, color: AppTheme.primary, size: 28),
        title: const Text(
          '需要使用摄像头',
          style: TextStyle(fontSize: 16, fontWeight: FontWeight.w600),
        ),
        content: const Text(
          '扫描登录二维码需要使用摄像头。摄像头画面仅在本机解析，不会上传或保存。',
          style: TextStyle(fontSize: 13.5, height: 1.6),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(dialogContext).pop(false),
            child: const Text('暂不使用', style: TextStyle(color: AppTheme.textSecondary)),
          ),
          FilledButton(
            onPressed: () => Navigator.of(dialogContext).pop(true),
            child: const Text('允许使用'),
          ),
        ],
      ),
    );
  }

  Future<void> _showPermissionBlocked() {
    return showDialog<void>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        surfaceTintColor: Colors.transparent,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(16),
          side: const BorderSide(color: AppTheme.divider),
        ),
        title: const Text(
          '摄像头权限已关闭',
          style: TextStyle(fontSize: 16, fontWeight: FontWeight.w600),
        ),
        content: const Text(
          '请在系统设置中开启摄像头权限后再使用扫一扫。',
          style: TextStyle(fontSize: 13.5, height: 1.6),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(dialogContext).pop(),
            child: const Text('知道了', style: TextStyle(color: AppTheme.textSecondary)),
          ),
          FilledButton(
            onPressed: () {
              Navigator.of(dialogContext).pop();
              openAppSettings();
            },
            child: const Text('去设置'),
          ),
        ],
      ),
    );
  }

  Future<void> _onDetect(BarcodeCapture capture) async {
    if (_busy || !_cameraReady) return;
    final raw = capture.barcodes.isEmpty ? null : capture.barcodes.first.rawValue;
    if (raw == null || raw.isEmpty) return;

    final ticketId = QrLoginService.parseTicketId(raw);
    if (ticketId == null) {
      _showHint('这不是 EIM 的登录二维码');
      return;
    }

    setState(() => _busy = true);
    await _controller.stop();

    final result = await _qr.scan(ticketId);
    if (!mounted) return;

    if (!result.isOk) {
      _showHint(result.message);
      await _resumeScan();
      return;
    }

    final confirmed = await _confirmAuthorize(result.data ?? const {});
    if (!mounted) return;
    if (confirmed != true) {
      await _resumeScan();
      return;
    }

    await _authorize(ticketId);
  }

  Future<void> _resumeScan() async {
    if (!mounted) return;
    setState(() => _busy = false);
    try {
      await _controller.start();
    } catch (_) {
      // 控制器可能已释放，忽略即可
    }
  }

  /// 授权确认：必须把「本机会退出登录」说清楚，这是整个流程唯一的不可逆动作。
  Future<bool?> _confirmAuthorize(Map<String, dynamic> info) {
    final device = (info['createUa'] ?? '未知设备').toString();
    final account = (info['account'] ?? '').toString();

    return showDialog<bool>(
      context: context,
      barrierDismissible: false,
      builder: (dialogContext) => AlertDialog(
        surfaceTintColor: Colors.transparent,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(16),
          side: const BorderSide(color: AppTheme.divider),
        ),
        title: const Text(
          '在电脑上登录？',
          style: TextStyle(fontSize: 16, fontWeight: FontWeight.w600),
        ),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            _infoRow(Icons.computer_outlined, '电脑端', device),
            if (account.isNotEmpty) ...[
              const SizedBox(height: 8),
              _infoRow(Icons.person_outline, '账号', account),
            ],
            const SizedBox(height: 14),
            Container(
              padding: const EdgeInsets.all(11),
              decoration: BoxDecoration(
                color: const Color(0xFFFFF7E8),
                borderRadius: BorderRadius.circular(10),
              ),
              child: const Text(
                '确认后，本机将退出登录并停止接收消息；电脑端完成登录后即可正常使用。',
                style: TextStyle(fontSize: 12.5, height: 1.6, color: Color(0xFF8A5A12)),
              ),
            ),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(dialogContext).pop(false),
            child: const Text('取消', style: TextStyle(color: AppTheme.textSecondary)),
          ),
          FilledButton(
            onPressed: () => Navigator.of(dialogContext).pop(true),
            child: const Text('确认登录'),
          ),
        ],
      ),
    );
  }

  Widget _infoRow(IconData icon, String label, String value) {
    return Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Icon(icon, size: 15, color: AppTheme.textSecondary),
        const SizedBox(width: 6),
        Text(
          '$label：',
          style: const TextStyle(fontSize: 13, color: AppTheme.textSecondary),
        ),
        Expanded(
          child: Text(
            value,
            style: const TextStyle(fontSize: 13, color: AppTheme.textPrimary),
          ),
        ),
      ],
    );
  }

  /// 完成交接：服务端已返回 ready，本机必须主动下线把槽位让出来。
  ///
  /// 顺序不能反：先断长连接 → 再调服务端登出（删 online 与 token）→ 最后清本地。
  /// 只清本地而不调服务端，电脑端会永远等不到「槽位已空」。
  Future<void> _authorize(String ticketId) async {
    setState(() => _busy = true);

    final result = await _qr.authorize(ticketId);
    if (!mounted) return;
    if (!result.isOk) {
      _showHint(result.message);
      await _resumeScan();
      return;
    }

    await ChatSession.instance.stop();
    final serverLogout = await _qr.logoutOnServer();
    await AuthService().localLogout();
    await AvatarStore.instance.clear();

    if (!mounted) return;
    Navigator.of(context).popUntil((route) => route.isFirst);
    Get.offAllNamed(AppRoutes.login);
    Get.snackbar(
      '已退出登录',
      serverLogout ? '电脑端已完成登录，本机登录状态已失效' : '电脑端已完成登录，请在电脑端继续使用',
      snackPosition: SnackPosition.BOTTOM,
      duration: const Duration(seconds: 4),
      margin: const EdgeInsets.all(16),
    );
  }

  void _showHint(String message) {
    if (!mounted) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(
        SnackBar(
          content: Text(message),
          behavior: SnackBarBehavior.floating,
          margin: const EdgeInsets.all(16),
          duration: const Duration(seconds: 2),
        ),
      );
  }

  Future<void> _toggleTorch() async {
    try {
      await _controller.toggleTorch();
      if (mounted) setState(() => _torchOn = !_torchOn);
    } catch (_) {
      _showHint('当前设备不支持手电筒');
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: Colors.black,
      body: Stack(
        fit: StackFit.expand,
        children: [
          if (_cameraReady)
            MobileScanner(
              controller: _controller,
              onDetect: _onDetect,
              errorBuilder: (context, error) => _buildCameraError(error),
            )
          else
            _buildPermissionPlaceholder(),

          if (_cameraReady) const IgnorePointer(child: CustomPaint(painter: _ScanMaskPainter())),

          _buildTopBar(),
          _buildBottomTip(),
          if (_busy) _buildBusyMask(),
        ],
      ),
    );
  }

  Widget _buildCameraError(MobileScannerException error) {
    return Center(
      child: Padding(
        padding: const EdgeInsets.all(32),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            const Icon(Icons.no_photography_outlined, color: Colors.white54, size: 34),
            const SizedBox(height: 12),
            Text(
              '无法启动摄像头\n${error.errorDetails?.message ?? ''}',
              textAlign: TextAlign.center,
              style: const TextStyle(color: Colors.white70, fontSize: 13, height: 1.6),
            ),
            const SizedBox(height: 16),
            TextButton(
              onPressed: _bootstrap,
              child: const Text('重试'),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildPermissionPlaceholder() {
    return Center(
      child: Padding(
        padding: const EdgeInsets.all(32),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            const Icon(Icons.photo_camera_outlined, color: Colors.white54, size: 36),
            const SizedBox(height: 14),
            Text(
              _hint ?? '正在等待摄像头授权…',
              textAlign: TextAlign.center,
              style: const TextStyle(color: Colors.white70, fontSize: 13.5, height: 1.6),
            ),
            const SizedBox(height: 18),
            FilledButton(
              onPressed: _bootstrap,
              child: const Text('授权摄像头'),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildTopBar() {
    return Positioned(
      top: 0,
      left: 0,
      right: 0,
      child: SafeArea(
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 6),
          child: Row(
            children: [
              IconButton(
                onPressed: () => Navigator.of(context).maybePop(),
                icon: const Icon(Icons.arrow_back_ios_new_rounded, color: Colors.white, size: 19),
              ),
              const Expanded(
                child: Text(
                  '扫一扫',
                  textAlign: TextAlign.center,
                  style: TextStyle(color: Colors.white, fontSize: 16, fontWeight: FontWeight.w600),
                ),
              ),
              IconButton(
                onPressed: _cameraReady ? _toggleTorch : null,
                icon: Icon(
                  _torchOn ? Icons.flashlight_on_rounded : Icons.flashlight_off_rounded,
                  color: _cameraReady ? Colors.white : Colors.white38,
                  size: 20,
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _buildBottomTip() {
    return Positioned(
      left: 24,
      right: 24,
      bottom: 0,
      child: SafeArea(
        child: Padding(
          padding: const EdgeInsets.only(bottom: 28),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              const Text(
                '将电脑端的登录二维码放入框内',
                style: TextStyle(color: Colors.white, fontSize: 14, fontWeight: FontWeight.w500),
              ),
              const SizedBox(height: 8),
              Text(
                '扫描后需在本机确认，确认即退出本机登录',
                style: TextStyle(color: Colors.white.withValues(alpha: 0.62), fontSize: 12, height: 1.6),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _buildBusyMask() {
    return Container(
      color: Colors.black54,
      child: const Center(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            SizedBox(
              width: 26,
              height: 26,
              child: CircularProgressIndicator(strokeWidth: 2.4, color: Colors.white),
            ),
            SizedBox(height: 12),
            Text(
              '正在处理…',
              style: TextStyle(color: Colors.white, fontSize: 13),
            ),
          ],
        ),
      ),
    );
  }
}

/// 取景遮罩：四周压暗，中间留出扫描框并画四个角标。
class _ScanMaskPainter extends CustomPainter {
  const _ScanMaskPainter();

  static const double _boxSize = 232;

  @override
  void paint(Canvas canvas, Size size) {
    final center = Offset(size.width / 2, size.height * 0.44);
    final rect = Rect.fromCenter(center: center, width: _boxSize, height: _boxSize);
    final rrect = RRect.fromRectAndRadius(rect, const Radius.circular(18));

    final mask = Path()
      ..addRect(Offset.zero & size)
      ..addRRect(rrect)
      ..fillType = PathFillType.evenOdd;
    canvas.drawPath(mask, Paint()..color = Colors.black.withValues(alpha: 0.56));

    final corner = Paint()
      ..color = AppTheme.primary
      ..strokeWidth = 3
      ..strokeCap = StrokeCap.round
      ..style = PaintingStyle.stroke;

    const len = 24.0;
    // 左上
    canvas.drawLine(rect.topLeft.translate(0, len), rect.topLeft, corner);
    canvas.drawLine(rect.topLeft, rect.topLeft.translate(len, 0), corner);
    // 右上
    canvas.drawLine(rect.topRight.translate(-len, 0), rect.topRight, corner);
    canvas.drawLine(rect.topRight, rect.topRight.translate(0, len), corner);
    // 左下
    canvas.drawLine(rect.bottomLeft.translate(0, -len), rect.bottomLeft, corner);
    canvas.drawLine(rect.bottomLeft, rect.bottomLeft.translate(len, 0), corner);
    // 右下
    canvas.drawLine(rect.bottomRight.translate(-len, 0), rect.bottomRight, corner);
    canvas.drawLine(rect.bottomRight, rect.bottomRight.translate(0, -len), corner);
  }

  @override
  bool shouldRepaint(covariant _ScanMaskPainter oldDelegate) => false;
}
