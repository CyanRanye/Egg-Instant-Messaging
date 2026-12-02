import 'dart:async';
import 'dart:io';

import 'package:flutter/foundation.dart';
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
    this.refreshOnFirstUse = false,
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

  /// 进程内首次出现时是否后台主动刷新一张最新图（头像用 true，普通图片用 false）。
  final bool refreshOnFirstUse;

  @override
  State<EimNetworkImage> createState() => _EimNetworkImageState();
}

class _EimNetworkImageState extends State<EimNetworkImage> {
  File? _file;
  bool _failed = false;
  int _reloadKey = 0;

  @override
  void initState() {
    super.initState();
    // 同一进程里其它页面已经解析过该头像时，直接同步展示，不再走异步磁盘查询。
    _file = DiskImageCache.instance.cachedFileFor(widget.url);
    _resolve();
  }

  @override
  void didUpdateWidget(covariant EimNetworkImage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.url != widget.url) {
      _file = DiskImageCache.instance.cachedFileFor(widget.url);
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
    // 磁盘缓存异常/卡住时不能永远停在占位首字，超时后回退网络直连。
    final file = await DiskImageCache.instance
        .fileFor(url)
        .timeout(const Duration(seconds: 8), onTimeout: () => null);
    if (!mounted || widget.url != url) return;
    setState(() {
      _file = file;
      _failed = file == null;
    });
    /**
     * 有缓存先立刻展示，再在当前进程里第一次出现该头像时后台拉一次最新图。
     * 这样冷启动/新页面不会先空等网络，同时又能满足"主动刷新"。
     */
    if (file != null &&
        widget.refreshOnFirstUse &&
        DiskImageCache.instance.needsRefresh(url)) {
      unawaited(_refreshInBackground(url));
    }
  }

  Future<void> _refreshInBackground(String url) async {
    final file = await DiskImageCache.instance.refresh(url);
    if (!mounted || widget.url != url || file == null) return;
    // 旧文件已经解码进内存缓存，先驱逐，再触发一次重建。
    await FileImage(file).evict();
    if (!mounted || widget.url != url) return;
    setState(() {
      _file = file;
      _failed = false;
      _reloadKey++;
    });
  }

  @override
  Widget build(BuildContext context) {
    if (_failed) {
      if (widget.url.isEmpty) {
        return widget.errorBuilder?.call(context, 'image unavailable', null) ??
            widget.placeholder ??
            const SizedBox.shrink();
      }
      /**
       * 磁盘缓存不可用时回退到网络直连。
       *
       * 一旦缓存目录被系统清掉、或落盘失败，原来的逻辑会让全 App 的头像
       * 同时退化成首字占位（看起来像"头像全没了"）。网络直连仍受 Flutter
       * 自身的图片缓存管理，加载失败时再走 errorBuilder。
       */
      return Image.network(
        widget.url,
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
    final file = _file;
    if (file == null) {
      return widget.placeholder ?? const SizedBox.shrink();
    }
    return Image.file(
      file,
      key: ValueKey<int>(_reloadKey),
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
  final Map<String, Future<File?>> _refreshInflight = {};
  final Set<String> _fetchedThisProcess = <String>{};

  /// 已在当前进程解析过的头像文件，供其它页面同步复用，避免每个页面都异步查一次磁盘。
  final Map<String, File> _resolvedFiles = <String, File>{};
  Directory? _dir;

  /// 同步取已解析的文件；没有则返回 null（调用方再走异步 [fileFor]）。
  File? cachedFileFor(String url) => _resolvedFiles[url];

  /// 当前进程内是否已经主动刷新过该 URL。
  bool needsRefresh(String url) => !_fetchedThisProcess.contains(url);

  Future<File?> fileFor(String url) {
    final running = _inflight[url];
    if (running != null) return running;
    final task = _load(url).whenComplete(() => _inflight.remove(url));
    _inflight[url] = task;
    return task;
  }

  /// 主动刷新：无视缓存重新下载并落盘；同一 URL 的并发刷新共享同一个任务。
  Future<File?> refresh(String url) {
    if (url.isEmpty) return Future<File?>.value();
    final running = _refreshInflight[url];
    if (running != null) return running;
    final task = _downloadAndWrite(url)
        .whenComplete(() => _refreshInflight.remove(url));
    _refreshInflight[url] = task;
    return task;
  }

  Future<File?> _load(String url) async {
    try {
      final file = File('${(await _cacheDir()).path}/${_hash(url)}.img');
      // 缓存优先：冷启动/新页面先立刻显示上次的图，最新图由 refresh() 后台替换。
      if (await file.exists() && await file.length() > 0) {
        _resolvedFiles[url] = file;
        return file;
      }
      return await _downloadAndWrite(url);
    } catch (e) {
      if (kDebugMode) {
        debugPrint('[AvatarCache] load failed url=$url error=$e');
      }
      return null;
    }
  }

  Future<File?> _downloadAndWrite(String url) async {
    try {
      final file = File('${(await _cacheDir()).path}/${_hash(url)}.img');
      // 走独立的公开资源客户端：头像不经过鉴权/Token 续期链路，冷启动更快。
      final bytes = await ApiClient().downloadPublicBytes(url);
      if (bytes == null || bytes.isEmpty) {
        // 网络失败时回退到旧缓存，避免断网/弱网下全部头像退化成首字。
        if (await file.exists() && await file.length() > 0) {
          _resolvedFiles[url] = file;
          _fetchedThisProcess.add(url);
          return file;
        }
        return null;
      }
      /**
       * 必须同步落盘。
       *
       * `await writeAsBytes(bytes, flush: false)` 返回的 Future 在部分 Android
       * 设备上会长时间不完成，于是 fileFor() 永远 pending、_file 一直是 null，
       * 界面就停在占位首字 —— 表现为「所有头像都不显示」，而且不抛任何异常，
       * 极难定位。头像与缩略图都是百 KB 级，同步写耗时在毫秒量级，值得换确定性。
       */
      // 缓存目录可能在运行期间被系统清理，写之前再兜底创建一次。
      try {
        file.parent.createSync(recursive: true);
      } catch (_) {
        // 创建失败交给下面的写入异常统一处理。
      }
      file.writeAsBytesSync(bytes, flush: true);
      _resolvedFiles[url] = file;
      _fetchedThisProcess.add(url);
      return file;
    } catch (e) {
      if (kDebugMode) {
        debugPrint('[AvatarCache] refresh failed url=$url error=$e');
      }
      return null;
    }
  }

  Future<Directory> _cacheDir() async {
    final cached = _dir;
    if (cached != null) {
      // 系统清理缓存后 _dir 可能已不存在，必须重新创建，否则所有写入都会失败。
      try {
        if (await cached.exists()) return cached;
      } catch (_) {
        // 继续走重建逻辑。
      }
    }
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
