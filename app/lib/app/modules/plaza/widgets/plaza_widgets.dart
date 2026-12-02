import 'dart:async';
import 'dart:io';
import 'dart:math' as math;

import 'package:audioplayers/audioplayers.dart';
import 'package:material_ui/material_ui.dart';

import '../../../theme/app_theme.dart';
import '../../../widgets/eim_avatar.dart';

/// 广场通用小件：卡片、标签、空态、图片网格、语音条、页面内提示条。
///
/// 这一层刻意不复用 `showDialog` / `showModalBottomSheet`：广场要求所有
/// 子视图都在同一页面内切换，任何新开的路由层都会带来缩放转场，
/// 与「只复用页面」的交互约定冲突。

/// 白底圆角卡片。
class PlazaCard extends StatelessWidget {
  const PlazaCard({
    super.key,
    required this.child,
    this.padding = const EdgeInsets.fromLTRB(14, 14, 14, 14),
    this.margin = EdgeInsets.zero,
    this.onTap,
  });

  final Widget child;
  final EdgeInsets padding;
  final EdgeInsets margin;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final body = Container(
      padding: padding,
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(16),
        border: Border.all(color: const Color(0xFFEDF0F5)),
      ),
      child: child,
    );
    if (onTap == null) return Padding(padding: margin, child: body);
    return Padding(
      padding: margin,
      child: GestureDetector(
        onTap: onTap,
        behavior: HitTestBehavior.opaque,
        child: body,
      ),
    );
  }
}

/// 小标签（可见范围、已选数量等）。
class PlazaTag extends StatelessWidget {
  const PlazaTag(
    this.text, {
    super.key,
    this.color = AppTheme.primary,
    this.background,
    this.icon,
  });

  final String text;
  final Color color;
  final Color? background;
  final IconData? icon;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: EdgeInsets.symmetric(
        horizontal: icon == null ? 6 : 5,
        vertical: 2,
      ),
      decoration: BoxDecoration(
        color: background ?? color.withValues(alpha: 0.10),
        borderRadius: BorderRadius.circular(5),
      ),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          if (icon != null) ...[
            Icon(icon, size: 9, color: color),
            const SizedBox(width: 3),
          ],
          Text(
            text,
            style: TextStyle(
              fontSize: 10,
              height: 1.3,
              fontWeight: FontWeight.w500,
              color: color,
            ),
          ),
        ],
      ),
    );
  }
}

/// 分区标题。
class PlazaSectionTitle extends StatelessWidget {
  const PlazaSectionTitle(this.text, {super.key, this.trailing});

  final String text;
  final Widget? trailing;

  @override
  Widget build(BuildContext context) {
    return Row(
      children: [
        Text(
          text,
          style: const TextStyle(
            fontSize: 13.5,
            fontWeight: FontWeight.w600,
            color: AppTheme.textPrimary,
          ),
        ),
        const Spacer(),
        ?trailing,
      ],
    );
  }
}

/// 空态：图标 + 标题 + 说明 + 可选按钮。
class PlazaEmpty extends StatelessWidget {
  const PlazaEmpty({
    super.key,
    required this.icon,
    required this.title,
    this.subtitle,
    this.actionLabel,
    this.onAction,
  });

  final IconData icon;
  final String title;
  final String? subtitle;
  final String? actionLabel;
  final VoidCallback? onAction;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 24, vertical: 46),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Container(
            width: 62,
            height: 62,
            decoration: const BoxDecoration(
              color: Color(0xFFEFF4FF),
              shape: BoxShape.circle,
            ),
            child: Icon(icon, size: 27, color: AppTheme.primary),
          ),
          const SizedBox(height: 14),
          Text(
            title,
            textAlign: TextAlign.center,
            style: const TextStyle(
              fontSize: 14.5,
              fontWeight: FontWeight.w600,
              color: AppTheme.textPrimary,
            ),
          ),
          if (subtitle != null) ...[
            const SizedBox(height: 6),
            Text(
              subtitle!,
              textAlign: TextAlign.center,
              style: const TextStyle(
                fontSize: 12.5,
                height: 1.6,
                color: Color(0xFF9AA8BF),
              ),
            ),
          ],
          if (actionLabel != null && onAction != null) ...[
            const SizedBox(height: 16),
            SizedBox(
              height: 38,
              child: ElevatedButton.icon(
                onPressed: onAction,
                icon: const Icon(Icons.edit_outlined, size: 15),
                label: Text(actionLabel!),
                style: ElevatedButton.styleFrom(
                  backgroundColor: AppTheme.primary,
                  foregroundColor: Colors.white,
                  elevation: 0,
                  textStyle: const TextStyle(
                    fontSize: 13,
                    fontWeight: FontWeight.w600,
                  ),
                  shape: RoundedRectangleBorder(
                    borderRadius: BorderRadius.circular(10),
                  ),
                ),
              ),
            ),
          ],
        ],
      ),
    );
  }
}

/// 错误条（列表加载失败时贴在列表顶部，不遮挡内容）。
class PlazaErrorBox extends StatelessWidget {
  const PlazaErrorBox({
    super.key,
    required this.message,
    required this.onRetry,
  });

  final String message;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    return Container(
      margin: const EdgeInsets.only(bottom: 10),
      padding: const EdgeInsets.fromLTRB(12, 10, 8, 10),
      decoration: BoxDecoration(
        color: const Color(0xFFFDECEC),
        borderRadius: BorderRadius.circular(12),
        border: Border.all(color: const Color(0xFFF6C9C9)),
      ),
      child: Row(
        children: [
          const Icon(Icons.error_outline, size: 16, color: Color(0xFFD93F3F)),
          const SizedBox(width: 8),
          Expanded(
            child: Text(
              message,
              maxLines: 2,
              overflow: TextOverflow.ellipsis,
              style: const TextStyle(
                fontSize: 12,
                height: 1.5,
                color: Color(0xFFB33434),
              ),
            ),
          ),
          TextButton(
            onPressed: onRetry,
            style: TextButton.styleFrom(
              minimumSize: const Size(0, 30),
              padding: const EdgeInsets.symmetric(horizontal: 10),
              foregroundColor: const Color(0xFFD93F3F),
              textStyle: const TextStyle(
                fontSize: 12,
                fontWeight: FontWeight.w600,
              ),
            ),
            child: const Text('重试'),
          ),
        ],
      ),
    );
  }
}

/// 帖子图片网格：1 张铺满、2 张两列、3 张以上三列（与 Web 端 `grid-N` 一致）。
class PlazaImageGrid extends StatelessWidget {
  const PlazaImageGrid({
    super.key,
    required this.paths,
    required this.onTap,
    this.spacing = 4,
    this.maxWidth,
  });

  /// 图片对象 key 或完整 URL。
  final List<String> paths;
  final void Function(int index) onTap;
  final double spacing;

  /// 详情页放宽一点，卡片里更紧凑。
  final double? maxWidth;

  @override
  Widget build(BuildContext context) {
    if (paths.isEmpty) return const SizedBox.shrink();
    return LayoutBuilder(
      builder: (context, constraints) {
        final available = math.min(
          maxWidth ?? constraints.maxWidth,
          constraints.maxWidth,
        );
        if (paths.length == 1) {
          // 单图：保持比例又不至于占满整屏，最多 230 高。
          return GestureDetector(
            onTap: () => onTap(0),
            child: ClipRRect(
              borderRadius: BorderRadius.circular(10),
              child: ConstrainedBox(
                constraints: const BoxConstraints(maxHeight: 230),
                child: _image(paths.first, fit: BoxFit.cover, width: available),
              ),
            ),
          );
        }
        final columns = paths.length == 2 ? 2 : 3;
        final cell = (available - spacing * (columns - 1)) / columns;
        return Wrap(
          spacing: spacing,
          runSpacing: spacing,
          children: [
            for (var i = 0; i < paths.length; i++)
              GestureDetector(
                onTap: () => onTap(i),
                child: ClipRRect(
                  borderRadius: BorderRadius.circular(8),
                  child: SizedBox(
                    width: cell,
                    height: cell,
                    child: _image(paths[i], fit: BoxFit.cover),
                  ),
                ),
              ),
          ],
        );
      },
    );
  }

  Widget _image(String path, {required BoxFit fit, double? width}) {
    final url = resolveUploadUrl(path);
    if (url.isEmpty) {
      return Container(
        width: width,
        color: const Color(0xFFF2F4F7),
        alignment: Alignment.center,
        child: const Icon(
          Icons.image_not_supported_outlined,
          size: 18,
          color: Color(0xFFB4BFD2),
        ),
      );
    }
    return Image.network(
      url,
      fit: fit,
      width: width,
      // 缩略图解码：不设 cacheWidth 会按原图尺寸解码，九宫格很容易把内存打爆。
      cacheWidth: (width == null ? 320 : width * 2).round(),
      errorBuilder: (_, _, _) => Container(
        width: width,
        color: const Color(0xFFF2F4F7),
        alignment: Alignment.center,
        child: const Icon(
          Icons.broken_image_outlined,
          size: 18,
          color: Color(0xFFB4BFD2),
        ),
      ),
      loadingBuilder: (context, child, progress) {
        if (progress == null) return child;
        return Container(
          width: width,
          color: const Color(0xFFF4F6FA),
          alignment: Alignment.center,
          child: const SizedBox(
            width: 16,
            height: 16,
            child: CircularProgressIndicator(strokeWidth: 1.8),
          ),
        );
      },
    );
  }
}

/// 语音条：播放/暂停 + 波形占位 + 时长。
///
/// 全局只保留一个播放器实例（[PlazaAudioHub]），避免长列表里每张卡片
/// 各持一个 `AudioPlayer` —— 那是原生侧资源，几十个实例会明显拖慢滚动。
class PlazaVoiceBar extends StatelessWidget {
  const PlazaVoiceBar({
    super.key,
    required this.voicePath,
    this.durationSeconds = 0,
  });

  final String voicePath;
  final int durationSeconds;

  @override
  Widget build(BuildContext context) {
    final url = resolveUploadUrl(voicePath);
    return ValueListenableBuilder<PlazaAudioState>(
      valueListenable: PlazaAudioHub.instance.state,
      builder: (context, state, _) {
        final playing = state.playing && state.url == url;
        final seconds = playing && state.position > Duration.zero
            ? state.position.inSeconds
            : durationSeconds;
        return GestureDetector(
          onTap: url.isEmpty ? null : () => PlazaAudioHub.instance.toggle(url),
          behavior: HitTestBehavior.opaque,
          child: Container(
            height: 40,
            padding: const EdgeInsets.symmetric(horizontal: 10),
            decoration: BoxDecoration(
              color: const Color(0xFFEFF4FF),
              borderRadius: BorderRadius.circular(10),
              border: Border.all(color: const Color(0xFFDCE7FF)),
            ),
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                Icon(
                  playing
                      ? Icons.pause_circle_filled
                      : Icons.play_circle_fill_rounded,
                  size: 22,
                  color: AppTheme.primary,
                ),
                const SizedBox(width: 8),
                // 简易波形：静态但不占 CPU，只作视觉占位。
                Row(
                  children: [
                    for (final h in const [6.0, 12.0, 9.0, 15.0, 7.0, 11.0])
                      Container(
                        width: 2,
                        height: h,
                        margin: const EdgeInsets.only(right: 2),
                        decoration: BoxDecoration(
                          color: AppTheme.primary.withValues(alpha: 0.42),
                          borderRadius: BorderRadius.circular(1),
                        ),
                      ),
                  ],
                ),
                const SizedBox(width: 8),
                Text(
                  '$seconds″',
                  style: const TextStyle(
                    fontSize: 11.5,
                    color: Color(0xFF4A5A78),
                  ),
                ),
              ],
            ),
          ),
        );
      },
    );
  }
}

/// 播放状态。
class PlazaAudioState {
  const PlazaAudioState({
    this.url,
    this.playing = false,
    this.position = Duration.zero,
  });

  final String? url;
  final bool playing;
  final Duration position;

  PlazaAudioState copyWith({String? url, bool? playing, Duration? position}) {
    return PlazaAudioState(
      url: url ?? this.url,
      playing: playing ?? this.playing,
      position: position ?? this.position,
    );
  }
}

/// 全局唯一音频播放中枢。
class PlazaAudioHub {
  PlazaAudioHub._();

  static final PlazaAudioHub instance = PlazaAudioHub._();

  final ValueNotifier<PlazaAudioState> state = ValueNotifier(
    const PlazaAudioState(),
  );

  AudioPlayer? _player;
  String? _current;
  StreamSubscription<Duration>? _positionSub;
  StreamSubscription<void>? _completeSub;

  Future<void> toggle(String url) async {
    if (url.isEmpty) return;
    final player = _player ??= AudioPlayer();

    if (_current == url && state.value.playing) {
      await player.pause();
      state.value = state.value.copyWith(playing: false);
      return;
    }

    if (_current != url) {
      _current = url;
      state.value = PlazaAudioState(url: url, playing: true);
      // 切换音源时先解绑旧订阅，否则长列表反复播放会累积监听器。
      await _positionSub?.cancel();
      await _completeSub?.cancel();
      _positionSub = player.onPositionChanged.listen((position) {
        if (_current != url) return;
        state.value = state.value.copyWith(position: position);
      });
      _completeSub = player.onPlayerComplete.listen((_) {
        if (_current != url) return;
        state.value = PlazaAudioState(url: url, playing: false);
      });
      await player.play(UrlSource(url));
      return;
    }

    await player.resume();
    state.value = state.value.copyWith(playing: true);
  }

  Future<void> stop() async {
    await _player?.stop();
    _current = null;
    state.value = const PlazaAudioState();
  }
}

/// 页面内提示条：贴在页面底部，不做路由层级。
class PlazaToast extends StatelessWidget {
  const PlazaToast({super.key, required this.text, this.bottom = 96});

  final String? text;
  final double bottom;

  @override
  Widget build(BuildContext context) {
    return Positioned(
      left: 0,
      right: 0,
      bottom: bottom,
      child: IgnorePointer(
        child: AnimatedOpacity(
          opacity: text == null ? 0 : 1,
          duration: const Duration(milliseconds: 160),
          child: Center(
            child: Container(
              constraints: const BoxConstraints(maxWidth: 300),
              padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 9),
              decoration: BoxDecoration(
                color: const Color(0xE6222833),
                borderRadius: BorderRadius.circular(20),
              ),
              child: Text(
                text ?? '',
                textAlign: TextAlign.center,
                style: const TextStyle(
                  fontSize: 12.5,
                  height: 1.4,
                  color: Colors.white,
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// 本地图片预览（发帖草稿用，不走网络）。
class PlazaLocalThumb extends StatelessWidget {
  const PlazaLocalThumb(this.path, {super.key, this.size = 78});

  final String path;
  final double size;

  @override
  Widget build(BuildContext context) {
    return ClipRRect(
      borderRadius: BorderRadius.circular(8),
      child: SizedBox(
        width: size,
        height: size,
        child: Image.file(
          File(path),
          fit: BoxFit.cover,
          cacheWidth: (size * 2).round(),
          errorBuilder: (_, _, _) => Container(
            color: const Color(0xFFF2F4F7),
            alignment: Alignment.center,
            child: const Icon(
              Icons.broken_image_outlined,
              size: 16,
              color: Color(0xFFB4BFD2),
            ),
          ),
        ),
      ),
    );
  }
}
