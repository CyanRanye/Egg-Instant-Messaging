import '../models/api_result.dart';
import '../models/contact_models.dart';
import 'api_client.dart';

/// 通讯录数据服务。
///
/// 接口清单与 Web 端 `src/api/user/chat/ContactsAndGroups.js` 保持一一对应，
/// 路径前缀为网关的实际路径（`/api` + 业务路径）。
class ContactsService {
  ContactsService({ApiClient? client}) : _api = client ?? ApiClient();

  final ApiClient _api;

  /// 全局头像文件名缓存（进程级）。
  ///
  /// 通讯录、搜索结果、群成员、资料页、会话/聊天页拿到的头像都会写进这里，
  /// 其它页面再按账户号取头像时可直接命中，不再重复请求 profile。
  /// 头像文件名本身带 UUID，换头像后返回新值会覆盖旧值。
  static final Map<String, String> _avatarByUsername = <String, String>{};

  /// 任意页面拿到头像文件名后写入全局缓存。
  static void rememberAvatar(String username, String avatar) {
    final name = username.trim();
    final path = avatar.trim();
    if (name.isEmpty || path.isEmpty) return;
    _avatarByUsername[name] = path;
  }

  /// 同步读取全局头像缓存；没有则返回 null。
  static String? cachedAvatarOf(String username) {
    final name = username.trim();
    if (name.isEmpty) return null;
    final path = _avatarByUsername[name];
    return path == null || path.isEmpty ? null : path;
  }

  static void _rememberUsers(Iterable<ContactUser> users) {
    for (final user in users) {
      rememberAvatar(user.username, user.avatar);
    }
  }

  // ── 好友 ────────────────────────────────────────────────────────────

  /// 好友列表（分页，keyword 可为空）。
  Future<ApiResult<PagedResult<ContactUser>>> contactList({
    int page = 1,
    int size = 50,
    String keyword = '',
  }) async {
    final result = await _api.post<dynamic>(
      '/api/v1/contacts/list',
      data: {
        'page': page,
        'size': size,
        if (keyword.trim().isNotEmpty) 'keyword': keyword.trim(),
      },
    );
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    final paged = PagedResult.parse<ContactUser>(
      result.data,
      ContactUser.fromJson,
      fallbackPage: page,
    );
    _rememberUsers(paged.items);
    return ApiResult.success(paged);
  }

  /// 收到的好友请求。
  Future<ApiResult<List<FriendRequestItem>>> friendRequests() async {
    final result = await _api.post<dynamic>(
      '/api/v1/contacts/request-list',
      data: const <String, dynamic>{},
    );
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    final raw = result.data;
    final items = raw is List
        ? raw
              .whereType<Map>()
              .map(
                (e) => FriendRequestItem.fromJson(Map<String, dynamic>.from(e)),
              )
              .toList()
        : <FriendRequestItem>[];
    return ApiResult.success(items);
  }

  /// 黑名单。
  Future<ApiResult<List<ContactUser>>> blacklist() async {
    final result = await _api.post<dynamic>(
      '/api/v1/contacts/blacklist',
      data: const <String, dynamic>{},
    );
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    final raw = result.data;
    final items = raw is List
        ? raw
              .whereType<Map>()
              .map((e) => ContactUser.fromJson(Map<String, dynamic>.from(e)))
              .toList()
        : <ContactUser>[];
    _rememberUsers(items);
    return ApiResult.success(items);
  }

  /// 搜索用户（账户号/昵称前缀，必要时后端回退包含匹配）。
  Future<ApiResult<PagedResult<ContactUser>>> searchUsers({
    required String query,
    int page = 1,
    int size = 20,
  }) async {
    final result = await _api.post<dynamic>(
      '/api/v1/contacts/search',
      data: {'searchQuery': query.trim(), 'page': page, 'size': size},
    );
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    final paged = PagedResult.parse<ContactUser>(
      result.data,
      ContactUser.fromJson,
      fallbackPage: page,
    );
    _rememberUsers(paged.items);
    return ApiResult.success(paged);
  }

  /// 推荐用户（seed 为空时后端随机，传上次返回的 seed 可「换一批」）。
  Future<ApiResult<RecommendPage>> recommendUsers({
    required String currentUsername,
    int page = 1,
    int? seed,
  }) async {
    final result = await _api.post<dynamic>(
      '/api/users/recommend',
      data: {'page': page, 'currentUsername': currentUsername, 'seed': ?seed},
    );
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    final raw = result.data;
    if (raw is! Map) {
      return ApiResult.success(const RecommendPage(users: []));
    }
    final map = Map<String, dynamic>.from(raw);
    final list = map['users'] ?? map['records'];
    final users = list is List
        ? list
              .whereType<Map>()
              .map((e) => ContactUser.fromJson(Map<String, dynamic>.from(e)))
              .toList()
        : <ContactUser>[];
    _rememberUsers(users);
    return ApiResult.success(
      RecommendPage(
        users: users,
        seed: int.tryParse(map['seed']?.toString() ?? ''),
      ),
    );
  }

  Future<ApiResult<String>> sendFriendRequest(String targetUsername) async {
    final result = await _api.post<dynamic>(
      '/api/v1/contacts/send-request',
      data: {'targetUsername': targetUsername},
    );
    return result.isOk
        ? ApiResult.success(result.data?.toString() ?? '好友请求已发送')
        : ApiResult.fail(result.message, code: result.code);
  }

  Future<ApiResult<void>> handleFriendRequest(
    int requestId, {
    required bool accept,
  }) async {
    final result = await _api.post<dynamic>(
      '/api/v1/contacts/handle-request',
      data: {'requestId': requestId, 'accept': accept},
    );
    return result.isOk
        ? ApiResult.success(null)
        : ApiResult.fail(result.message, code: result.code);
  }

  Future<ApiResult<void>> deleteContact(String targetUsername) async {
    final result = await _api.post<dynamic>(
      '/api/v1/contacts/delete',
      data: {'targetUsername': targetUsername},
    );
    return result.isOk
        ? ApiResult.success(null)
        : ApiResult.fail(result.message, code: result.code);
  }

  Future<ApiResult<void>> blockContact(String targetUsername) async {
    final result = await _api.post<dynamic>(
      '/api/v1/contacts/block',
      data: {'targetUsername': targetUsername},
    );
    return result.isOk
        ? ApiResult.success(null)
        : ApiResult.fail(result.message, code: result.code);
  }

  Future<ApiResult<void>> unblockContact(String targetUsername) async {
    final result = await _api.post<dynamic>(
      '/api/v1/contacts/unblock',
      data: {'targetUsername': targetUsername},
    );
    return result.isOk
        ? ApiResult.success(null)
        : ApiResult.fail(result.message, code: result.code);
  }

  /// 用户资料。
  Future<ApiResult<UserProfile>> profile(String username) async {
    final result = await _api.get<dynamic>(
      '/api/profile/by-username',
      query: {'username': username},
    );
    if (!result.isOk || result.data is! Map) {
      return ApiResult.fail(result.message, code: result.code);
    }
    final profile = UserProfile.fromJson(
      Map<String, dynamic>.from(result.data as Map),
    );
    rememberAvatar(profile.username, profile.avatar);
    return ApiResult.success(profile);
  }

  /// 判断某个账户号是否已经在我的好友列表里。
  ///
  /// 详情页拿不到后端关系字段时用它兜底：只查自己通讯录范围内的前缀匹配，
  /// 一次请求即可，不会把整份好友列表拉下来。
  Future<bool> isFriend(String username) async {
    final keyword = username.trim();
    if (keyword.isEmpty) return false;
    final result = await contactList(page: 1, size: 20, keyword: keyword);
    if (!result.isOk) return false;
    return result.data?.items.any((user) => user.username == keyword) ?? false;
  }

  /// 单个用户的头像文件名（搜索结果里后端可能不带头像，按需补齐）。
  ///
  /// 任何页面拿到的头像都会写入全局缓存，后续其它页面可直接同步命中。
  Future<String> avatarOf(String username) async {
    final cached = cachedAvatarOf(username);
    if (cached != null) return cached;
    final result = await profile(username);
    final avatar = result.isOk ? (result.data?.avatar ?? '') : '';
    if (avatar.isNotEmpty) rememberAvatar(username, avatar);
    return avatar;
  }

  /// 好友头像映射（username → 头像文件名），带 5 分钟内存缓存。
  ///
  /// 群成员等接口此前不返回头像，用它一次性补齐，比按人逐个请求省得多：
  /// 最多 4 个请求（每页 50）换整份映射，之后 5 分钟内直接命中缓存。
  static Map<String, String> _avatarMap = const {};
  static DateTime? _avatarMapAt;
  static const Duration _avatarMapTtl = Duration(minutes: 5);

  Future<Map<String, String>> friendAvatarMap() async {
    final cachedAt = _avatarMapAt;
    if (cachedAt != null &&
        DateTime.now().difference(cachedAt) < _avatarMapTtl) {
      return _avatarMap;
    }
    final map = <String, String>{};
    for (var page = 1; page <= 4; page++) {
      final result = await contactList(page: page, size: 50);
      if (!result.isOk) break;
      for (final user in result.data?.items ?? const <ContactUser>[]) {
        if (user.username.isNotEmpty) {
          map[user.username] = user.avatar;
          rememberAvatar(user.username, user.avatar);
        }
      }
      if (result.data?.hasMore != true) break;
    }
    // 把其它页面已经拿到的头像也并入本次映射，避免只认这一轮接口的数据。
    for (final entry in _avatarByUsername.entries) {
      map.putIfAbsent(entry.key, () => entry.value);
    }
    // 一个都没拿到（多半是网络失败）时保留旧缓存，避免把已有头像刷成空。
    if (map.isEmpty) return _avatarMap;
    _avatarMap = map;
    _avatarMapAt = DateTime.now();
    return map;
  }

  /// 通讯录增删好友后调用，让下一次 [friendAvatarMap] 重新拉取。
  static void invalidateAvatarMap() {
    _avatarMap = const {};
    _avatarMapAt = null;
  }

  // ── 群聊 ────────────────────────────────────────────────────────────

  Future<ApiResult<PagedResult<GroupSummary>>> myGroups({
    int page = 1,
    int size = 50,
  }) async {
    final result = await _api.get<dynamic>(
      '/api/groups/my-groups',
      query: {'page': page, 'size': size},
    );
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    return ApiResult.success(
      PagedResult.parse<GroupSummary>(
        result.data,
        GroupSummary.fromJson,
        fallbackPage: page,
      ),
    );
  }

  Future<ApiResult<PagedResult<GroupSummary>>> managedGroups({
    int page = 1,
    int size = 50,
  }) async {
    final result = await _api.get<dynamic>(
      '/api/groups/managed-groups',
      query: {'page': page, 'size': size},
    );
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    return ApiResult.success(
      PagedResult.parse<GroupSummary>(
        result.data,
        GroupSummary.fromJson,
        fallbackPage: page,
      ),
    );
  }

  Future<ApiResult<PagedResult<GroupSummary>>> searchGroups({
    required String query,
    int page = 1,
    int size = 20,
  }) async {
    final result = await _api.get<dynamic>(
      '/api/groups/search',
      query: {'query': query.trim(), 'page': page, 'size': size},
    );
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    return ApiResult.success(
      PagedResult.parse<GroupSummary>(
        result.data,
        GroupSummary.fromJson,
        fallbackPage: page,
      ),
    );
  }

  Future<ApiResult<List<GroupJoinRequestItem>>> myGroupRequests() async {
    final result = await _api.get<dynamic>('/api/groups/my-requests');
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    final raw = result.data;
    final items = raw is List
        ? raw
              .whereType<Map>()
              .map(
                (e) =>
                    GroupJoinRequestItem.fromJson(Map<String, dynamic>.from(e)),
              )
              .toList()
        : <GroupJoinRequestItem>[];
    return ApiResult.success(items);
  }

  Future<ApiResult<List<GroupJoinRequestItem>>> pendingGroupRequests() async {
    final result = await _api.get<dynamic>('/api/groups/pending-requests');
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    final raw = result.data;
    final items = raw is List
        ? raw
              .whereType<Map>()
              .map(
                (e) =>
                    GroupJoinRequestItem.fromJson(Map<String, dynamic>.from(e)),
              )
              .toList()
        : <GroupJoinRequestItem>[];
    return ApiResult.success(items);
  }

  Future<ApiResult<void>> joinGroup(int groupId) async {
    final result = await _api.post<dynamic>(
      '/api/groups/join-request',
      data: {'groupId': groupId},
    );
    return result.isOk
        ? ApiResult.success(null)
        : ApiResult.fail(result.message, code: result.code);
  }

  Future<ApiResult<void>> cancelJoinRequest(int requestId) async {
    final result = await _api.post<dynamic>(
      '/api/groups/cancel-request',
      data: {'requestId': requestId},
    );
    return result.isOk
        ? ApiResult.success(null)
        : ApiResult.fail(result.message, code: result.code);
  }

  Future<ApiResult<void>> handleJoinRequest(
    int requestId, {
    required bool accept,
  }) async {
    final result = await _api.post<dynamic>(
      '/api/groups/handle-request',
      data: {'requestId': requestId, 'accept': accept},
    );
    return result.isOk
        ? ApiResult.success(null)
        : ApiResult.fail(result.message, code: result.code);
  }

  /// 创建群聊，members 为除自己以外的账户号列表。
  Future<ApiResult<GroupSummary>> createGroup({
    required String name,
    String description = '',
    List<String> members = const [],
  }) async {
    final result = await _api.post<dynamic>(
      '/api/groups',
      data: {
        'name': name.trim(),
        'description': description.trim(),
        'members': members,
      },
    );
    if (!result.isOk || result.data is! Map) {
      return ApiResult.fail(result.message, code: result.code);
    }
    // 后端返回 {message, group:{...}}，旧代码把外层整个当群对象解析，
    // 结果 id 恒为 0、name 为空 —— 建群后既跳不到群聊也传不了头像。
    final payload = result.data as Map;
    final groupJson = payload['group'] is Map
        ? payload['group'] as Map
        : payload;
    return ApiResult.success(
      GroupSummary.fromJson(Map<String, dynamic>.from(groupJson)),
    );
  }

  /// 退出群聊（群主调用即解散）。
  Future<ApiResult<void>> leaveGroup(int groupId) async {
    final result = await _api.post<dynamic>('/api/groups/$groupId/leave');
    return result.isOk
        ? ApiResult.success(null)
        : ApiResult.fail(result.message, code: result.code);
  }

  Future<ApiResult<PagedResult<GroupMemberItem>>> groupMembers(
    int groupId, {
    int page = 1,
    int size = 100,
  }) async {
    final result = await _api.get<dynamic>(
      '/api/groups/$groupId/members',
      query: {'page': page, 'size': size},
    );
    if (!result.isOk) {
      return ApiResult.fail(result.message, code: result.code);
    }
    final paged = PagedResult.parse<GroupMemberItem>(
      result.data,
      GroupMemberItem.fromJson,
      fallbackPage: page,
    );
    for (final member in paged.items) {
      rememberAvatar(member.username, member.avatar);
    }
    return ApiResult.success(paged);
  }

  Future<ApiResult<void>> kickMember(int groupId, String username) async {
    final result = await _api.post<dynamic>(
      '/api/groups/$groupId/kick',
      data: {'targetUsername': username},
    );
    return result.isOk
        ? ApiResult.success(null)
        : ApiResult.fail(result.message, code: result.code);
  }

  /// 更新群资料（当前后端只开放群介绍）。
  Future<ApiResult<void>> updateGroupInfo(
    int groupId, {
    required String description,
  }) async {
    final result = await _api.post<dynamic>(
      '/api/groups/$groupId/info',
      data: {'description': description},
    );
    return result.isOk
        ? ApiResult.success(null)
        : ApiResult.fail(result.message, code: result.code);
  }

  Future<ApiResult<void>> uploadGroupAvatar(
    int groupId,
    String filePath,
  ) async {
    final result = await _api.uploadFile<dynamic>(
      '/api/groups/$groupId/avatar',
      filePath: filePath,
    );
    return result.isOk
        ? ApiResult.success(null)
        : ApiResult.fail(result.message, code: result.code);
  }

  Future<ApiResult<GroupBotInfo>> groupBotInfo(int groupId) async {
    final result = await _api.get<dynamic>('/api/groups/$groupId/ai-bot');
    if (!result.isOk || result.data is! Map) {
      return ApiResult.fail(result.message, code: result.code);
    }
    return ApiResult.success(
      GroupBotInfo.fromJson(Map<String, dynamic>.from(result.data as Map)),
    );
  }

  Future<ApiResult<void>> enableGroupBot(int groupId) async {
    final result = await _api.post<dynamic>('/api/groups/$groupId/ai-bot');
    return result.isOk
        ? ApiResult.success(null)
        : ApiResult.fail(result.message, code: result.code);
  }

  Future<ApiResult<void>> removeGroupBot(int groupId) async {
    final result = await _api.post<dynamic>(
      '/api/groups/$groupId/ai-bot/remove',
    );
    return result.isOk
        ? ApiResult.success(null)
        : ApiResult.fail(result.message, code: result.code);
  }
}
