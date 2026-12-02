import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:math';

import 'package:flutter/foundation.dart' show kDebugMode;
import 'package:material_ui/material_ui.dart';

import '../../config/api_config.dart';
import '../../data/models/contact_models.dart';
import '../../data/services/api_client.dart';
import '../../data/services/contacts_service.dart';
import '../../data/services/device_location_service.dart';
import '../../data/services/public_ip_service.dart';
import '../../data/services/session_service.dart';
import '../../theme/app_theme.dart';
import '../../widgets/baidu_map_view.dart';
import '../../widgets/eim_avatar.dart';

/// 好友的最近位置。
class _FriendLocation {
  const _FriendLocation({
    required this.username,
    required this.latitude,
    required this.longitude,
    required this.address,
    required this.updatedAt,
  });

  final String username;
  final double latitude;
  final double longitude;
  final String address;
  final DateTime updatedAt;
}

/// 位置共享：与 Web 端 `views/user/tools/LocationShare.vue` 逻辑一致。
///
/// - 独立的 `/wss/location-share` 长连接，心跳 8 分钟、断线 3 秒重连；
/// - `request_share / respond_share / end_share / update_location` 协议完全复用；
/// - 双方必须都停留在本页（服务端按连接判定）才能发起/接受共享；
/// - 好友列表分页触底加载、关键词搜索、头像与在线状态展示；
/// - 每 5 分钟上报一次定位（仅在共享期间），离开页面立即断开并释放内存。
///
/// App 端不引入百度地图 SDK：坐标来自服务端/设备定位，页面用原生
/// 「位置示意」面板按相对坐标绘制，避免额外地图依赖与密钥限制。
class LocationSharePage extends StatefulWidget {
  const LocationSharePage({super.key});

  @override
  State<LocationSharePage> createState() => _LocationSharePageState();
}

class _LocationSharePageState extends State<LocationSharePage>
    with WidgetsBindingObserver {
  static const int _pageSize = 20;
  static const Duration _heartbeatInterval = Duration(minutes: 8);
  static const Duration _reconnectDelay = Duration(seconds: 3);
  static const Duration _locationUpdateInterval = Duration(minutes: 5);

  final ContactsService _contacts = ContactsService();
  final ScrollController _scroll = ScrollController();
  final TextEditingController _search = TextEditingController();

  // ── 好友分页 ──
  final List<ContactUser> _friends = [];
  int _page = 0;
  bool _hasMore = false;
  bool _loading = true;
  bool _loadingMore = false;
  String? _listError;
  String _keyword = '';
  Timer? _searchDebounce;

  // ── 长连接 ──
  WebSocket? _socket;
  StreamSubscription<dynamic>? _sub;
  Timer? _heartbeatTimer;
  Timer? _reconnectTimer;
  Timer? _locationTimer;
  bool _connecting = false;
  bool _connected = false;
  bool _disposed = false;

  // ── 共享状态 ──
  String _currentUser = '';
  String? _currentShareWith;
  String? _pendingShareFrom;
  String _status = '正在连接位置共享服务...';
  String _statusType = '';

  // ── 位置 ──
  final BaiduMapController _mapController = BaiduMapController();
  bool _mapReady = false;
  bool _mapFailed = false;
  double? _myLatitude;
  double? _myLongitude;
  String _myAddress = '';
  DateTime? _myUpdatedAt;
  double? _deviceLatitude;
  double? _deviceLongitude;
  final Map<String, _FriendLocation> _locations = {};

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _currentUser =
        _usernameFromToken() ??
        SessionService.instance.currentUsername ??
        SessionService.instance.rememberedUsername ??
        '';
    _scroll.addListener(_onScroll);
    unawaited(_loadFriends(reset: true));
    unawaited(_connect());
    unawaited(_initDeviceLocation());
  }

  @override
  void dispose() {
    _disposed = true;
    WidgetsBinding.instance.removeObserver(this);
    _searchDebounce?.cancel();
    _reconnectTimer?.cancel();
    _heartbeatTimer?.cancel();
    _locationTimer?.cancel();
    final sub = _sub;
    _sub = null;
    unawaited(sub?.cancel());
    final socket = _socket;
    _socket = null;
    _closeQuietly(socket);
    _friends.clear();
    _locations.clear();
    _scroll.dispose();
    _search.dispose();
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    switch (state) {
      case AppLifecycleState.resumed:
        // 回到前台：后台期间连接与定位定时器可能被系统挂起，补一次。
        if (_currentShareWith != null) _startLocationUpdates();
        _ensureAlive();
      case AppLifecycleState.paused:
      case AppLifecycleState.inactive:
      case AppLifecycleState.hidden:
      case AppLifecycleState.detached:
        _stopLocationUpdates();
    }
  }

  // ── 好友列表 ────────────────────────────────────────────────────────

  Future<void> _loadFriends({required bool reset}) async {
    if (_disposed) return;
    if (!reset && (_loadingMore || !_hasMore || _loading)) return;
    final nextPage = reset ? 1 : _page + 1;
    setState(() {
      if (reset) {
        _loading = true;
        _listError = null;
        _friends.clear();
        _page = 0;
        _hasMore = false;
      } else {
        _loadingMore = true;
      }
    });

    final result = await _contacts.contactList(
      page: nextPage,
      size: _pageSize,
      keyword: _keyword,
    );
    if (!mounted || _disposed) return;

    if (!result.isOk) {
      setState(() {
        if (reset) {
          _loading = false;
          _listError = result.message;
        } else {
          _loadingMore = false;
        }
      });
      if (!reset) _setStatus(result.message, 'error');
      return;
    }

    setState(() {
      if (reset) {
        _loading = false;
      } else {
        _loadingMore = false;
      }
      final data = result.data;
      final incoming = data?.items ?? const <ContactUser>[];
      if (reset) {
        _friends
          ..clear()
          ..addAll(incoming);
      } else {
        final existing = _friends.map((e) => e.username).toSet();
        _friends.addAll(incoming.where((e) => !existing.contains(e.username)));
      }
      _page = data?.page ?? nextPage;
      _hasMore = data?.hasMore ?? false;
    });
  }

  void _onScroll() {
    if (!_scroll.hasClients || _loadingMore || _loading || !_hasMore) return;
    if (_scroll.position.pixels >= _scroll.position.maxScrollExtent - 220) {
      unawaited(_loadFriends(reset: false));
    }
  }

  void _onSearchChanged(String value) {
    _searchDebounce?.cancel();
    _searchDebounce = Timer(const Duration(milliseconds: 300), () {
      final keyword = _search.text.trim();
      if (keyword == _keyword) return;
      _keyword = keyword;
      unawaited(_loadFriends(reset: true));
    });
  }

  // ── 长连接 ──────────────────────────────────────────────────────────

  Future<void> _connect() async {
    if (_disposed || _connecting) return;
    _connecting = true;
    _reconnectTimer?.cancel();
    _reconnectTimer = null;
    _setStatus('正在连接位置共享服务...', '');

    WebSocket? socket;
    try {
      final token = SessionService.instance.accessToken ?? '';
      if (token.isEmpty || TokenRefresher.needsProactiveRefresh()) {
        await TokenRefresher.run();
      }
      if (_disposed) return;
      if ((SessionService.instance.accessToken ?? '').isEmpty) {
        _setStatus('登录状态已失效', 'error');
        return;
      }

      socket = await WebSocket.connect(_buildWsUrl());
      if (_disposed) {
        _closeQuietly(socket);
        return;
      }

      _socket = socket;
      _connected = true;
      _setStatus('请等待定位', 'success');
      _startHeartbeat(socket);
      _sub = socket.listen(
        _onFrame,
        onDone: () => _onSocketClosed(socket!),
        onError: (Object _) => _onSocketFailed(socket!),
        cancelOnError: true,
      );
      // 建连前已经拿到的设备定位补发一次。
      final lat = _deviceLatitude;
      final lng = _deviceLongitude;
      if (lat != null && lng != null) _sendLocationUpdate(lng, lat);
    } catch (e) {
      if (_disposed) return;
      _connected = false;
      _closeQuietly(socket);
      _socket = null;
      _setStatus('连接服务器失败，正在重试...', 'error');
      if (kDebugMode) {
        // ignore: avoid_print
        print('[LocationShare] 连接失败: $e');
      }
      _scheduleReconnect();
    } finally {
      _connecting = false;
    }
  }

  /// 与 Web 端 `buildWsUrl` 相同的拼装方式（不做 URL 编码）。
  String _buildWsUrl() {
    final parsed = Uri.parse(ApiConfig.baseUrl);
    final scheme = parsed.scheme == 'http' ? 'ws' : 'wss';
    final host = parsed.host;
    final port = parsed.hasPort && parsed.port != 0 ? parsed.port : 8443;
    final params = <String, String>{
      'token': SessionService.instance.accessToken ?? '',
      if ((PublicIpService.instance.cached ?? '').isNotEmpty)
        'cip': PublicIpService.instance.cached!,
      if ((SessionService.instance.deviceId ?? '').isNotEmpty)
        'did': SessionService.instance.deviceId!,
    };
    final query = params.entries
        .map((entry) => '${entry.key}=${entry.value}')
        .join('&');
    return '$scheme://$host:$port/wss/location-share?$query';
  }

  void _startHeartbeat(WebSocket socket) {
    _heartbeatTimer?.cancel();
    _heartbeatTimer = Timer.periodic(_heartbeatInterval, (_) {
      if (_disposed || !identical(socket, _socket)) return;
      if (socket.readyState != WebSocket.open) return;
      try {
        socket.add('__ping__');
      } catch (_) {
        // 断开由 onDone / onError 统一处理
      }
    });
  }

  void _onSocketClosed(WebSocket socket) {
    if (!identical(socket, _socket)) return;
    _socket = null;
    _sub = null;
    _connected = false;
    _heartbeatTimer?.cancel();
    _heartbeatTimer = null;
    _stopLocationUpdates();
    _currentShareWith = null;
    _locations.clear();
    if (_disposed) return;
    _setStatus('连接已断开，正在尝试重新连接...', 'error');
    _scheduleReconnect();
  }

  void _onSocketFailed(WebSocket socket) {
    if (!identical(socket, _socket)) return;
    _socket = null;
    _sub = null;
    _connected = false;
    _heartbeatTimer?.cancel();
    _heartbeatTimer = null;
    _stopLocationUpdates();
    _currentShareWith = null;
    _locations.clear();
    if (_disposed) return;
    _setStatus('连接服务器失败，正在重试...', 'error');
    _scheduleReconnect();
  }

  void _scheduleReconnect() {
    if (_disposed) return;
    _reconnectTimer?.cancel();
    _reconnectTimer = Timer(_reconnectDelay, () {
      if (_disposed) return;
      unawaited(_connect());
    });
  }

  void _ensureAlive() {
    if (_disposed || _connecting) return;
    if (_socket == null) unawaited(_connect());
  }

  void _send(Map<String, dynamic> payload) {
    final socket = _socket;
    if (socket == null || socket.readyState != WebSocket.open) return;
    try {
      socket.add(jsonEncode(payload));
    } catch (_) {
      // 发送失败由连接状态兜底
    }
  }

  // ── 下行消息 ────────────────────────────────────────────────────────

  void _onFrame(dynamic data) {
    if (_disposed || data is! String) return;
    if (data == '__pong__' || data == 'pong') return;
    Map<String, dynamic>? message;
    try {
      final decoded = jsonDecode(data);
      if (decoded is Map) {
        message = decoded.map((key, value) => MapEntry(key.toString(), value));
      }
    } catch (_) {
      return;
    }
    if (message == null) return;

    final type = message['type']?.toString() ?? '';
    switch (type) {
      case 'system':
        final content = message['content']?.toString() ?? '';
        final isError = message['isError'] == true || content.startsWith('错误');
        _setStatus(
          content.replaceFirst(RegExp(r'^错误[:：]\s*'), ''),
          isError ? 'error' : 'success',
        );
        break;
      case 'share_request':
        _onShareRequest(
          (message['fromUser'] ?? message['fromUserNickname'] ?? '').toString(),
        );
        break;
      case 'share_started':
        _onShareStarted((message['withUser'] ?? '').toString());
        break;
      case 'share_rejected':
        final name = (message['fromUserNickname'] ?? message['fromUser'] ?? '')
            .toString();
        _setStatus('${_nameOf(name)} 拒绝了您的位置共享请求', 'error');
        break;
      case 'share_ended':
        _onShareEnded(
          (message['withUser'] ?? '').toString(),
          (message['reason'] ?? '').toString(),
        );
        break;
      case 'location_update':
        _onLocationUpdate(
          (message['fromUser'] ?? '').toString(),
          (message['latitude'] as num?)?.toDouble(),
          (message['longitude'] as num?)?.toDouble(),
          (message['address'] ?? '').toString(),
        );
        break;
      case 'friend_status':
        _onFriendStatus(
          (message['username'] ?? '').toString(),
          message['online'] == true,
        );
        break;
      default:
        break;
    }
  }

  void _onShareRequest(String fromUser) {
    if (fromUser.isEmpty) return;
    // 正在共享 / 已有待处理请求时自动拒绝，避免同时维护多条共享关系。
    if (_currentShareWith != null) {
      _send({'type': 'respond_share', 'fromUser': fromUser, 'accept': false});
      _setStatus(
        '已自动拒绝 ${_nameOf(fromUser)} 的共享请求，您正在与 '
            '${_nameOf(_currentShareWith!)} 共享位置',
        'error',
      );
      return;
    }
    if (_pendingShareFrom != null) {
      _send({'type': 'respond_share', 'fromUser': fromUser, 'accept': false});
      _setStatus('已有待处理的位置共享请求，请先处理', 'error');
      return;
    }
    _pendingShareFrom = fromUser;
    unawaited(_presentShareRequest(fromUser));
  }

  Future<void> _presentShareRequest(String fromUser) async {
    if (!mounted) return;
    final accepted = await showDialog<bool>(
      context: context,
      barrierDismissible: false,
      builder: (ctx) => AlertDialog(
        title: const Text(
          '位置共享请求',
          style: TextStyle(fontSize: 16, fontWeight: FontWeight.w600),
        ),
        content: Text(
          '${_nameOf(fromUser)} 请求与您共享位置信息，是否接受？',
          style: const TextStyle(fontSize: 13.5, height: 1.6),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(ctx).pop(false),
            child: const Text(
              '拒绝',
              style: TextStyle(color: AppTheme.textSecondary),
            ),
          ),
          TextButton(
            onPressed: () => Navigator.of(ctx).pop(true),
            child: const Text(
              '接受',
              style: TextStyle(
                color: AppTheme.primary,
                fontWeight: FontWeight.w600,
              ),
            ),
          ),
        ],
      ),
    );
    if (!mounted || _disposed) return;
    if (_pendingShareFrom == fromUser) _pendingShareFrom = null;
    if (accepted == null) return;
    _respondToShare(fromUser, accepted);
  }

  void _respondToShare(String fromUser, bool accept) {
    if (!_connected) {
      _setStatus('连接未就绪，请稍后再试', 'error');
      return;
    }
    _send({'type': 'respond_share', 'fromUser': fromUser, 'accept': accept});
    if (accept) {
      setState(() => _currentShareWith = fromUser);
      _startLocationUpdates();
      _setStatus('已接受 ${_nameOf(fromUser)} 的位置共享请求', 'success');
    } else {
      _setStatus('已拒绝 ${_nameOf(fromUser)} 的位置共享请求', 'error');
    }
  }

  void _onShareStarted(String withUser) {
    if (withUser.isEmpty) return;
    if (_pendingShareFrom == withUser) _pendingShareFrom = null;
    setState(() => _currentShareWith = withUser);
    _startLocationUpdates();
    _setStatus('已开始与 ${_nameOf(withUser)} 共享位置', 'success');
  }

  void _onShareEnded(String withUser, String reason) {
    _stopLocationUpdates();
    setState(() {
      if (_currentShareWith == withUser) _currentShareWith = null;
      _locations.remove(withUser);
    });
    _setStatus(
      '与 ${_nameOf(withUser)} 的位置共享已结束${reason.isEmpty ? '' : '：$reason'}',
      'error',
    );
  }

  void _onLocationUpdate(
    String fromUser,
    double? latitude,
    double? longitude,
    String address,
  ) {
    if (fromUser.isEmpty || latitude == null || longitude == null) return;
    if (latitude == 0 && longitude == 0) return;
    if (fromUser == _currentUser) {
      setState(() {
        _myLatitude = latitude;
        _myLongitude = longitude;
        _myAddress = address;
        _myUpdatedAt = DateTime.now();
      });
      return;
    }
    setState(() {
      _locations[fromUser] = _FriendLocation(
        username: fromUser,
        latitude: latitude,
        longitude: longitude,
        address: address,
        updatedAt: DateTime.now(),
      );
    });
  }

  void _onFriendStatus(String username, bool online) {
    final index = _friends.indexWhere((f) => f.username == username);
    if (index < 0) return;
    setState(() => _friends[index] = _friends[index].copyWith(online: online));
  }

  void _requestShare(String username) {
    if (!_connected) {
      _setStatus('连接未就绪，请稍后再试', 'error');
      return;
    }
    if (_currentShareWith != null) {
      _setStatus('请先结束与 ${_nameOf(_currentShareWith!)} 的共享，再发起新的共享请求', 'error');
      return;
    }
    _send({'type': 'request_share', 'toUser': username});
    _setStatus('已向 ${_nameOf(username)} 发送位置共享请求', 'success');
  }

  void _endShare(String username) {
    if (!_connected) {
      _setStatus('连接未就绪，请稍后再试', 'error');
      return;
    }
    _send({'type': 'end_share', 'withUser': username});
    _stopLocationUpdates();
    setState(() {
      if (_currentShareWith == username) _currentShareWith = null;
      _locations.remove(username);
    });
    _setStatus('已结束与 ${_nameOf(username)} 的位置共享', 'success');
  }

  // ── 定位 ────────────────────────────────────────────────────────────

  Future<void> _initDeviceLocation() async {
    try {
      final fix = await DeviceLocationService.instance.getCurrent();
      if (_disposed) return;
      if (fix == null) {
        _setStatus('未授权或未开启定位，当前使用 IP 定位', 'error');
        return;
      }
      _deviceLatitude = fix.latitude;
      _deviceLongitude = fix.longitude;
      // 服务端位置尚未到达时，先用设备定位点亮自己的示意点。
      if (_myLatitude == null || _myLongitude == null) {
        setState(() {
          _myLatitude = fix.latitude;
          _myLongitude = fix.longitude;
          _myUpdatedAt = DateTime.now();
        });
      }
      _sendLocationUpdate(fix.longitude, fix.latitude);
    } catch (_) {
      if (!_disposed) _setStatus('定位失败，当前使用 IP 定位', 'error');
    }
  }

  /// 获取一次设备定位并上报；失败不阻塞页面（服务端会按 IP 回填）。
  Future<void> _updateMyLocation() async {
    final fix = await DeviceLocationService.instance.getCurrent();
    if (_disposed || fix == null) return;
    _deviceLatitude = fix.latitude;
    _deviceLongitude = fix.longitude;
    if (_myLatitude == null || _myLongitude == null) {
      setState(() {
        _myLatitude = fix.latitude;
        _myLongitude = fix.longitude;
        _myUpdatedAt = DateTime.now();
      });
    }
    _sendLocationUpdate(fix.longitude, fix.latitude);
  }

  void _sendLocationUpdate(double longitude, double latitude) {
    _send({
      'type': 'update_location',
      'longitude': longitude,
      'latitude': latitude,
    });
  }

  void _startLocationUpdates() {
    _stopLocationUpdates();
    if (_currentShareWith == null) return;
    _locationTimer = Timer.periodic(_locationUpdateInterval, (_) {
      if (_disposed) return;
      unawaited(_updateMyLocation());
    });
    unawaited(_updateMyLocation());
  }

  void _stopLocationUpdates() {
    _locationTimer?.cancel();
    _locationTimer = null;
  }

  // ── 工具 ────────────────────────────────────────────────────────────

  void _setStatus(String message, String type) {
    if (_disposed) return;
    if (_status == message && _statusType == type) return;
    if (!mounted) {
      _status = message;
      _statusType = type;
      return;
    }
    setState(() {
      _status = message;
      _statusType = type;
    });
  }

  String _nameOf(String username) {
    if (username.isEmpty) return '对方';
    for (final friend in _friends) {
      if (friend.username == username) return friend.displayName;
    }
    return username;
  }

  String? _usernameFromToken() {
    try {
      final token = SessionService.instance.accessToken;
      if (token == null || token.isEmpty) return null;
      final parts = token.split('.');
      if (parts.length != 3) return null;
      final payload = jsonDecode(
        utf8.decode(base64Url.decode(base64Url.normalize(parts[1]))),
      );
      if (payload is Map) {
        final sub = payload['sub']?.toString();
        if (sub != null && sub.isNotEmpty) return sub;
      }
    } catch (_) {
      // token 解析失败时回退本地账户号
    }
    return null;
  }

  void _closeQuietly(WebSocket? socket) {
    if (socket == null) return;
    try {
      socket.close(1000);
    } catch (_) {
      // 已在关闭中，忽略
    }
  }

  Color _colorFor(String username) {
    const palette = <Color>[
      Color(0xFF4285F4),
      Color(0xFF34A853),
      Color(0xFFFBBC05),
      Color(0xFFEA4335),
      Color(0xFF673AB7),
      Color(0xFFFF5722),
      Color(0xFF009688),
      Color(0xFF795548),
    ];
    var hash = 0;
    for (final unit in username.codeUnits) {
      hash = (hash + unit) & 0x7fffffff;
    }
    return palette[hash % palette.length];
  }

  String _timeLabel(DateTime time) {
    final hour = time.hour.toString().padLeft(2, '0');
    final minute = time.minute.toString().padLeft(2, '0');
    final second = time.second.toString().padLeft(2, '0');
    return '$hour:$minute:$second';
  }

  // ── 构建 ────────────────────────────────────────────────────────────

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: const Color(0xFFF4F6FA),
      appBar: AppBar(title: const Text('位置共享')),
      body: Column(
        children: [
          _statusBar(),
          _locationPanel(),
          _searchBar(),
          Expanded(child: _friendList()),
        ],
      ),
    );
  }

  Widget _statusBar() {
    final Color background;
    final Color foreground;
    final IconData icon;
    switch (_statusType) {
      case 'success':
        background = const Color(0xFFE6F4EA);
        foreground = const Color(0xFF137333);
        icon = Icons.check_circle_outline;
        break;
      case 'error':
        background = const Color(0xFFFCE8E6);
        foreground = const Color(0xFFD93025);
        icon = Icons.error_outline;
        break;
      default:
        background = const Color(0xFFEDF1F7);
        foreground = const Color(0xFF5F6368);
        icon = Icons.info_outline;
    }
    return Container(
      width: double.infinity,
      color: background,
      padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 8),
      child: Row(
        children: [
          Icon(icon, size: 15, color: foreground),
          const SizedBox(width: 6),
          Expanded(
            child: Text(
              _status,
              maxLines: 2,
              overflow: TextOverflow.ellipsis,
              style: TextStyle(fontSize: 12, height: 1.35, color: foreground),
            ),
          ),
        ],
      ),
    );
  }

  Widget _locationPanel() {
    final useNativeMap = Platform.isAndroid && !_mapFailed;
    return Container(
      height: 230,
      margin: const EdgeInsets.fromLTRB(14, 10, 14, 0),
      decoration: BoxDecoration(
        gradient: const LinearGradient(
          colors: [Color(0xFFEFF5FF), Color(0xFFF8FBFF)],
        ),
        borderRadius: BorderRadius.circular(16),
        border: Border.all(color: const Color(0xFFE1EAFA)),
      ),
      clipBehavior: Clip.antiAlias,
      child: useNativeMap ? _nativeMap() : _schematicMap(),
    );
  }

  Widget _nativeMap() {
    return Stack(
      children: [
        Positioned.fill(
          child: BaiduMapView(
            controller: _mapController,
            markers: _buildMapMarkers(),
            onReady: () {
              if (!mounted) return;
              setState(() => _mapReady = true);
            },
            onMarkerTap: _onMapMarkerTap,
            onError: (message) {
              if (!mounted) return;
              // 地图加载失败时回退到位置示意，不阻断共享功能。
              setState(() {
                _mapReady = false;
                _mapFailed = true;
              });
              _setStatus(message, 'error');
            },
          ),
        ),
        if (!_mapReady)
          const Positioned.fill(
            child: ColoredBox(
              color: Color(0xCCEFF5FF),
              child: Center(
                child: SizedBox(
                  width: 18,
                  height: 18,
                  child: CircularProgressIndicator(strokeWidth: 2),
                ),
              ),
            ),
          ),
      ],
    );
  }

  void _onMapMarkerTap(String username) {
    if (username == '__self__') {
      _showMyLocationInfo();
      return;
    }
    final location = _locations[username];
    if (location == null) return;
    unawaited(_mapController.center(location.latitude, location.longitude));
    _showFriendLocationInfo(location);
  }

  List<BaiduMapMarker> _buildMapMarkers() {
    final markers = <BaiduMapMarker>[];
    final lat = _myLatitude;
    final lng = _myLongitude;
    if (lat != null && lng != null) {
      markers.add(
        BaiduMapMarker(
          username: '__self__',
          name: '我的位置',
          shortName: '我',
          latitude: lat,
          longitude: lng,
          color: '#2F6BFF',
          isSelf: true,
        ),
      );
    }
    for (final item in _locations.values) {
      final name = _nameOf(item.username);
      markers.add(
        BaiduMapMarker(
          username: item.username,
          name: name,
          shortName: _initialOf(name),
          latitude: item.latitude,
          longitude: item.longitude,
          color: _hexColorFor(item.username),
        ),
      );
    }
    return markers;
  }

  String _hexColorFor(String username) {
    const palette = <String>[
      '#4285F4',
      '#34A853',
      '#FBBC05',
      '#EA4335',
      '#673AB7',
      '#FF5722',
      '#009688',
      '#795548',
    ];
    var hash = 0;
    for (final unit in username.codeUnits) {
      hash = (hash + unit) & 0x7fffffff;
    }
    return palette[hash % palette.length];
  }

  Widget _schematicMap() {
    final myLat = _myLatitude;
    final myLng = _myLongitude;
    if (myLat == null || myLng == null) {
      return Center(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            const SizedBox(
              width: 18,
              height: 18,
              child: CircularProgressIndicator(strokeWidth: 2),
            ),
            const SizedBox(height: 8),
            Text(
              _connected ? '正在获取位置…' : '正在连接位置共享服务…',
              style: const TextStyle(fontSize: 12, color: Color(0xFF8B98B0)),
            ),
          ],
        ),
      );
    }
    return LayoutBuilder(
      builder: (context, constraints) {
        final width = constraints.maxWidth;
        final height = constraints.maxHeight;
        final locatedFriends = _locations.values.toList();
        var span = 0.0015;
        for (final item in locatedFriends) {
          span = max(
            span,
            max((item.latitude - myLat).abs(), (item.longitude - myLng).abs()),
          );
        }
        final scale = min(
          (width - 84) / (span * 2),
          (height - 86) / (span * 2),
        );
        Offset pointOf(double lat, double lng) => Offset(
          width / 2 + (lng - myLng) * scale,
          height / 2 - (lat - myLat) * scale,
        );

        return Stack(
          children: [
            const Positioned.fill(
              child: CustomPaint(painter: _LocationGridPainter()),
            ),
            Positioned(
              left: width / 2 - 28,
              top: height / 2 - 17,
              child: _mapMarker(
                name: '我的位置',
                shortName: '我',
                color: const Color(0xFF2F6BFF),
                onTap: _myLatitude == null ? null : () => _showMyLocationInfo(),
              ),
            ),
            for (final item in locatedFriends)
              Positioned(
                left: pointOf(item.latitude, item.longitude).dx - 28,
                top: pointOf(item.latitude, item.longitude).dy - 17,
                child: _mapMarker(
                  name: _nameOf(item.username),
                  shortName: _initialOf(_nameOf(item.username)),
                  color: _colorFor(item.username),
                  onTap: () => _showFriendLocationInfo(item),
                ),
              ),
            Positioned(
              left: 12,
              top: 10,
              child: Text(
                _locations.isEmpty
                    ? '共享中的好友位置会显示在这里'
                    : '${_locations.length} 位好友正在共享位置',
                style: const TextStyle(
                  fontSize: 10.5,
                  color: Color(0xFF8B98B0),
                ),
              ),
            ),
            const Positioned(
              right: 12,
              bottom: 8,
              child: Text(
                '位置示意',
                style: TextStyle(fontSize: 10, color: Color(0xFFB0BACD)),
              ),
            ),
          ],
        );
      },
    );
  }

  Widget _mapMarker({
    required String name,
    required String shortName,
    required Color color,
    VoidCallback? onTap,
  }) {
    return GestureDetector(
      onTap: onTap,
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Container(
            width: 34,
            height: 34,
            alignment: Alignment.center,
            decoration: BoxDecoration(
              color: color,
              shape: BoxShape.circle,
              border: Border.all(color: Colors.white, width: 2),
              boxShadow: const [
                BoxShadow(
                  color: Color(0x1A1E3A5F),
                  blurRadius: 5,
                  offset: Offset(0, 1),
                ),
              ],
            ),
            child: Text(
              shortName,
              style: const TextStyle(
                fontSize: 13,
                fontWeight: FontWeight.w700,
                color: Colors.white,
              ),
            ),
          ),
          const SizedBox(height: 2),
          SizedBox(
            width: 56,
            child: Text(
              name,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              textAlign: TextAlign.center,
              style: const TextStyle(fontSize: 9, color: Color(0xFF5F6368)),
            ),
          ),
        ],
      ),
    );
  }

  String _initialOf(String name) {
    final trimmed = name.trim();
    if (trimmed.isEmpty) return '?';
    return trimmed.substring(0, 1).toUpperCase();
  }

  void _showMyLocationInfo() {
    final lat = _myLatitude;
    final lng = _myLongitude;
    if (lat == null || lng == null) return;
    _showLocationInfo(
      title: '我的位置',
      address: _myAddress,
      latitude: lat,
      longitude: lng,
      updatedAt: _myUpdatedAt ?? DateTime.now(),
    );
  }

  void _showFriendLocationInfo(_FriendLocation location) {
    _showLocationInfo(
      title: _nameOf(location.username),
      address: location.address,
      latitude: location.latitude,
      longitude: location.longitude,
      updatedAt: location.updatedAt,
    );
  }

  void _showLocationInfo({
    required String title,
    required String address,
    required double latitude,
    required double longitude,
    required DateTime updatedAt,
  }) {
    showModalBottomSheet<void>(
      context: context,
      backgroundColor: Colors.white,
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(16)),
      ),
      builder: (ctx) => Padding(
        padding: const EdgeInsets.fromLTRB(20, 16, 20, 24),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Expanded(
                  child: Text(
                    title,
                    style: const TextStyle(
                      fontSize: 16,
                      fontWeight: FontWeight.w600,
                      color: AppTheme.textPrimary,
                    ),
                  ),
                ),
                IconButton(
                  onPressed: () => Navigator.of(ctx).pop(),
                  icon: const Icon(
                    Icons.close,
                    size: 18,
                    color: AppTheme.textSecondary,
                  ),
                  visualDensity: VisualDensity.compact,
                ),
              ],
            ),
            const SizedBox(height: 6),
            _infoRow(Icons.place_outlined, address.isEmpty ? '未知位置' : address),
            const SizedBox(height: 8),
            _infoRow(
              Icons.my_location,
              '坐标：${latitude.toStringAsFixed(6)}, ${longitude.toStringAsFixed(6)}',
            ),
            const SizedBox(height: 8),
            _infoRow(Icons.schedule, '更新时间：${_timeLabel(updatedAt)}'),
          ],
        ),
      ),
    );
  }

  Widget _infoRow(IconData icon, String text) {
    return Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Icon(icon, size: 15, color: AppTheme.textSecondary),
        const SizedBox(width: 8),
        Expanded(
          child: Text(
            text,
            style: const TextStyle(
              fontSize: 12.5,
              height: 1.5,
              color: AppTheme.textSecondary,
            ),
          ),
        ),
      ],
    );
  }

  Widget _searchBar() {
    return Padding(
      padding: const EdgeInsets.fromLTRB(14, 10, 14, 6),
      child: SizedBox(
        height: 38,
        child: TextField(
          controller: _search,
          onChanged: _onSearchChanged,
          style: const TextStyle(fontSize: 13),
          decoration: InputDecoration(
            hintText: '搜索好友（昵称 / 账户号）',
            hintStyle: const TextStyle(
              fontSize: 12.5,
              color: Color(0xFFA6B2C6),
            ),
            prefixIcon: const Icon(
              Icons.search,
              size: 18,
              color: Color(0xFFA6B2C6),
            ),
            suffixIcon: ValueListenableBuilder<TextEditingValue>(
              valueListenable: _search,
              builder: (context, value, _) {
                if (value.text.isEmpty) return const SizedBox.shrink();
                return GestureDetector(
                  onTap: () {
                    _search.clear();
                    _onSearchChanged('');
                  },
                  child: const Padding(
                    padding: EdgeInsets.all(10),
                    child: Icon(
                      Icons.close,
                      size: 15,
                      color: Color(0xFFA6B2C6),
                    ),
                  ),
                );
              },
            ),
            isDense: true,
            filled: true,
            fillColor: Colors.white,
            contentPadding: const EdgeInsets.symmetric(vertical: 8),
            border: OutlineInputBorder(
              borderRadius: BorderRadius.circular(10),
              borderSide: const BorderSide(color: Color(0xFFE9EDF3)),
            ),
            enabledBorder: OutlineInputBorder(
              borderRadius: BorderRadius.circular(10),
              borderSide: const BorderSide(color: Color(0xFFE9EDF3)),
            ),
            focusedBorder: OutlineInputBorder(
              borderRadius: BorderRadius.circular(10),
              borderSide: const BorderSide(color: Color(0xFFE9EDF3)),
            ),
          ),
        ),
      ),
    );
  }

  Widget _friendList() {
    if (_loading) {
      return const Center(
        child: SizedBox(
          width: 20,
          height: 20,
          child: CircularProgressIndicator(strokeWidth: 2),
        ),
      );
    }
    return RefreshIndicator(
      onRefresh: () => _loadFriends(reset: true),
      child: ListView.separated(
        controller: _scroll,
        physics: const AlwaysScrollableScrollPhysics(),
        padding: const EdgeInsets.fromLTRB(14, 4, 14, 24),
        itemCount: _friends.isEmpty ? 1 : _friends.length + 1,
        separatorBuilder: (_, _) => const SizedBox(height: 8),
        itemBuilder: (context, index) {
          if (_friends.isEmpty) return _emptyOrError();
          if (index == _friends.length) return _listFooter();
          return _friendTile(_friends[index]);
        },
      ),
    );
  }

  Widget _emptyOrError() {
    if (_listError != null) {
      return SizedBox(
        height: 200,
        child: Center(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              const Icon(
                Icons.cloud_off_outlined,
                size: 30,
                color: Color(0xFFB0BACD),
              ),
              const SizedBox(height: 10),
              Text(
                _listError!,
                textAlign: TextAlign.center,
                style: const TextStyle(
                  fontSize: 12.5,
                  color: Color(0xFF8B98B0),
                ),
              ),
              const SizedBox(height: 12),
              TextButton(
                onPressed: () => _loadFriends(reset: true),
                child: const Text('重新加载'),
              ),
            ],
          ),
        ),
      );
    }
    return SizedBox(
      height: 200,
      child: Center(
        child: Text(
          _keyword.isEmpty ? '暂无好友，添加好友开始位置共享' : '未找到匹配的好友',
          style: const TextStyle(fontSize: 12.5, color: Color(0xFF9AA6BC)),
        ),
      ),
    );
  }

  Widget _listFooter() {
    if (_loadingMore) {
      return const Padding(
        padding: EdgeInsets.symmetric(vertical: 14),
        child: Center(
          child: SizedBox(
            width: 16,
            height: 16,
            child: CircularProgressIndicator(strokeWidth: 2),
          ),
        ),
      );
    }
    if (!_hasMore) {
      return const Padding(
        padding: EdgeInsets.symmetric(vertical: 14),
        child: Center(
          child: Text(
            '没有更多了',
            style: TextStyle(fontSize: 11, color: Color(0xFFB0BACD)),
          ),
        ),
      );
    }
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 14),
      child: Center(
        child: Text(
          '上滑加载更多',
          style: const TextStyle(fontSize: 11, color: Color(0xFFB0BACD)),
        ),
      ),
    );
  }

  Widget _friendTile(ContactUser friend) {
    final sharing = _currentShareWith == friend.username;
    final location = _locations[friend.username];
    return GestureDetector(
      onTap: location == null
          ? null
          : () {
              unawaited(
                _mapController.center(location.latitude, location.longitude),
              );
              _showFriendLocationInfo(location);
            },
      child: Container(
        decoration: BoxDecoration(
          color: Colors.white,
          borderRadius: BorderRadius.circular(14),
          border: Border.all(
            color: sharing ? const Color(0xFF34A853) : const Color(0xFFE9EDF3),
            width: sharing ? 1.2 : 1,
          ),
        ),
        padding: const EdgeInsets.fromLTRB(12, 11, 12, 11),
        child: Row(
          children: [
            EimAvatar(
              name: friend.displayName,
              avatar: friend.avatar,
              size: 42,
              online: friend.online,
            ),
            const SizedBox(width: 11),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    children: [
                      Flexible(
                        child: Text(
                          friend.displayName,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: const TextStyle(
                            fontSize: 14.5,
                            fontWeight: FontWeight.w600,
                            color: AppTheme.textPrimary,
                          ),
                        ),
                      ),
                      if (sharing) ...[
                        const SizedBox(width: 6),
                        Container(
                          padding: const EdgeInsets.symmetric(
                            horizontal: 6,
                            vertical: 1,
                          ),
                          decoration: BoxDecoration(
                            color: const Color(0xFFE6F4EA),
                            borderRadius: BorderRadius.circular(4),
                          ),
                          child: const Text(
                            '共享中',
                            style: TextStyle(
                              fontSize: 10,
                              fontWeight: FontWeight.w600,
                              color: Color(0xFF137333),
                            ),
                          ),
                        ),
                      ],
                    ],
                  ),
                  const SizedBox(height: 2),
                  Row(
                    children: [
                      Container(
                        width: 6,
                        height: 6,
                        decoration: BoxDecoration(
                          color: friend.online
                              ? const Color(0xFF34A853)
                              : const Color(0xFFC4C4C4),
                          shape: BoxShape.circle,
                        ),
                      ),
                      const SizedBox(width: 5),
                      Text(
                        friend.online ? '在线' : '离线',
                        style: const TextStyle(
                          fontSize: 11,
                          color: Color(0xFF8B98B0),
                        ),
                      ),
                      if (location != null) ...[
                        const SizedBox(width: 10),
                        const Icon(
                          Icons.place_outlined,
                          size: 12,
                          color: Color(0xFFB0BACD),
                        ),
                        const SizedBox(width: 2),
                        Expanded(
                          child: Text(
                            location.address.isEmpty
                                ? '未知位置'
                                : location.address,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: const TextStyle(
                              fontSize: 11,
                              color: Color(0xFF8B98B0),
                            ),
                          ),
                        ),
                      ],
                    ],
                  ),
                ],
              ),
            ),
            const SizedBox(width: 8),
            GestureDetector(
              onTap: () => sharing
                  ? _endShare(friend.username)
                  : _requestShare(friend.username),
              child: Container(
                padding: const EdgeInsets.symmetric(
                  horizontal: 12,
                  vertical: 7,
                ),
                decoration: BoxDecoration(
                  color: sharing
                      ? const Color(0xFFFCE8E6)
                      : const Color(0xFFEFF4FF),
                  borderRadius: BorderRadius.circular(8),
                ),
                child: Text(
                  sharing ? '结束共享' : '共享位置',
                  style: TextStyle(
                    fontSize: 12,
                    fontWeight: FontWeight.w600,
                    color: sharing ? const Color(0xFFD93025) : AppTheme.primary,
                  ),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

/// 位置示意的网格背景。
class _LocationGridPainter extends CustomPainter {
  const _LocationGridPainter();

  @override
  void paint(Canvas canvas, Size size) {
    final linePaint = Paint()
      ..color = const Color(0xFFE3EBFA)
      ..strokeWidth = 1;
    const gap = 32.0;
    for (var x = gap; x < size.width; x += gap) {
      canvas.drawLine(Offset(x, 0), Offset(x, size.height), linePaint);
    }
    for (var y = gap; y < size.height; y += gap) {
      canvas.drawLine(Offset(0, y), Offset(size.width, y), linePaint);
    }
    final center = Offset(size.width / 2, size.height / 2);
    canvas.drawCircle(center, 26, Paint()..color = const Color(0x112F6BFF));
    canvas.drawCircle(
      center,
      26,
      Paint()
        ..color = const Color(0x332F6BFF)
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1,
    );
  }

  @override
  bool shouldRepaint(covariant _LocationGridPainter oldDelegate) => false;
}
