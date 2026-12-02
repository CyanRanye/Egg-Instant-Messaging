import 'dart:async';
import 'dart:math';

import 'package:audioplayers/audioplayers.dart';
import 'package:flutter/foundation.dart';
import 'package:get_storage/get_storage.dart';

/// 提示音档位，与 Web 端 `useChatSound.js` 的四个选项一致。
enum ChatSoundTone {
  chime('chime', '清脆铃声'),
  ding('ding', '经典提示'),
  soft('soft', '柔和提示'),
  off('off', '关闭声音');

  const ChatSoundTone(this.value, this.label);

  final String value;
  final String label;

  static ChatSoundTone fromValue(String? value) {
    for (final tone in ChatSoundTone.values) {
      if (tone.value == value) return tone;
    }
    return ChatSoundTone.chime;
  }
}

/// 消息提示音。
///
/// 不打包音频资源：三种音色都用正弦/三角波在本地合成 PCM 再封成 WAV，
/// 交给 audioplayers 播放。好处是零资源体积、音色可调，
/// 也不会因为 assets 漏配导致真机上"设置里能选但没声音"。
///
/// **群聊不响**：产品要求 App 端群聊消息不做提醒，所以 [playForIncoming]
/// 只在私聊消息到达且会话未静音时调用。
class ChatSoundService {
  ChatSoundService._();

  static final ChatSoundService instance = ChatSoundService._();

  static const _toneKey = 'eim_chat_sound_tone';
  static const _enabledKey = 'eim_chat_sound_enabled';

  /// 采样率。8k 足够提示音，合成与播放都更省。
  static const int _sampleRate = 22050;

  final GetStorage _box = GetStorage();
  final AudioPlayer _player = AudioPlayer(playerId: 'eim-chat-sound');

  final Map<ChatSoundTone, Uint8List> _cache =
      <ChatSoundTone, Uint8List>{};

  ChatSoundTone _tone = ChatSoundTone.chime;
  bool _enabled = true;
  bool _ready = false;

  ChatSoundTone get tone => _tone;
  bool get enabled => _enabled;

  /// 冷启动读设置；未配置过时默认开启清脆铃声（与 Web 端私聊一致）。
  void load() {
    if (_ready) return;
    _ready = true;
    final savedTone = _box.read<String>(_toneKey);
    if (savedTone != null) _tone = ChatSoundTone.fromValue(savedTone);
    final savedEnabled = _box.read<dynamic>(_enabledKey);
    if (savedEnabled != null) {
      _enabled = savedEnabled == true || savedEnabled == '1' || savedEnabled == 1;
      if (!_enabled) _tone = ChatSoundTone.off;
    }
  }

  /// 切换档位并持久化；选「关闭声音」等于关闭整个提醒。
  Future<void> setTone(ChatSoundTone tone) async {
    _tone = tone;
    _enabled = tone != ChatSoundTone.off;
    await _box.write(_toneKey, tone.value);
    await _box.write(_enabledKey, _enabled ? '1' : '0');
  }

  /// 试听：不管当前开关状态都响一次，方便用户挑选。
  Future<void> preview(ChatSoundTone tone) async {
    if (tone == ChatSoundTone.off) return;
    await _play(tone);
  }

  /// 新私聊消息到达时调用。会话静音、总开关关闭、档位为 off 都不响。
  Future<void> playForIncoming({bool muted = false}) async {
    load();
    if (!_enabled || muted || _tone == ChatSoundTone.off) return;
    await _play(_tone);
  }

  Future<void> _play(ChatSoundTone tone) async {
    try {
      final bytes = _cache[tone] ??= _render(tone);
      await _player.stop();
      await _player.play(BytesSource(bytes, mimeType: 'audio/wav'));
    } catch (e) {
      // 提示音失败绝不能影响收消息：吞掉异常，只在 debug 里留一行。
      if (kDebugMode) {
        // ignore: avoid_print
        print('[ChatSound] 播放失败: $e');
      }
    }
  }

  /// 合成三种音色。
  Uint8List _render(ChatSoundTone tone) {
    switch (tone) {
      case ChatSoundTone.chime:
        // 三声上行正弦（A5 / C#6 / E6），每声 0.3s，间隔 0.1s
        final freqs = <double>[880, 1108.73, 1318.51];
        final total = (0.3 * 3 + 0.1 * 2) * _sampleRate;
        final samples = Float64List(total.round());
        for (var i = 0; i < freqs.length; i++) {
          final start = (i * 0.4 * _sampleRate).round();
          final length = (0.3 * _sampleRate).round();
          for (var n = 0; n < length && start + n < samples.length; n++) {
            final t = n / _sampleRate;
            final envelope = exp(-t * 12);
            samples[start + n] +=
                0.3 * envelope * sin(2 * pi * freqs[i] * t);
          }
        }
        return _wav(samples);
      case ChatSoundTone.ding:
        // 两级跳频三角波：800Hz → 1000Hz，0.4s 指数衰减
        final length = (0.4 * _sampleRate).round();
        final samples = Float64List(length);
        var phase = 0.0;
        for (var n = 0; n < length; n++) {
          final t = n / _sampleRate;
          final freq = t < 0.05 ? 800.0 : 1000.0;
          phase += 2 * pi * freq / _sampleRate;
          final triangle = 2 / pi * asin(sin(phase));
          samples[n] = 0.3 * exp(-t * 9) * triangle;
        }
        return _wav(samples);
      case ChatSoundTone.soft:
        // 线性上滑 600 → 800Hz，0.5s，起音更柔和
        final length = (0.5 * _sampleRate).round();
        final samples = Float64List(length);
        var phase = 0.0;
        for (var n = 0; n < length; n++) {
          final t = n / _sampleRate;
          final freq = 600 + 200 * (t / 0.15).clamp(0.0, 1.0);
          phase += 2 * pi * freq / _sampleRate;
          samples[n] = 0.2 * exp(-t * 6) * sin(phase);
        }
        return _wav(samples);
      case ChatSoundTone.off:
        return Uint8List(0);
    }
  }

  /// 16-bit 单声道 PCM 封成 WAV。
  Uint8List _wav(Float64List samples) {
    final byteCount = samples.length * 2;
    final bytes = Uint8List(44 + byteCount);
    final view = ByteData.view(bytes.buffer);

    void ascii(int offset, String text) {
      for (var i = 0; i < text.length; i++) {
        bytes[offset + i] = text.codeUnitAt(i);
      }
    }

    ascii(0, 'RIFF');
    view.setUint32(4, 36 + byteCount, Endian.little);
    ascii(8, 'WAVE');
    ascii(12, 'fmt ');
    view.setUint32(16, 16, Endian.little); // fmt chunk 大小
    view.setUint16(20, 1, Endian.little); // PCM
    view.setUint16(22, 1, Endian.little); // 单声道
    view.setUint32(24, _sampleRate, Endian.little);
    view.setUint32(28, _sampleRate * 2, Endian.little); // 字节率
    view.setUint16(32, 2, Endian.little); // block align
    view.setUint16(34, 16, Endian.little); // 位深
    ascii(36, 'data');
    view.setUint32(40, byteCount, Endian.little);

    for (var i = 0; i < samples.length; i++) {
      final value = (samples[i] * 32767).clamp(-32768.0, 32767.0).toInt();
      view.setInt16(44 + i * 2, value, Endian.little);
    }
    return bytes;
  }

  /// 释放播放器（退出登录时调用）。
  Future<void> dispose() async {
    await _player.dispose();
  }
}
