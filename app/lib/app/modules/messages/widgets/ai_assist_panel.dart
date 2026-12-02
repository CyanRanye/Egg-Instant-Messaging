import 'dart:async';

import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

import '../../../data/services/chat_api.dart';
import '../../../theme/app_theme.dart';

/// 聊天页内嵌的 AI 助手面板（对话小助手 / 群聊助手）。
///
/// 刻意做成**页面内展开**而不是弹窗：整个 App 的约束是「不叠加弹窗层级」，
/// 所以它挂在输入区上方，占屏幕下半部分，关闭即收起，不新增任何路由。
class AiAssistPanel extends StatefulWidget {
  const AiAssistPanel({
    super.key,
    required this.groupMode,
    required this.contextName,
    required this.memberCount,
    required this.snapshot,
    required this.onInsert,
    required this.onClose,
  });

  /// true=群聊助手（整理重点），false=私聊小助手（帮我回）。
  final bool groupMode;
  final String contextName;
  final int memberCount;

  /// 取最近 N 条消息的纯文本快照，打开面板时才算，不做无谓的遍历。
  final List<Map<String, String>> Function(int limit) snapshot;

  /// 把生成结果填回输入框（群聊摘要不提供这个动作）。
  final ValueChanged<String> onInsert;
  final VoidCallback onClose;

  @override
  State<AiAssistPanel> createState() => _AiAssistPanelState();
}

class _AiAssistPanelState extends State<AiAssistPanel> {
  final ChatApi _api = ChatApi();
  final TextEditingController _question = TextEditingController();
  final ScrollController _scroll = ScrollController();

  late int _windowSize = widget.groupMode ? 100 : 10;
  String _text = '';
  String _error = '';
  bool _streaming = false;
  bool _done = false;
  bool _copied = false;
  int _usedCount = 0;
  String? _roleCode;

  /// 角色查询失败的具体原因：比「助手不可用」有用得多。
  String _roleError = '';
  bool _resolving = false;

  StreamSubscription<AiAssistEvent>? _sub;

  /// 流式增量的暂存区。
  ///
  /// 每 token 一次 setState + 每 token 一次滚动，是最典型的「越生成越卡」。
  /// 这里把增量先写进缓冲，每帧最多刷新一次 UI。
  final StringBuffer _incoming = StringBuffer();
  bool _flushScheduled = false;

  @override
  void initState() {
    super.initState();
  }

  @override
  void dispose() {
    _sub?.cancel();
    _question.dispose();
    _scroll.dispose();
    super.dispose();
  }

  List<int> get _windowOptions =>
      widget.groupMode ? const [50, 100, 200] : const [10, 20];

  String get _title => widget.groupMode ? '群聊助手' : '对话小助手';

  String get _subtitle => widget.groupMode
      ? '把「${widget.contextName}」的聊天浓缩成重点'
      : '帮你想想怎么回复「${widget.contextName}」';

  String get _placeholder => widget.groupMode
      ? '可以不填。也可以问：刚才定的时间是什么？'
      : '你想问什么？留空则默认「帮我回一句」';

  int get _available => widget.snapshot(_windowSize).length;

  String get _windowHint {
    if (_available == 0) return '还没有可参考的聊天记录';
    if (_available < _windowSize) {
      return '消息不足 $_windowSize 条，将使用全部 $_available 条';
    }
    return '将使用最近 $_available 条';
  }

  Future<void> _generate() async {
    if (_streaming) return;
    final question = _question.text.trim();
    if (question.isEmpty && !widget.groupMode) {
      setState(() {
        _error = '私聊建议需要先写一句你的想法';
        _done = false;
      });
      return;
    }

    setState(() {
      _error = '';
      _roleError = '';
      _text = '';
      _incoming.clear();
      _done = false;
    });

    final code = await _resolveRole();
    if (code == null) {
      if (!mounted) return;
      setState(() {
        _error = _roleError.isNotEmpty ? _roleError : '助手暂时不可用，请稍后重试';
        _done = true;
      });
      return;
    }

    final messages = widget.snapshot(_windowSize);
    _usedCount = messages.length;
    final payload = <String, dynamic>{
      'roleCode': code,
      'windowSize': _windowSize,
      'question': question,
      'messages': messages,
      if (widget.groupMode) 'groupName': widget.contextName,
      if (widget.groupMode) 'memberCount': widget.memberCount,
    };

    setState(() => _streaming = true);
    await _sub?.cancel();
    _sub = _api.assistStream(payload).listen(
      (event) {
        if (!mounted) return;
        if (event.error.isNotEmpty) {
          _flushIncoming();
          setState(() {
            _error = event.error;
            _done = true;
          });
          return;
        }
        if (event.done) {
          _flushIncoming();
          setState(() => _done = true);
          _scrollToEnd();
          return;
        }
        _queueIncoming(event.text);
      },
      onError: (Object error) {
        if (!mounted) return;
        _flushIncoming();
        setState(() {
          _error = '请求失败：$error';
          _done = true;
        });
      },
      onDone: () {
        if (!mounted) return;
        _flushIncoming();
        setState(() {
          if (!_done) {
            _done = true;
            if (_text.isEmpty && _error.isEmpty) _error = '连接中断，请重试';
          }
          _streaming = false;
        });
      },
      cancelOnError: true,
    );
  }

  /// 增量入缓冲，每帧最多刷新一次。
  void _queueIncoming(String text) {
    if (text.isEmpty) return;
    _incoming.write(text);
    if (_flushScheduled) return;
    _flushScheduled = true;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      _flushScheduled = false;
      if (!mounted) return;
      _flushIncoming();
      _scrollToEnd();
    });
  }

  /// 把缓冲里的增量合并进已展示文本（无增量时不做无谓重建）。
  void _flushIncoming() {
    if (_incoming.isEmpty) return;
    final delta = _incoming.toString();
    _incoming.clear();
    if (!mounted) return;
    setState(() => _text += delta);
  }

  Future<String?> _resolveRole() async {
    final cached = _roleCode;
    if (cached != null && cached.isNotEmpty) return cached;
    if (_resolving) return null;
    setState(() => _resolving = true);
    try {
      final roles = await _api.assistRoles(widget.groupMode ? 2 : 1);
      if (roles.isEmpty) {
        _roleError = widget.groupMode
            ? '还没有启用「群聊助手」角色，请在控制台新增或启用一条'
            : '还没有启用「对话小助手」角色，请在控制台新增或启用一条';
        return null;
      }
      _roleCode = roles.first.code;
      return _roleCode;
    } catch (e) {
      _roleError = '获取助手配置失败：$e';
      return null;
    } finally {
      if (mounted) setState(() => _resolving = false);
    }
  }

  void _stop() {
    _sub?.cancel();
    _sub = null;
    _flushIncoming();
    setState(() => _streaming = false);
  }

  bool _scrollScheduled = false;

  void _scrollToEnd() {
    if (_scrollScheduled) return;
    _scrollScheduled = true;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      _scrollScheduled = false;
      if (!mounted || !_scroll.hasClients) return;
      _scroll.jumpTo(_scroll.position.maxScrollExtent);
    });
  }

  Future<void> _copy() async {
    if (_text.isEmpty) return;
    await Clipboard.setData(ClipboardData(text: _text));
    if (!mounted) return;
    setState(() => _copied = true);
    Timer(const Duration(milliseconds: 1600), () {
      if (mounted) setState(() => _copied = false);
    });
  }

  @override
  Widget build(BuildContext context) {
    return Container(
      decoration: const BoxDecoration(
        color: Colors.white,
        border: Border(top: BorderSide(color: Color(0xFFEDF1F7))),
        boxShadow: [
          BoxShadow(
            color: Color(0x141E3A5F),
            blurRadius: 18,
            offset: Offset(0, -6),
          ),
        ],
      ),
      child: Column(
        children: [
          _header(),
          _windowPicker(),
          _questionBox(),
          // 面板整体高度由宿主固定，结果区吃掉剩余空间，
          // 这样流式输出变长时只在结果区滚动，输入框不会往下跳。
          Expanded(
            child: _streaming || _text.isNotEmpty || _error.isNotEmpty
                ? _resultBox()
                : const SizedBox.shrink(),
          ),
          _footer(),
        ],
      ),
    );
  }

  Widget _header() {
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 12, 8, 6),
      child: Row(
        children: [
          Container(
            width: 30,
            height: 30,
            decoration: BoxDecoration(
              gradient: LinearGradient(
                colors: widget.groupMode
                    ? const [Color(0xFF0F9D58), Color(0xFF1A73E8)]
                    : const [Color(0xFF1A73E8), Color(0xFF6F4EF2)],
              ),
              borderRadius: BorderRadius.circular(9),
            ),
            child: Icon(
              widget.groupMode ? Icons.layers_outlined : Icons.auto_awesome,
              size: 16,
              color: Colors.white,
            ),
          ),
          const SizedBox(width: 10),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  _title,
                  style: const TextStyle(
                    fontSize: 14,
                    fontWeight: FontWeight.w600,
                    color: AppTheme.textPrimary,
                  ),
                ),
                const SizedBox(height: 1),
                Text(
                  _subtitle,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(
                    fontSize: 11,
                    color: AppTheme.textSecondary,
                  ),
                ),
              ],
            ),
          ),
          IconButton(
            onPressed: () {
              _stop();
              widget.onClose();
            },
            icon: const Icon(Icons.close, size: 19),
            color: AppTheme.textSecondary,
          ),
        ],
      ),
    );
  }

  Widget _windowPicker() {
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 2, 16, 8),
      child: Row(
        children: [
          const Text(
            '参考范围',
            style: TextStyle(fontSize: 11.5, color: AppTheme.textSecondary),
          ),
          const SizedBox(width: 8),
          Container(
            padding: const EdgeInsets.all(2),
            decoration: BoxDecoration(
              color: const Color(0xFFF2F5FA),
              borderRadius: BorderRadius.circular(8),
            ),
            child: Row(
              children: [
                for (final option in _windowOptions)
                  GestureDetector(
                    onTap: _streaming
                        ? null
                        : () => setState(() => _windowSize = option),
                    child: Container(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 9,
                        vertical: 4,
                      ),
                      decoration: BoxDecoration(
                        color: _windowSize == option
                            ? Colors.white
                            : Colors.transparent,
                        borderRadius: BorderRadius.circular(6),
                        boxShadow: _windowSize == option
                            ? const [
                                BoxShadow(
                                  color: Color(0x141E3A5F),
                                  blurRadius: 4,
                                ),
                              ]
                            : null,
                      ),
                      child: Text(
                        '最近 $option 条',
                        style: TextStyle(
                          fontSize: 11,
                          fontWeight: _windowSize == option
                              ? FontWeight.w600
                              : FontWeight.w400,
                          color: _windowSize == option
                              ? AppTheme.primary
                              : AppTheme.textSecondary,
                        ),
                      ),
                    ),
                  ),
              ],
            ),
          ),
          const SizedBox(width: 8),
          Expanded(
            child: Text(
              _windowHint,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: const TextStyle(fontSize: 10.5, color: Color(0xFFA6B0C3)),
            ),
          ),
        ],
      ),
    );
  }

  Widget _questionBox() {
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 16),
      child: Container(
        decoration: BoxDecoration(
          color: const Color(0xFFF8FAFD),
          borderRadius: BorderRadius.circular(10),
          border: Border.all(color: const Color(0xFFE9EFF8)),
        ),
        padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.end,
          children: [
            Expanded(
              child: TextField(
                controller: _question,
                maxLength: 500,
                maxLines: 2,
                minLines: 1,
                enabled: !_streaming,
                style: const TextStyle(
                  fontSize: 13.5,
                  color: AppTheme.textPrimary,
                ),
                decoration: InputDecoration(
                  isDense: true,
                  counterText: '',
                  border: InputBorder.none,
                  hintText: _placeholder,
                  hintStyle: const TextStyle(
                    fontSize: 12.5,
                    color: Color(0xFFAFB9CB),
                  ),
                ),
              ),
            ),
            const SizedBox(width: 6),
            if (_streaming)
              _pillButton(
                label: '停止',
                icon: Icons.stop_rounded,
                background: const Color(0xFFFDECEA),
                foreground: const Color(0xFFD93025),
                onTap: _stop,
              )
            else
              _pillButton(
                label: _text.isEmpty ? (widget.groupMode ? '整理' : '生成') : '重试',
                icon: Icons.send_rounded,
                background: AppTheme.primary,
                foreground: Colors.white,
                onTap: _resolving ? null : _generate,
              ),
          ],
        ),
      ),
    );
  }

  Widget _pillButton({
    required String label,
    required IconData icon,
    required Color background,
    required Color foreground,
    VoidCallback? onTap,
  }) {
    return GestureDetector(
      onTap: onTap,
      child: Container(
        padding: const EdgeInsets.symmetric(horizontal: 11, vertical: 7),
        decoration: BoxDecoration(
          color: background,
          borderRadius: BorderRadius.circular(8),
        ),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Icon(icon, size: 13, color: foreground),
            const SizedBox(width: 4),
            Text(
              label,
              style: TextStyle(
                fontSize: 12,
                fontWeight: FontWeight.w600,
                color: foreground,
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _resultBox() {
    return Container(
      margin: const EdgeInsets.fromLTRB(16, 10, 16, 0),
      padding: const EdgeInsets.fromLTRB(12, 10, 12, 10),
      constraints: const BoxConstraints(maxHeight: 200),
      decoration: BoxDecoration(
        color: const Color(0xFFF8FAFD),
        borderRadius: BorderRadius.circular(10),
        border: Border.all(color: const Color(0xFFEDF1F7)),
      ),
      child: SingleChildScrollView(
        controller: _scroll,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            if (_error.isNotEmpty)
              Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  const Icon(
                    Icons.error_outline,
                    size: 14,
                    color: Color(0xFFD93025),
                  ),
                  const SizedBox(width: 5),
                  Expanded(
                    child: Text(
                      _error,
                      style: const TextStyle(
                        fontSize: 12,
                        height: 1.5,
                        color: Color(0xFFD93025),
                      ),
                    ),
                  ),
                ],
              ),
            if (_text.isNotEmpty)
              SelectableText(
                _text,
                style: const TextStyle(
                  fontSize: 13,
                  height: 1.6,
                  color: AppTheme.textPrimary,
                ),
              ),
            if (_streaming && _text.isEmpty && _error.isEmpty)
              const Padding(
                padding: EdgeInsets.symmetric(vertical: 4),
                child: Text(
                  '正在读这段聊天…',
                  style: TextStyle(fontSize: 12, color: AppTheme.textSecondary),
                ),
              ),
            if (_done && _usedCount > 0 && _error.isEmpty)
              Padding(
                padding: const EdgeInsets.only(top: 8),
                child: Text(
                  widget.groupMode
                      ? '基于最近 $_usedCount 条群消息生成，归纳可能有误，重要结论请回看原文'
                      : '基于最近 $_usedCount 条对话生成，仅供参考，发送前请自己再读一遍',
                  style: const TextStyle(
                    fontSize: 10.5,
                    color: Color(0xFFA6B0C3),
                  ),
                ),
              ),
          ],
        ),
      ),
    );
  }

  Widget _footer() {
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 8, 16, 10),
      child: Row(
        children: [
          Expanded(
            child: Text(
              widget.groupMode
                  ? '最近 $_windowSize 条群消息会发送给 AI 用于整理'
                  : '最近 $_windowSize 条消息会发送给 AI 用于生成建议',
              style: const TextStyle(fontSize: 10, color: Color(0xFFA6B0C3)),
            ),
          ),
          if (!widget.groupMode)
            GestureDetector(
              onTap: _text.isEmpty ? null : () => widget.onInsert(_text),
              child: Container(
                padding: const EdgeInsets.symmetric(
                  horizontal: 10,
                  vertical: 6,
                ),
                margin: const EdgeInsets.only(right: 6),
                decoration: BoxDecoration(
                  color: const Color(0xFFF2F5FA),
                  borderRadius: BorderRadius.circular(8),
                ),
                child: const Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Icon(Icons.edit_outlined, size: 12),
                    SizedBox(width: 4),
                    Text('填入输入框', style: TextStyle(fontSize: 11.5)),
                  ],
                ),
              ),
            ),
          GestureDetector(
            onTap: _text.isEmpty ? null : _copy,
            child: Container(
              padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
              decoration: BoxDecoration(
                color: const Color(0xFFF2F5FA),
                borderRadius: BorderRadius.circular(8),
              ),
              child: Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Icon(
                    _copied ? Icons.check : Icons.copy_rounded,
                    size: 12,
                  ),
                  const SizedBox(width: 4),
                  Text(
                    _copied ? '已复制' : '复制',
                    style: const TextStyle(fontSize: 11.5),
                  ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }
}
