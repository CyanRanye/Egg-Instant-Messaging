import 'package:material_ui/material_ui.dart';

import '../../../data/models/chat_models.dart';
import '../../../theme/app_theme.dart';
import '../../../widgets/eim_avatar.dart';

/// 一条消息气泡。
///
/// 布局遵循「简约」原则：头像 + 气泡两列，其余信息（时间、IP 属地、
/// 发送状态）都用最小字号压在气泡边缘，不额外占一行、不画卡片边框。
class ChatMessageBubble extends StatelessWidget {
  const ChatMessageBubble({
    super.key,
    required this.message,
    required this.showTime,
    required this.avatarOf,
    this.onTapAvatar,
    this.onRetry,
    this.onRecall,
    this.onTapImage,
    this.onTapVoice,
    this.onTapVideo,
    this.playingVoice = false,
    this.showSender = false,
  });

  final ChatMessage message;

  /// 与上一条间隔较久时才显示时间，避免每行都挂一个时间戳。
  final bool showTime;

  /// 按账户号取头像相对路径。
  final String Function(String username) avatarOf;

  final ValueChanged<ChatMessage>? onTapAvatar;
  final ValueChanged<ChatMessage>? onRetry;
  final ValueChanged<ChatMessage>? onRecall;
  final ValueChanged<ChatMessage>? onTapImage;
  final ValueChanged<ChatMessage>? onTapVoice;
  final ValueChanged<ChatMessage>? onTapVideo;

  /// 当前正在播放的语音是不是这一条。
  final bool playingVoice;

  /// 群聊里需要显示发送者昵称。
  final bool showSender;

  static const _mineBubble = Color(0xFF3D7BFF);
  static const _otherBubble = Color(0xFFFFFFFF);

  @override
  Widget build(BuildContext context) {
    if (message.recalled) {
      return _RecalledLine(text: message.mine ? '你撤回了一条消息' : '${message.displaySender} 撤回了一条消息');
    }

    final mine = message.mine;
    final bubble = _bubbleBody(context);

    return Padding(
      padding: EdgeInsets.only(
        left: 12,
        right: 12,
        top: showTime ? 14 : 5,
        bottom: 5,
      ),
      child: Column(
        crossAxisAlignment:
            mine ? CrossAxisAlignment.end : CrossAxisAlignment.start,
        children: [
          if (showTime)
            Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: Center(
                child: Text(
                  _timeLabel(message.sentTime),
                  style: const TextStyle(
                    fontSize: 11,
                    color: Color(0xFF9AA6BC),
                  ),
                ),
              ),
            ),
          Row(
            mainAxisAlignment:
                mine ? MainAxisAlignment.end : MainAxisAlignment.start,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              if (!mine) ...[
                _avatar(mine),
                const SizedBox(width: 8),
              ],
              Flexible(
                child: Column(
                  crossAxisAlignment:
                      mine ? CrossAxisAlignment.end : CrossAxisAlignment.start,
                  children: [
                    if (showSender && !mine)
                      Padding(
                        padding: const EdgeInsets.only(left: 2, bottom: 3),
                        child: Text(
                          message.displaySender,
                          style: const TextStyle(
                            fontSize: 11,
                            color: Color(0xFF8B98B0),
                          ),
                        ),
                      ),
                    // IP 属地放在气泡上方（对齐 Web 端 PrivateChat/GroupChat：
                    // pc-message-ip-region / gc-message-ip-region 在气泡之前渲染）
                    if (message.ipRegion.isNotEmpty)
                      Padding(
                        padding: EdgeInsets.only(
                          left: mine ? 0 : 2,
                          right: mine ? 2 : 0,
                          bottom: 3,
                        ),
                        child: Text(
                          'IP属地：${message.ipRegion}',
                          style: const TextStyle(
                            fontSize: 10,
                            color: Color(0xFFB0BACD),
                          ),
                        ),
                      ),
                    GestureDetector(
                      onLongPress: message.canRecallAt(DateTime.now()) &&
                              onRecall != null
                          ? () => onRecall!(message)
                          : null,
                      child: bubble,
                    ),
                    if (mine && message.sendState == ChatSendState.failed)
                      Padding(
                        padding: const EdgeInsets.only(top: 3, right: 2),
                        child: GestureDetector(
                          onTap: onRetry == null
                              ? null
                              : () => onRetry!(message),
                          child: Row(
                            mainAxisSize: MainAxisSize.min,
                            children: [
                              const Icon(
                                Icons.error_outline,
                                size: 13,
                                color: Color(0xFFE5484D),
                              ),
                              const SizedBox(width: 3),
                              Text(
                                message.failReason.isEmpty
                                    ? '发送失败，点击重试'
                                    : message.failReason,
                                style: const TextStyle(
                                  fontSize: 10.5,
                                  color: Color(0xFFE5484D),
                                ),
                              ),
                            ],
                          ),
                        ),
                      ),
                    if (mine && message.sendState == ChatSendState.sending)
                      const Padding(
                        padding: EdgeInsets.only(top: 3, right: 2),
                        child: Text(
                          '发送中…',
                          style: TextStyle(
                            fontSize: 10,
                            color: Color(0xFFB0BACD),
                          ),
                        ),
                      ),
                  ],
                ),
              ),
              if (mine) ...[
                const SizedBox(width: 8),
                _avatar(mine),
              ],
            ],
          ),
        ],
      ),
    );
  }

  Widget _avatar(bool mine) {
    return GestureDetector(
      onTap: onTapAvatar == null ? null : () => onTapAvatar!(message),
      child: EimAvatar(
        name: message.mine
            ? (message.displaySender.isNotEmpty ? message.displaySender : '我')
            : message.displaySender,
        avatar: avatarOf(message.sender),
        size: 36,
      ),
    );
  }

  Widget _bubbleBody(BuildContext context) {
    final mine = message.mine;
    final radius = BorderRadius.only(
      topLeft: Radius.circular(mine ? 14 : 4),
      topRight: Radius.circular(mine ? 4 : 14),
      bottomLeft: const Radius.circular(14),
      bottomRight: const Radius.circular(14),
    );

    if (message.msgType == kMsgImage && message.mediaPath.isNotEmpty) {
      return GestureDetector(
        onTap: onTapImage == null ? null : () => onTapImage!(message),
        child: ClipRRect(
          borderRadius: radius,
          child: _NetworkImage(path: message.mediaPath),
        ),
      );
    }

    if (message.msgType == kMsgVideo && message.mediaPath.isNotEmpty) {
      return GestureDetector(
        onTap: onTapVideo == null ? null : () => onTapVideo!(message),
        child: _VideoBubble(
          path: message.mediaPath,
          radius: radius,
          mine: mine,
        ),
      );
    }

    if (message.msgType == kMsgVoice && message.mediaPath.isNotEmpty) {
      final seconds = message.voiceDuration <= 0 ? 1 : message.voiceDuration;
      // 气泡宽度随时长线性增长，60 秒封顶，和微信的手感一致。
      // 基础宽度要装得下「图标 + 波形最小宽 + 秒数」（约 97px），
      // 短语音把宽度压到 78px 会把波形 Row 挤出 RIGHT OVERFLOWED。
      final width =
          100.0 + (seconds.clamp(1, kMaxVoiceSeconds) / kMaxVoiceSeconds) * 68;
      return GestureDetector(
        onTap: onTapVoice == null ? null : () => onTapVoice!(message),
        child: Container(
          width: width,
          height: 42,
          padding: const EdgeInsets.symmetric(horizontal: 12),
          decoration: BoxDecoration(
            color: mine ? _mineBubble : _otherBubble,
            borderRadius: radius,
            boxShadow: mine
                ? null
                : const [
                    BoxShadow(
                      color: Color(0x0A1E3A5F),
                      blurRadius: 6,
                      offset: Offset(0, 1),
                    ),
                  ],
          ),
          child: Row(
            children: [
              Icon(
                playingVoice ? Icons.pause_circle_filled : Icons.play_circle_fill,
                size: 20,
                color: mine ? Colors.white : AppTheme.primary,
              ),
              const SizedBox(width: 8),
              Expanded(
                child: Row(
                  mainAxisAlignment: MainAxisAlignment.end,
                  children: [
                    for (var i = 0; i < 3; i++)
                      Container(
                        width: 2,
                        height: 8.0 + i * 4,
                        margin: const EdgeInsets.symmetric(horizontal: 1.4),
                        decoration: BoxDecoration(
                          color: (mine ? Colors.white : AppTheme.primary)
                              .withValues(alpha: 0.75),
                          borderRadius: BorderRadius.circular(2),
                        ),
                      ),
                  ],
                ),
              ),
              const SizedBox(width: 6),
              Text(
                "$seconds″",
                style: TextStyle(
                  fontSize: 11.5,
                  color: mine ? Colors.white70 : AppTheme.textSecondary,
                ),
              ),
            ],
          ),
        ),
      );
    }

    // 文本（含机器人回复）
    final isBot = message.senderType == kSenderBot;
    return Container(
      constraints: BoxConstraints(
        maxWidth: MediaQuery.of(context).size.width * 0.68,
      ),
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 9),
      decoration: BoxDecoration(
        color: mine ? _mineBubble : _otherBubble,
        borderRadius: radius,
        border: isBot && !mine
            ? Border.all(color: const Color(0xFFD6E4FF), width: 1)
            : null,
        boxShadow: mine
            ? null
            : const [
                BoxShadow(
                  color: Color(0x0A1E3A5F),
                  blurRadius: 6,
                  offset: Offset(0, 1),
                ),
              ],
      ),
      child: Text(
        message.content,
        style: TextStyle(
          fontSize: 14.5,
          height: 1.45,
          color: mine ? Colors.white : AppTheme.textPrimary,
        ),
      ),
    );
  }

  String _timeLabel(DateTime time) {
    final now = DateTime.now();
    if (isSameDay(now, time)) return formatBubbleTime(time);
    return '${formatDateDivider(time)} ${formatBubbleTime(time)}';
  }
}

/// 撤回提示：居中一行灰字，不占气泡位。
class _RecalledLine extends StatelessWidget {
  const _RecalledLine({required this.text});

  final String text;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 8),
      child: Center(
        child: Text(
          text,
          style: const TextStyle(fontSize: 11, color: Color(0xFFA6B0C3)),
        ),
      ),
    );
  }
}

/// 网络图片：加载中给占位，失败给可读提示，不留一块黑。
class _NetworkImage extends StatelessWidget {
  const _NetworkImage({required this.path});

  final String path;

  @override
  Widget build(BuildContext context) {
    final url = resolveUploadUrl(path);
    return Image.network(
      url,
      width: 180,
      fit: BoxFit.cover,
      loadingBuilder: (context, child, progress) {
        if (progress == null) return child;
        return Container(
          width: 180,
          height: 140,
          color: const Color(0xFFF1F4F9),
          alignment: Alignment.center,
          child: const SizedBox(
            width: 18,
            height: 18,
            child: CircularProgressIndicator(strokeWidth: 2),
          ),
        );
      },
      errorBuilder: (context, error, stack) => Container(
        width: 180,
        height: 110,
        color: const Color(0xFFF1F4F9),
        alignment: Alignment.center,
        child: const Icon(
          Icons.broken_image_outlined,
          size: 24,
          color: Color(0xFFB0BACD),
        ),
      ),
    );
  }
}

/// 视频消息：不内嵌播放器（移动端播放交互另做），
/// 用一张封面卡把「这是什么、多大」说清楚，点开走系统播放。
class _VideoBubble extends StatelessWidget {
  const _VideoBubble({
    required this.path,
    required this.radius,
    required this.mine,
  });

  final String path;
  final BorderRadius radius;
  final bool mine;

  @override
  Widget build(BuildContext context) {
    return Container(
      width: 168,
      height: 116,
      decoration: BoxDecoration(
        color: const Color(0xFF25324A),
        borderRadius: radius,
      ),
      child: Stack(
        alignment: Alignment.center,
        children: [
          const Icon(
            Icons.videocam_outlined,
            size: 30,
            color: Colors.white24,
          ),
          Container(
            width: 42,
            height: 42,
            decoration: const BoxDecoration(
              color: Color(0x66FFFFFF),
              shape: BoxShape.circle,
            ),
            child: const Icon(
              Icons.play_arrow_rounded,
              size: 26,
              color: Colors.white,
            ),
          ),
          Positioned(
            left: 10,
            bottom: 8,
            child: Text(
              '视频消息',
              style: TextStyle(
                fontSize: 10.5,
                color: Colors.white.withValues(alpha: 0.8),
              ),
            ),
          ),
        ],
      ),
    );
  }
}
