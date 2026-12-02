import 'package:material_ui/material_ui.dart';

/// 一个滑动操作项（置顶 / 删除 / 免打扰…）。
class SwipeAction {
  const SwipeAction({
    required this.label,
    required this.color,
    required this.onTap,
    this.icon,
  });

  final String label;
  final Color color;
  final IconData? icon;
  final VoidCallback onTap;
}

/// 微信式滑动操作：向左滑露出右侧按钮，点按钮执行，点别处收起。
///
/// 打开/关闭状态由父级统一持有（[isOpen] + [onOpen] + [onClose]），
/// 这样同一时刻只可能有一行处于打开状态 —— 否则列表里会同时摊开好几行，
/// 手指一划就分不清在操作哪一条。
class SwipeActionTile extends StatefulWidget {
  const SwipeActionTile({
    super.key,
    required this.child,
    required this.actions,
    required this.isOpen,
    required this.onOpen,
    required this.onClose,
    this.actionWidth = 74,
  });

  final Widget child;
  final List<SwipeAction> actions;
  final bool isOpen;
  final VoidCallback onOpen;
  final VoidCallback onClose;
  final double actionWidth;

  @override
  State<SwipeActionTile> createState() => _SwipeActionTileState();
}

class _SwipeActionTileState extends State<SwipeActionTile> {
  /// 拖动过程中的实时位移（负值向左）。
  double _drag = 0;
  bool _dragging = false;

  double get _maxOffset => -widget.actionWidth * widget.actions.length;

  void _onDragStart(DragStartDetails _) {
    if (widget.actions.isEmpty) return;
    setState(() {
      _dragging = true;
      _drag = widget.isOpen ? _maxOffset : 0;
    });
  }

  void _onDragUpdate(DragUpdateDetails details) {
    if (!_dragging) return;
    setState(() {
      _drag = (_drag + details.delta.dx).clamp(_maxOffset, 0.0);
    });
  }

  void _onDragEnd(DragEndDetails details) {
    if (!_dragging) return;
    final velocity = details.velocity.pixelsPerSecond.dx;
    // 快速甩动直接判定方向，慢拖动看位移是否超过一半。
    final shouldOpen = velocity < -260 ||
        (velocity.abs() <= 260 && _drag.abs() > _maxOffset.abs() * 0.45);
    setState(() {
      _dragging = false;
      _drag = 0;
    });
    if (shouldOpen) {
      widget.onOpen();
    } else {
      widget.onClose();
    }
  }

  @override
  Widget build(BuildContext context) {
    final offset = _dragging ? _drag : (widget.isOpen ? _maxOffset : 0.0);

    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onHorizontalDragStart: _onDragStart,
      onHorizontalDragUpdate: _onDragUpdate,
      onHorizontalDragEnd: _onDragEnd,
      onTap: widget.isOpen ? widget.onClose : null,
      child: Stack(
        children: [
          // 底层：操作按钮，靠右铺开
          Positioned.fill(
            child: Align(
              alignment: Alignment.centerRight,
              child: Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  for (final action in widget.actions)
                    _ActionButton(
                      action: action,
                      width: widget.actionWidth,
                      onTap: () {
                        widget.onClose();
                        action.onTap();
                      },
                    ),
                ],
              ),
            ),
          ),
          // 上层：内容跟着手指走
          AnimatedContainer(
            duration: _dragging
                ? Duration.zero
                : const Duration(milliseconds: 180),
            curve: Curves.easeOutCubic,
            transform: Matrix4.translationValues(offset, 0, 0),
            child: Material(
              color: Colors.white,
              child: widget.child,
            ),
          ),
        ],
      ),
    );
  }
}

class _ActionButton extends StatelessWidget {
  const _ActionButton({
    required this.action,
    required this.width,
    required this.onTap,
  });

  final SwipeAction action;
  final double width;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTap: onTap,
      child: Container(
        width: width,
        height: double.infinity,
        color: action.color,
        alignment: Alignment.center,
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            if (action.icon != null) ...[
              Icon(action.icon, size: 19, color: Colors.white),
              const SizedBox(height: 4),
            ],
            Text(
              action.label,
              style: const TextStyle(
                fontSize: 12,
                color: Colors.white,
                fontWeight: FontWeight.w500,
              ),
            ),
          ],
        ),
      ),
    );
  }
}
