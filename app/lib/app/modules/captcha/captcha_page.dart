import 'dart:math';

import 'package:get/get.dart';
import 'package:material_ui/material_ui.dart';

import '../../data/services/captcha_service.dart';
import '../../data/services/session_service.dart';
import '../../theme/app_theme.dart';

const double kCaptchaW = 300;
const double kCaptchaH = 160;
const double kCaptchaL = 42;
const double kCaptchaR = 9;
const double kCaptchaPad = kCaptchaR + 2;
const double kCaptchaThumb = 44;
const double kCaptchaMaxX = kCaptchaW - kCaptchaThumb;
const int kCaptchaTolerance = 6;

class CaptchaPage extends StatefulWidget {
  const CaptchaPage({super.key});

  @override
  State<CaptchaPage> createState() => _CaptchaPageState();
}

class _CaptchaPageState extends State<CaptchaPage> {
  static const double w = kCaptchaW;
  static const double h = kCaptchaH;
  static const double l = kCaptchaL;
  static const double pad = kCaptchaPad;
  static const double thumb = kCaptchaThumb;
  static const double maxX = kCaptchaMaxX;
  static const int tolerance = kCaptchaTolerance;

  final CaptchaService _service = CaptchaService.instance;
  final Random _random = Random();

  CaptchaChallenge? _challenge;
  double _x = 0;
  double _dragStartX = 0;
  double _startClientX = 0;
  int _startAt = 0;
  final List<double> _trail = <double>[];
  bool _loading = true;
  bool _dragging = false;
  bool _verifying = false;
  String _message = '向右拖动滑块完成拼图';
  bool _success = false;
  int _seed = 0;

  @override
  void initState() {
    super.initState();
    _regenerate();
  }

  Future<void> _regenerate() async {
    setState(() {
      _loading = true;
      _message = '正在加载验证...';
      _success = false;
      _x = 0;
      _trail.clear();
    });
    final result = await _service.challenge();
    if (!mounted) return;
    if (!result.isOk || result.data == null) {
      setState(() {
        _loading = false;
        _message = result.message.isEmpty ? '验证加载失败' : result.message;
      });
      return;
    }
    setState(() {
      _challenge = result.data;
      _seed = _random.nextInt(1 << 30);
      _loading = false;
      _message = '向右拖动滑块完成拼图';
    });
  }

  void _onDragStart(DragStartDetails details) {
    if (_loading || _verifying || _success || _challenge == null) return;
    _dragging = true;
    _startClientX = details.globalPosition.dx;
    _dragStartX = _x;
    _startAt = DateTime.now().millisecondsSinceEpoch;
    _trail
      ..clear()
      ..add(_x);
  }

  void _onDragUpdate(DragUpdateDetails details) {
    if (!_dragging) return;
    final next = (_dragStartX + details.globalPosition.dx - _startClientX)
        .clamp(0.0, maxX);
    _trail.add(next);
    if (_trail.length > 400) _trail.removeAt(0);
    setState(() => _x = next);
  }

  Future<void> _onDragEnd(DragEndDetails details) async {
    if (!_dragging) return;
    _dragging = false;
    final challenge = _challenge;
    if (challenge == null) return;

    final duration = DateTime.now().millisecondsSinceEpoch - _startAt;
    if ((_x - challenge.targetX).abs() > tolerance) {
      _fail('位置偏差过大，请再试一次');
      return;
    }
    if (duration < 90 || _trail.length < 3) {
      _fail('拖动过快，请再试一次');
      return;
    }
    var maxJump = 0.0;
    for (var i = 1; i < _trail.length; i++) {
      maxJump = max(maxJump, _trail[i] - _trail[i - 1]);
    }
    if (maxJump > maxX * 0.6) {
      _fail('拖动不连续，请再试一次');
      return;
    }

    setState(() {
      _verifying = true;
      _message = '正在校验...';
    });
    final result = await _service.verify(
      challengeId: challenge.challengeId,
      offsetX: _x.round(),
      duration: duration,
    );
    if (!mounted) return;
    if (!result.isOk) {
      setState(() {
        _verifying = false;
        _message = result.message.isEmpty ? '验证失败，请重试' : result.message;
      });
      await Future<void>.delayed(const Duration(milliseconds: 600));
      await _regenerate();
      return;
    }
    setState(() {
      _verifying = false;
      _success = true;
      _message = '验证通过';
    });
    await Future<void>.delayed(const Duration(milliseconds: 450));
    if (mounted) Get.back<bool>(result: true);
  }

  void _fail(String text) {
    setState(() => _message = text);
    Future<void>.delayed(const Duration(milliseconds: 700), () {
      if (mounted) _regenerate();
    });
  }

  @override
  Widget build(BuildContext context) {
    final challenge = _challenge;
    final targetY = challenge?.targetY ?? 60;

    return Scaffold(
      backgroundColor: AppTheme.background,
      appBar: AppBar(title: const Text('安全验证')),
      body: SafeArea(
        child: SingleChildScrollView(
          padding: const EdgeInsets.all(20),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              const Text(
                '请拖动滑块，将拼图移动到缺口位置',
                style: TextStyle(fontSize: 14, color: AppTheme.textSecondary),
              ),
              const SizedBox(height: 18),
              Center(
                child: Container(
                  width: w,
                  height: h,
                  decoration: BoxDecoration(
                    borderRadius: BorderRadius.circular(10),
                    border: Border.all(color: AppTheme.divider),
                  ),
                  clipBehavior: Clip.antiAlias,
                  child: _loading || challenge == null
                      ? const Center(child: CircularProgressIndicator())
                      : Stack(
                          children: [
                            Positioned.fill(
                              child: CustomPaint(
                                painter: _BackgroundPainter(
                                  targetX: challenge.targetX,
                                  targetY: targetY,
                                  seed: _seed,
                                ),
                              ),
                            ),
                            Positioned(
                              left: _x,
                              top: targetY - pad,
                              width: l + pad * 2,
                              height: l + pad * 2,
                              child: CustomPaint(
                                painter: const _PuzzlePainter(),
                              ),
                            ),
                          ],
                        ),
                ),
              ),
              const SizedBox(height: 18),
              Center(
                child: GestureDetector(
                  behavior: HitTestBehavior.opaque,
                  onHorizontalDragStart: _onDragStart,
                  onHorizontalDragUpdate: _onDragUpdate,
                  onHorizontalDragEnd: _onDragEnd,
                  child: Container(
                    width: w,
                    height: thumb,
                    decoration: BoxDecoration(
                      color: AppTheme.surface,
                      borderRadius: BorderRadius.circular(22),
                      border: Border.all(color: AppTheme.divider),
                    ),
                    child: Stack(
                      children: [
                        Center(
                          child: Text(
                            _message,
                            style: TextStyle(
                              fontSize: 13,
                              color: _success
                                  ? const Color(0xFF15803D)
                                  : AppTheme.textSecondary,
                            ),
                          ),
                        ),
                        Positioned(
                          left: _x,
                          top: 0,
                          width: thumb,
                          height: thumb,
                          child: Container(
                            decoration: BoxDecoration(
                              color: _success
                                  ? const Color(0xFF15803D)
                                  : AppTheme.primary,
                              borderRadius: BorderRadius.circular(22),
                            ),
                            child: Icon(
                              _success ? Icons.check : Icons.chevron_right,
                              color: Colors.white,
                              size: 22,
                            ),
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
              const SizedBox(height: 16),
              OutlinedButton.icon(
                onPressed: _loading || _verifying ? null : _regenerate,
                icon: const Icon(Icons.refresh, size: 16),
                label: const Text('换一张'),
              ),
              const SizedBox(height: 12),
              Text(
                '当前设备：${SessionService.instance.deviceId ?? "-"}',
                textAlign: TextAlign.center,
                style: const TextStyle(
                  fontSize: 11,
                  color: AppTheme.textSecondary,
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

Path _puzzlePath(double x, double y) {
  final path = Path()
    ..moveTo(x, y)
    ..lineTo(x + kCaptchaL / 2 - kCaptchaR, y)
    ..quadraticBezierTo(
      x + kCaptchaL / 2,
      y - kCaptchaR * 2,
      x + kCaptchaL / 2 + kCaptchaR,
      y,
    )
    ..lineTo(x + kCaptchaL, y)
    ..lineTo(x + kCaptchaL, y + kCaptchaL / 2 - kCaptchaR)
    ..quadraticBezierTo(
      x + kCaptchaL + kCaptchaR * 2,
      y + kCaptchaL / 2,
      x + kCaptchaL,
      y + kCaptchaL / 2 + kCaptchaR,
    )
    ..lineTo(x + kCaptchaL, y + kCaptchaL)
    ..lineTo(x, y + kCaptchaL)
    ..close();
  return path;
}

class _BackgroundPainter extends CustomPainter {
  const _BackgroundPainter({
    required this.targetX,
    required this.targetY,
    required this.seed,
  });

  final double targetX;
  final double targetY;
  final int seed;

  @override
  void paint(Canvas canvas, Size size) {
    final rect = Offset.zero & size;
    final gradient = LinearGradient(
      begin: Alignment.topLeft,
      end: Alignment.bottomRight,
      colors: [
        Color.fromRGBO(59, 130, 246, 0.85),
        Color.fromRGBO(37, 99, 235, 0.9),
        Color.fromRGBO(14, 165, 233, 0.85),
      ],
    );
    canvas.drawRect(rect, Paint()..shader = gradient.createShader(rect));

    final random = Random(seed);
    for (var i = 0; i < 8; i++) {
      final c = Offset(
        random.nextDouble() * kCaptchaW,
        random.nextDouble() * kCaptchaH,
      );
      canvas.drawCircle(
        c,
        18 + random.nextDouble() * 42,
        Paint()..color = Color.fromRGBO(255, 255, 255, 0.12),
      );
    }
    for (var i = 0; i < 10; i++) {
      final y = random.nextDouble() * kCaptchaH;
      canvas.drawLine(
        Offset(0, y),
        Offset(kCaptchaW, y - 20 + random.nextDouble() * 40),
        Paint()
          ..color = Color.fromRGBO(255, 255, 255, 0.16)
          ..strokeWidth = 1,
      );
    }

    final gap = _puzzlePath(targetX + kCaptchaPad, targetY);
    canvas.drawPath(gap, Paint()..color = const Color(0x990F172A));
    canvas.drawPath(
      gap,
      Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1.5
        ..color = Colors.white,
    );
  }

  @override
  bool shouldRepaint(covariant _BackgroundPainter oldDelegate) {
    return oldDelegate.targetX != targetX ||
        oldDelegate.targetY != targetY ||
        oldDelegate.seed != seed;
  }
}

class _PuzzlePainter extends CustomPainter {
  const _PuzzlePainter();

  @override
  void paint(Canvas canvas, Size size) {
    final path = _puzzlePath(kCaptchaPad, kCaptchaPad);
    canvas.drawPath(path, Paint()..color = const Color(0xD9FFFFFF));
    canvas.drawPath(
      path,
      Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1.5
        ..color = AppTheme.primaryDark,
    );
  }

  @override
  bool shouldRepaint(covariant _PuzzlePainter oldDelegate) => false;
}
