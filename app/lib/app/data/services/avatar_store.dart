import 'package:flutter/foundation.dart';
import 'package:get_storage/get_storage.dart';

import '../models/profile_model.dart';
import 'profile_service.dart';
import 'session_service.dart';

/// 当前用户头像 / 昵称的全局状态。
///
/// - 头像文件名与昵称会落到本地，冷启动时先显示缓存，避免"先灰头像再跳成图"。
/// - 任何页面改动头像后调用 [applyAvatar]，所有监听者（我的、资料页）立即刷新。
class AvatarStore extends ChangeNotifier {
  AvatarStore._();

  static final AvatarStore instance = AvatarStore._();

  static const _nicknameKey = 'eim_my_nickname';
  static const _avatarKey = 'eim_my_avatar';
  static const _userKey = 'eim_my_username';

  final GetStorage _box = GetStorage();
  final ProfileService _service = ProfileService();

  String _username = '';
  String _nickname = '';
  String _avatar = '';
  MyProfile? _profile;
  bool _refreshing = false;

  String get username => _username;
  String get nickname => _nickname;

  /// 头像文件名（不含 `/uploads/` 前缀）。
  String get avatar => _avatar;

  MyProfile? get profile => _profile;
  bool get refreshing => _refreshing;

  String get displayName => _nickname.isNotEmpty ? _nickname : _username;

  /// 冷启动时先读本地缓存，不发网络请求。
  void load() {
    final current = SessionService.instance.currentUsername ?? '';
    final cached = _box.read<String>(_userKey) ?? '';
    // 换了账号：上一个人的头像/昵称不能先闪一下再纠正。
    if (cached.isNotEmpty && current.isNotEmpty && cached != current) {
      _nickname = '';
      _avatar = '';
      _profile = null;
    } else {
      _nickname = _box.read<String>(_nicknameKey) ?? '';
      _avatar = _box.read<String>(_avatarKey) ?? '';
    }
    _username = current.isNotEmpty ? current : cached;
    notifyListeners();
  }

  /// 拉取服务端最新资料；失败时保留缓存，不打断界面。
  Future<void> refresh() async {
    if (_refreshing) return;
    if (!SessionService.instance.isLoggedIn) return;
    _refreshing = true;
    notifyListeners();
    try {
      final result = await _service.getMyProfile();
      if (result.isOk && result.data != null) {
        await _applyProfile(result.data!);
      }
    } finally {
      _refreshing = false;
      notifyListeners();
    }
  }

  /// 头像上传成功后调用，立即更新缓存并通知界面。
  Future<void> applyAvatar(String fileName) async {
    _avatar = fileName;
    _profile = _profile?.copyWith(avatar: fileName);
    await _box.write(_avatarKey, fileName);
    notifyListeners();
  }

  /// 资料保存成功后同步昵称等字段。
  Future<void> applyProfileLocally(MyProfile profile) => _applyProfile(profile);

  Future<void> _applyProfile(MyProfile profile) async {
    _profile = profile;
    _username = profile.username.isNotEmpty ? profile.username : _username;
    _nickname = profile.nickname;
    _avatar = profile.avatar;
    await _box.write(_nicknameKey, _nickname);
    await _box.write(_avatarKey, _avatar);
    if (_username.isNotEmpty) {
      await _box.write(_userKey, _username);
    }
    notifyListeners();
  }

  /// 退出登录时清空，避免下一个账号看到上一个人的头像。
  Future<void> clear() async {
    _username = '';
    _nickname = '';
    _avatar = '';
    _profile = null;
    await _box.remove(_nicknameKey);
    await _box.remove(_avatarKey);
    await _box.remove(_userKey);
    notifyListeners();
  }
}
