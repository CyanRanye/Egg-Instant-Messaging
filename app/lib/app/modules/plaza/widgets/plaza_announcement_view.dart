import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../../data/models/plaza_models.dart';
import '../../../data/services/plaza_service.dart';
import '../../../theme/app_theme.dart';
import 'plaza_widgets.dart';

/// 平台公告：分页列表 + 关键词搜索 + 正文展开。
///
/// 与 Web 端 `PlazaAnnouncement.vue` 对齐：每页 8 条、按发布时间倒序、
/// 内容超过 160 字或 5 行折叠。公告是只读的，没有留言入口。
class PlazaAnnouncementView extends StatefulWidget {
  const PlazaAnnouncementView({super.key, this.onToast});

  final void Function(String message)? onToast;

  @override
  State<PlazaAnnouncementView> createState() => _PlazaAnnouncementViewState();
}

class _PlazaAnnouncementViewState extends State<PlazaAnnouncementView> {
  static const int _pageSize = 8;

  final PlazaService _service = PlazaService();
  final TextEditingController _search = TextEditingController();

  List<PlazaAnnouncement> _list = const [];
  int _page = 1;
  int _total = 0;
  int _totalPages = 0;
  bool _loading = false;
  String? _error;
  String _keyword = '';

  Timer? _debounce;

  /// 展开中的公告 id（与 Web 端的 `expanded` Set 等价）。
  final Set<int> _expanded = <int>{};

  @override
  void initState() {
    super.initState();
    _load(1);
  }

  @override
  void dispose() {
    _debounce?.cancel();
    _search.dispose();
    super.dispose();
  }

  Future<void> _load(int page) async {
    setState(() {
      _loading = true;
      _error = null;
    });
    final result = await _service.announcements(
      page: page,
      size: _pageSize,
      keyword: _keyword,
    );
    if (!mounted) return;
    setState(() {
      _loading = false;
      if (result.isOk) {
        final data = result.data;
        _list = data?.items ?? const [];
        _total = data?.total ?? 0;
        _totalPages = data?.totalPages ?? 0;
        _page = data?.page ?? page;
        _expanded.clear();
      } else {
        _error = result.message;
        _list = const [];
      }
    });
    if (_error != null) widget.onToast?.call(_error!);
  }

  void _onSearchChanged(String value) {
    _debounce?.cancel();
    _debounce = Timer(const Duration(milliseconds: 320), () {
      _keyword = value.trim();
      _load(1);
    });
  }

  @override
  Widget build(BuildContext context) {
    return RefreshIndicator(
      onRefresh: () => _load(_page),
      child: ListView(
        padding: const EdgeInsets.fromLTRB(14, 12, 14, 24),
        children: [
          _toolbar(),
          if (_error != null)
            PlazaErrorBox(message: _error!, onRetry: () => _load(_page)),
          if (_loading && _list.isEmpty)
            const Padding(
              padding: EdgeInsets.symmetric(vertical: 60),
              child: Center(
                child: SizedBox(
                  width: 20,
                  height: 20,
                  child: CircularProgressIndicator(strokeWidth: 2),
                ),
              ),
            )
          else if (_list.isEmpty)
            PlazaEmpty(
              icon: Icons.campaign_outlined,
              title: _keyword.isEmpty ? '暂无平台公告' : '没有找到相关公告',
              subtitle: _keyword.isEmpty ? '平台通知会在这里按时间倒序排列' : '换个关键词试试',
            )
          else
            for (final item in _list) _announcementCard(item),
          if (_totalPages > 1) _pager(),
        ],
      ),
    );
  }

  Widget _toolbar() {
    return Padding(
      padding: const EdgeInsets.only(bottom: 10),
      child: Row(
        children: [
          Expanded(
            child: SizedBox(
              height: 38,
              child: TextField(
                controller: _search,
                onChanged: _onSearchChanged,
                style: const TextStyle(fontSize: 13),
                decoration: InputDecoration(
                  hintText: '搜索公告名称、标签或内容',
                  hintStyle: const TextStyle(
                    fontSize: 12.5,
                    color: Color(0xFFA6B2C6),
                  ),
                  prefixIcon: const Icon(
                    Icons.search,
                    size: 18,
                    color: Color(0xFFA6B2C6),
                  ),
                  suffixIcon: _search.text.isEmpty
                      ? null
                      : GestureDetector(
                          onTap: () {
                            _search.clear();
                            _onSearchChanged('');
                          },
                          child: const Icon(
                            Icons.close,
                            size: 16,
                            color: Color(0xFFA6B2C6),
                          ),
                        ),
                  isDense: true,
                  filled: true,
                  fillColor: Colors.white,
                  contentPadding: const EdgeInsets.symmetric(vertical: 8),
                  border: OutlineInputBorder(
                    borderRadius: BorderRadius.circular(10),
                    borderSide: const BorderSide(color: Color(0xFFE6EAF1)),
                  ),
                  enabledBorder: OutlineInputBorder(
                    borderRadius: BorderRadius.circular(10),
                    borderSide: const BorderSide(color: Color(0xFFE6EAF1)),
                  ),
                  focusedBorder: OutlineInputBorder(
                    borderRadius: BorderRadius.circular(10),
                    borderSide: const BorderSide(color: Color(0xFFE6EAF1)),
                  ),
                ),
              ),
            ),
          ),
          const SizedBox(width: 10),
          Text(
            '共 $_total 条',
            style: const TextStyle(fontSize: 11.5, color: Color(0xFF9AA8BF)),
          ),
        ],
      ),
    );
  }

  Widget _announcementCard(PlazaAnnouncement item) {
    final expanded = _expanded.contains(item.id);
    return PlazaCard(
      margin: const EdgeInsets.only(bottom: 10),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              PlazaTag(
                item.tag.isEmpty ? '公告' : item.tag,
                color: const Color(0xFF2F6BFF),
              ),
              const SizedBox(width: 8),
              Expanded(
                child: Text(
                  item.title,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(
                    fontSize: 14,
                    fontWeight: FontWeight.w600,
                    color: AppTheme.textPrimary,
                  ),
                ),
              ),
              const SizedBox(width: 6),
              Text(
                item.timeText,
                style: const TextStyle(
                  fontSize: 10.5,
                  color: Color(0xFFB4BFD2),
                ),
              ),
            ],
          ),
          const SizedBox(height: 9),
          Text(
            item.content,
            maxLines: expanded || !item.isLong ? null : 5,
            overflow: expanded || !item.isLong
                ? TextOverflow.visible
                : TextOverflow.ellipsis,
            style: const TextStyle(
              fontSize: 13,
              height: 1.65,
              color: Color(0xFF3A4356),
            ),
          ),
          const SizedBox(height: 10),
          Row(
            children: [
              const Icon(
                Icons.badge_outlined,
                size: 12,
                color: Color(0xFF9AA8BF),
              ),
              const SizedBox(width: 4),
              Expanded(
                child: Text(
                  '发布人：${item.publisher}',
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(
                    fontSize: 11,
                    color: Color(0xFF9AA8BF),
                  ),
                ),
              ),
              if (item.isLong)
                GestureDetector(
                  onTap: () => setState(() {
                    if (expanded) {
                      _expanded.remove(item.id);
                    } else {
                      _expanded.add(item.id);
                    }
                  }),
                  behavior: HitTestBehavior.opaque,
                  child: Row(
                    children: [
                      Text(
                        expanded ? '收起' : '展开全文',
                        style: const TextStyle(
                          fontSize: 11.5,
                          fontWeight: FontWeight.w500,
                          color: AppTheme.primary,
                        ),
                      ),
                      Icon(
                        expanded ? Icons.expand_less : Icons.expand_more,
                        size: 14,
                        color: AppTheme.primary,
                      ),
                    ],
                  ),
                ),
            ],
          ),
        ],
      ),
    );
  }

  /// 页码区：最多显示 7 个页码，超出以当前页为中心滑动。
  Widget _pager() {
    final pages = <int>[];
    if (_totalPages <= 7) {
      for (var i = 1; i <= _totalPages; i++) {
        pages.add(i);
      }
    } else {
      var start = (_page - 3).clamp(1, _totalPages);
      var end = start + 6;
      if (end > _totalPages) {
        end = _totalPages;
        start = end - 6;
      }
      for (var i = start; i <= end; i++) {
        pages.add(i);
      }
    }
    return Padding(
      padding: const EdgeInsets.only(top: 4, bottom: 8),
      child: Row(
        mainAxisAlignment: MainAxisAlignment.center,
        children: [
          _pageButton('上一页', enabled: _page > 1, onTap: () => _load(_page - 1)),
          const SizedBox(width: 6),
          for (final n in pages) ...[
            _pageButton(
              '$n',
              enabled: !_loading,
              active: n == _page,
              onTap: () => _load(n),
            ),
            const SizedBox(width: 6),
          ],
          _pageButton(
            '下一页',
            enabled: _page < _totalPages,
            onTap: () => _load(_page + 1),
          ),
        ],
      ),
    );
  }

  Widget _pageButton(
    String text, {
    required bool enabled,
    required VoidCallback onTap,
    bool active = false,
  }) {
    return GestureDetector(
      onTap: enabled ? onTap : null,
      behavior: HitTestBehavior.opaque,
      child: Container(
        height: 28,
        constraints: const BoxConstraints(minWidth: 28),
        alignment: Alignment.center,
        padding: const EdgeInsets.symmetric(horizontal: 8),
        decoration: BoxDecoration(
          color: active ? AppTheme.primary : const Color(0xFFF4F6FA),
          borderRadius: BorderRadius.circular(8),
        ),
        child: Text(
          text,
          style: TextStyle(
            fontSize: 11.5,
            fontWeight: active ? FontWeight.w600 : FontWeight.w500,
            color: active
                ? Colors.white
                : enabled
                ? const Color(0xFF5B6478)
                : const Color(0xFFC2CCDE),
          ),
        ),
      ),
    );
  }
}
