import 'dart:async';
import 'dart:io';

import 'package:file_picker/file_picker.dart';
import 'package:image_picker/image_picker.dart';
import 'package:material_ui/material_ui.dart';
import 'package:record/record.dart';

import '../../../data/models/plaza_models.dart';
import '../../../theme/app_theme.dart';
import 'plaza_widgets.dart';

/// 发帖草稿：正文 + 可见范围 + 待上传媒体。
class PlazaDraft {
  const PlazaDraft({
    required this.content,
    required this.visibility,
    this.images = const [],
    this.voice,
    this.voiceDuration = 0,
  });

  final String content;
  final int visibility;
  final List<String> images;
  final String? voice;
  final int voiceDuration;
}

/// 发布 / 编辑帖子。
///
/// 与 Web 端 `Plaza.vue` 的 editor 分区对齐：正文（5000 字）、可见范围三选一、
/// 图片最多 9 张、语音仅 1 条且与图片互斥；编辑态媒体只读不可更换。
///
/// 这是页面内的一级视图，不是全屏路由弹窗。
class PlazaComposeView extends StatefulWidget {
  const PlazaComposeView({
    super.key,
    required this.editing,
    required this.submitting,
    required this.onCancel,
    required this.onSubmit,
    required this.onToast,
  });

  /// null 表示新建；非空表示编辑该帖。
  final PlazaPost? editing;
  final bool submitting;
  final VoidCallback onCancel;
  final Future<void> Function(PlazaDraft draft) onSubmit;
  final void Function(String message) onToast;

  @override
  State<PlazaComposeView> createState() => _PlazaComposeViewState();
}

class _PlazaComposeViewState extends State<PlazaComposeView> {
  static const int _maxImages = 9;
  static const int _maxRecordSeconds = 60;

  late final TextEditingController _content = TextEditingController(
    text: widget.editing?.content ?? '',
  );

  int _visibility = kVisibilityPublic;
  final List<String> _images = <String>[];
  String? _voicePath;
  String? _voiceFileExtension;
  int _voiceDuration = 0;

  final AudioRecorder _recorder = AudioRecorder();
  Timer? _recordTimer;
  bool _recording = false;
  int _recordSeconds = 0;

  @override
  void initState() {
    super.initState();
    _visibility = widget.editing?.visibility ?? kVisibilityPublic;
  }

  @override
  void dispose() {
    _recordTimer?.cancel();
    _recorder.dispose();
    _content.dispose();
    super.dispose();
  }

  bool get _editing => widget.editing != null;

  void _toast(String message) => widget.onToast(message);

  // ── 图片 ────────────────────────────────────────────────────────────

  Future<void> _pickImages() async {
    if (widget.submitting) return;
    if (_voicePath != null) {
      _toast('已添加语音，不能再选图片');
      return;
    }
    final room = _maxImages - _images.length;
    if (room <= 0) {
      _toast('最多只能上传 $_maxImages 张图片');
      return;
    }
    final picked = await ImagePicker().pickMultiImage(
      maxWidth: 1600,
      maxHeight: 1600,
      imageQuality: 86,
    );
    if (picked.isEmpty || !mounted) return;
    if (picked.length > room) {
      _toast('最多只能上传 $_maxImages 张图片，还能再选 $room 张');
    }
    setState(() {
      _images.addAll(picked.take(room).map((file) => file.path));
    });
  }

  // ── 语音 ────────────────────────────────────────────────────────────

  Future<void> _toggleRecord() async {
    if (_recording) {
      await _stopRecord();
      return;
    }
    if (widget.submitting) return;
    if (_images.isNotEmpty) {
      _toast('已选择图片，不能再录音');
      return;
    }
    if (_voicePath != null) {
      _toast('语音只能上传一条，请先删除已有语音');
      return;
    }
    final allowed = await _recorder.hasPermission();
    if (!allowed) {
      _toast('没有麦克风权限，请从本地选择音频');
      return;
    }
    try {
      final dir = Directory.systemTemp;
      final path =
          '${dir.path}/plaza_voice_${DateTime.now().millisecondsSinceEpoch}.m4a';
      await _recorder.start(
        const RecordConfig(encoder: AudioEncoder.aacLc),
        path: path,
      );
      if (!mounted) return;
      setState(() {
        _recording = true;
        _recordSeconds = 0;
      });
      _recordTimer = Timer.periodic(const Duration(seconds: 1), (timer) {
        if (!mounted) return;
        setState(() => _recordSeconds += 1);
        // 与 Web 端一致：60 秒自动停止
        if (_recordSeconds >= _maxRecordSeconds) _stopRecord();
      });
    } catch (e) {
      _toast('无法开始录音：$e');
    }
  }

  Future<void> _stopRecord() async {
    _recordTimer?.cancel();
    _recordTimer = null;
    if (!_recording) return;
    try {
      final path = await _recorder.stop();
      if (!mounted) return;
      setState(() {
        _recording = false;
        if (path != null && path.isNotEmpty) {
          _voicePath = path;
          _voiceFileExtension = 'm4a';
          _voiceDuration = _recordSeconds;
        }
      });
    } catch (e) {
      if (!mounted) return;
      setState(() => _recording = false);
      _toast('录音保存失败：$e');
    }
  }

  Future<void> _pickVoiceFile() async {
    if (widget.submitting) return;
    if (_images.isNotEmpty) {
      _toast('已选择图片，不能再添加语音');
      return;
    }
    if (_voicePath != null) {
      _toast('语音只能上传一条');
      return;
    }
    final result = await FilePicker.pickFiles(type: FileType.audio);
    final file = result?.files.single;
    if (file == null || file.path == null) return;
    if (file.size > 10 * 1024 * 1024) {
      _toast('语音不能超过 10MB');
      return;
    }
    setState(() {
      _voicePath = file.path;
      _voiceFileExtension = file.extension;
      _voiceDuration = 0;
    });
  }

  void _removeVoice() {
    setState(() {
      _voicePath = null;
      _voiceFileExtension = null;
      _voiceDuration = 0;
    });
  }

  // ── 提交 ────────────────────────────────────────────────────────────

  Future<void> _submit() async {
    if (widget.submitting) return;
    if (_recording) await _stopRecord();
    final content = _content.text.trim();
    if (_editing) {
      final original = widget.editing!;
      if (content.isEmpty && !original.hasImages && !original.hasVoice) {
        _toast('正文不能为空');
        return;
      }
    } else if (content.isEmpty && _images.isEmpty && _voicePath == null) {
      _toast('正文、图片、语音至少填写一项');
      return;
    }
    await widget.onSubmit(
      PlazaDraft(
        content: content,
        visibility: _visibility,
        images: List<String>.from(_images),
        voice: _voicePath,
        voiceDuration: _voiceDuration,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return Column(
      children: [
        _header(),
        Expanded(
          child: ListView(
            padding: const EdgeInsets.fromLTRB(14, 12, 14, 20),
            children: [
              PlazaCard(
                padding: const EdgeInsets.fromLTRB(14, 10, 14, 12),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    TextField(
                      controller: _content,
                      maxLength: 5000,
                      maxLines: null,
                      minLines: 5,
                      enabled: !widget.submitting,
                      keyboardType: TextInputType.multiline,
                      style: const TextStyle(fontSize: 14, height: 1.65),
                      decoration: InputDecoration(
                        hintText: _editing ? '修改正文…' : '这一刻的想法…',
                        border: InputBorder.none,
                        counterText: '',
                        contentPadding: EdgeInsets.zero,
                      ),
                    ),
                    Align(
                      alignment: Alignment.centerRight,
                      child: ValueListenableBuilder<TextEditingValue>(
                        valueListenable: _content,
                        builder: (context, value, _) => Text(
                          '${value.text.length}/5000',
                          style: const TextStyle(
                            fontSize: 11,
                            color: Color(0xFFB4BFD2),
                          ),
                        ),
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 10),
              PlazaCard(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    const PlazaSectionTitle('谁可以看'),
                    const SizedBox(height: 10),
                    Wrap(
                      spacing: 8,
                      runSpacing: 8,
                      children: [
                        _visChip(kVisibilityPublic, Icons.public, '公开'),
                        _visChip(
                          kVisibilityFriends,
                          Icons.group_outlined,
                          '仅限好友',
                        ),
                        _visChip(kVisibilityPrivate, Icons.lock_outline, '私密'),
                      ],
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 10),
              _editing ? _readonlyMedia() : _mediaPickers(),
            ],
          ),
        ),
        _footer(),
      ],
    );
  }

  Widget _header() {
    return Container(
      color: Colors.white,
      padding: const EdgeInsets.fromLTRB(6, 4, 14, 4),
      child: Row(
        children: [
          IconButton(
            onPressed: widget.submitting ? null : widget.onCancel,
            icon: const Icon(Icons.arrow_back_ios_new, size: 17),
            color: AppTheme.textPrimary,
            tooltip: '返回',
          ),
          Text(
            _editing ? '编辑帖子' : '发布帖子',
            style: const TextStyle(
              fontSize: 15,
              fontWeight: FontWeight.w600,
              color: AppTheme.textPrimary,
            ),
          ),
        ],
      ),
    );
  }

  Widget _visChip(int value, IconData icon, String label) {
    final active = _visibility == value;
    return GestureDetector(
      onTap: widget.submitting
          ? null
          : () => setState(() => _visibility = value),
      behavior: HitTestBehavior.opaque,
      child: AnimatedContainer(
        duration: const Duration(milliseconds: 120),
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
        decoration: BoxDecoration(
          color: active ? const Color(0xFFEFF4FF) : const Color(0xFFF7F9FC),
          borderRadius: BorderRadius.circular(9),
          border: Border.all(
            color: active ? AppTheme.primary : const Color(0xFFE6EAF1),
            width: active ? 1.2 : 1,
          ),
        ),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Icon(
              icon,
              size: 13,
              color: active ? AppTheme.primary : const Color(0xFF8C99B0),
            ),
            const SizedBox(width: 5),
            Text(
              label,
              style: TextStyle(
                fontSize: 12.5,
                fontWeight: active ? FontWeight.w600 : FontWeight.w500,
                color: active ? AppTheme.primary : const Color(0xFF5B6478),
              ),
            ),
          ],
        ),
      ),
    );
  }

  /// 编辑态：媒体只读（与后端约定一致，媒体不重传）。
  Widget _readonlyMedia() {
    final post = widget.editing!;
    if (!post.hasImages && !post.hasVoice) {
      return const SizedBox.shrink();
    }
    return PlazaCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const PlazaSectionTitle('媒体（编辑时不可更换）'),
          const SizedBox(height: 10),
          if (post.hasImages) PlazaImageGrid(paths: post.images, onTap: (_) {}),
          if (post.hasVoice)
            Align(
              alignment: Alignment.centerLeft,
              child: PlazaVoiceBar(
                voicePath: post.voice!,
                durationSeconds: post.voiceDuration,
              ),
            ),
        ],
      ),
    );
  }

  Widget _mediaPickers() {
    return PlazaCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          PlazaSectionTitle(
            '图片',
            trailing: Text(
              '${_images.length}/$_maxImages',
              style: const TextStyle(fontSize: 11.5, color: Color(0xFF9AA8BF)),
            ),
          ),
          const SizedBox(height: 2),
          const Text(
            '最多 9 张，与语音互斥',
            style: TextStyle(fontSize: 11, color: Color(0xFFA6B2C6)),
          ),
          const SizedBox(height: 10),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: [
              for (var i = 0; i < _images.length; i++)
                _imageThumb(_images[i], i),
              if (_images.length < _maxImages) _addImageButton(),
            ],
          ),
          const SizedBox(height: 16),
          const PlazaSectionTitle('语音'),
          const SizedBox(height: 2),
          const Text(
            '仅 1 条，与图片互斥，最长 60 秒',
            style: TextStyle(fontSize: 11, color: Color(0xFFA6B2C6)),
          ),
          const SizedBox(height: 10),
          _voiceRow(),
        ],
      ),
    );
  }

  Widget _imageThumb(String path, int index) {
    return Stack(
      clipBehavior: Clip.none,
      children: [
        PlazaLocalThumb(path, size: 76),
        Positioned(
          right: -5,
          top: -5,
          child: GestureDetector(
            onTap: () => setState(() => _images.removeAt(index)),
            child: Container(
              width: 20,
              height: 20,
              decoration: const BoxDecoration(
                color: Color(0xE6222833),
                shape: BoxShape.circle,
              ),
              child: const Icon(Icons.close, size: 12, color: Colors.white),
            ),
          ),
        ),
      ],
    );
  }

  Widget _addImageButton() {
    final blocked = _voicePath != null;
    return GestureDetector(
      onTap: blocked ? null : _pickImages,
      behavior: HitTestBehavior.opaque,
      child: Container(
        width: 76,
        height: 76,
        decoration: BoxDecoration(
          color: blocked ? const Color(0xFFF7F8FA) : const Color(0xFFF4F7FE),
          borderRadius: BorderRadius.circular(8),
          border: Border.all(
            color: blocked ? const Color(0xFFEDF0F5) : const Color(0xFFD6E2FF),
          ),
        ),
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            Icon(
              Icons.add,
              size: 20,
              color: blocked ? const Color(0xFFC2CCDE) : AppTheme.primary,
            ),
            const SizedBox(height: 2),
            Text(
              '添加',
              style: TextStyle(
                fontSize: 10.5,
                color: blocked ? const Color(0xFFC2CCDE) : AppTheme.primary,
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _voiceRow() {
    if (_voicePath != null) {
      return Row(
        children: [
          Expanded(
            child: Container(
              height: 40,
              padding: const EdgeInsets.symmetric(horizontal: 10),
              decoration: BoxDecoration(
                color: const Color(0xFFEFF4FF),
                borderRadius: BorderRadius.circular(10),
                border: Border.all(color: const Color(0xFFDCE7FF)),
              ),
              child: Row(
                children: [
                  const Icon(
                    Icons.graphic_eq,
                    size: 17,
                    color: AppTheme.primary,
                  ),
                  const SizedBox(width: 8),
                  Expanded(
                    child: Text(
                      '已选择语音${_voiceDuration > 0 ? ' $_voiceDuration″' : ''}'
                      '${_voiceFileExtension != null ? ' · $_voiceFileExtension' : ''}',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        fontSize: 12,
                        color: Color(0xFF4A5A78),
                      ),
                    ),
                  ),
                  GestureDetector(
                    onTap: _removeVoice,
                    behavior: HitTestBehavior.opaque,
                    child: const Padding(
                      padding: EdgeInsets.all(4),
                      child: Icon(
                        Icons.delete_outline,
                        size: 17,
                        color: Color(0xFFD93F3F),
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ),
        ],
      );
    }

    final blocked = _images.isNotEmpty;
    return Row(
      children: [
        Expanded(
          child: GestureDetector(
            onTap: blocked ? null : _toggleRecord,
            behavior: HitTestBehavior.opaque,
            child: Container(
              height: 40,
              decoration: BoxDecoration(
                color: _recording
                    ? const Color(0xFFFFF1F1)
                    : blocked
                    ? const Color(0xFFF7F8FA)
                    : Colors.white,
                borderRadius: BorderRadius.circular(10),
                border: Border.all(
                  color: _recording
                      ? const Color(0xFFF6C9C9)
                      : const Color(0xFFE6EAF1),
                ),
              ),
              child: Row(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  Icon(
                    _recording ? Icons.stop_circle_outlined : Icons.mic_none,
                    size: 17,
                    color: _recording
                        ? const Color(0xFFD93F3F)
                        : blocked
                        ? const Color(0xFFC2CCDE)
                        : const Color(0xFF5B6478),
                  ),
                  const SizedBox(width: 6),
                  Text(
                    _recording ? '停止 $_recordSeconds″' : '录音',
                    style: TextStyle(
                      fontSize: 12.5,
                      fontWeight: FontWeight.w500,
                      color: _recording
                          ? const Color(0xFFD93F3F)
                          : blocked
                          ? const Color(0xFFC2CCDE)
                          : const Color(0xFF5B6478),
                    ),
                  ),
                ],
              ),
            ),
          ),
        ),
        const SizedBox(width: 8),
        Expanded(
          child: GestureDetector(
            onTap: blocked ? null : _pickVoiceFile,
            behavior: HitTestBehavior.opaque,
            child: Container(
              height: 40,
              decoration: BoxDecoration(
                color: blocked ? const Color(0xFFF7F8FA) : Colors.white,
                borderRadius: BorderRadius.circular(10),
                border: Border.all(color: const Color(0xFFE6EAF1)),
              ),
              child: Row(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  Icon(
                    Icons.folder_open_outlined,
                    size: 16,
                    color: blocked
                        ? const Color(0xFFC2CCDE)
                        : const Color(0xFF5B6478),
                  ),
                  const SizedBox(width: 6),
                  Text(
                    '选择音频',
                    style: TextStyle(
                      fontSize: 12.5,
                      fontWeight: FontWeight.w500,
                      color: blocked
                          ? const Color(0xFFC2CCDE)
                          : const Color(0xFF5B6478),
                    ),
                  ),
                ],
              ),
            ),
          ),
        ),
      ],
    );
  }

  Widget _footer() {
    return Container(
      decoration: const BoxDecoration(
        color: Colors.white,
        border: Border(top: BorderSide(color: Color(0xFFEDF0F5))),
      ),
      child: SafeArea(
        top: false,
        child: Padding(
          padding: const EdgeInsets.fromLTRB(14, 9, 14, 9),
          child: Row(
            children: [
              Expanded(
                child: SizedBox(
                  height: 42,
                  child: OutlinedButton(
                    onPressed: widget.submitting ? null : widget.onCancel,
                    style: OutlinedButton.styleFrom(
                      side: const BorderSide(color: Color(0xFFDCE3EE)),
                      foregroundColor: const Color(0xFF6B7A99),
                      shape: RoundedRectangleBorder(
                        borderRadius: BorderRadius.circular(10),
                      ),
                    ),
                    child: const Text(
                      '取消',
                      style: TextStyle(
                        fontSize: 14,
                        fontWeight: FontWeight.w500,
                      ),
                    ),
                  ),
                ),
              ),
              const SizedBox(width: 10),
              Expanded(
                flex: 2,
                child: SizedBox(
                  height: 42,
                  child: ElevatedButton(
                    onPressed: widget.submitting ? null : _submit,
                    style: ElevatedButton.styleFrom(
                      backgroundColor: AppTheme.primary,
                      disabledBackgroundColor: const Color(0xFFBFD2FF),
                      elevation: 0,
                      shape: RoundedRectangleBorder(
                        borderRadius: BorderRadius.circular(10),
                      ),
                    ),
                    child: widget.submitting
                        ? const SizedBox(
                            width: 16,
                            height: 16,
                            child: CircularProgressIndicator(
                              strokeWidth: 2,
                              color: Colors.white,
                            ),
                          )
                        : Text(
                            _editing ? '保存' : '发布',
                            style: const TextStyle(
                              fontSize: 14.5,
                              fontWeight: FontWeight.w600,
                            ),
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
}
