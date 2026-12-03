import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:flutter_webrtc/flutter_webrtc.dart';
import 'package:get/get.dart' hide navigator;
import 'package:permission_handler/permission_handler.dart';
import 'package:tencent_trtc_cloud/trtc_cloud.dart';
import 'package:tencent_trtc_cloud/trtc_cloud_def.dart';
import 'package:tencent_trtc_cloud/trtc_cloud_listener.dart';

import '../../config/api_config.dart';
import 'api_client.dart';
import 'contacts_service.dart';
import 'dnd_service.dart';
import 'public_ip_service.dart';
import 'session_service.dart';

/// 通话阶段 —— 与 Web 端 useVoiceCall.js 的 CallPhase 逐字对齐：
/// idle → outgoing/incoming → connecting → active → ending → idle
enum CallPhase { idle, outgoing, incoming, connecting, active, ending }

extension CallPhaseX on CallPhase {
  String get value => name;
  bool get locked => this != CallPhase.idle;
  bool get inCall => this == CallPhase.active || this == CallPhase.connecting;
}

/// RTC 媒体面：与后端 RtcProperties 的 native | trtc 对齐。
enum RtcMode { native, trtc }

extension RtcModeX on RtcMode {
  String get value => name;
  static RtcMode from(String? value) =>
      value == 'trtc' ? RtcMode.trtc : RtcMode.native;
}

/// 服务端 /api/rtc/config?scene=call 的下发内容（TRTC 模式用）。
///
/// 注意：userSig 与 userId、roomId 都由后端按 roomKey(=callId) 签发，
/// 每通电话都要重新拉取，不能复用上一次的配置。
class CallRtcConfig {
  const CallRtcConfig({
    required this.mode,
    this.sdkAppId = 0,
    this.userId = '',
    this.userSig = '',
    this.roomId = 0,
    this.trtcScene = '',
    this.role = '',
    this.iceServers = const [],
  });

  final RtcMode mode;
  final int sdkAppId;
  final String userId;
  final String userSig;
  final int roomId;
  final String trtcScene;
  final String role;
  final List<Map<String, dynamic>> iceServers;
}

/// 语音通话中枢：一条账号级 WS 走全部信令，媒体面支持 native(WebRTC P2P) 与 trtc。
///
/// 严格对标后端 VoiceChatHandler + Web useVoiceCall.js：
/// - 所有上行帧带 callId（keepalive 除外）；
/// - 下行帧统一信封 {type, from, fromNickname, callId?, data?}；
/// - 迟到信令按 callId 丢弃；通话中 phase != idle 时 UI 全屏锁定。
class VoiceCallService extends GetxService {
  VoiceCallService._();

  static final VoiceCallService instance = VoiceCallService._();

  static const int callTimeoutMs = 40000;
  static const int connectTimeoutMs = 20000;
  static const int heartbeatMs = 20000;
  static const int heartbeatTimeoutMs = 50000;
  static const int endLingerMs = 1400;
  static const int closeSuperseded = 4001;

  /// 临时排障开关：打开发全部 ICE 候选日志（收集/上行/下行/addCandidate/连接状态）。
  /// 定位完 native 通话问题后改回 false 并移除相关日志。
  static const bool debugIce = true;

  static void _iceLog(String tag, String message) {
    if (debugIce) {
      // ignore: avoid_print
      print('[ICE][$tag] $message');
    }
  }

  final ApiClient _api = ApiClient();
  final DndService _dnd = DndService.instance;
  final ContactsService _contacts = ContactsService();

  final _phase = CallPhase.idle.obs;
  final _peer = ''.obs;
  final _peerNickname = ''.obs;
  final _peerAvatar = ''.obs;
  final _statusText = ''.obs;
  final _timerText = '00:00'.obs;
  final _micMuted = false.obs;
  final _wsConnected = false.obs;
  final _flash = ''.obs;
  final _mode = RtcMode.native.obs;

  CallPhase get phase => _phase.value;
  Rx<CallPhase> get phaseRx => _phase;
  String get peer => _peer.value;
  String get peerNickname => _peerNickname.value;
  String get peerAvatar => _peerAvatar.value;
  String get statusText => _statusText.value;
  String get timerText => _timerText.value;
  bool get micMuted => _micMuted.value;
  bool get wsConnected => _wsConnected.value;
  String get flash => _flash.value;
  RtcMode get mode => _mode.value;
  bool get locked => _phase.value.locked;
  bool get ringing =>
      _phase.value == CallPhase.incoming || _phase.value == CallPhase.outgoing;
  bool get showBars =>
      _phase.value == CallPhase.connecting || _phase.value == CallPhase.active;

  WebSocket? _socket;
  Timer? _reconnectTimer;
  Timer? _heartbeatTimer;
  Timer? _deadline;
  Timer? _clock;
  Timer? _flashTimer;
  Timer? _endLinger;
  int _attempts = 0;
  int _epoch = 0;
  DateTime? _lastInbound;
  bool _stopped = false;

  String _currentCallId = '';
  String _incomingCaller = '';
  Map<String, dynamic>? _pendingOffer;
  final List<Map<String, dynamic>> _pendingIce = [];

  // WebRTC native
  RTCPeerConnection? _pc;
  MediaStream? _localStream;
  final RTCVideoRenderer _remoteRenderer = RTCVideoRenderer();

  // TRTC
  TRTCCloud? _trtc;
  int _trtcEpoch = 0;
  ListenerValue? _trtcListener;

  // 通话开始时间（真正接通才开始计时，与 Web 一致：不含振铃）
  DateTime? _activeSince;

  // ── 生命周期 ──

  Future<void> start() async {
    _stopped = false;
    _attempts = 0;
    try {
      await _remoteRenderer.initialize();
    } catch (_) {}
    _dnd.load();
    await _resolveRtcMode();
    if (!_dnd.enabled) await connect();
  }

  /// 回前台 / 重登后补建信令连接：断了立即连，不等退避计时器。
  /// 与 ChatHub.ensureAlive 对齐 —— 后台挂起后语音 WS 早就死了，
  /// 不补的话对方拨打会直接「对方不在线」。
  void ensureAlive() {
    if (_stopped || _dnd.enabled) return;
    final socket = _socket;
    final alive = socket != null &&
        (socket.readyState == WebSocket.open ||
            socket.readyState == WebSocket.connecting);
    if (alive) return;
    _reconnectTimer?.cancel();
    _reconnectTimer = null;
    _attempts = 0;
    unawaited(connect());
  }

  Future<void> stop() async {
    _stopped = true;
    if (phase != CallPhase.idle) await hangUp();
    _disconnectSocket();
    _reconnectTimer?.cancel();
    _reconnectTimer = null;
    await _releaseMedia();
  }

  /// DND 切换时由 MainPage/消息页调用：开→断 WS，关→重连。
  Future<void> onDndChanged(bool enabled) async {
    if (enabled) {
      if (phase != CallPhase.idle) await hangUp();
      _disconnectSocket();
    } else {
      await connect();
    }
  }

  /// 拉取 RTC 配置。roomKey 传本次通话的 callId —— userSig/roomId/userId
  /// 都是后端按 roomKey 签发的，换 roomKey 就换签发内容。
  Future<CallRtcConfig?> _fetchRtcConfig(String roomKey) async {
    final result = await _api.get<dynamic>(
      '/api/rtc/config',
      query: {'scene': 'call', 'roomKey': roomKey, 'role': 'anchor'},
    );
    if (!result.isOk || result.data is! Map) return null;
    final map = Map<String, dynamic>.from(result.data as Map);
    return CallRtcConfig(
      mode: RtcModeX.from(map['mode']?.toString()),
      sdkAppId: (map['sdkAppId'] as num?)?.toInt() ?? 0,
      userId: (map['userId'] ?? '').toString(),
      userSig: (map['userSig'] ?? '').toString(),
      roomId: (map['roomId'] as num?)?.toInt() ?? 0,
      trtcScene: (map['trtcScene'] ?? '').toString(),
      role: (map['role'] ?? '').toString(),
      iceServers: (map['iceServers'] as List?)
              ?.whereType<Map>()
              .map((e) => Map<String, dynamic>.from(e))
              .toList() ??
          const [],
    );
  }

  /// 只探测媒体模式（native/trtc），探测用的 probe 配置不会用于进房。
  Future<void> _resolveRtcMode() async {
    try {
      final cfg = await _fetchRtcConfig('probe');
      if (cfg != null) {
        _mode.value = cfg.mode;
      }
    } catch (_) {
      // 拿不到配置按 native（与后端默认一致）
      _mode.value = RtcMode.native;
    }
  }

  // ── WebSocket 信令 ──

  Future<void> connect() async {
    if (_dnd.enabled) return;
    final socket = _socket;
    if (socket != null &&
        (socket.readyState == WebSocket.open ||
            socket.readyState == WebSocket.connecting)) {
      return;
    }
    if (_stopped || !SessionService.instance.isLoggedIn) return;

    if (TokenRefresher.needsProactiveRefresh()) {
      await TokenRefresher.run();
    }
    final base = Uri.parse(ApiConfig.baseUrl);
    final scheme = base.scheme == 'http' ? 'ws' : 'wss';
    final port = base.hasPort && base.port != 0 ? base.port : 8443;
    final params = <String, String>{
      'token': SessionService.instance.accessToken ?? '',
      'did': SessionService.instance.deviceId ?? '',
      if ((PublicIpService.instance.cached ?? '').isNotEmpty)
        'cip': PublicIpService.instance.cached!,
    };
    final query = params.entries
        .map((e) => '${e.key}=${Uri.encodeComponent(e.value)}')
        .join('&');
    final url = '$scheme://${base.host}:$port/wss/voice-chat?$query';

    final epoch = ++_epoch;
    try {
      final ws = await WebSocket.connect(url);
      if (epoch != _epoch || _stopped || _dnd.enabled) {
        await ws.close();
        return;
      }
      _socket = ws;
      _lastInbound = DateTime.now();
      _wsConnected.value = true;
      _attempts = 0;
      ws.listen(
        (data) {
          if (epoch != _epoch) return;
          _lastInbound = DateTime.now();
          _onData(data);
        },
        onDone: () => _onClosed(epoch),
        onError: (_) => _onClosed(epoch),
        cancelOnError: true,
      );
      _startHeartbeat();
    } catch (e) {
      _wsConnected.value = false;
      // 握手被拒时 HTTP 侧完全无感：token 过期或 Redis 会话记录被清
      // （后端重启 / 被顶号）都会走到这里。与 ChatHub._recoverAfterConnectFailure
      // 对齐 —— 强制续期一次自救：
      //  成功 → storeTokens 已重建会话记录，立刻重连；
      //  明确拒绝 → refreshToken 也死了（被顶号/登出），走全局会话过期流程；
      //  网络不通 → 按普通退避重连。
      final outcome = await TokenRefresher.run();
      if (epoch != _epoch || _stopped || _dnd.enabled) return;
      switch (outcome) {
        case RefreshOutcome.ok:
          _attempts = 0;
          _scheduleReconnect();
          break;
        case RefreshOutcome.noCredential:
          _stopped = true;
          ApiClient.notifySessionExpired('登录状态已过期，请重新登录');
          break;
        case RefreshOutcome.unavailable:
          _scheduleReconnect();
          break;
      }
    }
  }

  void _onClosed(int epoch) {
    if (epoch != _epoch) return;
    _socket = null;
    _wsConnected.value = false;
    _heartbeatTimer?.cancel();
    if (_stopped || _dnd.enabled) return;
    // 断连视为对方挂断：后端 afterConnectionClosed 会清 registry 并推 end_call，
    // 这里 socket 已不可用，不必再发 end_call
    if (phase != CallPhase.idle) _finishCall('连接已断开', notifyPeer: false);
    _scheduleReconnect();
  }

  void _disconnectSocket() {
    _epoch++;
    final socket = _socket;
    _socket = null;
    _wsConnected.value = false;
    _heartbeatTimer?.cancel();
    _heartbeatTimer = null;
    try {
      socket?.close();
    } catch (_) {}
  }

  void _scheduleReconnect() {
    if (_reconnectTimer != null || _stopped || _dnd.enabled) return;
    if (_attempts >= 8) return;
    final delay = Duration(
      milliseconds: (2000 * (1 << _attempts)).clamp(2000, 15000),
    );
    _attempts++;
    _reconnectTimer = Timer(delay, () {
      _reconnectTimer = null;
      unawaited(connect());
    });
  }

  void _startHeartbeat() {
    _heartbeatTimer?.cancel();
    _heartbeatTimer = Timer.periodic(
      const Duration(milliseconds: heartbeatMs),
      (_) {
        // 半开检测（全阶段）：服务端每 20s 都会对 keepalive 回 keepalive_ack，
        // 超过 50s 收不到任何下行说明连接已假死（后端重启 / 网络切换）。
        // 之前只在通话中检测，导致空闲状态下长连接假死后用户一直被判离线。
        final last = _lastInbound;
        if (last != null &&
            DateTime.now().difference(last).inMilliseconds >
                heartbeatTimeoutMs) {
          _onClosed(_epoch);
          return;
        }
        _sendSignal({'type': 'keepalive'}, keepCallId: false);
      },
    );
  }

  void _onData(dynamic data) {
    Map<String, dynamic>? frame;
    if (data is String) {
      try {
        frame = Map<String, dynamic>.from(jsonDecode(data) as Map);
      } catch (_) {
        return;
      }
    } else if (data is Map) {
      frame = Map<String, dynamic>.from(data);
    }
    if (frame == null) return;
    final type = frame['type']?.toString() ?? '';
    if (type == 'pong') return;

    // 迟到信令防护：callId 与当前通话不符一律丢弃（call_request 例外）
    final callId = frame['callId']?.toString() ?? '';
    if (callId.isNotEmpty &&
        _currentCallId.isNotEmpty &&
        callId != _currentCallId &&
        type != 'call_request') {
      return;
    }

    final from = frame['from']?.toString() ?? '';
    final dataMap = frame['data'] is Map
        ? Map<String, dynamic>.from(frame['data'] as Map)
        : <String, dynamic>{};

    switch (type) {
      case 'keepalive_ack':
        break;
      case 'call_request':
        _onIncomingCall(from, frame['fromNickname']?.toString() ?? '',
            callId, dataMap);
        break;
      case 'call_ringing':
        if (phase == CallPhase.outgoing && from == _peer.value) {
          _statusText.value = '对方振铃中，等待接听...';
        }
        break;
      case 'call_response':
        _onAnswered(from, dataMap);
        break;
      case 'call_rejected':
        // 对端已主动中止：后端 registry 已随其信令清理，无需再发 end_call
        _finishCall(_rejectText(dataMap['reason']?.toString()), notifyPeer: false);
        break;
      case 'user_busy':
        _finishCall(_busyText(dataMap['reason']?.toString()), notifyPeer: false);
        break;
      case 'user_offline':
        _finishCall('对方不在线，无法接通', notifyPeer: false);
        break;
      case 'user_dnd':
        _finishCall('对方已开启勿扰模式，无法接通', notifyPeer: false);
        break;
      case 'no_response':
        _finishCall('对方无响应，请稍后再拨', notifyPeer: false);
        break;
      case 'call_timeout':
        if (phase == CallPhase.incoming) {
          _finishCall('来电已超时', notifyPeer: false);
        }
        break;
      case 'ice_candidate':
        unawaited(_onRemoteIce(dataMap));
        break;
      case 'end_call':
        _finishCall('对方已挂断', notifyPeer: false);
        break;
      default:
        break;
    }
  }

  bool _sendSignal(Map<String, dynamic> payload,
      {bool keepCallId = true, String? callIdOverride}) {
    final message = Map<String, dynamic>.from(payload);
    if (keepCallId) {
      final cid = callIdOverride ?? _currentCallId;
      if (cid.isNotEmpty) message['callId'] = cid;
    }
    final socket = _socket;
    if (socket == null || socket.readyState != WebSocket.open) {
      unawaited(connect());
      return false;
    }
    try {
      socket.add(jsonEncode(message));
      return true;
    } catch (_) {
      return false;
    }
  }

  String _busyText(String? reason) => switch (reason) {
        'calling' => '对方正在呼叫别人',
        'ringing' => '对方有来电待接听',
        _ => '对方正在通话中',
      };

  String _rejectText(String? reason) => switch (reason) {
        'dnd' => '对方已开启勿扰模式，无法接通',
        'busy' => '对方正在通话中',
        'no_mic' => '对方麦克风不可用',
        'timeout' => '对方未接听',
        _ => '对方已拒绝通话',
      };

  void _flashMessage(String text) {
    _flash.value = text;
    _flashTimer?.cancel();
    _flashTimer = Timer(const Duration(seconds: 3), () => _flash.value = '');
  }

  // ── 拨打 ──

  Future<void> makeCall(String username, {String? nickname}) async {
    if (username.isEmpty || username == SessionService.instance.currentUsername) {
      _flashMessage('不能呼叫自己');
      return;
    }
    if (phase != CallPhase.idle) {
      _flashMessage('请先结束当前通话');
      return;
    }
    if (_dnd.enabled) {
      _flashMessage('你已开启勿扰模式，请先关闭');
      return;
    }
    await _resolveRtcMode();
    if (!_wsConnected.value) await connect();

    _currentCallId = _generateCallId();
    _setPeer(username, nickname ?? '');
    _incomingCaller = '';
    _phase.value = CallPhase.outgoing;
    _statusText.value = '正在呼叫...';
    _micMuted.value = false;
    _startClock();
    _armDeadline(callTimeoutMs, () {
      if (phase == CallPhase.outgoing) {
        _sendSignal({'type': 'end_call', 'target': _peer.value});
        _finishCall('对方无响应，已自动挂断', notifyPeer: false);
      }
    });

    Map<String, dynamic> offer;
    if (_mode.value == RtcMode.trtc) {
      offer = {'media': 'trtc'};
    } else {
      try {
        offer = await _createOffer();
      } catch (e) {
        _finishCall('麦克风不可用：$e');
        return;
      }
    }
    _sendSignal({
      'type': 'call_request',
      'target': username,
      'offer': offer,
    });
    // 取对方头像（UI 层可订阅 peer 变化自行拉，这里只保证昵称有值）
  }

  String _generateCallId() {
    final ms = DateTime.now().microsecondsSinceEpoch.toRadixString(36);
    final rand = DateTime.now().microsecond.toRadixString(36).padLeft(4, '0');
    return 'c-$ms-$rand';
  }

  /// 统一设置对方资料：昵称立即生效，头像异步补（好友映射一次命中，非好友再查资料）。
  void _setPeer(String username, String nickname) {
    _peer.value = username;
    _peerNickname.value = nickname.isEmpty ? username : nickname;
    _peerAvatar.value = '';
    unawaited(
      _contacts.avatarOf(username).then<String>((path) => path).then<String>(
        (path) {
          if (path.isNotEmpty && _peer.value == username) {
            _peerAvatar.value = path;
          }
          return path;
        },
      ).catchError((Object _) => ''),
    );
  }

  // ── 来电 ──

  void _onIncomingCall(String from, String nickname, String callId,
      Map<String, dynamic> offer) {
    // DND 本地兜底：与 Web 一致，仍在语音 WS 上时自动拒接
    if (_dnd.enabled) {
      _sendSignal(
        {
          'type': 'call_response',
          'target': from,
          'accepted': false,
          'reason': 'dnd',
        },
        callIdOverride: callId,
      );
      return;
    }
    // 忙线：正在通话（含拨号/来电）时拒接第三方，必须用对方的 callId
    if (phase != CallPhase.idle) {
      _sendSignal(
        {
          'type': 'call_response',
          'target': from,
          'accepted': false,
          'reason': 'busy',
        },
        callIdOverride: callId,
      );
      return;
    }
    if (_mode.value == RtcMode.native && (offer['sdp']?.toString() ?? '').isEmpty) {
      _sendSignal(
        {
          'type': 'call_response',
          'target': from,
          'accepted': false,
          'reason': 'error',
        },
        callIdOverride: callId,
      );
      return;
    }

    _currentCallId = callId;
    _setPeer(from, nickname);
    _incomingCaller = from;
    _pendingOffer = offer;
    _phase.value = CallPhase.incoming;
    _statusText.value = '邀请你语音通话';
    _armDeadline(callTimeoutMs, () {
      if (phase == CallPhase.incoming) {
        _sendSignal({
          'type': 'call_response',
          'target': _incomingCaller,
          'accepted': false,
          'reason': 'timeout',
        });
        _finishCall('来电已超时', notifyPeer: false);
      }
    });
  }

  Future<void> acceptIncomingCall() async {
    if (phase != CallPhase.incoming || _pendingOffer == null) return;
    final from = _incomingCaller;
    final offer = _pendingOffer!;
    _clearDeadline();
    _phase.value = CallPhase.connecting;
    _statusText.value = '正在接通...';
    try {
      Map<String, dynamic> answer;
      if (_mode.value == RtcMode.trtc) {
        await _joinTrtc();
        answer = {'media': 'trtc'};
      } else {
        answer = await _createAnswer(offer);
      }
      _sendSignal({
        'type': 'call_response',
        'target': from,
        'accepted': true,
        'answer': answer,
      });
      _startClock();
      _armConnectTimeout();
    } catch (e) {
      _sendSignal({
        'type': 'call_response',
        'target': from,
        'accepted': false,
        'reason': 'error',
      });
      _finishCall('接听失败，通话已结束', notifyPeer: false);
    }
  }

  Future<void> rejectIncomingCall() async {
    if (phase != CallPhase.incoming) return;
    _sendSignal({
      'type': 'call_response',
      'target': _incomingCaller,
      'accepted': false,
    });
    _finishCall('', notifyPeer: false);
  }

  // ── 对方接听 ──

  void _onAnswered(String from, Map<String, dynamic> data) {
    if (phase != CallPhase.outgoing || from != _peer.value) return;
    // 后端 handleCallResponse 把 answer 本体作为 data 转发（createMessage 第三参），
    // Web 端也是直接 handleCallAnswered(from, message.data)。
    // 这里不能再取 data['answer']，否则拿到空对象、native 模式误判「接听失败」。
    final answer = data;
    if (_mode.value == RtcMode.native && (answer['sdp']?.toString() ?? '').isEmpty) {
      _finishCall('接听失败，请重试');
      return;
    }
    _clearDeadline();
    _phase.value = CallPhase.connecting;
    _statusText.value = '正在接通...';
    () async {
      try {
        if (_mode.value == RtcMode.trtc) {
          await _joinTrtc();
        } else {
          await _setRemoteDescription(answer);
        }
        _startClock();
        _armConnectTimeout();
      } catch (e) {
        _finishCall('语音连接失败');
      }
    }();
  }

  // ── 挂断 ──

  Future<void> hangUp() async {
    if (phase == CallPhase.idle || phase == CallPhase.ending) return;
    if (_peer.value.isNotEmpty) {
      _sendSignal({'type': 'end_call', 'target': _peer.value});
    }
    _finishCall('', notifyPeer: false);
  }

  Future<void> _finishCall(String reason, {bool notifyPeer = true}) async {
    if (phase == CallPhase.idle || phase == CallPhase.ending) return;
    _clearDeadline();
    _clock?.cancel();
    _clock = null;
    _activeSince = null;

    // 异常结束（建连失败/媒体错误等）必须告知对端并让服务端清通话状态，
    // 否则 VoiceCallRegistry 里双方永远"在通话中"，之后谁拨谁被秒拒。
    // hangUp / 拒接 / 振铃超时等已主动发过信令的路径传 notifyPeer=false 防重发。
    if (notifyPeer && _peer.value.isNotEmpty && _currentCallId.isNotEmpty) {
      _sendSignal({'type': 'end_call', 'target': _peer.value});
    }

    await _releaseMedia();
    _pendingOffer = null;
    _pendingIce.clear();
    _micMuted.value = false;
    _currentCallId = '';
    // 注意：这里不清理对方资料 —— ending 界面还要显示「对方已挂断」+ 名字，
    // 提前清空就会显示「未知用户」。资料统一在 _resetToIdle 里清。

    if (reason.isNotEmpty) {
      _phase.value = CallPhase.ending;
      _statusText.value = reason;
      _endLinger?.cancel();
      _endLinger = Timer(const Duration(milliseconds: endLingerMs), _resetToIdle);
    } else {
      _resetToIdle();
    }
  }

  void _resetToIdle() {
    _endLinger?.cancel();
    _endLinger = null;
    _phase.value = CallPhase.idle;
    _statusText.value = '';
    _timerText.value = '00:00';
    _peer.value = '';
    _peerNickname.value = '';
    _peerAvatar.value = '';
    _incomingCaller = '';
  }

  // ── 计时 / 超时 ──

  void _startClock() {
    _clock?.cancel();
    _activeSince = DateTime.now();
    _clock = Timer.periodic(const Duration(seconds: 1), (_) {
      final since = _activeSince;
      if (since == null) return;
      final secs = DateTime.now().difference(since).inSeconds;
      _timerText.value =
          '${(secs ~/ 60).toString().padLeft(2, '0')}:${(secs % 60).toString().padLeft(2, '0')}';
    });
  }

  void _armDeadline(int ms, VoidCallback onTimeout) {
    _deadline?.cancel();
    _deadline = Timer(Duration(milliseconds: ms), onTimeout);
  }

  void _armConnectTimeout() {
    _armDeadline(connectTimeoutMs, () {
      if (phase == CallPhase.connecting) _finishCall('语音连接超时');
    });
  }

  void _clearDeadline() {
    _deadline?.cancel();
    _deadline = null;
  }

  void markActive() {
    if (phase != CallPhase.connecting) return;
    _clearDeadline();
    _phase.value = CallPhase.active;
    _statusText.value = '通话中';
    if (_activeSince == null) _startClock();
  }

  // ── 静音 ──

  Future<void> toggleMicrophone() async {
    final next = !_micMuted.value;
    _micMuted.value = next;
    if (_mode.value == RtcMode.trtc) {
      await _trtc?.muteLocalAudio(next);
    } else {
      final track = _localStream?.getAudioTracks().firstOrNull;
      if (track != null) track.enabled = !next;
    }
  }

  // ── WebRTC native ──

  Future<Map<String, dynamic>> _createOffer() async {
    await _ensureLocalStream();
    _pc = await createPeerConnection({
      'iceServers': [
        {'urls': 'stun:stun.l.google.com:19302'},
        {'urls': 'stun:stun1.l.google.com:19302'},
        {'urls': 'stun:stun2.l.google.com:19302'},
        {'urls': 'stun:stun3.l.google.com:19302'},
        {'urls': 'stun:stun4.l.google.com:19302'},
      ],
      'iceTransportPolicy': 'all',
      'bundlePolicy': 'max-bundle',
      'rtcpMuxPolicy': 'require',
      'sdpSemantics': 'unified-plan',
      'iceCandidatePoolSize': 0,
    });
    _bindPcEvents();
    // Unified Plan 不允许 addStream（原生层直接断言崩溃），必须逐 track addTrack
    for (final track in _localStream!.getTracks()) {
      await _pc!.addTrack(track, _localStream!);
    }
    final constraints = <String, dynamic>{
      'offerToReceiveAudio': true,
      'offerToReceiveVideo': false,
    };
    final description = await _pc!.createOffer(constraints);
    final sanitized = _sanitizeSdp(description);
    await _pc!.setLocalDescription(sanitized);
    return {'type': 'offer', 'sdp': sanitized.sdp};
  }

  Future<Map<String, dynamic>> _createAnswer(Map<String, dynamic> offer) async {
    await _ensureLocalStream();
    _pc = await createPeerConnection({
      'iceServers': [
        {'urls': 'stun:stun.l.google.com:19302'},
        {'urls': 'stun:stun1.l.google.com:19302'},
      ],
      'sdpSemantics': 'unified-plan',
    });
    _bindPcEvents();
    // Unified Plan 不允许 addStream（原生层直接断言崩溃），必须逐 track addTrack
    for (final track in _localStream!.getTracks()) {
      await _pc!.addTrack(track, _localStream!);
    }
    await _pc!.setRemoteDescription(
      RTCSessionDescription(offer['sdp'] as String, 'offer'),
    );
    await _flushPendingIce();
    final description = await _pc!.createAnswer(<String, dynamic>{
      'offerToReceiveAudio': true,
      'offerToReceiveVideo': false,
    });
    final sanitized = _sanitizeSdp(description);
    await _pc!.setLocalDescription(sanitized);
    return {'type': 'answer', 'sdp': sanitized.sdp};
  }

  Future<void> _setRemoteDescription(Map<String, dynamic> answer) async {
    final pc = _pc;
    if (pc == null) return;
    await pc.setRemoteDescription(
      RTCSessionDescription(answer['sdp'] as String, 'answer'),
    );
    await _flushPendingIce();
  }

  /// 运行时申请麦克风权限。已授权直接过；永久拒绝返回 false 由调用方提示。
  Future<bool> _ensureMicPermission() async {
    final status = await Permission.microphone.status;
    if (status.isGranted) return true;
    final result = await Permission.microphone.request();
    return result.isGranted;
  }

  Future<void> _ensureLocalStream() async {
    if (_localStream != null) return;
    // 关键：WebRTC 原生层在 RECORD_AUDIO 未授权时调 getUserMedia 会直接
    // SIGABRT 闪退（libjingle CHECK 失败），必须先拿运行时权限。
    final ok = await _ensureMicPermission();
    if (!ok) throw StateError('未授予麦克风权限');
    _localStream = await navigator.mediaDevices.getUserMedia({
      'audio': {
        'echoCancellation': true,
        'noiseSuppression': true,
        'autoGainControl': false,
        'channelCount': 1,
      },
      'video': false,
    });
  }

  RTCSessionDescription _sanitizeSdp(RTCSessionDescription description) {
    final sdp = (description.sdp ?? '')
        .split('\n')
        .where((line) => !line.startsWith('a=crypto:'))
        .join('\n');
    return RTCSessionDescription(sdp, description.type);
  }

  void _bindPcEvents() {
    final pc = _pc;
    if (pc == null) return;
    pc.onIceCandidate = (candidate) {
      final text = candidate.candidate ?? '';
      if (text.isEmpty) {
        _iceLog('GATHER', 'end-of-candidates');
        return;
      }
      _iceLog('GATHER', 'mid=${candidate.sdpMid} idx=${candidate.sdpMLineIndex} '
          'ufrag=${candidate.usernameFragment} cand=$text');
      _sendSignal({
        'type': 'ice_candidate',
        'target': _peer.value,
        'candidate': {
          'candidate': text,
          'sdpMid': candidate.sdpMid ?? '',
          'sdpMLineIndex': candidate.sdpMLineIndex ?? 0,
          'usernameFragment': candidate.usernameFragment ?? '',
        },
      });
    };
    pc.onTrack = (event) {
      if (event.streams.isNotEmpty) {
        _remoteRenderer.srcObject = event.streams.first;
      }
    };
    pc.onConnectionState = (state) {
      _iceLog('STATE', 'connection=$state');
      if (state == RTCPeerConnectionState.RTCPeerConnectionStateConnected) {
        markActive();
      } else if (state == RTCPeerConnectionState.RTCPeerConnectionStateFailed) {
        _finishCall('语音连接失败');
      } else if (state ==
          RTCPeerConnectionState.RTCPeerConnectionStateDisconnected) {
        _statusText.value = '网络不稳定，正在恢复...';
      }
    };
    // 兜底：部分 Android 版本上 onConnectionState 触发不可靠，
    // ICE 连接状态是更底层、必然回调的信号，两者任一 connected 即算接通
    pc.onIceConnectionState = (state) {
      _iceLog('STATE', 'iceConnection=$state');
      if (state == RTCIceConnectionState.RTCIceConnectionStateConnected ||
          state == RTCIceConnectionState.RTCIceConnectionStateCompleted) {
        markActive();
      }
    };
  }

  Future<void> _onRemoteIce(Map<String, dynamic> data) async {
    if (_mode.value == RtcMode.trtc) return;
    // 后端 handleIceCandidate 把候选本体作为 data 转发（json.get("candidate")），
    // Web 端直接 handleRemoteIce(from, message.data)。
    // 这里不能再取 data['candidate']，否则候选全被丢弃、ICE 永远连不上。
    final candidate = data;
    if (candidate.isEmpty) return;
    _iceLog('RECV', 'cand=${candidate['candidate']} mid=${candidate['sdpMid']} '
        'ufrag=${candidate['usernameFragment']}');
    final pc = _pc;
    final remote = pc == null ? null : await pc.getRemoteDescription();
    if (remote == null) {
      _iceLog('RECV', 'no remote description, queued (pending=${_pendingIce.length + 1})');
      _pendingIce.add(candidate);
      return;
    }
    try {
      await pc!.addCandidate(RTCIceCandidate(
        candidate['candidate']?.toString() ?? '',
        candidate['sdpMid']?.toString() ?? '',
        (candidate['sdpMLineIndex'] as num?)?.toInt() ?? 0,
        usernameFragment: candidate['usernameFragment']?.toString(),
      ));
      _iceLog('RECV', 'addCandidate OK');
    } catch (e) {
      _iceLog('RECV', 'addCandidate FAILED: $e');
    }
  }

  Future<void> _flushPendingIce() async {
    final pc = _pc;
    if (pc == null) return;
    _iceLog('FLUSH', 'pending=${_pendingIce.length}');
    for (final candidate in _pendingIce) {
      try {
        await pc.addCandidate(RTCIceCandidate(
          candidate['candidate']?.toString() ?? '',
          candidate['sdpMid']?.toString() ?? '',
          (candidate['sdpMLineIndex'] as num?)?.toInt() ?? 0,
          usernameFragment: candidate['usernameFragment']?.toString(),
        ));
        _iceLog('FLUSH', 'addCandidate OK');
      } catch (e) {
        _iceLog('FLUSH', 'addCandidate FAILED: $e');
      }
    }
    _pendingIce.clear();
  }

  // ── TRTC ──

  Future<void> _joinTrtc() async {
    // userSig/userId/roomId 由后端按 roomKey(=callId) 签发，必须按本次 callId
    // 实时拉取：probe 探测时的旧配置对本次通话无效；roomId 若自己算
    // （如 callId.hashCode，跨平台不稳定）双方就会进不同房间，互相听不见。
    final callId = _currentCallId;
    if (callId.isEmpty) throw StateError('callId 缺失');
    final config = await _fetchRtcConfig(callId);
    if (config == null || config.sdkAppId == 0 || config.userSig.isEmpty) {
      throw StateError('TRTC 配置缺失');
    }
    if (config.userId.isEmpty || config.roomId <= 0) {
      throw StateError('TRTC 配置不完整（缺少 userId/roomId）');
    }
    // TRTC 同样依赖 RECORD_AUDIO，进房前先确认运行时权限
    final ok = await _ensureMicPermission();
    if (!ok) throw StateError('未授予麦克风权限');
    final epoch = ++_trtcEpoch;
    final trtc = await TRTCCloud.sharedInstance();
    if (trtc == null) throw StateError('TRTC 初始化失败');
    _trtc = trtc;
    _trtcListener = (type, params) {
      if (epoch != _trtcEpoch) return;
      if (type == TRTCCloudListener.onEnterRoom) {
        final result = params is int ? params : 0;
        if (result > 0) markActive();
      } else if (type == TRTCCloudListener.onError) {
        final msg = params?.toString() ?? '';
        _finishCall('语音连接失败：$msg');
      }
    };
    trtc.registerListener(_trtcListener!);
    final params = TRTCParams(
      sdkAppId: config.sdkAppId,
      // userSig 与 userId 绑定，必须用下发值（后端可能把用户名哈希成 u<hex>）
      userId: config.userId,
      userSig: config.userSig,
      roomId: config.roomId,
      role: TRTCCloudDef.TRTCRoleAnchor,
    );
    await trtc.enterRoom(params, TRTCCloudDef.TRTC_APP_SCENE_AUDIOCALL);
    await trtc.startLocalAudio(TRTCCloudDef.TRTC_AUDIO_QUALITY_SPEECH);
  }

  Future<void> _releaseMedia() async {
    _clock?.cancel();
    _clock = null;
    _trtcEpoch++;
    final trtc = _trtc;
    _trtc = null;
    if (trtc != null) {
      try {
        await trtc.stopLocalAudio();
        await trtc.exitRoom();
        if (_trtcListener != null) trtc.unRegisterListener(_trtcListener!);
      } catch (_) {}
    }
    _trtcListener = null;
    try {
      await _pc?.close();
    } catch (_) {}
    _pc = null;
    try {
      await _localStream?.dispose();
    } catch (_) {}
    _localStream = null;
    try {
      await _remoteRenderer.srcObject?.dispose();
    } catch (_) {}
    _remoteRenderer.srcObject = null;
  }

  RTCVideoRenderer get remoteRenderer => _remoteRenderer;
}
