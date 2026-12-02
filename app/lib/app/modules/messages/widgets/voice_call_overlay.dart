import 'dart:async';

import 'package:get/get.dart';
import 'package:material_ui/material_ui.dart';

import '../../../data/services/voice_call_service.dart';
import '../../../widgets/eim_avatar.dart';

/// 全局语音通话覆盖层 —— 对标 Web 端 VoiceCallOverlay.vue。
///
/// 挂在 GetMaterialApp.builder 里（与 ChatBannerHost 并列），是覆盖层而非新路由，
/// 因此不新增弹窗层级。phase != idle 时全屏锁定，吃掉所有点击与系统返回，
/// 只留「接听 / 拒绝 / 静音 / 挂断」四个操作，其余交互一律不可用。
///
/// 视觉：深色渐变通话界面（对标主流 IM 的通话页）。
/// 注意最外层必须包 Material —— builder 的 Stack 在 Navigator 之外，
/// 没有 Material 祖先时 Text 会画黄色双下划线。
class VoiceCallOverlay extends StatefulWidget {
  const VoiceCallOverlay({super.key, required this.child});

  final Widget child;

  @override
  State<VoiceCallOverlay> createState() => _VoiceCallOverlayState();
}

class _VoiceCallOverlayState extends State<VoiceCallOverlay>
    with SingleTickerProviderStateMixin {
  final VoiceCallService _call = VoiceCallService.instance;
  late final AnimationController _pulse = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 1600),
  )..repeat();

  @override
  void dispose() {
    _pulse.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Obx(() {
      final locked = _call.locked;
      return Stack(
        children: [
          widget.child,
          if (locked) Positioned.fill(child: _lockLayer()),
          Obx(() {
            final flash = _call.flash;
            if (flash.isEmpty) return const SizedBox.shrink();
            return Positioned(
              top: MediaQuery.of(context).padding.top + 8,
              left: 20,
              right: 20,
              child: IgnorePointer(
                child: Center(
                  child: Container(
                    padding: const EdgeInsets.symmetric(
                      horizontal: 14,
                      vertical: 9,
                    ),
                    decoration: BoxDecoration(
                      color: const Color(0xE6142236),
                      borderRadius: BorderRadius.circular(12),
                    ),
                    child: Text(
                      flash,
                      style: const TextStyle(
                        color: Colors.white,
                        fontSize: 12.5,
                      ),
                    ),
                  ),
                ),
              ),
            );
          }),
        ],
      );
    });
  }

  Widget _lockLayer() {
    return PopScope(
      canPop: false,
      child: Material(
        type: MaterialType.transparency,
        child: Container(
          decoration: const BoxDecoration(
            gradient: LinearGradient(
              begin: Alignment.topCenter,
              end: Alignment.bottomCenter,
              colors: [Color(0xFF0B1524), Color(0xFF16253D)],
            ),
          ),
          child: SafeArea(
            child: Column(
              children: [
                Expanded(
                  child: Column(
                    mainAxisAlignment: MainAxisAlignment.center,
                    children: [
                      _avatar(),
                      const SizedBox(height: 30),
                      Obx(() => Text(
                            _call.peerNickname.isEmpty
                                ? '未知用户'
                                : _call.peerNickname,
                            style: const TextStyle(
                              fontSize: 22,
                              fontWeight: FontWeight.w600,
                              color: Colors.white,
                            ),
                          )),
                      const SizedBox(height: 10),
                      Obx(() => Text(
                            _call.statusText.isEmpty
                                ? '准备中...'
                                : _call.statusText,
                            style: TextStyle(
                              fontSize: 14,
                              color: Colors.white.withValues(alpha: 0.72),
                            ),
                          )),
                      const SizedBox(height: 6),
                      Obx(() {
                        if (!_call.showBars) return const SizedBox.shrink();
                        return Text(
                          _call.timerText,
                          style: const TextStyle(
                            fontSize: 15,
                            color: Color(0xFF8FC0FF),
                            fontFeatures: [],
                          ),
                        );
                      }),
                    ],
                  ),
                ),
                _actions(),
                Obx(() => Padding(
                      padding: const EdgeInsets.only(top: 18, bottom: 14),
                      child: Text(
                        _call.phase == CallPhase.ending
                            ? '通话已结束，即将返回'
                            : '通话期间已锁定其他操作',
                        style: TextStyle(
                          fontSize: 11.5,
                          color: Colors.white.withValues(alpha: 0.4),
                        ),
                      ),
                    )),
              ],
            ),
          ),
        ),
      ),
    );
  }

  Widget _avatar() {
    return Obx(() {
      final ringing = _call.ringing;
      return SizedBox(
        width: 168,
        height: 168,
        child: Stack(
          alignment: Alignment.center,
          children: [
            if (ringing) ...[
              _pulseRing(delay: 0),
              _pulseRing(delay: 0.5),
            ],
            Container(
              width: 132,
              height: 132,
              decoration: BoxDecoration(
                shape: BoxShape.circle,
                boxShadow: [
                  BoxShadow(
                    color: const Color(0xFF2F6BFF).withValues(alpha: 0.28),
                    blurRadius: 34,
                    spreadRadius: 2,
                  ),
                ],
              ),
              child: EimAvatar(
                name: _call.peerNickname.isEmpty
                    ? _call.peer
                    : _call.peerNickname,
                avatar: _call.peerAvatar,
                size: 132,
              ),
            ),
          ],
        ),
      );
    });
  }

  /// 呼吸扩散圈：从贴着头像的位置扩到外圈并淡出。
  Widget _pulseRing({required double delay}) {
    return AnimatedBuilder(
      animation: _pulse,
      builder: (context, _) {
        final t = (_pulse.value - delay) % 1.0;
        return Container(
          width: 132 + 36 * t,
          height: 132 + 36 * t,
          decoration: BoxDecoration(
            shape: BoxShape.circle,
            border: Border.all(
              color: const Color(0xFF8FC0FF).withValues(alpha: 0.45 * (1 - t)),
              width: 1.6,
            ),
          ),
        );
      },
    );
  }

  Widget _actions() {
    return Obx(() {
      final phase = _call.phase;
      if (phase == CallPhase.ending) return const SizedBox.shrink();
      if (phase == CallPhase.incoming) {
        return Row(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            _actionButton(
              icon: Icons.call_end,
              color: const Color(0xFFE5484D),
              label: '拒绝',
              onTap: () => unawaited(_call.rejectIncomingCall()),
            ),
            const SizedBox(width: 72),
            _actionButton(
              icon: Icons.call,
              color: const Color(0xFF2BB656),
              label: '接听',
              onTap: () => unawaited(_call.acceptIncomingCall()),
            ),
          ],
        );
      }
      return Row(
        mainAxisAlignment: MainAxisAlignment.center,
        children: [
          _actionButton(
            icon: _call.micMuted ? Icons.mic_off : Icons.mic,
            color: _call.micMuted
                ? const Color(0x33FFFFFF)
                : const Color(0x1FFFFFFF),
            iconColor: _call.micMuted
                ? Colors.white
                : Colors.white.withValues(alpha: 0.92),
            label: _call.micMuted ? '已静音' : '静音',
            onTap: () => unawaited(_call.toggleMicrophone()),
          ),
          const SizedBox(width: 72),
          _actionButton(
            icon: Icons.call_end,
            color: const Color(0xFFE5484D),
            label: '挂断',
            onTap: () => unawaited(_call.hangUp()),
          ),
        ],
      );
    });
  }

  Widget _actionButton({
    required IconData icon,
    required Color color,
    Color? iconColor,
    required String label,
    required VoidCallback onTap,
  }) {
    return GestureDetector(
      onTap: onTap,
      child: Column(
        children: [
          Container(
            width: 66,
            height: 66,
            decoration: BoxDecoration(
              color: color,
              shape: BoxShape.circle,
            ),
            child: Icon(icon, size: 28, color: iconColor ?? Colors.white),
          ),
          const SizedBox(height: 8),
          Text(
            label,
            style: TextStyle(
              fontSize: 12,
              color: Colors.white.withValues(alpha: 0.68),
            ),
          ),
        ],
      ),
    );
  }
}
