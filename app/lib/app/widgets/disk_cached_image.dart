import 'dart:io';

import 'package:material_ui/material_ui.dart';

import '../data/services/api_client.dart';

/// 带磁盘缓存的网络图片。
///
/// Flutter 自带的 `Image.network` 只有内存缓存：头像、聊天图这类小而多的
/// 资源每次冷启动都要重新下载。这里把字节落到系统缓存目录，命中后直接用
/// `Image.file` 展示，同时保留 [cacheWidth] 缩略解码，避免原图整张进内存。
class EimNetworkImage extends StatefulWidget {
  const EimNetworkImage({
    super.key,
    required this.url,
    this.width,
    this.height,
    this.cacheWidth,
    this.fit = BoxFit.cover,
    this.placeholder,
    this.errorBuilder,
  });

  final String url;
  final double? width;
  final double? height;

  /// 解码宽度上限（逻辑像素 × 屏幕倍率），不设则按原图解码。
  final int? cacheWidth;
  final BoxFit fit;

  /// 文件解析/解码期间显示的内容（通常是首字占位）。
  final Widget? placeholder;
  final ImageErrorWidgetBuilder? errorBuilder;

  @override
  State<EimNetworkImage> createState() => _EimNetworkImageState();
}

class _EimNetworkImageState extends State<EimNetworkImage> {
  File? _file;
  bool _failed = false;

  @override
  void initState() {
    super.initState();
    _resolve();
  }

  @override
  void didUpdateWidget(covariant EimNetworkImage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.url != widget.url) {
      _file = null;
      _failed = false;
      _resolve();
    }
  }

  Future<void> _resolve() async {
    final url = widget.url;
    if (url.isEmpty) {
      if (mounted) setState(() => _failed = true);
      return;
    }
    final file = await DiskImageCache.instance.fileFor(url);
    if (!mounted || widget.url != url) return;
    setState(() {
      _file = file;
      _failed = file == null;
    });
  }

  @override
  Widget build(BuildContext context) {
    if (_failed) {
      return widget.errorBuilder?.call(context, 'image unavailable', null) ??
          widget.placeholder ??
          const SizedBox.shrink();
    }
    final file = _file;
    if (file == null) {
      return widget.placeholder ?? const SizedBox.shrink();
    }
    return Image.file(
      file,
      width: widget.width,
      height: widget.height,
      fit: widget.fit,
      cacheWidth: widget.cacheWidth,
      gaplessPlayback: true,
      errorBuilder: widget.errorBuilder,
      frameBuilder: (context, child, frame, wasSynchronouslyLoaded) {
        if (wasSynchronouslyLoaded || frame != null) return child;
        return widget.placeholder ?? child;
      },
    );
  }
}

/// 图片磁盘缓存（进程内单例）。
///
/// 同一个 URL 的并发请求共享同一个下载任务；文件按 URL 哈希命名，
/// 命中后不再走网络。头像/帖子图片更换时 URL 会变化，不会读到旧图。
class DiskImageCache {
  DiskImageCache._();

  static final DiskImageCache instance = DiskImageCache._();

  final Map<String, Future<File?>> _inflight = {};
  Directory? _dir;

  Future<File?> fileFor(String url) {
    final running = _inflight[url];
    if (running != null) return running;
    final task = _load(url).whenComplete(() => _inflight.remove(url));
    _inflight[url] = task;
    return task;
  }

  Future<File?> _load(String url) async {
    try {
      final file = File('${(await _cacheDir()).path}/${_hash(url)}.img');
      if (await file.exists() && await file.length() > 0) return file;
      // 走统一的 Dio（debug 下放行自签证书），与其它媒体下载保持一致。
      final bytes = await ApiClient().downloadBytes(url);
      if (bytes == null || bytes.isEmpty) return null;
      /**
       * 必须同步落盘。
       *
       * `await writeAsBytes(bytes, flush: false)` 返回的 Future 在部分 Android
       * 设备上会长时间不完成，于是 fileFor() 永远 pending、_file 一直是 null，
       * 界面就停在占位首字 —— 表现为「所有头像都不显示」，而且不抛任何异常，
       * 极难定位。头像与缩略图都是百 KB 级，同步写耗时在毫秒量级，值得换确定性。
       */
      file.writeAsBytesSync(bytes, flush: true);
      return file;
    } catch (_) {
      return null;
    }
  }

  Future<Directory> _cacheDir() async {
    final cached = _dir;
    if (cached != null) return cached;
    final dir = Directory('${Directory.systemTemp.path}/eim_image_cache');
    if (!await dir.exists()) await dir.create(recursive: true);
    _dir = dir;
    return dir;
  }

  /// FNV-1a 32 位哈希：稳定、够短，够用。
  String _hash(String url) {
    var hash = 0x811c9dc5;
    for (final unit in url.codeUnits) {
      hash ^= unit;
      hash = (hash * 0x01000193) & 0x7fffffff;
    }
    return hash.toRadixString(16);
  }
}
