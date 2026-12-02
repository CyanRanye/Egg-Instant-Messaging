import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../data/models/contact_models.dart';
import '../../data/services/contacts_service.dart';
import '../../theme/app_theme.dart';
import '../../widgets/eim_avatar.dart';
import 'add_friend_page.dart';
import 'blacklist_page.dart';
import 'create_group_page.dart';
import 'friend_requests_page.dart';
import 'group_join_requests_page.dart';
import 'group_members_page.dart';
import 'group_settings_page.dart';
import 'join_group_page.dart';
import 'managed_groups_page.dart';
import '../messages/messages_page.dart';
import 'user_profile_page.dart';
import 'widgets/contacts_common.dart';

/// 通讯录主页：QQ 风格的「好友 / 群聊」双 Tab。
///
/// 功能与 Web 端 `ContactsAndGroups.vue` 对齐：
/// 好友列表（字母分组 + 在线状态 + 搜索 + 在线筛选）、新的朋友、黑名单、
/// 我的群聊、我管理的群聊、我的申请、待处理申请。
class ContactsPage extends StatefulWidget {
  const ContactsPage({super.key});

  @override
  State<ContactsPage> createState() => ContactsPageState();
}

class ContactsPageState extends State<ContactsPage> {
  final ContactsService _service = ContactsService();
  final TextEditingController _friendSearch = TextEditingController();
  final TextEditingController _groupSearch = TextEditingController();
  final ScrollController _friendScroll = ScrollController();

  int _tab = 0;

  /// 已构建过的 Tab（0 = 好友，1 = 群聊），用于按需构建。
  final Set<int> _visitedTabs = <int>{0};

  bool _loading = true;
  String? _error;

  List<ContactUser> _contacts = const [];
  List<GroupSummary> _groups = const [];
  List<FriendRequestItem> _friendRequests = const [];
  List<GroupJoinRequestItem> _pendingRequests = const [];
  int _managedCount = 0;
  int _myRequestCount = 0;

  /// 好友与群聊都按后端上限 50 条分页加载，滚动到底部再取下一页。
  static const int _pageSize = 50;
  int _contactsPage = 1;
  int _groupsPage = 1;
  bool _contactsHasMore = false;
  bool _groupsHasMore = false;
  bool _loadingMoreContacts = false;
  bool _loadingMoreGroups = false;

  String _friendQuery = '';
  String _groupQuery = '';

  /// 已提交到服务端的好友关键字（与输入框联动，防抖后生效）。
  String _contactsKeyword = '';
  Timer? _friendDebounce;

  /// 0=全部 1=在线 2=离线
  int _onlineFilter = 0;
  final Set<String> _collapsedSections = <String>{};

  @override
  void initState() {
    super.initState();
    _loadAll();
  }

  /// 供主壳在「切回通讯录 Tab」或「App 回到前台」时调用。
  ///
  /// App 的 IndexedStack 会保活页面，只靠 initState 会导致好友在线状态、
  /// 昵称头像、好友/群申请长期不更新；这里静默重拉，不打断当前列表。
  bool _refreshInFlight = false;

  Future<void> refresh() async {
    if (_loading || _refreshInFlight) return;
    _refreshInFlight = true;
    try {
      await _loadAll(silent: true);
    } finally {
      _refreshInFlight = false;
    }
  }

  @override
  void dispose() {
    _friendDebounce?.cancel();
    _friendSearch.dispose();
    _groupSearch.dispose();
    _friendScroll.dispose();
    super.dispose();
  }

  Future<void> _loadAll({bool silent = false}) async {
    if (!silent) {
      setState(() {
        _loading = true;
        _error = null;
      });
    }

    // 六个请求并发发出，任一失败不阻塞其它数据展示。
    final contactsFuture = _service.contactList(
      page: 1,
      size: _pageSize,
      keyword: _contactsKeyword,
    );
    final groupsFuture = _service.myGroups(page: 1, size: _pageSize);
    final friendReqFuture = _service.friendRequests();
    final pendingFuture = _service.pendingGroupRequests();
    final managedFuture = _service.managedGroups(size: 1);
    final myReqFuture = _service.myGroupRequests();

    final contactsResult = await contactsFuture;
    final groupsResult = await groupsFuture;
    final friendReqResult = await friendReqFuture;
    final pendingResult = await pendingFuture;
    final managedResult = await managedFuture;
    final myReqResult = await myReqFuture;

    if (!mounted) return;

    setState(() {
      _loading = false;
      if (contactsResult.isOk) {
        _contacts = contactsResult.data?.items ?? const [];
        _contactsPage = 1;
        _contactsHasMore = contactsResult.data?.hasMore ?? false;
        _error = null;
      } else if (contactsResult.code == 401 || contactsResult.code == 403) {
        _error = '登录状态已失效，请重新登录';
      } else {
        _error = contactsResult.message;
      }
      if (groupsResult.isOk) {
        _groups = groupsResult.data?.items ?? const [];
        _groupsPage = 1;
        _groupsHasMore = groupsResult.data?.hasMore ?? false;
      }
      if (friendReqResult.isOk) {
        _friendRequests = friendReqResult.data ?? const [];
      }
      if (pendingResult.isOk) {
        _pendingRequests = pendingResult.data ?? const [];
      }
      if (managedResult.isOk) {
        _managedCount = managedResult.data?.total ?? 0;
      }
      if (myReqResult.isOk) {
        _myRequestCount = myReqResult.data?.length ?? 0;
      }
    });
  }

  Future<void> _loadMoreContacts() async {
    if (_loadingMoreContacts || !_contactsHasMore) return;
    setState(() => _loadingMoreContacts = true);
    final next = _contactsPage + 1;
    final result = await _service.contactList(
      page: next,
      size: _pageSize,
      keyword: _contactsKeyword,
    );
    if (!mounted) return;
    setState(() {
      _loadingMoreContacts = false;
      if (result.isOk) {
        final loaded = result.data?.items ?? const <ContactUser>[];
        final existing = _contacts.map((e) => e.username).toSet();
        _contacts = [
          ..._contacts,
          ...loaded.where((e) => !existing.contains(e.username)),
        ];
        _contactsPage = next;
        _contactsHasMore = result.data?.hasMore ?? false;
      } else {
        showContactsToast(context, result.message);
      }
    });
  }

  Future<void> _loadMoreGroups() async {
    if (_loadingMoreGroups || !_groupsHasMore) return;
    setState(() => _loadingMoreGroups = true);
    final next = _groupsPage + 1;
    final result = await _service.myGroups(page: next, size: _pageSize);
    if (!mounted) return;
    setState(() {
      _loadingMoreGroups = false;
      if (result.isOk) {
        final loaded = result.data?.items ?? const <GroupSummary>[];
        final existing = _groups.map((e) => e.id).toSet();
        _groups = [
          ..._groups,
          ...loaded.where((e) => !existing.contains(e.id)),
        ];
        _groupsPage = next;
        _groupsHasMore = result.data?.hasMore ?? false;
      } else {
        showContactsToast(context, result.message);
      }
    });
  }

  Future<void> _refresh() => _loadAll(silent: true);

  /// 好友搜索：与服务端一致（前缀匹配账户号/昵称），输入后 300ms 生效。
  void _onFriendQueryChanged(String value) {
    setState(() => _friendQuery = value);
    _friendDebounce?.cancel();
    _friendDebounce = Timer(const Duration(milliseconds: 300), () {
      final keyword = value.trim();
      if (keyword == _contactsKeyword) return;
      _contactsKeyword = keyword;
      _searchContacts();
    });
  }

  Future<void> _searchContacts() async {
    final keyword = _contactsKeyword;
    final result = await _service.contactList(
      page: 1,
      size: _pageSize,
      keyword: keyword,
    );
    if (!mounted || keyword != _contactsKeyword) return;
    setState(() {
      if (result.isOk) {
        _contacts = result.data?.items ?? const [];
        _contactsPage = 1;
        _contactsHasMore = result.data?.hasMore ?? false;
        _error = null;
      } else {
        _error = result.message;
      }
    });
  }

  // ── 好友分组 ────────────────────────────────────────────────────────

  List<_FriendSection> get _friendSections {
    // 服务端已按关键字筛选过时不再二次过滤，避免把结果误删。
    final query = _contactsKeyword.isEmpty
        ? _friendQuery.trim().toLowerCase()
        : '';
    final filtered =
        _contacts.where((c) {
          if (_onlineFilter == 1 && !c.online) return false;
          if (_onlineFilter == 2 && c.online) return false;
          if (query.isEmpty) return true;
          return c.username.toLowerCase().contains(query) ||
              c.displayName.toLowerCase().contains(query);
        }).toList()..sort((a, b) {
          final la = _letterOf(a.displayName);
          final lb = _letterOf(b.displayName);
          if (la != lb) {
            if (la == '#') return 1;
            if (lb == '#') return -1;
            return la.compareTo(lb);
          }
          return a.displayName.toLowerCase().compareTo(
            b.displayName.toLowerCase(),
          );
        });

    final map = <String, List<ContactUser>>{};
    for (final user in filtered) {
      map.putIfAbsent(_letterOf(user.displayName), () => []).add(user);
    }
    return map.entries
        .map((e) => _FriendSection(letter: e.key, users: e.value))
        .toList();
  }

  List<GroupSummary> get _filteredGroups {
    final query = _groupQuery.trim().toLowerCase();
    if (query.isEmpty) return _groups;
    return _groups
        .where(
          (g) =>
              g.name.toLowerCase().contains(query) ||
              g.ownerDisplayName.toLowerCase().contains(query),
        )
        .toList();
  }

  static String _letterOf(String name) {
    if (name.isEmpty) return '#';
    final first = name.characters.first.toUpperCase();
    if (first.codeUnitAt(0) >= 65 && first.codeUnitAt(0) <= 90) return first;
    return '#';
  }

  // ── 导航 ────────────────────────────────────────────────────────────

  Future<void> _open(Widget page) async {
    final changed = await Navigator.of(context)
        .push<bool>(MaterialPageRoute(builder: (_) => page));
    if (changed == true) await _refresh();
  }

  void _openFriend(ContactUser user) {
    _open(
      UserProfilePage(
        username: user.username,
        nickname: user.displayName,
        avatar: user.avatar,
        online: user.online,
        // 从好友列表进来的必然是好友关系，不用再向后端确认。
        relation: UserRelation.friend,
      ),
    );
  }

  void _openGroup(GroupSummary group) {
    _open(
      GroupMembersPage(
        groupId: group.id,
        groupName: group.name,
        isOwner: group.isOwner,
        memberCount: group.totalMembers,
      ),
    );
  }

  Future<void> _showGroupActions(GroupSummary group) async {
    final choice = await showContactsActionSheet(
      context,
      ['进入群聊', '查看群成员', '群设置', group.isOwner ? '解散群聊' : '退出群聊'],
      dangerFlags: [false, false, false, true],
    );
    if (choice == null || !mounted) return;
    switch (choice) {
      case 0:
        ChatNavigator.openGroup(
          groupId: group.id,
          name: group.name,
          avatar: group.avatar,
          memberCount: group.totalMembers,
        );
      case 1:
        _openGroup(group);
      case 2:
        _open(GroupSettingsPage(group: group));
      case 3:
        final ok = await showContactsConfirm(
          context,
          title: group.isOwner ? '解散群聊' : '退出群聊',
          content: group.isOwner
              ? '解散后「${group.name}」的聊天记录和成员关系都会被清除，且不可恢复。'
              : '退出后你将不再收到「${group.name}」的消息，可重新申请加入。',
          confirmText: group.isOwner ? '解散' : '退出',
          danger: true,
        );
        if (!ok || !mounted) return;
        final result = await _service.leaveGroup(group.id);
        if (!mounted) return;
        if (result.isOk) {
          showContactsToast(context, group.isOwner ? '群聊已解散' : '已退出群聊');
          await _refresh();
        } else {
          showContactsToast(context, result.message);
        }
    }
  }

  // ── 构建 ────────────────────────────────────────────────────────────

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppTheme.background,
      appBar: AppBar(
        title: const Text('通讯录'),
        actions: _tab == 0
            ? [
                IconButton(
                  tooltip: '添加好友',
                  onPressed: () => _open(const AddFriendPage()),
                  icon: const Icon(Icons.person_add_alt_1_outlined, size: 21),
                ),
              ]
            : [
                IconButton(
                  tooltip: '创建群聊',
                  onPressed: () => _open(const CreateGroupPage()),
                  icon: const Icon(Icons.add_circle_outline, size: 21),
                ),
                IconButton(
                  tooltip: '加入群聊',
                  onPressed: () => _open(const JoinGroupPage()),
                  icon: const Icon(Icons.group_add_outlined, size: 21),
                ),
              ],
        bottom: PreferredSize(
          preferredSize: const Size.fromHeight(44),
          child: Container(
            color: Colors.white,
            padding: const EdgeInsets.fromLTRB(16, 0, 16, 8),
            child: _TabSwitch(
              current: _tab,
              onChange: (value) => setState(() {
                _tab = value;
                _visitedTabs.add(value);
              }),
            ),
          ),
        ),
      ),
      body: _loading
          ? const Center(
              child: SizedBox(
                width: 22,
                height: 22,
                child: CircularProgressIndicator(strokeWidth: 2.2),
              ),
            )
          : IndexedStack(
              index: _tab,
              children: [
                // 和主壳同理：没切到过的 Tab 不构建。群聊 Tab 会额外构建
                // 群卡片网格，首次进通讯录时没必要为它付代价。
                _visitedTabs.contains(0)
                    ? _buildFriendsTab()
                    : const SizedBox.shrink(),
                _visitedTabs.contains(1)
                    ? _buildGroupsTab()
                    : const SizedBox.shrink(),
              ],
            ),
    );
  }

  // ── 好友 Tab ────────────────────────────────────────────────────────

  Widget _buildFriendsTab() {
    final sections = _friendSections;
    return Column(
      children: [
        if (_error != null)
          ContactsErrorBox(message: _error!, onRetry: () => _loadAll()),
        Container(
          color: Colors.white,
          child: Column(
            children: [
              ContactsEntryTile(
                icon: Icons.person_add_alt_1,
                title: '新的朋友',
                subtitle: _friendRequests.isEmpty
                    ? '暂无待处理的好友请求'
                    : '${_friendRequests.length} 条请求等待处理',
                badge: _friendRequests.length,
                onTap: () => _open(const FriendRequestsPage()),
              ),
              const Divider(height: 1, indent: 62, color: AppTheme.divider),
              ContactsEntryTile(
                icon: Icons.block,
                title: '黑名单',
                subtitle: '已拉黑的用户不会给你发消息',
                iconColor: const Color(0xFF8B93A7),
                onTap: () => _open(const BlacklistPage()),
              ),
            ],
          ),
        ),
        Container(
          color: Colors.white,
          padding: const EdgeInsets.fromLTRB(16, 8, 16, 8),
          child: Column(
            children: [
              ContactsSearchField(
                controller: _friendSearch,
                hintText: '搜索好友（昵称 / 账户号）',
                onChanged: _onFriendQueryChanged,
              ),
              const SizedBox(height: 8),
              Row(
                children: [
                  _FilterChip(
                    label: '全部',
                    count: _contacts.length,
                    selected: _onlineFilter == 0,
                    onTap: () => setState(() => _onlineFilter = 0),
                  ),
                  const SizedBox(width: 8),
                  _FilterChip(
                    label: '在线',
                    count: _contacts.where((c) => c.online).length,
                    selected: _onlineFilter == 1,
                    onTap: () => setState(() => _onlineFilter = 1),
                  ),
                  const SizedBox(width: 8),
                  _FilterChip(
                    label: '离线',
                    count: _contacts.where((c) => !c.online).length,
                    selected: _onlineFilter == 2,
                    onTap: () => setState(() => _onlineFilter = 2),
                  ),
                  const Spacer(),
                  Text(
                    '${sections.fold<int>(0, (sum, s) => sum + s.users.length)} 位好友',
                    style: const TextStyle(
                      fontSize: 11.5,
                      color: Color(0xFF9AA8BF),
                    ),
                  ),
                ],
              ),
            ],
          ),
        ),
        Expanded(
          child: sections.isEmpty
              ? EimEmptyState(
                  icon: _friendQuery.isNotEmpty || _onlineFilter != 0
                      ? Icons.search_off
                      : Icons.people_outline,
                  title: _friendQuery.isNotEmpty
                      ? '没有找到匹配的好友'
                      : (_onlineFilter != 0 ? '当前筛选下没有好友' : '还没有好友'),
                  hint: _friendQuery.isEmpty && _onlineFilter == 0
                      ? '点击右上角图标搜索并添加好友'
                      : null,
                )
              : Stack(
                  children: [
                    RefreshIndicator(
                      onRefresh: _refresh,
                      color: AppTheme.primary,
                      child: _buildFriendList(
                        sections,
                        reserveIndex:
                            _friendQuery.isEmpty &&
                            _onlineFilter == 0 &&
                            sections.length > 1,
                      ),
                    ),
                    if (_friendQuery.isEmpty && _onlineFilter == 0)
                      Positioned(
                        right: 2,
                        top: 8,
                        bottom: 8,
                        child: _IndexBar(
                          letters: [for (final s in sections) s.letter],
                          onSelect: (letter) => _jumpToSection(
                            sections.indexWhere((s) => s.letter == letter),
                            sections,
                          ),
                        ),
                      ),
                  ],
                ),
        ),
      ],
    );
  }

  Widget _buildFriendList(
    List<_FriendSection> sections, {
    bool reserveIndex = false,
  }) {
    // 扁平化成 header / contact 两种行，便于计算字母索引的滚动偏移。
    final rows = <_FriendRow>[];
    for (final section in sections) {
      final collapsed = _collapsedSections.contains(section.letter);
      rows.add(_FriendRow.header(section.letter, section.users.length));
      if (!collapsed) {
        for (final user in section.users) {
          rows.add(_FriendRow.contact(user));
        }
      }
    }

    final showFooter = _contactsHasMore || _loadingMoreContacts;

    return ListView.builder(
      controller: _friendScroll,
      physics: const AlwaysScrollableScrollPhysics(),
      // 右侧留给字母索引条，避免遮挡行末的「发消息」按钮
      padding: EdgeInsets.only(right: reserveIndex ? 20 : 0, bottom: 8),
      itemCount: rows.length + (showFooter ? 1 : 0),
      itemBuilder: (context, index) {
        if (index == rows.length) {
          return _ListFooter(
            loading: _loadingMoreContacts,
            label: '加载更多好友',
            onTap: _loadMoreContacts,
          );
        }
        final row = rows[index];
        if (row.header != null) {
          return GestureDetector(
            behavior: HitTestBehavior.opaque,
            onTap: () => setState(() {
              if (!_collapsedSections.remove(row.header!)) {
                _collapsedSections.add(row.header!);
              }
            }),
            child: ContactsSectionHeader(
              title: row.header!,
              count: row.count,
              trailing: Icon(
                _collapsedSections.contains(row.header)
                    ? Icons.keyboard_arrow_down
                    : Icons.keyboard_arrow_up,
                size: 16,
                color: const Color(0xFF9AA8BF),
              ),
            ),
          );
        }
        final user = row.user!;
        return _ContactTile(
          user: user,
          onTap: () => _openFriend(user),
          onLongPress: () => _showFriendActions(user),
        );
      },
    );
  }

  void _jumpToSection(int index, List<_FriendSection> sections) {
    if (index < 0) return;
    var offset = 0.0;
    for (var i = 0; i < index; i++) {
      offset += ContactsMetrics.sectionHeaderHeight;
      if (!_collapsedSections.contains(sections[i].letter)) {
        offset += sections[i].users.length * ContactsMetrics.contactRowHeight;
      }
    }
    if (!_friendScroll.hasClients) return;
    final max = _friendScroll.position.maxScrollExtent;
    _friendScroll.animateTo(
      offset.clamp(0.0, max),
      duration: const Duration(milliseconds: 220),
      curve: Curves.easeOutCubic,
    );
  }

  Future<void> _showFriendActions(ContactUser user) async {
    final choice = await showContactsActionSheet(
      context,
      ['发消息', '查看资料', '拉黑', '删除好友'],
      dangerFlags: [false, false, true, true],
    );
    if (choice == null || !mounted) return;
    switch (choice) {
      case 0:
        ChatNavigator.openPrivate(
          username: user.username,
          title: user.displayName,
          avatar: user.avatar,
        );
      case 1:
        _openFriend(user);
      case 2:
        final ok = await showContactsConfirm(
          context,
          title: '拉黑好友',
          content: '拉黑后「${user.displayName}」将从好友列表中移除，且不能再向你发送消息。',
          confirmText: '拉黑',
          danger: true,
        );
        if (!ok || !mounted) return;
        final result = await _service.blockContact(user.username);
        if (!mounted) return;
        if (result.isOk) {
          showContactsToast(context, '已拉黑');
          await _refresh();
        } else {
          showContactsToast(context, result.message);
        }
      case 3:
        final ok = await showContactsConfirm(
          context,
          title: '删除好友',
          content: '删除后「${user.displayName}」将从你的通讯录中移除，对方不会收到通知。',
          confirmText: '删除',
          danger: true,
        );
        if (!ok || !mounted) return;
        final result = await _service.deleteContact(user.username);
        if (!mounted) return;
        if (result.isOk) {
          showContactsToast(context, '好友已删除');
          await _refresh();
        } else {
          showContactsToast(context, result.message);
        }
    }
  }

  // ── 群聊 Tab ────────────────────────────────────────────────────────

  Widget _buildGroupsTab() {
    final groups = _filteredGroups;
    return Column(
      children: [
        Container(
          color: Colors.white,
          child: Column(
            children: [
              ContactsEntryTile(
                icon: Icons.workspace_premium_outlined,
                title: '我管理的群聊',
                subtitle: _managedCount == 0
                    ? '还没有创建的群聊'
                    : '$_managedCount 个群聊',
                iconColor: const Color(0xFFF6A609),
                onTap: () => _open(const ManagedGroupsPage()),
              ),
              const Divider(height: 1, indent: 62, color: AppTheme.divider),
              ContactsEntryTile(
                icon: Icons.outbox_outlined,
                title: '我的申请',
                subtitle: _myRequestCount == 0
                    ? '没有待处理的入群申请'
                    : '$_myRequestCount 条申请等待群主审核',
                iconColor: const Color(0xFF36B8C9),
                onTap: () => _open(const GroupJoinRequestsPage.mine()),
              ),
              const Divider(height: 1, indent: 62, color: AppTheme.divider),
              ContactsEntryTile(
                icon: Icons.how_to_reg_outlined,
                title: '待处理申请',
                subtitle: _pendingRequests.isEmpty
                    ? '没有需要审核的入群申请'
                    : '${_pendingRequests.length} 条申请等待你审核',
                badge: _pendingRequests.length,
                iconColor: const Color(0xFF9B6BFF),
                onTap: () => _open(const GroupJoinRequestsPage.pending()),
              ),
            ],
          ),
        ),
        Container(
          color: Colors.white,
          padding: const EdgeInsets.fromLTRB(16, 8, 16, 8),
          child: Row(
            children: [
              Expanded(
                child: ContactsSearchField(
                  controller: _groupSearch,
                  hintText: '搜索我的群聊',
                  onChanged: (value) => setState(() => _groupQuery = value),
                ),
              ),
              const SizedBox(width: 8),
              Text(
                '${groups.length} 个群',
                style: const TextStyle(
                  fontSize: 11.5,
                  color: Color(0xFF9AA8BF),
                ),
              ),
            ],
          ),
        ),
        Expanded(
          child: groups.isEmpty
              ? EimEmptyState(
                  icon: _groupQuery.isNotEmpty
                      ? Icons.search_off
                      : Icons.groups_outlined,
                  title: _groupQuery.isNotEmpty ? '没有找到匹配的群聊' : '还没有加入群聊',
                  hint: _groupQuery.isEmpty ? '点击右上角搜索并加入群聊，或自己创建一个' : null,
                )
              : RefreshIndicator(
                  onRefresh: _refresh,
                  color: AppTheme.primary,
                  child: ListView.separated(
                    physics: const AlwaysScrollableScrollPhysics(),
                    itemCount:
                        groups.length +
                        ((_groupsHasMore || _loadingMoreGroups) ? 1 : 0),
                    separatorBuilder: (_, _) => const Divider(
                      height: 1,
                      indent: 74,
                      color: AppTheme.divider,
                    ),
                    itemBuilder: (context, index) {
                      if (index == groups.length) {
                        return _ListFooter(
                          loading: _loadingMoreGroups,
                          label: '加载更多群聊',
                          onTap: _loadMoreGroups,
                        );
                      }
                      final group = groups[index];
                      return _GroupTile(
                        group: group,
                        // 点按直接进群聊（会话被删后这里就是唯一稳定入口），
                        // 群成员/群设置等仍走长按菜单。
                        onTap: () => ChatNavigator.openGroup(
                          groupId: group.id,
                          name: group.name,
                          avatar: group.avatar,
                          memberCount: group.totalMembers,
                        ),
                        onMore: () => _showGroupActions(group),
                      );
                    },
                  ),
                ),
        ),
      ],
    );
  }
}

/// 好友分组。
class _FriendSection {
  _FriendSection({required this.letter, required this.users});

  final String letter;
  final List<ContactUser> users;
}

/// 扁平化后的行：header 或 contact。
class _FriendRow {
  _FriendRow.header(this.header, this.count) : user = null;
  _FriendRow.contact(this.user) : header = null, count = 0;

  final String? header;
  final int count;
  final ContactUser? user;
}

/// 顶部「好友 / 群聊」分段控件。
class _TabSwitch extends StatelessWidget {
  const _TabSwitch({required this.current, required this.onChange});

  final int current;
  final ValueChanged<int> onChange;

  @override
  Widget build(BuildContext context) {
    return Container(
      height: 34,
      padding: const EdgeInsets.all(3),
      decoration: BoxDecoration(
        color: AppTheme.background,
        borderRadius: BorderRadius.circular(9),
        border: Border.all(color: const Color(0xFFEBF1FA)),
      ),
      child: Row(children: [_item('好友', 0), _item('群聊', 1)]),
    );
  }

  Widget _item(String label, int index) {
    final active = current == index;
    return Expanded(
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: () => onChange(index),
        child: AnimatedContainer(
          duration: const Duration(milliseconds: 180),
          curve: Curves.easeOut,
          alignment: Alignment.center,
          decoration: BoxDecoration(
            color: active ? Colors.white : Colors.transparent,
            borderRadius: BorderRadius.circular(7),
            boxShadow: active
                ? const [
                    BoxShadow(
                      color: Color(0x14172B44),
                      blurRadius: 6,
                      offset: Offset(0, 1),
                    ),
                  ]
                : null,
          ),
          child: Text(
            label,
            style: TextStyle(
              fontSize: 12.5,
              fontWeight: active ? FontWeight.w600 : FontWeight.w400,
              color: active ? AppTheme.primary : AppTheme.textSecondary,
            ),
          ),
        ),
      ),
    );
  }
}

/// 在线筛选小胶囊。
class _FilterChip extends StatelessWidget {
  const _FilterChip({
    required this.label,
    required this.count,
    required this.selected,
    required this.onTap,
  });

  final String label;
  final int count;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTap: onTap,
      child: Container(
        height: 26,
        padding: const EdgeInsets.symmetric(horizontal: 9),
        decoration: BoxDecoration(
          color: selected
              ? AppTheme.primary.withValues(alpha: 0.10)
              : const Color(0xFFF5F8FE),
          borderRadius: BorderRadius.circular(13),
          border: Border.all(
            color: selected
                ? AppTheme.primary.withValues(alpha: 0.30)
                : const Color(0xFFECF1FA),
          ),
        ),
        alignment: Alignment.center,
        child: Text(
          count > 0 ? '$label $count' : label,
          style: TextStyle(
            fontSize: 11.5,
            color: selected ? AppTheme.primary : AppTheme.textSecondary,
            fontWeight: selected ? FontWeight.w600 : FontWeight.w400,
          ),
        ),
      ),
    );
  }
}

/// 好友行。
class _ContactTile extends StatelessWidget {
  const _ContactTile({
    required this.user,
    required this.onTap,
    required this.onLongPress,
  });

  final ContactUser user;
  final VoidCallback onTap;
  final VoidCallback onLongPress;

  @override
  Widget build(BuildContext context) {
    return Material(
      color: Colors.white,
      child: InkWell(
        onTap: onTap,
        onLongPress: onLongPress,
        child: SizedBox(
          height: ContactsMetrics.contactRowHeight,
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16),
            child: Row(
              children: [
                EimAvatar(
                  name: user.displayName,
                  avatar: user.avatar,
                  size: 42,
                  online: user.online,
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: Column(
                    mainAxisAlignment: MainAxisAlignment.center,
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        user.displayName,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(
                          fontSize: 14.5,
                          fontWeight: FontWeight.w500,
                          color: AppTheme.textPrimary,
                        ),
                      ),
                      const SizedBox(height: 2),
                      Row(
                        children: [
                          Text(
                            user.online ? '在线' : '离线',
                            style: TextStyle(
                              fontSize: 11.5,
                              color: user.online
                                  ? const Color(0xFF22C55E)
                                  : const Color(0xFF9AA8BF),
                            ),
                          ),
                          if (user.displayName != user.username) ...[
                            const SizedBox(width: 8),
                            Flexible(
                              child: Text(
                                user.username,
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                                style: const TextStyle(
                                  fontSize: 11.5,
                                  color: Color(0xFFB4BFD2),
                                ),
                              ),
                            ),
                          ],
                        ],
                      ),
                    ],
                  ),
                ),
                IconButton(
                  tooltip: '发消息',
                  onPressed: () => ChatNavigator.openPrivate(
                    username: user.username,
                    title: user.displayName,
                    avatar: user.avatar,
                  ),
                  icon: const Icon(
                    Icons.chat_bubble_outline,
                    size: 18,
                    color: Color(0xFF9AA8BF),
                  ),
                  visualDensity: VisualDensity.compact,
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// 群聊行。
class _GroupTile extends StatelessWidget {
  const _GroupTile({
    required this.group,
    required this.onTap,
    required this.onMore,
  });

  final GroupSummary group;
  final VoidCallback onTap;
  final VoidCallback onMore;

  @override
  Widget build(BuildContext context) {
    return Material(
      color: Colors.white,
      child: InkWell(
        onTap: onTap,
        child: SizedBox(
          height: ContactsMetrics.groupRowHeight,
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16),
            child: Row(
              children: [
                EimAvatar(
                  name: group.name,
                  avatar: group.avatar,
                  size: 44,
                  isGroup: true,
                ),
                const SizedBox(width: 14),
                Expanded(
                  child: Column(
                    mainAxisAlignment: MainAxisAlignment.center,
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Row(
                        children: [
                          Flexible(
                            child: Text(
                              group.name,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: const TextStyle(
                                fontSize: 14.5,
                                fontWeight: FontWeight.w500,
                                color: AppTheme.textPrimary,
                              ),
                            ),
                          ),
                          if (group.isOwner) ...[
                            const SizedBox(width: 6),
                            const ContactsTag('群主', color: Color(0xFFF6A609)),
                          ],
                        ],
                      ),
                      const SizedBox(height: 3),
                      Text(
                        '${group.totalMembers} 人 · 群主 ${group.ownerDisplayName}',
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(
                          fontSize: 11.5,
                          color: Color(0xFF9AA8BF),
                        ),
                      ),
                      if (group.description.isNotEmpty) ...[
                        const SizedBox(height: 2),
                        Text(
                          group.description,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: const TextStyle(
                            fontSize: 11.5,
                            color: Color(0xFFB4BFD2),
                          ),
                        ),
                      ],
                    ],
                  ),
                ),
                IconButton(
                  tooltip: '更多',
                  onPressed: onMore,
                  icon: const Icon(
                    Icons.more_horiz,
                    size: 20,
                    color: Color(0xFF9AA8BF),
                  ),
                  visualDensity: VisualDensity.compact,
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// 列表底部「加载更多」。
class _ListFooter extends StatelessWidget {
  const _ListFooter({
    required this.loading,
    required this.label,
    required this.onTap,
  });

  final bool loading;
  final String label;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    if (loading) {
      return const Padding(
        padding: EdgeInsets.symmetric(vertical: 16),
        child: Center(
          child: SizedBox(
            width: 18,
            height: 18,
            child: CircularProgressIndicator(strokeWidth: 2),
          ),
        ),
      );
    }
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 10),
      child: Center(
        child: TextButton(
          onPressed: onTap,
          child: Text(label, style: const TextStyle(fontSize: 13)),
        ),
      ),
    );
  }
}

/// 右侧字母索引条。
class _IndexBar extends StatelessWidget {
  const _IndexBar({required this.letters, required this.onSelect});

  final List<String> letters;
  final ValueChanged<String> onSelect;

  static const double _cellHeight = 14;

  @override
  Widget build(BuildContext context) {
    if (letters.length < 2) return const SizedBox.shrink();
    final unique = <String>[];
    for (final letter in letters) {
      if (!unique.contains(letter)) unique.add(letter);
    }

    void handle(double dy) {
      final index = (dy / _cellHeight).floor().clamp(0, unique.length - 1);
      onSelect(unique[index]);
    }

    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onVerticalDragStart: (d) => handle(d.localPosition.dy),
      onVerticalDragUpdate: (d) => handle(d.localPosition.dy),
      onTapDown: (d) => handle(d.localPosition.dy),
      child: Container(
        width: 18,
        padding: const EdgeInsets.symmetric(vertical: 2),
        decoration: BoxDecoration(
          color: Colors.white.withValues(alpha: 0.92),
          borderRadius: BorderRadius.circular(9),
        ),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            for (final letter in unique)
              SizedBox(
                height: _cellHeight,
                child: Center(
                  child: Text(
                    letter,
                    style: const TextStyle(
                      fontSize: 9.5,
                      height: 1,
                      fontWeight: FontWeight.w600,
                      color: AppTheme.primary,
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
