<template>
  <div class="cag-layout">
    <!-- ==================== 左侧导航 ==================== -->
    <aside class="cag-sidebar">
      <div class="cag-sidebar-header">
        <h2>通讯录</h2>
        <div class="cag-header-actions">
          <button class="cag-icon-btn" @click="openAddFriendModal" title="添加好友">
            <i class="fas fa-user-plus"></i>
          </button>
          <button class="cag-icon-btn" @click="openJoinGroupModal" title="加入群聊">
            <i class="fas fa-users"></i>
          </button>
        </div>
      </div>

      <nav class="cag-nav">
        <template v-for="section in navSections" :key="section.label">
          <div class="cag-nav-label">{{ section.label }}</div>
          <button
              v-for="item in section.items"
              :key="item.key"
              type="button"
              class="cag-nav-item"
              :class="{ active: currentNav.key === item.key }"
              @click="switchNav(item)"
          >
            <i :class="item.icon"></i>
            <span class="cag-nav-text">{{ item.label }}</span>
            <span v-if="item.badge && item.badge() > 0" class="cag-nav-badge">{{ item.badge() }}</span>
          </button>
        </template>
      </nav>

      <div class="cag-sidebar-footer">
        <div class="cag-stat">
          <span class="cag-stat-num">{{ contactsTotal }}</span>
          <span class="cag-stat-label">好友</span>
        </div>
        <span class="cag-stat-sep"></span>
        <div class="cag-stat">
          <span class="cag-stat-num">{{ myGroupsTotal }}</span>
          <span class="cag-stat-label">群聊</span>
        </div>
      </div>
    </aside>

    <!-- ==================== 右侧内容 ==================== -->
    <main class="cag-main">
      <header class="cag-main-header">
        <div class="cag-main-heading">
          <h1>{{ currentNav.title }}</h1>
          <p class="cag-main-sub">{{ currentNav.desc() }}</p>
        </div>

        <div class="cag-main-tools">
          <template v-if="currentNav.key === 'friend-list'">
            <div class="cag-segmented">
              <button
                  v-for="filter in statusFilters"
                  :key="filter.key"
                  type="button"
                  class="cag-seg-btn"
                  :class="{ active: currentFilter === filter.key }"
                  @click="setFilter(filter.key)"
              >
                <i :class="filter.icon"></i>
                <span>{{ filter.label }}</span>
              </button>
            </div>
            <div class="cag-inline-search">
              <i class="fas fa-search"></i>
              <input type="text" v-model="friendSearch" placeholder="搜索好友" />
              <button v-if="friendSearch" class="cag-search-clear" @click="friendSearch = ''">
                <i class="fas fa-times"></i>
              </button>
            </div>
          </template>

          <button
              v-if="currentNav.key === 'managed-groups'"
              class="cag-primary-btn"
              @click="openCreateGroupModal"
          >
            <i class="fas fa-plus"></i> 创建群聊
          </button>
        </div>
      </header>

      <div class="cag-main-body" @scroll="onMainBodyScroll">
        <!-- ==================== 好友模块 ==================== -->
        <template v-if="mainTab === 'contacts'">
          <!-- 好友列表 -->
          <div v-if="contactSubTab === 'contacts'" class="cag-panel">
            <div v-if="isLoading" class="cag-empty">
              <i class="fas fa-spinner fa-spin cag-spinner"></i>
              <p>加载中...</p>
            </div>
            <div v-else-if="filteredGroupedContacts.length === 0" class="cag-empty">
              <i :class="friendSearch ? 'fas fa-search' : 'fas fa-user-friends'"></i>
              <p>{{ friendSearch ? '没有找到匹配的好友' : '暂无好友' }}</p>
              <span v-if="!friendSearch" class="cag-empty-hint">点击左上角图标添加好友</span>
            </div>
            <div v-else class="cag-contact-groups">
              <div v-for="group in filteredGroupedContacts" :key="group.key" class="cag-contact-group">
                <div class="cag-group-header" @click="toggleGroup(group.key)">
                  <span class="cag-group-letter">{{ group.key }}</span>
                  <span class="cag-group-count">{{ group.contacts.length }}</span>
                  <i
                      class="fas fa-chevron-down cag-group-arrow"
                      :class="{ collapsed: collapsedGroups.includes(group.key) }"
                  ></i>
                </div>
                <div v-show="!collapsedGroups.includes(group.key)" class="cag-group-list">
                  <div
                      v-for="contact in group.contacts"
                      :key="contact.username"
                      class="cag-contact-row"
                      @click="openChat(contact.username)"
                  >
                    <div class="cag-avatar-wrap">
                      <div class="cag-avatar" :style="getAvatarStyle(contact.username)">
                        <template v-if="!avatarCache[contact.username]">
                          {{ getAvatarLetter(contact) }}
                        </template>
                      </div>
                      <span class="cag-status-dot" :class="contact.online ? 'online' : 'offline'"></span>
                    </div>
                    <div class="cag-contact-info">
                      <span class="cag-contact-name">{{ contact.nickname || contact.username }}</span>
                      <span class="cag-contact-status">{{ contact.online ? '在线' : '离线' }}</span>
                    </div>
                    <div class="cag-contact-actions">
                      <button class="cag-act-btn chat" @click.stop="openChat(contact.username)" title="发消息">
                        <i class="fas fa-comment"></i>
                      </button>
                      <button class="cag-act-btn danger" @click.stop="showDeleteConfirmation(contact.username)" title="删除好友">
                        <i class="fas fa-trash-alt"></i>
                      </button>
                      <button class="cag-act-btn neutral" @click.stop="showBlockConfirmation(contact.username)" title="拉黑">
                        <i class="fas fa-ban"></i>
                      </button>
                    </div>
                  </div>
                </div>
              </div>
            </div>
            <div v-if="contactsLoadingMore" class="cag-list-more-hint">
              <i class="fas fa-spinner fa-spin"></i> 加载更多...
            </div>
            <div
                v-else-if="contactsHasMore && !isLoading"
                class="cag-list-more-hint clickable"
                @click="loadMoreContacts"
            >
              加载更多
            </div>
          </div>

          <!-- 好友请求 -->
          <div v-else-if="contactSubTab === 'requests'" class="cag-panel">
            <div v-if="friendRequests.length === 0" class="cag-empty">
              <i class="fas fa-bell-slash"></i>
              <p>暂无好友请求</p>
            </div>
            <div v-else class="cag-list">
              <div v-for="request in friendRequests" :key="request.requestId" class="cag-request-row">
                <div class="cag-avatar-wrap">
                  <div class="cag-avatar" :style="getAvatarStyle(request.fromUser)">
                    <template v-if="!avatarCache[request.fromUser]">
                      {{ getAvatarLetter(request.fromNickname || request.fromUser) }}
                    </template>
                  </div>
                </div>
                <div class="cag-request-info">
                  <span class="cag-request-name">{{ request.fromNickname || request.fromUser }}</span>
                  <span class="cag-request-text">请求添加你为好友</span>
                  <span class="cag-request-time">{{ formatTime(request.createdAt) }}</span>
                </div>
                <div class="cag-request-actions">
                  <button class="cag-btn primary" @click="handleFriendRequest(request.requestId, true)">
                    <i class="fas fa-check"></i> 接受
                  </button>
                  <button class="cag-btn ghost" @click="handleFriendRequest(request.requestId, false)">
                    <i class="fas fa-times"></i> 拒绝
                  </button>
                </div>
              </div>
            </div>
          </div>

          <!-- 黑名单 -->
          <div v-else-if="contactSubTab === 'blacklist'" class="cag-panel">
            <div v-if="blacklistUsers.length === 0" class="cag-empty">
              <i class="fas fa-user-slash"></i>
              <p>黑名单为空</p>
            </div>
            <div v-else class="cag-list">
              <div v-for="user in blacklistUsers" :key="user.username" class="cag-contact-row static">
                <div class="cag-avatar-wrap">
                  <div class="cag-avatar muted" :style="getAvatarStyle(user.username)">
                    <template v-if="!avatarCache[user.username]">
                      {{ getAvatarLetter(user) }}
                    </template>
                  </div>
                  <span class="cag-status-dot offline"></span>
                </div>
                <div class="cag-contact-info">
                  <span class="cag-contact-name">{{ user.nickname || user.username }}</span>
                  <span class="cag-contact-status">已拉黑</span>
                </div>
                <div class="cag-contact-actions">
                  <button class="cag-btn ghost" @click="showUnblockConfirmation(user.username)">
                    <i class="fas fa-user-check"></i> 解除
                  </button>
                </div>
              </div>
            </div>
          </div>
        </template>

        <!-- ==================== 群组模块 ==================== -->
        <template v-else>
          <!-- 我的群聊 -->
          <div v-if="groupSubTab === 'my-groups'" class="cag-panel">
            <div v-if="isLoadingMyGroups" class="cag-empty">
              <i class="fas fa-spinner fa-spin cag-spinner"></i>
              <p>加载中...</p>
            </div>
            <div v-else-if="myGroups.length === 0" class="cag-empty">
              <i class="fas fa-users"></i>
              <p>您还没有加入任何群聊</p>
              <span class="cag-empty-hint">点击左上角图标搜索并加入群聊</span>
            </div>
            <div v-else class="cag-group-grid">
              <div v-for="group in myGroups" :key="group.id" class="cag-group-card">
                <div class="cag-group-card-top">
                  <div class="cag-avatar lg" :style="getGroupAvatarStyle(group)">
                    <template v-if="!hasGroupAvatar(group)">{{ getGroupAvatarLetter(group) }}</template>
                  </div>
                  <div class="cag-group-card-info">
                    <div class="cag-group-card-name">
                      {{ group.name }}
                      <span v-if="group.isOwner" class="cag-tag owner">群主</span>
                    </div>
                    <div class="cag-group-meta">
                      <span><i class="fas fa-users"></i> {{ group.totalMembers }} 人</span>
                      <span><i class="fas fa-user"></i> {{ group.ownerNickname || group.owner }}</span>
                      <span><i class="fas fa-clock"></i> {{ formatDate(group.createdAt) }}</span>
                    </div>
                  </div>
                </div>
                <div v-if="group.description" class="cag-group-desc">{{ group.description }}</div>
                <div class="cag-group-card-actions">
                  <button class="cag-btn primary" @click="openGroupChat(group.id)">
                    <i class="fas fa-comment"></i> 聊天
                  </button>
                  <button class="cag-btn ghost" @click="openViewMembers(group.id)">
                    <i class="fas fa-users"></i> 查看群成员
                  </button>
                  <button class="cag-btn ghost danger-text" @click="showLeaveOrDisband(group)">
                    <i class="fas fa-sign-out-alt"></i> {{ group.isOwner ? '解散' : '退出' }}
                  </button>
                </div>
              </div>
            </div>
            <div v-if="myGroupsLoadingMore" class="cag-list-more-hint">
              <i class="fas fa-spinner fa-spin"></i> 加载更多...
            </div>
            <div
                v-else-if="myGroupsHasMore && !isLoadingMyGroups"
                class="cag-list-more-hint clickable"
                @click="loadMoreMyGroups"
            >
              加载更多
            </div>
          </div>

          <!-- 我管理的群聊 -->
          <div v-else-if="groupSubTab === 'managed-groups'" class="cag-panel">
            <div v-if="isLoadingManagedGroups" class="cag-empty">
              <i class="fas fa-spinner fa-spin cag-spinner"></i>
              <p>加载中...</p>
            </div>
            <div v-else-if="managedGroups.length === 0" class="cag-empty">
              <i class="fas fa-crown"></i>
              <p>您还没有创建任何群聊</p>
              <span class="cag-empty-hint">点击右上角「创建群聊」新建</span>
            </div>
            <div v-else class="cag-group-grid">
              <div v-for="group in managedGroups" :key="group.id" class="cag-group-card">
                <div class="cag-group-card-top">
                  <div class="cag-avatar lg" :style="getGroupAvatarStyle(group)">
                    <template v-if="!hasGroupAvatar(group)">{{ getGroupAvatarLetter(group) }}</template>
                  </div>
                  <div class="cag-group-card-info">
                    <div class="cag-group-card-name">
                      {{ group.name }}
                      <span class="cag-tag owner">群主</span>
                    </div>
                    <div class="cag-group-meta">
                      <span><i class="fas fa-users"></i> {{ group.totalMembers }} 人</span>
                      <span><i class="fas fa-clock"></i> {{ formatDate(group.createdAt) }}</span>
                    </div>
                  </div>
                </div>
                <div v-if="group.description" class="cag-group-desc">{{ group.description }}</div>
                <div class="cag-group-card-actions">
                  <button class="cag-btn primary" @click="openGroupChat(group.id)">
                    <i class="fas fa-comment"></i> 聊天
                  </button>
                  <button class="cag-btn ghost" @click="openGroupSettings(group)">
                    <i class="fas fa-sliders-h"></i> 群设置
                  </button>
                  <button class="cag-btn ghost" @click="openManageMembers(group.id)">
                    <i class="fas fa-user-cog"></i> 管理
                  </button>
                  <button class="cag-btn ghost danger-text" @click="showDisbandConfirmation(group)">
                    <i class="fas fa-trash-alt"></i> 解散
                  </button>
                </div>
              </div>
            </div>
            <div v-if="managedGroupsLoadingMore" class="cag-list-more-hint">
              <i class="fas fa-spinner fa-spin"></i> 加载更多...
            </div>
            <div
                v-else-if="managedGroupsHasMore && !isLoadingManagedGroups"
                class="cag-list-more-hint clickable"
                @click="loadMoreManagedGroups"
            >
              加载更多
            </div>
          </div>

          <!-- 我的申请 -->
          <div v-else-if="groupSubTab === 'my-requests'" class="cag-panel">
            <div v-if="isLoadingMyRequests" class="cag-empty">
              <i class="fas fa-spinner fa-spin cag-spinner"></i>
              <p>加载中...</p>
            </div>
            <div v-else-if="myRequests.length === 0" class="cag-empty">
              <i class="fas fa-inbox"></i>
              <p>没有待处理的申请</p>
            </div>
            <div v-else class="cag-list">
              <div v-for="request in myRequests" :key="request.id" class="cag-request-row">
                <div class="cag-avatar-wrap">
                  <div class="cag-avatar" :style="getGroupAvatarStyle(request)">
                    <template v-if="!hasGroupAvatar(request)">{{ getGroupAvatarLetter(request) }}</template>
                  </div>
                </div>
                <div class="cag-request-info">
                  <span class="cag-request-name">{{ request.groupName }}</span>
                  <span class="cag-request-text">群主：{{ request.groupOwnerNickname || request.groupOwner }}</span>
                  <span class="cag-request-time">申请时间：{{ formatDate(request.createdAt) }}</span>
                </div>
                <div class="cag-request-actions">
                  <button class="cag-btn ghost danger-text" @click="cancelJoinRequest(request.id)">
                    <i class="fas fa-times"></i> 取消申请
                  </button>
                </div>
              </div>
            </div>
          </div>

          <!-- 待处理申请 -->
          <div v-else-if="groupSubTab === 'pending-requests'" class="cag-panel">
            <div v-if="isLoadingPendingRequests" class="cag-empty">
              <i class="fas fa-spinner fa-spin cag-spinner"></i>
              <p>加载中...</p>
            </div>
            <div v-else-if="pendingRequests.length === 0" class="cag-empty">
              <i class="fas fa-inbox"></i>
              <p>没有待处理的申请</p>
            </div>
            <div v-else class="cag-list">
              <div v-for="request in pendingRequests" :key="request.id" class="cag-request-row">
                <div class="cag-avatar-wrap">
                  <div class="cag-avatar" :style="getAvatarStyle(request.applicant)">
                    <template v-if="!avatarCache[request.applicant]">
                      {{ getAvatarLetter(request.applicantNickname || request.applicant) }}
                    </template>
                  </div>
                </div>
                <div class="cag-request-info">
                  <span class="cag-request-name">
                    <strong>{{ request.applicantNickname || request.applicant }}</strong> 申请加入 <strong>{{ request.groupName }}</strong>
                  </span>
                  <span class="cag-request-time">申请时间：{{ formatDate(request.createdAt) }}</span>
                </div>
                <div class="cag-request-actions">
                  <button class="cag-btn primary" @click="handleJoinRequest(request.id, true)">
                    <i class="fas fa-check"></i> 接受
                  </button>
                  <button class="cag-btn ghost" @click="handleJoinRequest(request.id, false)">
                    <i class="fas fa-times"></i> 拒绝
                  </button>
                </div>
              </div>
            </div>
          </div>
        </template>
      </div>

      <!-- ==================== 弹窗（遮罩覆盖整个通讯录页面，仍在 MainLayout 框架内） ==================== -->
      <!-- 添加好友弹窗 -->
      <div v-if="showAddFriendModal" class="cag-modal fullscreen" @click="onModalOverlayClick($event, 'addFriend')">
        <div class="cag-modal-content fullscreen">
          <div class="cag-modal-header">
            <h2><i class="fas fa-user-plus"></i> 添加好友</h2>
            <button class="cag-modal-close" @click="closeAddFriendModal">
              <i class="fas fa-times"></i>
            </button>
          </div>
          <div class="cag-modal-body">
            <div class="cag-search-bar">
              <i class="fas fa-search"></i>
              <input
                  type="text"
                  v-model="addFriendSearchInput"
                  placeholder="输入账户号或昵称搜索您想添加的好友"
                  @keydown="handleAddFriendSearchKeydown"
                  @input="handleAddFriendSearchInput"
              >
              <button
                  class="cag-btn primary sm"
                @click="searchUsers()"
                :disabled="isSearchingUsers || !addFriendSearchInput.trim()"
              >
                <i v-if="isSearchingUsers" class="fas fa-spinner fa-spin"></i>
                <span v-else>搜索</span>
              </button>
            </div>

            <!-- 推荐用户 -->
            <template v-if="!hasSearched">
              <div v-if="isLoadingRecommend" class="cag-empty sm">
                <i class="fas fa-spinner fa-spin cag-spinner"></i>
                <p>加载推荐用户...</p>
              </div>
              <div v-else-if="recommendedUsers.length === 0" class="cag-empty sm">
                <i class="fas fa-user-friends"></i>
                <p>暂无推荐用户</p>
                <span class="cag-empty-hint">试试直接搜索账户号或昵称</span>
              </div>
              <template v-else>
                <div class="cag-results-header">
                  <span><i class="fas fa-wand-magic-sparkles"></i> 为你推荐</span>
                  <button class="cag-text-btn" @click="fetchRecommendedUsers(1, true)" :disabled="isLoadingRecommend">
                    <i class="fas fa-refresh" :class="{ 'fa-spin': isLoadingRecommend }"></i> 换一批
                  </button>
                </div>
                <div class="cag-card-grid">
                  <div v-for="user in recommendedUsers" :key="user.username" class="cag-entity-card">
                    <div class="cag-entity-card-top" @click="viewUserProfile(user.username)">
                      <div class="cag-avatar-wrap">
                        <div class="cag-avatar xl" :style="getAvatarStyle(user.username)">
                          <template v-if="!avatarCache[user.username]">
                            {{ getAvatarLetter(user) }}
                          </template>
                        </div>
                        <span class="cag-status-dot" :class="user.online ? 'online' : 'offline'"></span>
                      </div>
                      <div class="cag-entity-card-info">
                        <div class="cag-entity-card-name">{{ user.nickname || user.username }}</div>
                        <div class="cag-entity-card-desc">{{ user.bio || (user.online ? '在线' : '离线') }}</div>
                        <div class="cag-entity-card-meta">
                          <span v-if="user.region"><i class="fas fa-map-marker-alt"></i> {{ user.region }}</span>
                          <span v-if="user.titleName" class="cag-tag level">{{ user.titleName }}</span>
                        </div>
                      </div>
                    </div>
                    <div class="cag-entity-card-actions">
                      <button v-if="user.isCurrentUser" class="cag-btn ghost sm" disabled>当前用户</button>
                      <button v-else-if="user.isFriend" class="cag-btn ghost sm" disabled>
                        <i class="fas fa-check"></i> 已是好友
                      </button>
                      <button v-else class="cag-btn primary sm" @click="sendFriendRequest(user.username)">
                        <i class="fas fa-user-plus"></i> 添加
                      </button>
                    </div>
                  </div>
                </div>
                <CagPager
                    :page="recommendPage"
                    :has-next="recommendHasMore"
                    :loading="isLoadingRecommend"
                    @change="fetchRecommendedUsers($event)"
                />
              </template>
            </template>

            <!-- 搜索结果 -->
            <template v-else>
              <div v-if="isSearchingUsers" class="cag-empty sm">
                <i class="fas fa-spinner fa-spin cag-spinner"></i>
                <p>搜索中...</p>
              </div>
              <div v-else-if="searchResults.length === 0" class="cag-empty sm">
                <i class="fas fa-search-minus"></i>
                <p>未找到匹配的用户</p>
              </div>
              <template v-else>
                <div class="cag-results-header">
                  <span>共找到 <strong>{{ userSearchTotal }}</strong> 个用户</span>
                </div>
                <div class="cag-card-grid">
                  <div v-for="user in searchResults" :key="user.username" class="cag-entity-card">
                    <div class="cag-entity-card-top" @click="viewUserProfile(user.username)">
                      <div class="cag-avatar-wrap">
                        <div class="cag-avatar xl" :style="getAvatarStyle(user.username)">
                          <template v-if="!avatarCache[user.username]">
                            {{ getAvatarLetter(user) }}
                          </template>
                        </div>
                        <span class="cag-status-dot" :class="user.online ? 'online' : 'offline'"></span>
                      </div>
                      <div class="cag-entity-card-info">
                        <div class="cag-entity-card-name">{{ user.nickname || user.username }}</div>
                        <div class="cag-entity-card-desc">{{ user.online ? '在线' : '离线' }}</div>
                      </div>
                    </div>
                    <div class="cag-entity-card-actions">
                      <button v-if="user.isCurrentUser" class="cag-btn ghost sm" disabled>当前用户</button>
                      <button v-else-if="user.isFriend" class="cag-btn ghost sm" disabled>
                        <i class="fas fa-check"></i> 已是好友
                      </button>
                      <button v-else-if="user.requestPending" class="cag-btn ghost sm" disabled title="好友请求已发出，等待对方确认">
                        <i class="fas fa-clock"></i> 已申请
                      </button>
                      <button v-else-if="user.requestedMe" class="cag-btn ghost sm" disabled title="对方已向您发出好友请求，请到好友通知里处理">
                        <i class="fas fa-envelope-open-text"></i> 待你确认
                      </button>
                      <button v-else class="cag-btn primary sm" @click="sendFriendRequest(user.username)">
                        <i class="fas fa-user-plus"></i> 添加
                      </button>
                    </div>
                  </div>
                </div>
                <CagPager
                    :page="userSearchPage"
                    :total-pages="userSearchTotalPages"
                    :loading="isSearchingUsers"
                    @change="searchUsers($event)"
                />
              </template>
            </template>
          </div>
        </div>
      </div>

      <!-- 加入群聊弹窗 -->
      <div v-if="showJoinGroupModal" class="cag-modal fullscreen" @click="onModalOverlayClick($event, 'joinGroup')">
        <div class="cag-modal-content fullscreen">
          <div class="cag-modal-header">
            <h2><i class="fas fa-users"></i> 加入群聊</h2>
            <button class="cag-modal-close" @click="closeJoinGroupModal">
              <i class="fas fa-times"></i>
            </button>
          </div>
          <div class="cag-modal-body">
            <div class="cag-search-bar">
              <i class="fas fa-search"></i>
              <input
                  type="text"
                  v-model="joinGroupSearchInput"
                  placeholder="输入群聊名称搜索您想加入的群聊"
                  @keydown="handleJoinGroupSearchKeydown"
              >
              <button
                  class="cag-btn primary sm"
                @click="searchGroups()"
                :disabled="isSearchingGroups || !joinGroupSearchInput.trim()"
              >
                <i v-if="isSearchingGroups" class="fas fa-spinner fa-spin"></i>
                <span v-else>搜索</span>
              </button>
            </div>

            <div v-if="!hasSearchedGroups" class="cag-empty sm">
              <i class="fas fa-search"></i>
              <p>搜索并加入群聊</p>
              <span class="cag-empty-hint">输入群聊名称，查找您想加入的群</span>
            </div>
            <div v-else-if="isSearchingGroups" class="cag-empty sm">
              <i class="fas fa-spinner fa-spin cag-spinner"></i>
              <p>搜索中...</p>
            </div>
            <div v-else-if="groupSearchResults.length === 0" class="cag-empty sm">
              <i class="fas fa-search-minus"></i>
              <p>未找到匹配的群聊</p>
            </div>
            <template v-else>
              <div class="cag-results-header">
                <span>共找到 <strong>{{ groupSearchTotal }}</strong> 个群聊</span>
              </div>
              <div class="cag-card-grid">
                <div v-for="group in groupSearchResults" :key="group.id" class="cag-group-card">
                  <div class="cag-group-card-top">
                    <div class="cag-avatar lg" :style="getGroupAvatarStyle(group)">
                      <template v-if="!hasGroupAvatar(group)">{{ getGroupAvatarLetter(group) }}</template>
                    </div>
                    <div class="cag-group-card-info">
                      <div class="cag-group-card-name">
                        {{ group.name }}
                        <span v-if="group.isFull" class="cag-tag full">已满</span>
                      </div>
                      <div class="cag-group-meta">
                        <span><i class="fas fa-users"></i> {{ group.totalMembers }} 人</span>
                        <span><i class="fas fa-user"></i> {{ group.ownerNickname || group.owner }}</span>
                      </div>
                    </div>
                  </div>
                  <div v-if="group.description" class="cag-group-desc">{{ group.description }}</div>
                  <div class="cag-group-card-actions">
                    <button v-if="group.isFull" class="cag-btn ghost" disabled>
                      <i class="fas fa-ban"></i> 已满
                    </button>
                    <button v-else class="cag-btn primary" @click="requestJoinGroup(group.id)">
                      <i class="fas fa-paper-plane"></i> 申请加入
                    </button>
                  </div>
                </div>
              </div>
              <CagPager
                  :page="groupSearchPage"
                  :total-pages="groupSearchTotalPages"
                  :loading="isSearchingGroups"
                  @change="searchGroups($event)"
              />
            </template>
          </div>
        </div>
      </div>

      <!-- 创建群聊弹窗 -->
      <div v-if="showCreateModal" class="cag-modal fullscreen" @click="onModalOverlayClick($event, 'create')">
        <div class="cag-modal-content fullscreen">
          <div class="cag-modal-header">
            <h2><i class="fas fa-plus-circle"></i> 创建新群聊</h2>
            <button class="cag-modal-close" @click="closeCreateModal">
              <i class="fas fa-times"></i>
            </button>
          </div>
          <div class="cag-modal-body">
            <div class="cag-create-grid">
              <!-- 群头像 -->
              <section class="cag-create-card">
                <h3 class="cag-create-card-title">群头像</h3>
                <div class="cag-avatar-uploader" @click="triggerCreateAvatar">
                  <div class="cag-avatar xl" :style="getCreateAvatarStyle()">
                    <template v-if="!createGroupAvatarPreview">
                      {{ getGroupAvatarLetter(createGroupName || '群') }}
                    </template>
                  </div>
                  <div class="cag-avatar-uploader-mask">
                    <i class="fas fa-camera"></i>
                  </div>
                </div>
                <input
                    ref="createAvatarInputRef"
                    type="file"
                    accept="image/*"
                    class="cag-hidden-file"
                    @change="onCreateAvatarChange"
                >
                <p class="cag-form-hint">点击上传，支持 JPG / PNG / WEBP；创建后可在「群设置」里更换</p>
              </section>

              <!-- 群资料 -->
              <section class="cag-create-card">
                <h3 class="cag-create-card-title">群资料</h3>
                <div class="cag-form-group">
                  <label>群聊名称</label>
                  <input type="text" v-model="createGroupName" placeholder="输入群聊名称" class="cag-form-input">
                </div>
                <div class="cag-form-group">
                  <label>群聊介绍（可选）</label>
                  <textarea
                      v-model="createGroupDesc"
                      rows="4"
                      maxlength="500"
                      placeholder="介绍一下这个群是做什么的"
                      class="cag-form-input"
                  ></textarea>
                </div>
              </section>

              <!-- 邀请好友（卡片 + 分页） -->
              <section class="cag-create-card span-all">
                <div class="cag-results-header">
                  <span>邀请好友入群（已选 <strong>{{ createGroupMembers.length }}</strong> 人）</span>
                  <input class="cag-inline-input" v-model="inviteSearch" placeholder="搜索好友">
                </div>
                <div v-if="isLoading" class="cag-empty sm">
                  <i class="fas fa-spinner fa-spin cag-spinner"></i>
                  <p>加载好友列表...</p>
                </div>
                <div v-else-if="allContacts.length === 0" class="cag-empty sm">
                  <i class="fas fa-user-friends"></i>
                  <p>还没有好友可以邀请</p>
                </div>
                <div v-else-if="pagedInviteCandidates.length === 0" class="cag-empty sm">
                  <i class="fas fa-search-minus"></i>
                  <p>没有匹配的好友</p>
                </div>
                <template v-else>
                  <div class="cag-card-grid sm">
                    <div
                        v-for="contact in pagedInviteCandidates"
                        :key="contact.username"
                        class="cag-entity-card selectable"
                        :class="{ selected: isInvitee(contact.username) }"
                        @click="toggleInvitee(contact.username)"
                    >
                      <div class="cag-entity-card-top">
                        <div class="cag-avatar-wrap">
                          <div class="cag-avatar xl" :style="getAvatarStyle(contact.username)">
                            <template v-if="!avatarCache[contact.username]">
                              {{ getAvatarLetter(contact) }}
                            </template>
                          </div>
                          <span class="cag-status-dot" :class="contact.online ? 'online' : 'offline'"></span>
                        </div>
                        <div class="cag-entity-card-info">
                          <div class="cag-entity-card-name">{{ contact.nickname || contact.username }}</div>
                          <div class="cag-entity-card-desc">{{ contact.online ? '在线' : '离线' }}</div>
                        </div>
                      </div>
                      <div class="cag-entity-card-actions">
                        <span class="cag-pick-flag">
                          <i :class="isInvitee(contact.username) ? 'fas fa-check-square' : 'far fa-square'"></i>
                          {{ isInvitee(contact.username) ? '已选择' : '点击选择' }}
                        </span>
                      </div>
                    </div>
                  </div>
                  <CagPager
                      :page="safeInvitePage"
                      :total-pages="inviteTotalPages"
                      @change="invitePage = $event"
                  />
                </template>
              </section>
            </div>
          </div>
          <div class="cag-modal-footer">
            <button class="cag-btn ghost" @click="closeCreateModal">取消</button>
            <button class="cag-btn primary" :disabled="isCreatingGroup" @click="createGroup">
              <i v-if="isCreatingGroup" class="fas fa-spinner fa-spin"></i>
              <i v-else class="fas fa-check"></i> 创建群聊
            </button>
          </div>
        </div>
      </div>

      <!-- 群设置弹窗（仅群主：头像 + 群介绍） -->
      <div v-if="showGroupSettingsModal" class="cag-modal fullscreen" @click="onModalOverlayClick($event, 'settings')">
        <div class="cag-modal-content fullscreen">
          <div class="cag-modal-header">
            <h2><i class="fas fa-sliders-h"></i> 群设置 · {{ settingsGroupName }}</h2>
            <button class="cag-modal-close" @click="closeGroupSettings">
              <i class="fas fa-times"></i>
            </button>
          </div>
          <div class="cag-modal-body">
            <div class="cag-create-grid">
              <section class="cag-create-card">
                <h3 class="cag-create-card-title">群头像</h3>
                <div class="cag-avatar-uploader" @click="triggerSettingsAvatar">
                  <div class="cag-avatar xl" :style="getSettingsAvatarStyle()">
                    <template v-if="!settingsAvatarPreview">
                      {{ getGroupAvatarLetter(settingsGroupName) }}
                    </template>
                  </div>
                  <div class="cag-avatar-uploader-mask">
                    <i class="fas fa-camera"></i>
                  </div>
                </div>
                <input
                    ref="settingsAvatarInputRef"
                    type="file"
                    accept="image/*"
                    class="cag-hidden-file"
                    @change="onSettingsAvatarChange"
                >
                <p class="cag-form-hint">仅群主可上传，支持 JPG / PNG / WEBP</p>
              </section>

              <section class="cag-create-card">
                <h3 class="cag-create-card-title">群聊介绍</h3>
                <div class="cag-form-group">
                  <textarea
                      v-model="settingsDesc"
                      rows="6"
                      maxlength="500"
                      placeholder="介绍一下这个群是做什么的"
                      class="cag-form-input"
                  ></textarea>
                </div>
                <p class="cag-form-hint">群介绍会展示在群聊资料与加入群聊的搜索结果中</p>
              </section>

              <!-- 群机器人：只有群主能开/关；管理员停用角色时这里只剩一行说明 -->
              <section class="cag-create-card cag-bot-card">
                <h3 class="cag-create-card-title"><i class="fas fa-robot"></i> 群机器人 · 小悠</h3>

                <div v-if="botLoading" class="cag-bot-loading">
                  <i class="fas fa-spinner fa-spin"></i> 读取中...
                </div>

                <div v-else-if="!botInfo" class="cag-bot-loading">
                  暂时无法读取小悠状态
                </div>

                <div v-else class="cag-bot-row">
                  <div class="cag-bot-avatar"><i class="fas fa-robot"></i></div>
                  <div class="cag-bot-meta">
                    <div class="cag-bot-name">
                      {{ botInfo.roleName || '小悠' }}
                      <span class="cag-bot-badge">AI</span>
                    </div>
                    <p class="cag-bot-desc">
                      开启后群内所有成员都能在群聊里召唤小悠，它会读最近 30 条消息顺着话题接一句。
                      同一群两次召唤间隔 {{ botInfo.cooldownSeconds }} 秒。
                    </p>
                    <p class="cag-bot-hint" :class="{ warn: !botInfo.available }">
                      <i class="fas" :class="botStatusIcon"></i> {{ botStatusText }}
                    </p>
                  </div>
                  <div class="cag-bot-actions">
                    <button
                      v-if="botInfo.bound && botInfo.enabled"
                      class="cag-btn ghost danger-text sm"
                      :disabled="botSaving"
                      @click="removeBot"
                    >
                      <i v-if="botSaving" class="fas fa-spinner fa-spin"></i>
                      <i v-else class="fas fa-power-off"></i> 移除
                    </button>
                    <button
                      v-else
                      class="cag-btn primary sm"
                      :disabled="botSaving || !canEnableBot"
                      @click="enableBot"
                    >
                      <i v-if="botSaving" class="fas fa-spinner fa-spin"></i>
                      <i v-else class="fas fa-plus"></i>
                      {{ botInfo.bound ? '重新开启' : '开启' }}
                    </button>
                  </div>
                </div>
              </section>
            </div>
          </div>
          <div class="cag-modal-footer">
            <button class="cag-btn ghost" @click="closeGroupSettings">取消</button>
            <button class="cag-btn primary" :disabled="isSavingGroupInfo" @click="saveGroupSettings">
              <i v-if="isSavingGroupInfo" class="fas fa-spinner fa-spin"></i>
              <i v-else class="fas fa-save"></i> 保存
            </button>
          </div>
        </div>
      </div>

      <!-- 群成员弹窗：群主=管理（可踢人），普通成员=只看 -->
      <div v-if="showMembersModal" class="cag-modal" @click="onModalOverlayClick($event, 'members')">
        <div class="cag-modal-content">
          <div class="cag-modal-header">
            <h2>
              <i :class="membersMode === 'manage' ? 'fas fa-user-cog' : 'fas fa-users'"></i>
              {{ membersMode === 'manage' ? '管理群成员' : '查看群成员' }}
            </h2>
            <button class="cag-modal-close" @click="showMembersModal = false">
              <i class="fas fa-times"></i>
            </button>
          </div>
          <div v-if="membersTotal > 0" class="cag-members-summary">
            共 <strong>{{ membersTotal }}</strong> 位成员 · 点击头像查看资料
          </div>
          <div class="cag-modal-body">
            <div v-if="isLoadingMembers" class="cag-empty sm">
              <i class="fas fa-spinner fa-spin cag-spinner"></i>
              <p>加载中...</p>
            </div>
            <div v-else-if="groupMembers.length === 0" class="cag-empty sm">
              <i class="fas fa-users-slash"></i>
              <p>没有成员</p>
            </div>
            <div v-else class="cag-member-list" @scroll="onMembersScroll">
              <div v-for="member in groupMembers" :key="member.username" class="cag-member-item">
                <div
                  class="cag-member-main"
                  @click="viewMemberProfile(member.username)"
                  title="查看该用户的个人资料"
                >
                  <div class="cag-avatar sm" :style="getAvatarStyle(member.username)">
                    <template v-if="!avatarCache[member.username]">
                      {{ getAvatarLetter(member) }}
                    </template>
                  </div>
                  <div class="cag-member-info">
                    <span class="cag-member-name">{{ member.nickname || member.username }}</span>
                    <span v-if="member.isOwner" class="cag-tag owner">群主</span>
                    <span v-if="member.isSelf" class="cag-tag self">我</span>
                  </div>
                  <i class="fas fa-chevron-right cag-member-arrow"></i>
                </div>
                <button
                  v-if="membersMode === 'manage' && !member.isOwner && !member.isSelf"
                  class="cag-btn ghost danger-text sm"
                  @click.stop="kickMember(member.username)"
                >
                  <i class="fas fa-user-minus"></i> 踢出
                </button>
              </div>
              <div v-if="membersLoadingMore" class="cag-list-more-hint">
                <i class="fas fa-spinner fa-spin"></i> 加载更多...
              </div>
              <div v-else-if="membersHasMore" class="cag-list-more-hint">
                向下滚动加载更多
              </div>
              <div v-else class="cag-list-more-hint">已显示全部 {{ membersTotal }} 位成员</div>
            </div>
          </div>
          <div class="cag-modal-footer">
            <button class="cag-btn ghost" @click="showMembersModal = false">关闭</button>
          </div>
        </div>
      </div>

      <!-- 退出/解散确认弹窗 -->
      <div v-if="showLeaveModal" class="cag-modal" @click="onConfirmationOverlayClick($event, 'leave')">
        <div class="cag-modal-content confirm">
          <div class="cag-confirm-body">
            <div class="cag-confirm-icon danger">
              <i class="fas fa-exclamation-circle"></i>
            </div>
            <h3>{{ leaveTargetIsOwner ? '确认解散群聊' : '确认退出群聊' }}</h3>
            <p>{{ leaveTargetIsOwner ? '确定要解散「' + leaveTargetName + '」吗？该群的所有数据将被删除，且不可恢复。' : '确定要退出「' + leaveTargetName + '」吗？' }}</p>
          </div>
          <div class="cag-modal-footer">
            <button class="cag-btn ghost" @click="showLeaveModal = false">取消</button>
            <button class="cag-btn danger" @click="confirmLeaveGroup">{{ leaveTargetIsOwner ? '确认解散' : '确认退出' }}</button>
          </div>
        </div>
      </div>

      <!-- 删除好友确认弹窗 -->
      <div v-if="showDeleteModal" class="cag-modal" @click="onConfirmationOverlayClick($event, 'delete')">
        <div class="cag-modal-content confirm">
          <div class="cag-confirm-body">
            <div class="cag-confirm-icon danger">
              <i class="fas fa-trash-alt"></i>
            </div>
            <h3>确认删除好友</h3>
            <p>确定要删除好友「{{ confirmTarget }}」吗？此操作不可恢复。</p>
          </div>
          <div class="cag-modal-footer">
            <button class="cag-btn ghost" @click="showDeleteModal = false">取消</button>
            <button class="cag-btn danger" @click="deleteContact">确认删除</button>
          </div>
        </div>
      </div>

      <!-- 拉黑确认弹窗 -->
      <div v-if="showBlockModal" class="cag-modal" @click="onConfirmationOverlayClick($event, 'block')">
        <div class="cag-modal-content confirm">
          <div class="cag-confirm-body">
            <div class="cag-confirm-icon warn">
              <i class="fas fa-ban"></i>
            </div>
            <h3>确认拉黑</h3>
            <p>确定要拉黑「{{ confirmTarget }}」吗？拉黑后将无法接收对方的消息。</p>
          </div>
          <div class="cag-modal-footer">
            <button class="cag-btn ghost" @click="showBlockModal = false">取消</button>
            <button class="cag-btn danger" @click="blockUser">确认拉黑</button>
          </div>
        </div>
      </div>

      <!-- 解除拉黑弹窗 -->
      <div v-if="showUnblockModal" class="cag-modal" @click="onConfirmationOverlayClick($event, 'unblock')">
        <div class="cag-modal-content confirm">
          <div class="cag-confirm-body">
            <div class="cag-confirm-icon ok">
              <i class="fas fa-user-check"></i>
            </div>
            <h3>解除拉黑</h3>
            <p>确定要解除对「{{ confirmTarget }}」的拉黑吗？</p>
          </div>
          <div class="cag-modal-footer">
            <button class="cag-btn ghost" @click="showUnblockModal = false">取消</button>
            <button class="cag-btn primary" @click="unblockUser">解除拉黑</button>
          </div>
        </div>
      </div>
    </main>

    <!-- 全局消息 -->
    <transition name="cag-toast">
      <div v-if="globalMessage" class="cag-toast" :class="globalMessageType" v-html="globalMessage"></div>
    </transition>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, watch, inject } from 'vue'
import { api } from '@/js/common/api-client.js'
import { useScrollPagedList, watchDebounced } from '@/js/common/use-scroll-paged-list.js'
import CagPager from '@/components/CagPager.vue'

const navigateTo = inject('navigateTo')
const mainTab = ref('contacts')

// ==================== 左侧导航 ====================
const navSections = [
  {
    label: '好友',
    items: [
      {
        key: 'friend-list',
        main: 'contacts',
        sub: 'contacts',
        title: '好友列表',
        icon: 'fas fa-user-friends',
        desc: () => `${contactsTotal.value} 位好友`,
      },
      {
        key: 'friend-requests',
        main: 'contacts',
        sub: 'requests',
        title: '好友请求',
        icon: 'fas fa-user-plus',
        badge: () => friendRequests.value.length,
        desc: () => `${friendRequests.value.length} 条待处理请求`,
      },
      {
        key: 'blacklist',
        main: 'contacts',
        sub: 'blacklist',
        title: '黑名单',
        icon: 'fas fa-ban',
        desc: () => `${blacklistUsers.value.length} 位已拉黑用户`,
      },
    ],
  },
  {
    label: '群组',
    items: [
      {
        key: 'my-groups',
        main: 'groups',
        sub: 'my-groups',
        title: '我的群聊',
        icon: 'fas fa-users',
        desc: () => `已加入 ${myGroupsTotal.value} 个群聊`,
      },
      {
        key: 'managed-groups',
        main: 'groups',
        sub: 'managed-groups',
        title: '我管理的群聊',
        icon: 'fas fa-crown',
        desc: () => `由你创建 ${managedGroupsTotal.value} 个群聊`,
      },
      {
        key: 'my-requests',
        main: 'groups',
        sub: 'my-requests',
        title: '我的申请',
        icon: 'fas fa-paper-plane',
        desc: () => `${myRequests.value.length} 条加入申请等待处理`,
      },
      {
        key: 'pending-requests',
        main: 'groups',
        sub: 'pending-requests',
        title: '待处理申请',
        icon: 'fas fa-inbox',
        badge: () => pendingRequests.value.length,
        desc: () => `${pendingRequests.value.length} 条申请需要你审核`,
      },
    ],
  },
]

const flatNav = computed(() => navSections.flatMap(section => section.items))

const currentNav = computed(() =>
    flatNav.value.find(item =>
        mainTab.value === item.main &&
        (item.main === 'contacts' ? contactSubTab.value : groupSubTab.value) === item.sub
    ) || flatNav.value[0]
)

function switchNav(item) {
  const prevMain = mainTab.value
  mainTab.value = item.main
  if (item.main === 'contacts') {
    if (prevMain !== 'contacts') loadContacts()
    contactSubTab.value = item.sub
    if (item.sub === 'requests') loadFriendRequests()
    if (item.sub === 'blacklist') loadBlacklist()
  } else {
    groupSubTab.value = item.sub
    if (item.sub === 'my-groups') loadMyGroups()
    if (item.sub === 'managed-groups') loadManagedGroups()
    if (item.sub === 'my-requests') loadMyRequests()
    if (item.sub === 'pending-requests') loadPendingRequests()
  }
}

// ==================== 好友模块 ====================
const statusFilters = [
  { key: 'all', label: '全部', icon: 'fas fa-users' },
  { key: 'online', label: '在线', icon: 'fas fa-circle online-icon' },
  { key: 'offline', label: '离线', icon: 'fas fa-circle offline-icon' },
]

const contactSubTab = ref('contacts')
const addFriendSearchInput = ref('')
const friendSearch = ref('')
const currentFilter = ref('all')
const friendRequests = ref([])
const blacklistUsers = ref([])
const searchResults = ref([])
const collapsedGroups = ref([])
const avatarCache = reactive({})
/** 账户号 -> 昵称：只在拿不到接口返回的昵称字段时兜底（如群成员操作回调） */
const contactNicknames = reactive({})

/** 好友列表分页拉取：后端 /v1/contacts/list 支持 page/size/keyword */
async function fetchContactPage({ page, size }) {
  const body = { page, size }
  const keyword = friendSearch.value.trim()
  if (keyword) body.keyword = keyword

  const response = await api.post('/v1/contacts/list', body)
  if (!response.ok) throw new Error('加载好友失败')
  const data = await response.json().catch(() => null)
  // 接口可能返回数组，也可能返回分页对象
  const pageData = Array.isArray(data)
      ? { records: data, page, total: data.length, size, totalPages: 1 }
      : (data || {})

  return { ...pageData, records: pageData.records || [] }
}

const {
  items: allContacts,
  loading: isLoading,
  loadingMore: contactsLoadingMore,
  hasMore: contactsHasMore,
  total: contactsTotal,
  reload: reloadContacts,
  loadMore: loadMoreContacts,
  loadAllRemaining: loadAllRemainingContacts,
  onScroll: onContactsScroll
} = useScrollPagedList({
  fetchPage: fetchContactPage,
  keyOf: contact => contact.username,
  afterLoad: ({ items }) => {
    items.forEach(c => { if (c.username) fetchAvatar(c.username) })
  },
  onError: () => showMessage('<i class="fas fa-exclamation-circle"></i> 加载好友失败', false)
})

watchDebounced(friendSearch, () => { reloadContacts() }, 300)

/** 右侧内容区滚动：按当前栏目触发对应列表的下一页 */
function onMainBodyScroll(event) {
  const key = currentNav.value.key
  if (key === 'friend-list') onContactsScroll(event)
  else if (key === 'my-groups') onMyGroupsScroll(event)
  else if (key === 'managed-groups') onManagedGroupsScroll(event)
}

const showAddFriendModal = ref(false)
const isSearchingUsers = ref(false)
const hasSearched = ref(false)
const userSearchPage = ref(1)
const userSearchTotalPages = ref(1)
const userSearchTotal = ref(0)
const USER_SEARCH_SIZE = 20
const recommendedUsers = ref([])
const isLoadingRecommend = ref(false)
const recommendSeed = ref(null)
const recommendPage = ref(1)
const recommendHasMore = ref(false)
const RECOMMEND_SIZE = 20
const showDeleteModal = ref(false)
const showBlockModal = ref(false)
const showUnblockModal = ref(false)
const confirmTarget = ref('')

// ==================== 群组模块 ====================
const groupSubTab = ref('my-groups')
const joinGroupSearchInput = ref('')
const myRequests = ref([])
const pendingRequests = ref([])
const groupSearchResults = ref([])
const groupSearchPage = ref(1)
const groupSearchTotalPages = ref(1)
const groupSearchTotal = ref(0)
const GROUP_SEARCH_SIZE = 20
/**
 * 群成员：分页拉取（后端 /groups/{id}/members 支持 page/size/keyword）。
 * 用滚动分页而不是一次拉全量：大群一次返回上千个用户名，
 * 再叠加逐条头像请求，弹窗会明显卡一下。
 */
async function fetchMembersPage({ page, size }) {
  const groupId = currentManageGroupId.value
  const response = await api.get(`/groups/${groupId}/members?page=${page}&size=${size}`)
  if (!response.ok) throw new Error('获取群成员失败')
  const data = await response.json()
  const pageData = Array.isArray(data)
      ? { records: data, page, total: data.length, size, totalPages: 1 }
      : (data || {})
  return { ...pageData, records: pageData.records || [] }
}

const {
  items: groupMembers,
  loading: isLoadingMembers,
  loadingMore: membersLoadingMore,
  hasMore: membersHasMore,
  total: membersTotal,
  reload: reloadMembers,
  loadMore: loadMoreMembers,
  onScroll: onMembersScroll
} = useScrollPagedList({
  fetchPage: fetchMembersPage,
  keyOf: member => member.username,
  afterLoad: ({ items }) => items.forEach(member => fetchAvatar(member.username)),
  onError: () => showMessage('<i class="fas fa-exclamation-circle"></i> 加载成员失败', false)
})

const isLoadingMyRequests = ref(false)
const isLoadingPendingRequests = ref(false)
async function fetchMyGroupsPage({ page, size }) {
  const response = await api.get(`/groups/my-groups?page=${page}&size=${size}`)
  if (!response.ok) throw new Error('获取群聊失败')
  const data = await response.json()
  const pageData = Array.isArray(data)
      ? { records: data, page, total: data.length, size, totalPages: 1 }
      : (data || {})
  return { ...pageData, records: pageData.records || [] }
}

/** 我管理的群聊：分页拉取 */
async function fetchManagedGroupsPage({ page, size }) {
  const response = await api.get(`/groups/managed-groups?page=${page}&size=${size}`)
  if (!response.ok) throw new Error('获取管理的群聊失败')
  const data = await response.json()
  const pageData = Array.isArray(data)
      ? { records: data, page, total: data.length, size, totalPages: 1 }
      : (data || {})
  return { ...pageData, records: pageData.records || [] }
}

const {
  items: myGroups,
  loading: isLoadingMyGroups,
  loadingMore: myGroupsLoadingMore,
  hasMore: myGroupsHasMore,
  total: myGroupsTotal,
  reload: reloadMyGroups,
  loadMore: loadMoreMyGroups,
  onScroll: onMyGroupsScroll
} = useScrollPagedList({
  fetchPage: fetchMyGroupsPage,
  keyOf: group => group.id,
  onError: () => showMessage('<i class="fas fa-exclamation-circle"></i> 加载群聊失败', false)
})

const {
  items: managedGroups,
  loading: isLoadingManagedGroups,
  loadingMore: managedGroupsLoadingMore,
  hasMore: managedGroupsHasMore,
  total: managedGroupsTotal,
  reload: reloadManagedGroups,
  loadMore: loadMoreManagedGroups,
  onScroll: onManagedGroupsScroll
} = useScrollPagedList({
  fetchPage: fetchManagedGroupsPage,
  keyOf: group => group.id,
  onError: () => showMessage('<i class="fas fa-exclamation-circle"></i> 加载管理的群聊失败', false)
})

/** 群成员弹窗模式：manage=群主管理（可踢人），view=普通成员只看 */
const membersMode = ref('view')

const showJoinGroupModal = ref(false)
const isSearchingGroups = ref(false)
const hasSearchedGroups = ref(false)
const showCreateModal = ref(false)
const showMembersModal = ref(false)
const showLeaveModal = ref(false)

const createGroupName = ref('')
const createGroupDesc = ref('')
const currentManageGroupId = ref(null)
const leaveTargetId = ref(null)
const leaveTargetName = ref('')
const leaveTargetIsOwner = ref(false)

// ---- 创建群聊：头像 / 邀请好友 ----
const createAvatarInputRef = ref(null)
const createGroupAvatarFile = ref(null)
const createGroupAvatarPreview = ref('')
const createGroupMembers = ref([])
const inviteSearch = ref('')
const invitePage = ref(1)
const INVITE_PAGE_SIZE = 12
const isCreatingGroup = ref(false)

// ---- 群设置（仅群主）----
const showGroupSettingsModal = ref(false)
const settingsAvatarInputRef = ref(null)
const settingsGroupId = ref(null)
const settingsGroupName = ref('')
const settingsDesc = ref('')
const settingsAvatarFile = ref(null)
const settingsAvatarPreview = ref('')
const isSavingGroupInfo = ref(false)

// ---- 群机器人（小悠）----
const botInfo = ref(null)
const botLoading = ref(false)
const botSaving = ref(false)

/**
 * 能否点「开启」。
 * 角色被管理员停用时不给按钮：这不是群主能解决的状态，点下去只会拿到同一句报错。
 * 人数不足时保留按钮但置灰，让群主看到还差多少人。
 */
const canEnableBot = computed(() => {
  const info = botInfo.value
  if (!info) return false
  if (info.reason === 'ROLE_DISABLED') return false
  if (info.reason === 'NOT_ENOUGH_MEMBERS') return false
  return !info.available || info.bound
})

const botStatusText = computed(() => {
  const info = botInfo.value
  if (!info) return ''
  if (info.available) {
    return info.bound && info.enabled ? '已开启，群成员可在群聊里召唤' : '可用'
  }
  return info.message || '暂不可用'
})

const botStatusIcon = computed(() => {
  const info = botInfo.value
  if (!info) return 'fa-circle-info'
  if (info.available) return 'fa-circle-check'
  if (info.reason === 'NOT_ENOUGH_MEMBERS') return 'fa-user-group'
  return 'fa-circle-exclamation'
})

// ==================== 通用 ====================
const globalMessage = ref('')
const globalMessageType = ref('success')

function showMessage(message, isSuccess) {
  globalMessage.value = message
  globalMessageType.value = isSuccess ? 'success' : 'error'
  setTimeout(() => { globalMessage.value = '' }, 3000)
}

// ==================== 好友模块逻辑 ====================
const filteredGroupedContacts = computed(() => {
  let filtered = allContacts.value

  if (currentFilter.value === 'online') {
    filtered = filtered.filter(c => c.online)
  } else if (currentFilter.value === 'offline') {
    filtered = filtered.filter(c => !c.online)
  }

  if (friendSearch.value.trim()) {
    const term = friendSearch.value.trim().toLowerCase()
    // 昵称与账户号都能命中，用户不必记得对方账户号
    filtered = filtered.filter(c =>
      (c.nickname && c.nickname.toLowerCase().includes(term)) ||
      (c.username && c.username.toLowerCase().includes(term)))
  }

  filtered = [...filtered].sort((a, b) =>
    String(a.nickname || a.username || '').localeCompare(String(b.nickname || b.username || '')))

  const groups = {}
  filtered.forEach(contact => {
    // 字母索引按展示名首字，与列表里看到的名称保持一致
    const firstChar = Array.from(contact.nickname || contact.username || '#')[0].toUpperCase()
    const key = /[A-Z]/.test(firstChar) ? firstChar : '#'
    if (!groups[key]) groups[key] = []
    groups[key].push(contact)
  })

  return Object.keys(groups)
      .sort((a, b) => {
        if (a === '#') return 1
        if (b === '#') return -1
        return a.localeCompare(b)
      })
      .map(key => ({ key, contacts: groups[key] }))
})

/**
 * 头像占位字：昵称首字优先。参数既可以是联系人/用户对象，也可以是账户号。
 * 按 Unicode 码点取首字，emoji 昵称不会被截成半个字符。
 */
function getAvatarLetter(target) {
  let name = ''
  if (target && typeof target === 'object') {
    name = target.nickname || target.username || ''
  } else if (typeof target === 'string') {
    name = contactNicknames[target] || target
  }
  return Array.from(name || '?')[0].toUpperCase()
}

function getAvatarStyle(username) {
  if (avatarCache[username]) {
    return {
      backgroundImage: `url(${avatarCache[username]})`,
      backgroundSize: 'cover',
      backgroundPosition: 'center',
    }
  }
  return {}
}

/** 存储相对路径 → 可访问地址（群头像、用户头像统一以 /uploads/ 为前缀） */
function resolveUploadUrl(path) {
  if (!path) return null
  const clean = String(path).replace(/^\/+/, '')
  if (!clean) return null
  return clean.startsWith('http') ? clean : '/uploads/' + clean
}

/** 群头像入参归一化：既能传群对象（{name, avatar}），也能直接传群名字符串 */
function normalizeGroup(item) {
  if (!item) return { name: '', avatar: null }
  if (typeof item === 'string') return { name: item, avatar: null }
  return {
    name: item.name || item.groupName || '',
    avatar: item.avatar || item.groupAvatar || null
  }
}

function hasGroupAvatar(item) {
  return Boolean(normalizeGroup(item).avatar)
}

function getGroupAvatarLetter(item) {
  return (normalizeGroup(item).name || '?').charAt(0).toUpperCase()
}

const GROUP_AVATAR_COLORS = [
  '#1a73e8', '#12b5cb', '#7b5ea7', '#e8710a', '#0b9d58',
  '#c5221f', '#a142f4', '#188038', '#1967d2', '#f9ab00',
]

/**
 * 群头像样式：有群主上传的头像就显示图片，否则按群名稳定取一个渐变色做底（配合首字）。
 */
function getGroupAvatarStyle(item) {
  const { name, avatar } = normalizeGroup(item)
  const url = resolveUploadUrl(avatar)
  if (url) {
    return {
      backgroundImage: `url(${url})`,
      backgroundSize: 'cover',
      backgroundPosition: 'center',
    }
  }
  const hash = (name || '').split('').reduce((acc, c) => acc + c.charCodeAt(0), 0)
  return { background: GROUP_AVATAR_COLORS[hash % GROUP_AVATAR_COLORS.length] }
}

async function fetchAvatar(username) {
  if (avatarCache[username] !== undefined) return avatarCache[username]
  try {
    const response = await api.get('/profile/by-username?username=' + encodeURIComponent(username))
    if (response.ok) {
      const profile = await response.json()
      // 顺带缓存昵称，供只拿到账户号的地方（如群成员操作）展示
      if (profile.nickname) contactNicknames[username] = profile.nickname
      const url = profile.avatar ? '/uploads/' + profile.avatar : null
      avatarCache[username] = url
      return url
    }
  } catch (e) {
    console.error('获取头像失败:', e)
  }
  avatarCache[username] = null
  return null
}

function setFilter(filter) {
  currentFilter.value = filter
}

function toggleGroup(key) {
  const idx = collapsedGroups.value.indexOf(key)
  if (idx > -1) {
    collapsedGroups.value.splice(idx, 1)
  } else {
    collapsedGroups.value.push(key)
  }
}

function loadContacts() {
  return reloadContacts()
}

async function loadFriendRequests() {
  try {
    const response = await api.post('/v1/contacts/request-list', {})
    const data = await response.json().catch(() => [])
    friendRequests.value = data || []
    friendRequests.value.forEach(r => { if (r.fromUser) fetchAvatar(r.fromUser) })
  } catch (error) {
    console.error('加载好友请求失败:', error)
    showMessage('<i class="fas fa-exclamation-circle"></i> 加载好友请求失败', false)
  }
}

async function loadBlacklist() {
  try {
    const response = await api.post('/v1/contacts/blacklist', {})
    const data = await response.json().catch(() => [])
    blacklistUsers.value = data || []
    blacklistUsers.value.forEach(u => { if (u.username) fetchAvatar(u.username) })
  } catch (error) {
    console.error('加载黑名单失败:', error)
    showMessage('<i class="fas fa-exclamation-circle"></i> 加载黑名单失败', false)
  }
}

/**
 * 推荐用户（分页）。
 * 后端按 seed 做确定性 shuffle：同一 seed 下翻页不重复；传 newSeed=true 表示「换一批」。
 */
async function fetchRecommendedUsers(page = 1, newSeed = false) {
  const currentUsername = localStorage.getItem('username') || ''
  const pageNum = Number.isInteger(page) && page >= 1 ? page : 1
  recommendPage.value = pageNum
  isLoadingRecommend.value = true
  recommendedUsers.value = []
  try {
    const response = await api.post('/users/recommend', {
      page: pageNum,
      currentUsername: currentUsername,
      seed: newSeed ? null : recommendSeed.value
    })
    if (!response.ok) {
      const error = await response.text().catch(() => '获取推荐用户失败')
      throw new Error(error)
    }
    const data = await response.json()
    if (newSeed || recommendSeed.value == null) {
      recommendSeed.value = data.seed || null
    }
    const users = (data.users || []).filter(u =>
        u.username !== currentUsername
    ).map(u => ({
      ...u,
      online: false,
      isCurrentUser: u.username === currentUsername,
      isFriend: false
    }))
    recommendedUsers.value = users
    // 后端不返回总数，只有「本页是否满页」可用：满页才允许继续往后翻
    recommendHasMore.value = users.length >= RECOMMEND_SIZE
    users.forEach(u => { if (u.username) fetchAvatar(u.username) })
  } catch (error) {
    console.error('获取推荐用户失败:', error)
  } finally {
    isLoadingRecommend.value = false
  }
}

async function searchUsers(page = 1) {
  const query = addFriendSearchInput.value.trim()
  if (!query) {
    hasSearched.value = false
    searchResults.value = []
    return
  }
  // 防御：事件对象等非数字入参一律兜底为第 1 页
  const pageNum = Number.isInteger(page) && page >= 1 ? page : 1
  hasSearched.value = true
  isSearchingUsers.value = true
  searchResults.value = []
  try {
    const response = await api.post('/v1/contacts/search', {
      searchQuery: query,
      page: pageNum,
      size: USER_SEARCH_SIZE,
    })
    if (!response.ok) {
      const error = await response.text().catch(() => '搜索用户失败')
      throw new Error(error)
    }
    const data = await response.json()
    searchResults.value = data.records || []
    userSearchPage.value = data.page || 1
    userSearchTotalPages.value = data.totalPages || 1
    userSearchTotal.value = data.total != null ? data.total : searchResults.value.length
    searchResults.value.forEach(u => { if (u.username) fetchAvatar(u.username) })
  } catch (error) {
    console.error('搜索用户失败:', error)
    showMessage('<i class="fas fa-exclamation-circle"></i> ' + error.message, false)
  } finally {
    isSearchingUsers.value = false
  }
}

function handleAddFriendSearchKeydown(e) {
  if (e.key === 'Enter') searchUsers()
}

function handleAddFriendSearchInput() {
  if (!addFriendSearchInput.value.trim()) {
    hasSearched.value = false
    searchResults.value = []
  }
}

function openAddFriendModal() {
  addFriendSearchInput.value = ''
  searchResults.value = []
  hasSearched.value = false
  isSearchingUsers.value = false
  userSearchPage.value = 1
  userSearchTotalPages.value = 1
  userSearchTotal.value = 0
  recommendedUsers.value = []
  recommendSeed.value = null
  recommendPage.value = 1
  recommendHasMore.value = false
  showAddFriendModal.value = true
  fetchRecommendedUsers(1, true)
}

function closeAddFriendModal() {
  showAddFriendModal.value = false
}

async function sendFriendRequest(toUsername) {
  try {
    const response = await api.post('/v1/contacts/send-request', { targetUsername: toUsername })
    if (!response.ok) {
      const errorMessage = await response.text().catch(() => '发送好友请求失败')
      throw new Error(errorMessage)
    }
    const message = await response.text()
    showMessage('<i class="fas fa-check-circle"></i> ' + message, true)
    showAddFriendModal.value = false
  } catch (error) {
    showMessage('<i class="fas fa-exclamation-circle"></i> ' + error.message, false)
  }
}

async function handleFriendRequest(requestId, accept) {
  try {
    await api.post('/v1/contacts/handle-request', { requestId, accept })
    showMessage(
        accept ? '<i class="fas fa-check-circle"></i> 好友请求已接受' : '<i class="fas fa-check-circle"></i> 好友请求已拒绝',
        true
    )
    loadFriendRequests()
    loadContacts()
  } catch (error) {
    showMessage('<i class="fas fa-exclamation-circle"></i> ' + (error.message || '处理好友请求失败'), false)
  }
}

function showDeleteConfirmation(username) {
  confirmTarget.value = username
  showDeleteModal.value = true
}

function showBlockConfirmation(username) {
  confirmTarget.value = username
  showBlockModal.value = true
}

function showUnblockConfirmation(username) {
  confirmTarget.value = username
  showUnblockModal.value = true
}

async function deleteContact() {
  const targetUsername = confirmTarget.value
  showDeleteModal.value = false
  try {
    const response = await api.post('/v1/contacts/delete', { targetUsername })
    if (!response.ok) throw new Error('删除失败')
    const message = await response.text()
    showMessage('<i class="fas fa-check-circle"></i> ' + message, true)
    loadContacts()
  } catch (error) {
    showMessage('<i class="fas fa-exclamation-circle"></i> ' + error.message, false)
  }
}

async function blockUser() {
  const targetUsername = confirmTarget.value
  showBlockModal.value = false
  try {
    const response = await api.post('/v1/contacts/block', { targetUsername })
    if (!response.ok) throw new Error('拉黑失败')
    const message = await response.text()
    showMessage('<i class="fas fa-check-circle"></i> ' + message, true)
    loadContacts()
    loadBlacklist()
  } catch (error) {
    showMessage('<i class="fas fa-exclamation-circle"></i> ' + error.message, false)
  }
}

async function unblockUser() {
  const targetUsername = confirmTarget.value
  showUnblockModal.value = false
  try {
    const response = await api.post('/v1/contacts/unblock', { targetUsername })
    if (!response.ok) throw new Error('解除拉黑失败')
    const message = await response.text()
    showMessage('<i class="fas fa-check-circle"></i> ' + message, true)
    loadBlacklist()
  } catch (error) {
    showMessage('<i class="fas fa-exclamation-circle"></i> ' + error.message, false)
  }
}

function openChat(username) {
  navigateTo('private-chat', { user: username })
}

function viewUserProfile(username) {
  showAddFriendModal.value = false
  navigateTo('profile', { user: username })
}

function formatTime(timestamp) {
  const date = new Date(timestamp)
  return date.getFullYear() + '-' +
      (date.getMonth() + 1).toString().padStart(2, '0') + '-' +
      date.getDate().toString().padStart(2, '0') + ' ' +
      date.getHours().toString().padStart(2, '0') + ':' +
      date.getMinutes().toString().padStart(2, '0')
}

// ==================== 群组模块逻辑 ====================
function formatDate(dateString) {
  const date = new Date(dateString)
  return date.getFullYear() + '-' +
      (date.getMonth() + 1).toString().padStart(2, '0') + '-' +
      date.getDate().toString().padStart(2, '0') + ' ' +
      date.getHours().toString().padStart(2, '0') + ':' +
      date.getMinutes().toString().padStart(2, '0')
}

function loadMyGroups() {
  return reloadMyGroups()
}

function loadManagedGroups() {
  return reloadManagedGroups()
}

async function loadMyRequests() {
  isLoadingMyRequests.value = true
  try {
    const response = await api.get('/groups/my-requests')
    if (!response.ok) throw new Error('获取我的申请失败')
    const data = await response.json()
    myRequests.value = data || []
  } catch (error) {
    showMessage('<i class="fas fa-exclamation-circle"></i> 加载我的申请失败: ' + error.message, false)
  } finally {
    isLoadingMyRequests.value = false
  }
}

async function loadPendingRequests() {
  isLoadingPendingRequests.value = true
  try {
    const response = await api.get('/groups/pending-requests')
    if (!response.ok) throw new Error('获取待处理申请失败')
    const data = await response.json()
    pendingRequests.value = data || []
  } catch (error) {
    showMessage('<i class="fas fa-exclamation-circle"></i> 加载待处理申请失败: ' + error.message, false)
  } finally {
    isLoadingPendingRequests.value = false
  }
}

function openGroupChat(groupId) {
  const group = [...myGroups.value, ...managedGroups.value].find(g => g.id === groupId)
  if (group) {
    navigateTo('group-chat', { groupName: group.name })
  }
}

function showLeaveOrDisband(group) {
  leaveTargetId.value = group.id
  leaveTargetName.value = group.name
  leaveTargetIsOwner.value = group.isOwner
  showLeaveModal.value = true
}

function showDisbandConfirmation(group) {
  leaveTargetId.value = group.id
  leaveTargetName.value = group.name
  leaveTargetIsOwner.value = true
  showLeaveModal.value = true
}

async function confirmLeaveGroup() {
  const groupId = leaveTargetId.value
  showLeaveModal.value = false
  try {
    const response = await api.post('/groups/' + groupId + '/leave')
    if (!response.ok) throw new Error('操作失败')
    showMessage('<i class="fas fa-check-circle"></i> ' + (leaveTargetIsOwner.value ? '群聊已解散' : '已退出群聊'), true)
    loadMyGroups()
    loadManagedGroups()
  } catch (error) {
    showMessage('<i class="fas fa-exclamation-circle"></i> 操作失败: ' + error.message, false)
  }
}

// ==================== 图片压缩 / 群头像上传 ====================
const VALID_IMAGE_TYPES = ['image/jpeg', 'image/png', 'image/gif', 'image/webp']

/**
 * 头像类图片统一压到 512px 以内的 JPEG。
 * 后端 multipart 默认上限 1MB，压完基本都在 200KB 以下，既省带宽也不会被拒。
 */
function compressAvatarFile(file) {
  return new Promise((resolve, reject) => {
    if (!file) {
      reject(new Error('未选择文件'))
      return
    }
    if (file.type && !VALID_IMAGE_TYPES.includes(file.type.toLowerCase())) {
      reject(new Error('仅支持 JPG / PNG / GIF / WEBP 图片'))
      return
    }
    if (file.size > 20 * 1024 * 1024) {
      reject(new Error('图片大小不能超过20MB'))
      return
    }
    const img = new Image()
    const reader = new FileReader()
    reader.onerror = () => reject(new Error('读取图片失败'))
    reader.onload = (e) => {
      img.onload = () => {
        const maxDimension = 512
        let width = img.width
        let height = img.height
        if (width > height && width > maxDimension) {
          height = Math.round(height * maxDimension / width)
          width = maxDimension
        } else if (height > maxDimension) {
          width = Math.round(width * maxDimension / height)
          height = maxDimension
        }
        const canvas = document.createElement('canvas')
        canvas.width = width
        canvas.height = height
        const ctx = canvas.getContext('2d')
        ctx.drawImage(img, 0, 0, width, height)
        canvas.toBlob((blob) => {
          if (!blob) {
            reject(new Error('图片处理失败'))
            return
          }
          resolve(new File([blob], 'group-avatar.jpg', { type: 'image/jpeg', lastModified: Date.now() }))
        }, 'image/jpeg', 0.85)
      }
      img.onerror = () => reject(new Error('图片解析失败'))
      img.src = e.target.result
    }
    reader.readAsDataURL(file)
  })
}

/** 上传群头像：POST /groups/{id}/avatar（后端限制仅群主） */
async function uploadGroupAvatar(groupId, file) {
  const formData = new FormData()
  formData.append('file', file)
  const response = await api.post('/groups/' + groupId + '/avatar', formData)
  if (!response.ok) {
    const err = await response.json().catch(() => null)
    throw new Error((err && err.message) || '群头像上传失败')
  }
  const data = await response.json().catch(() => null)
  return data && data.avatar
}

function releasePreview(url) {
  if (url && url.startsWith('blob:')) {
    URL.revokeObjectURL(url)
  }
}

// ==================== 创建群聊 ====================
function triggerCreateAvatar() {
  createAvatarInputRef.value?.click()
}

function getCreateAvatarStyle() {
  if (createGroupAvatarPreview.value) {
    return {
      backgroundImage: `url(${createGroupAvatarPreview.value})`,
      backgroundSize: 'cover',
      backgroundPosition: 'center',
    }
  }
  return getGroupAvatarStyle(createGroupName.value || '群')
}

async function onCreateAvatarChange(e) {
  const file = e.target.files && e.target.files[0]
  e.target.value = ''
  if (!file) return
  try {
    const processed = await compressAvatarFile(file)
    releasePreview(createGroupAvatarPreview.value)
    createGroupAvatarFile.value = processed
    createGroupAvatarPreview.value = URL.createObjectURL(processed)
  } catch (error) {
    showMessage('<i class="fas fa-exclamation-circle"></i> ' + error.message, false)
  }
}

function isInvitee(username) {
  return createGroupMembers.value.includes(username)
}

function toggleInvitee(username) {
  const idx = createGroupMembers.value.indexOf(username)
  if (idx > -1) {
    createGroupMembers.value.splice(idx, 1)
  } else {
    createGroupMembers.value.push(username)
  }
}

const filteredInviteCandidates = computed(() => {
  const term = inviteSearch.value.trim().toLowerCase()
  return allContacts.value
      .filter(c => c.username)
      .filter(c => !term || c.username.toLowerCase().includes(term))
      .slice()
      .sort((a, b) => a.username.localeCompare(b.username))
})

const inviteTotalPages = computed(() =>
    Math.max(1, Math.ceil(filteredInviteCandidates.value.length / INVITE_PAGE_SIZE))
)

// 搜索后结果变少时，页码要跟着收敛，否则会停在一张空页上
const safeInvitePage = computed(() => Math.min(Math.max(invitePage.value, 1), inviteTotalPages.value))

const pagedInviteCandidates = computed(() => {
  const start = (safeInvitePage.value - 1) * INVITE_PAGE_SIZE
  return filteredInviteCandidates.value.slice(start, start + INVITE_PAGE_SIZE)
})

watch(inviteSearch, () => { invitePage.value = 1 })

function resetCreateForm() {
  createGroupName.value = ''
  createGroupDesc.value = ''
  createGroupMembers.value = []
  inviteSearch.value = ''
  invitePage.value = 1
  releasePreview(createGroupAvatarPreview.value)
  createGroupAvatarPreview.value = ''
  createGroupAvatarFile.value = null
}

function openCreateGroupModal() {
  resetCreateForm()
  showCreateModal.value = true
  // 邀请好友需要完整好友列表：把剩余分页补拉完（有上限保护，避免接口异常时死循环）
  loadAllRemainingContacts()
}

function closeCreateModal() {
  showCreateModal.value = false
  resetCreateForm()
}

async function createGroup() {
  const name = createGroupName.value.trim()
  if (!name) {
    showMessage('<i class="fas fa-exclamation-circle"></i> 请输入群聊名称', false)
    return
  }
  isCreatingGroup.value = true
  try {
    const response = await api.post('/groups', {
      name,
      description: createGroupDesc.value.trim(),
      members: createGroupMembers.value
    })
    if (!response.ok) {
      const err = await response.json().catch(() => null)
      throw new Error((err && err.message) || '创建群聊失败，可能是群名已存在')
    }
    const data = await response.json().catch(() => null)
    const newGroupId = data && data.group && data.group.id

    // 头像在拿到群 ID 之后再传，避免新建的群没有可挂载的对象
    if (newGroupId && createGroupAvatarFile.value) {
      try {
        await uploadGroupAvatar(newGroupId, createGroupAvatarFile.value)
      } catch (e) {
        showMessage('<i class="fas fa-exclamation-circle"></i> 群聊已创建，但头像上传失败：' + e.message, false)
      }
    }

    showMessage('<i class="fas fa-check-circle"></i> 群聊创建成功', true)
    closeCreateModal()
    loadManagedGroups()
    loadMyGroups()
  } catch (error) {
    showMessage('<i class="fas fa-exclamation-circle"></i> 创建群聊失败: ' + error.message, false)
  } finally {
    isCreatingGroup.value = false
  }
}

// ==================== 群设置（群主） ====================
function triggerSettingsAvatar() {
  settingsAvatarInputRef.value?.click()
}

function getSettingsAvatarStyle() {
  if (settingsAvatarPreview.value) {
    return {
      backgroundImage: `url(${settingsAvatarPreview.value})`,
      backgroundSize: 'cover',
      backgroundPosition: 'center',
    }
  }
  const current = [...managedGroups.value, ...myGroups.value]
      .find(g => g.id === settingsGroupId.value)
  return getGroupAvatarStyle(current || settingsGroupName.value)
}

async function onSettingsAvatarChange(e) {
  const file = e.target.files && e.target.files[0]
  e.target.value = ''
  if (!file) return
  try {
    const processed = await compressAvatarFile(file)
    releasePreview(settingsAvatarPreview.value)
    settingsAvatarFile.value = processed
    settingsAvatarPreview.value = URL.createObjectURL(processed)
  } catch (error) {
    showMessage('<i class="fas fa-exclamation-circle"></i> ' + error.message, false)
  }
}

function openGroupSettings(group) {
  settingsGroupId.value = group.id
  settingsGroupName.value = group.name
  settingsDesc.value = group.description || ''
  releasePreview(settingsAvatarPreview.value)
  settingsAvatarPreview.value = ''
  settingsAvatarFile.value = null
  showGroupSettingsModal.value = true
  loadBotInfo()
}

/**
 * 读取小悠状态。
 * 失败时置 null 而不是空对象：模板据此显示「暂时无法读取」，
 * 而不是把「加载失败」画成「未开启」，避免群主对着一个假状态反复点开启。
 */
async function loadBotInfo() {
  if (!settingsGroupId.value) return
  botLoading.value = true
  try {
    const res = await api.get(`/groups/${settingsGroupId.value}/ai-bot`)
    botInfo.value = res.ok ? await res.json() : null
  } catch (e) {
    console.error('加载群机器人状态失败:', e)
    botInfo.value = null
  } finally {
    botLoading.value = false
  }
}

async function enableBot() {
  if (!settingsGroupId.value || botSaving.value) return
  botSaving.value = true
  try {
    const res = await api.post(`/groups/${settingsGroupId.value}/ai-bot`)
    if (!res.ok) {
      const err = await res.json().catch(() => null)
      throw new Error((err && err.message) || '开启失败')
    }
    botInfo.value = await res.json()
    showMessage('<i class="fas fa-check-circle"></i> 小悠已开启', true)
  } catch (e) {
    showMessage('<i class="fas fa-exclamation-circle"></i> ' + e.message, false)
  } finally {
    botSaving.value = false
  }
}

async function removeBot() {
  if (!settingsGroupId.value || botSaving.value) return
  if (!window.confirm('确认移除群机器人小悠？移除后群成员将无法召唤。')) return
  botSaving.value = true
  try {
    const res = await api.post(`/groups/${settingsGroupId.value}/ai-bot/remove`)
    if (!res.ok) {
      const err = await res.json().catch(() => null)
      throw new Error((err && err.message) || '移除失败')
    }
    botInfo.value = await res.json()
    showMessage('<i class="fas fa-check-circle"></i> 小悠已移除', true)
  } catch (e) {
    showMessage('<i class="fas fa-exclamation-circle"></i> ' + e.message, false)
  } finally {
    botSaving.value = false
  }
}

function closeGroupSettings() {
  showGroupSettingsModal.value = false
  settingsGroupId.value = null
  releasePreview(settingsAvatarPreview.value)
  settingsAvatarPreview.value = ''
  settingsAvatarFile.value = null
  botInfo.value = null
}

async function saveGroupSettings() {
  if (!settingsGroupId.value) return
  isSavingGroupInfo.value = true
  try {
    if (settingsAvatarFile.value) {
      await uploadGroupAvatar(settingsGroupId.value, settingsAvatarFile.value)
    }
    const response = await api.post('/groups/' + settingsGroupId.value + '/info', {
      description: settingsDesc.value.trim()
    })
    if (!response.ok) {
      const err = await response.json().catch(() => null)
      throw new Error((err && err.message) || '保存失败')
    }
    showMessage('<i class="fas fa-check-circle"></i> 群信息已更新', true)
    closeGroupSettings()
    loadManagedGroups()
    loadMyGroups()
  } catch (error) {
    showMessage('<i class="fas fa-exclamation-circle"></i> 保存失败: ' + error.message, false)
  } finally {
    isSavingGroupInfo.value = false
  }
}

function handleJoinGroupSearchKeydown(e) {
  if (e.key === 'Enter') searchGroups()
}

async function searchGroups(page = 1) {
  const query = joinGroupSearchInput.value.trim()
  if (!query) {
    showMessage('<i class="fas fa-exclamation-circle"></i> 请输入搜索内容', false)
    return
  }
  // 防御：事件对象等非数字入参一律兜底为第 1 页
  const pageNum = Number.isInteger(page) && page >= 1 ? page : 1
  hasSearchedGroups.value = true
  isSearchingGroups.value = true
  groupSearchResults.value = []
  try {
    const response = await api.get(
      '/groups/search?query=' + encodeURIComponent(query) + '&page=' + pageNum + '&size=' + GROUP_SEARCH_SIZE,
    )
    if (!response.ok) throw new Error('搜索群聊失败')
    const data = await response.json()
    groupSearchResults.value = data.records || []
    groupSearchPage.value = data.page || 1
    groupSearchTotalPages.value = data.totalPages || 1
    groupSearchTotal.value = data.total != null ? data.total : groupSearchResults.value.length
  } catch (error) {
    showMessage('<i class="fas fa-exclamation-circle"></i> 搜索群聊失败: ' + error.message, false)
  } finally {
    isSearchingGroups.value = false
  }
}

function openJoinGroupModal() {
  joinGroupSearchInput.value = ''
  groupSearchResults.value = []
  hasSearchedGroups.value = false
  isSearchingGroups.value = false
  showJoinGroupModal.value = true
}

function closeJoinGroupModal() {
  showJoinGroupModal.value = false
}

async function requestJoinGroup(groupId) {
  try {
    const response = await api.post('/groups/join-request', { groupId })
    if (!response.ok) throw new Error('您已是该群员')
    showMessage('<i class="fas fa-check-circle"></i> 加入申请已提交', true)
    showJoinGroupModal.value = false
    loadMyRequests()
  } catch (error) {
    showMessage('<i class="fas fa-exclamation-circle"></i> 申请加入失败: ' + error.message, false)
  }
}

async function cancelJoinRequest(requestId) {
  try {
    const response = await api.post('/groups/cancel-request', { requestId: parseInt(requestId) })
    if (!response.ok) throw new Error('取消申请失败')
    showMessage('<i class="fas fa-check-circle"></i> 已取消加入申请', true)
    loadMyRequests()
  } catch (error) {
    showMessage('<i class="fas fa-exclamation-circle"></i> 取消申请失败: ' + error.message, false)
  }
}

async function handleJoinRequest(requestId, accept) {
  try {
    await api.post('/groups/handle-request', { requestId: parseInt(requestId), accept })
    showMessage('<i class="fas fa-check-circle"></i> ' + (accept ? '已接受加入申请' : '已拒绝加入申请'), true)
    loadPendingRequests()
    loadManagedGroups()
    loadMyGroups()
  } catch (error) {
    showMessage('<i class="fas fa-exclamation-circle"></i> 处理申请失败: ' + error.message, false)
  }
}

/** 群主：管理群成员（可踢人） */
async function openManageMembers(groupId) {
  currentManageGroupId.value = groupId
  membersMode.value = 'manage'
  showMembersModal.value = true
  await reloadMembers()
}

/** 普通成员：查看群成员（只读） */
async function openViewMembers(groupId) {
  currentManageGroupId.value = groupId
  membersMode.value = 'view'
  showMembersModal.value = true
  await reloadMembers()
}

/** 点击成员 → 跳到个人中心看该用户资料 */
function viewMemberProfile(username) {
  if (!username) return
  showMembersModal.value = false
  navigateTo('profile', { user: username })
}

async function kickMember(username) {
  try {
    const response = await api.post('/groups/' + currentManageGroupId.value + '/kick', { username })
    if (!response.ok) throw new Error('踢出成员失败')
    showMessage('<i class="fas fa-check-circle"></i> 已成功踢出成员 ' + username, true)
    // 踢人后列表长度变了，重新拉第一页
    await reloadMembers()
    loadManagedGroups()
    loadMyGroups()
  } catch (error) {
    showMessage('<i class="fas fa-exclamation-circle"></i> 踢出成员失败: ' + error.message, false)
  }
}

// ==================== 弹窗通用 ====================
function onModalOverlayClick(e, modal) {
  if (e.target === e.currentTarget) {
    if (modal === 'addFriend') showAddFriendModal.value = false
    if (modal === 'joinGroup') showJoinGroupModal.value = false
    if (modal === 'create') closeCreateModal()
    if (modal === 'members') showMembersModal.value = false
    if (modal === 'settings') closeGroupSettings()
  }
}

function onConfirmationOverlayClick(e, modal) {
  if (e.target === e.currentTarget) {
    if (modal === 'delete') showDeleteModal.value = false
    if (modal === 'block') showBlockModal.value = false
    if (modal === 'unblock') showUnblockModal.value = false
    if (modal === 'leave') showLeaveModal.value = false
  }
}

// ==================== 初始化 ====================
onMounted(() => {
  loadContacts()
  loadFriendRequests()
  loadPendingRequests()
  loadMyGroups()
})
</script>

<style scoped>
/* ==================== 极简白主题变量 ==================== */
.cag-layout {
  --cag-bg: #f0f2f5;
  --cag-panel: #ffffff;
  --cag-border: #e8eaed;
  --cag-border-soft: #f1f3f4;
  --cag-text: #1a1a1a;
  --cag-text-2: #5f6368;
  --cag-text-3: #9aa0a6;
  --cag-accent: #1a73e8;
  --cag-accent-hover: #1765cc;
  --cag-accent-soft: #e8f0fe;
  --cag-danger: #d93025;
  --cag-danger-soft: #fce8e6;
  --cag-online: #34a853;
  --cag-offline: #c4c4c4;
  --cag-hover: #f5f6f8;
  --cag-radius: 10px;
  --cag-transition: all 0.18s ease;

  display: flex;
  height: 100%;
  width: 100%;
  background: var(--cag-bg);
  overflow: hidden;
  position: relative;
  font-family: 'PingFang SC', 'Microsoft YaHei', sans-serif;
  color: var(--cag-text);
}

/* ==================== 左侧导航 ==================== */
.cag-sidebar {
  width: 260px;
  min-width: 220px;
  flex-shrink: 0;
  background: var(--cag-panel);
  border-right: 1px solid var(--cag-border);
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.cag-sidebar-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px 16px 12px 20px;
  flex-shrink: 0;
}

.cag-sidebar-header h2 {
  margin: 0;
  font-size: 18px;
  font-weight: 700;
  color: var(--cag-text);
  letter-spacing: 0.3px;
}

.cag-header-actions {
  display: flex;
  gap: 2px;
}

.cag-icon-btn {
  width: 34px;
  height: 34px;
  border: none;
  background: transparent;
  border-radius: 50%;
  cursor: pointer;
  color: var(--cag-text-2);
  font-size: 14px;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: var(--cag-transition);
}

.cag-icon-btn:hover {
  background: var(--cag-hover);
  color: var(--cag-accent);
}

.cag-nav {
  flex: 1;
  overflow-y: auto;
  padding: 4px 12px 12px;
}

.cag-nav-label {
  padding: 14px 8px 6px;
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 1px;
  color: var(--cag-text-3);
  text-transform: uppercase;
}

.cag-nav-item {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 12px;
  margin-bottom: 2px;
  border: none;
  background: transparent;
  border-radius: 8px;
  font-size: 14px;
  font-family: inherit;
  color: var(--cag-text-2);
  cursor: pointer;
  text-align: left;
  transition: var(--cag-transition);
}

.cag-nav-item i {
  width: 16px;
  font-size: 14px;
  color: var(--cag-text-3);
  transition: var(--cag-transition);
  flex-shrink: 0;
}

.cag-nav-item:hover {
  background: var(--cag-hover);
  color: var(--cag-text);
}

.cag-nav-item:hover i {
  color: var(--cag-text-2);
}

.cag-nav-item.active {
  background: var(--cag-accent-soft);
  color: var(--cag-accent);
  font-weight: 600;
}

.cag-nav-item.active i {
  color: var(--cag-accent);
}

.cag-nav-text {
  flex: 1;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.cag-nav-badge {
  min-width: 20px;
  height: 20px;
  padding: 0 6px;
  border-radius: 10px;
  background: var(--cag-danger);
  color: #fff;
  font-size: 11px;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.cag-sidebar-footer {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 16px;
  padding: 14px 20px;
  border-top: 1px solid var(--cag-border-soft);
  flex-shrink: 0;
}

.cag-stat {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
}

.cag-stat-num {
  font-size: 16px;
  font-weight: 700;
  color: var(--cag-text);
  line-height: 1.1;
}

.cag-stat-label {
  font-size: 12px;
  color: var(--cag-text-3);
}

.cag-stat-sep {
  width: 1px;
  height: 24px;
  background: var(--cag-border);
}

/* ==================== 右侧主体 ==================== */
.cag-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  /* 注意：这里刻意不设 position: relative —— 弹窗要覆盖整个通讯录页面（含左侧导航），
     所以让绝对定位的遮罩向上找到 .cag-layout 作为包含块，而不是只盖住右侧内容区。 */
}

.cag-main-header {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 24px;
  flex-wrap: wrap;
  padding: 20px 28px 16px;
  background: var(--cag-panel);
  border-bottom: 1px solid var(--cag-border);
  flex-shrink: 0;
}

.cag-main-heading h1 {
  margin: 0;
  font-size: 20px;
  font-weight: 700;
  color: var(--cag-text);
  letter-spacing: 0.3px;
}

.cag-main-sub {
  margin: 4px 0 0;
  font-size: 13px;
  color: var(--cag-text-2);
}

.cag-main-tools {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

/* 分段控件 */
.cag-segmented {
  display: flex;
  background: var(--cag-hover);
  border-radius: 8px;
  padding: 3px;
  gap: 2px;
}

.cag-seg-btn {
  display: flex;
  align-items: center;
  gap: 5px;
  padding: 6px 14px;
  border: none;
  background: transparent;
  border-radius: 6px;
  font-size: 13px;
  font-family: inherit;
  color: var(--cag-text-2);
  cursor: pointer;
  transition: var(--cag-transition);
  white-space: nowrap;
}

.cag-seg-btn i {
  font-size: 10px;
}

.cag-seg-btn .online-icon {
  color: var(--cag-online);
}

.cag-seg-btn .offline-icon {
  color: var(--cag-offline);
}

.cag-seg-btn:hover {
  color: var(--cag-text);
}

.cag-seg-btn.active {
  background: var(--cag-panel);
  color: var(--cag-text);
  font-weight: 600;
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.06);
}

/* 搜索框 */
.cag-inline-search {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 7px 12px;
  background: var(--cag-bg);
  border: 1px solid transparent;
  border-radius: 8px;
  transition: var(--cag-transition);
  min-width: 200px;
}

.cag-inline-search:focus-within {
  background: var(--cag-panel);
  border-color: var(--cag-accent);
  box-shadow: 0 0 0 3px var(--cag-accent-soft);
}

.cag-inline-search > i {
  color: var(--cag-text-3);
  font-size: 13px;
}

.cag-inline-search input {
  flex: 1;
  min-width: 0;
  border: none;
  outline: none;
  background: transparent;
  font-size: 13px;
  font-family: inherit;
  color: var(--cag-text);
}

.cag-inline-search input::placeholder {
  color: var(--cag-text-3);
}

.cag-search-clear {
  border: none;
  background: transparent;
  color: var(--cag-text-3);
  cursor: pointer;
  padding: 2px;
  font-size: 12px;
  display: flex;
  align-items: center;
  transition: var(--cag-transition);
}

.cag-search-clear:hover {
  color: var(--cag-text);
}

/* 主按钮 */
.cag-primary-btn {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 9px 18px;
  border: none;
  border-radius: 8px;
  background: var(--cag-accent);
  color: #fff;
  font-size: 13px;
  font-weight: 600;
  font-family: inherit;
  cursor: pointer;
  transition: var(--cag-transition);
}

.cag-primary-btn:hover {
  background: var(--cag-accent-hover);
}

.cag-primary-btn i {
  font-size: 12px;
}

/* ==================== 内容区 ==================== */
.cag-main-body {
  flex: 1;
  overflow-y: auto;
  padding: 20px 28px 32px;
}

.cag-panel {
  max-width: 1100px;
}

.cag-list-more-hint {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 14px;
  margin-top: 10px;
  color: var(--cag-text-2);
  font-size: 13px;
}

.cag-list-more-hint.clickable {
  cursor: pointer;
  color: var(--cag-primary);
}

.cag-list-more-hint.clickable:hover {
  text-decoration: underline;
}

/* 空状态 / 加载 */
.cag-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 72px 20px;
  color: var(--cag-text-3);
}

.cag-empty.sm {
  padding: 40px 20px;
}

.cag-empty > i {
  font-size: 44px;
  color: #dadce0;
  margin-bottom: 14px;
}

.cag-empty.sm > i {
  font-size: 36px;
}

.cag-empty p {
  margin: 0;
  font-size: 14px;
  color: var(--cag-text-2);
}

.cag-empty-hint {
  margin-top: 6px;
  font-size: 12px;
  color: var(--cag-text-3);
}

.cag-spinner {
  color: var(--cag-accent) !important;
}

/* ==================== 好友分组列表 ==================== */
.cag-contact-groups {
  background: var(--cag-panel);
  border: 1px solid var(--cag-border);
  border-radius: var(--cag-radius);
  overflow: hidden;
}

.cag-group-header {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 16px;
  background: var(--cag-border-soft);
  cursor: pointer;
  user-select: none;
  transition: var(--cag-transition);
}

.cag-group-header:hover {
  background: #eceff1;
}

.cag-group-letter {
  font-size: 12px;
  font-weight: 700;
  color: var(--cag-text-2);
  min-width: 16px;
}

.cag-group-count {
  font-size: 12px;
  color: var(--cag-text-3);
  flex: 1;
}

.cag-group-arrow {
  font-size: 11px;
  color: var(--cag-text-3);
  transition: transform 0.18s ease;
}

.cag-group-arrow.collapsed {
  transform: rotate(-90deg);
}

.cag-contact-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 9px 16px;
  cursor: pointer;
  transition: var(--cag-transition);
  border-bottom: 1px solid var(--cag-border-soft);
}

.cag-contact-row:last-child {
  border-bottom: none;
}

.cag-contact-row:hover {
  background: var(--cag-hover);
}

.cag-contact-row.static {
  cursor: default;
}

.cag-avatar-wrap {
  position: relative;
  flex-shrink: 0;
}

.cag-avatar {
  width: 40px;
  height: 40px;
  border-radius: 50%;
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 15px;
  font-weight: 700;
  background-size: cover;
  background-position: center;
  flex-shrink: 0;
}

.cag-avatar.lg {
  width: 44px;
  height: 44px;
  font-size: 17px;
}

/* 列表行内用的小头像 */
.cag-avatar.sm {
  width: 34px;
  height: 34px;
  font-size: 14px;
}

.cag-avatar.muted {
  opacity: 0.55;
  filter: grayscale(1);
}

.cag-status-dot {
  position: absolute;
  right: -1px;
  bottom: -1px;
  width: 11px;
  height: 11px;
  border-radius: 50%;
  border: 2px solid var(--cag-panel);
}

.cag-status-dot.online {
  background: var(--cag-online);
}

.cag-status-dot.offline {
  background: var(--cag-offline);
}

.cag-contact-info {
  display: flex;
  flex-direction: column;
  min-width: 0;
  flex: 1;
}

.cag-contact-name {
  font-size: 14px;
  font-weight: 600;
  color: var(--cag-text);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.cag-contact-status {
  font-size: 12px;
  color: var(--cag-text-3);
  margin-top: 1px;
}

.cag-contact-actions {
  display: flex;
  align-items: center;
  gap: 4px;
  opacity: 0;
  transition: opacity 0.18s ease;
  flex-shrink: 0;
}

.cag-contact-row:hover .cag-contact-actions {
  opacity: 1;
}

.cag-act-btn {
  width: 32px;
  height: 32px;
  border: none;
  background: transparent;
  border-radius: 50%;
  cursor: pointer;
  font-size: 13px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--cag-text-2);
  transition: var(--cag-transition);
}

.cag-act-btn:hover {
  background: rgba(0, 0, 0, 0.06);
}

.cag-act-btn.chat:hover {
  background: var(--cag-accent-soft);
  color: var(--cag-accent);
}

.cag-act-btn.danger:hover {
  background: var(--cag-danger-soft);
  color: var(--cag-danger);
}

.cag-act-btn.neutral:hover {
  background: #fef7e0;
  color: #b06000;
}

/* ==================== 请求 / 通用列表 ==================== */
.cag-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.cag-request-row {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 14px 18px;
  background: var(--cag-panel);
  border: 1px solid var(--cag-border);
  border-radius: var(--cag-radius);
  transition: var(--cag-transition);
}

.cag-request-row:hover {
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.06);
}

.cag-request-info {
  display: flex;
  flex-direction: column;
  gap: 2px;
  flex: 1;
  min-width: 0;
}

.cag-request-name {
  font-size: 14px;
  font-weight: 600;
  color: var(--cag-text);
}

.cag-request-name strong {
  color: var(--cag-text);
}

.cag-request-text {
  font-size: 13px;
  color: var(--cag-text-2);
}

.cag-request-time {
  font-size: 12px;
  color: var(--cag-text-3);
  margin-top: 2px;
}

.cag-request-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}

/* ==================== 按钮 ==================== */
.cag-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 9px 16px;
  border: 1px solid transparent;
  border-radius: 8px;
  font-size: 13px;
  font-weight: 600;
  font-family: inherit;
  cursor: pointer;
  transition: var(--cag-transition);
  white-space: nowrap;
}

.cag-btn i {
  font-size: 12px;
}

.cag-btn.sm {
  padding: 7px 13px;
  font-size: 12px;
}

.cag-btn.primary {
  background: var(--cag-accent);
  color: #fff;
}

.cag-btn.primary:hover:not(:disabled) {
  background: var(--cag-accent-hover);
}

.cag-btn.ghost {
  background: var(--cag-panel);
  border-color: var(--cag-border);
  color: var(--cag-text-2);
}

.cag-btn.ghost:hover:not(:disabled) {
  background: var(--cag-hover);
  color: var(--cag-text);
}

.cag-btn.danger {
  background: var(--cag-danger);
  color: #fff;
}

.cag-btn.danger:hover:not(:disabled) {
  background: #b3261e;
}

.cag-btn.danger-text {
  color: var(--cag-danger);
}

.cag-btn.danger-text:hover:not(:disabled) {
  background: var(--cag-danger-soft);
  border-color: #f6c7c3;
}

.cag-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

/* ==================== 群聊卡片 ==================== */
.cag-group-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(320px, 1fr));
  gap: 12px;
}

.cag-group-card {
  display: flex;
  flex-direction: column;
  background: var(--cag-panel);
  border: 1px solid var(--cag-border);
  border-radius: var(--cag-radius);
  padding: 16px;
  transition: var(--cag-transition);
}

.cag-group-card:hover {
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.08);
  border-color: #dadce0;
}

.cag-group-card-top {
  display: flex;
  gap: 12px;
}

.cag-group-card-info {
  min-width: 0;
  flex: 1;
}

.cag-group-card-name {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 15px;
  font-weight: 600;
  color: var(--cag-text);
  margin-bottom: 6px;
  word-break: break-all;
}

.cag-group-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 14px;
  font-size: 12px;
  color: var(--cag-text-2);
}

.cag-group-meta i {
  color: var(--cag-text-3);
  margin-right: 3px;
}

.cag-group-desc {
  margin-top: 12px;
  padding: 10px 12px;
  background: var(--cag-bg);
  border-radius: 8px;
  font-size: 13px;
  line-height: 1.6;
  color: var(--cag-text-2);
  word-break: break-word;
}

.cag-group-card-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 14px;
  padding-top: 14px;
  border-top: 1px solid var(--cag-border-soft);
}

/* 卡片宽度有限（最小 320px），4 个按钮必须允许换行且能收缩，否则会撑破卡片 */
.cag-group-card-actions .cag-btn {
  flex: 1 1 calc(50% - 4px);
  min-width: 0;
  padding: 9px 8px;
}

/* 标签 */
.cag-tag {
  padding: 1px 7px;
  border-radius: 4px;
  font-size: 11px;
  font-weight: 600;
  white-space: nowrap;
}

.cag-tag.owner {
  background: #fef7e0;
  color: #b06000;
}

/* "我" 标签：区分自己与其他成员 */
.cag-tag.self {
  background: #e8f0fe;
  color: #1a73e8;
}

.cag-tag.full {
  background: var(--cag-danger-soft);
  color: var(--cag-danger);
}

/* ==================== 全局提示 ==================== */
.cag-toast {
  position: absolute;
  top: 20px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 200;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 11px 18px;
  border-radius: 8px;
  font-size: 13px;
  font-weight: 500;
  background: var(--cag-panel);
  border: 1px solid var(--cag-border);
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.12);
}

.cag-toast.success {
  color: #137333;
  border-color: #ceead6;
}

.cag-toast.error {
  color: var(--cag-danger);
  border-color: #f6c7c3;
}

.cag-toast-enter-active,
.cag-toast-leave-active {
  transition: opacity 0.22s ease, transform 0.22s ease;
}

.cag-toast-enter-from,
.cag-toast-leave-to {
  opacity: 0;
  transform: translate(-50%, -12px);
}

/* ==================== 弹窗 ==================== */
.cag-modal {
  position: absolute;
  inset: 0;
  z-index: 100;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  background: rgba(255, 255, 255, 0.72);
  backdrop-filter: blur(3px);
  animation: cag-fade-in 0.16s ease;
}

.cag-modal-content {
  width: 100%;
  max-width: 440px;
  max-height: 100%;
  background: var(--cag-panel);
  border: 1px solid var(--cag-border);
  border-radius: 12px;
  box-shadow: 0 8px 32px rgba(0, 0, 0, 0.14);
  display: flex;
  flex-direction: column;
  overflow: hidden;
  animation: cag-modal-in 0.18s ease;
}

@keyframes cag-fade-in {
  from { opacity: 0; }
  to { opacity: 1; }
}

@keyframes cag-modal-in {
  from { opacity: 0; transform: translateY(8px); }
  to { opacity: 1; transform: translateY(0); }
}

.cag-modal-content.lg {
  max-width: 560px;
}

.cag-modal-content.confirm {
  max-width: 400px;
}

.cag-modal-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 18px 22px;
  border-bottom: 1px solid var(--cag-border);
  flex-shrink: 0;
}

.cag-modal-header h2 {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  color: var(--cag-text);
  display: flex;
  align-items: center;
  gap: 8px;
}

.cag-modal-header h2 i {
  color: var(--cag-accent);
  font-size: 15px;
}

.cag-modal-close {
  width: 30px;
  height: 30px;
  border: none;
  background: transparent;
  border-radius: 50%;
  color: var(--cag-text-2);
  cursor: pointer;
  font-size: 14px;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: var(--cag-transition);
}

.cag-modal-close:hover {
  background: var(--cag-hover);
  color: var(--cag-text);
}

.cag-modal-body {
  padding: 20px 22px;
  overflow-y: auto;
  flex: 1;
}

.cag-modal-footer {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  padding: 14px 22px;
  border-top: 1px solid var(--cag-border);
  flex-shrink: 0;
}

/* 弹窗搜索栏 */
.cag-search-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 10px 9px 14px;
  background: var(--cag-bg);
  border: 1px solid transparent;
  border-radius: 8px;
  transition: var(--cag-transition);
  margin-bottom: 16px;
}

.cag-search-bar:focus-within {
  background: var(--cag-panel);
  border-color: var(--cag-accent);
  box-shadow: 0 0 0 3px var(--cag-accent-soft);
}

.cag-search-bar > i {
  color: var(--cag-text-3);
  font-size: 14px;
  flex-shrink: 0;
}

.cag-search-bar input {
  flex: 1;
  min-width: 0;
  border: none;
  outline: none;
  background: transparent;
  font-size: 14px;
  font-family: inherit;
  color: var(--cag-text);
}

.cag-search-bar input::placeholder {
  color: var(--cag-text-3);
}

/* 结果列表 */
.cag-results-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-bottom: 10px;
  margin-bottom: 6px;
  border-bottom: 1px solid var(--cag-border-soft);
  font-size: 13px;
  color: var(--cag-text-2);
}

.cag-results-header strong {
  color: var(--cag-accent);
  font-weight: 700;
}

.cag-results-header i {
  color: #f9ab00;
  margin-right: 4px;
}

.cag-text-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 4px 10px;
  border: 1px solid var(--cag-border);
  border-radius: 14px;
  background: var(--cag-panel);
  color: var(--cag-text-2);
  font-size: 12px;
  font-family: inherit;
  cursor: pointer;
  transition: var(--cag-transition);
}

.cag-text-btn:hover:not(:disabled) {
  background: var(--cag-hover);
  color: var(--cag-text);
}

.cag-text-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.cag-result-list {
  display: flex;
  flex-direction: column;
}

.cag-result-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 8px;
  border-bottom: 1px solid var(--cag-border-soft);
  transition: var(--cag-transition);
}

.cag-result-item:last-child {
  border-bottom: none;
}

.cag-result-main {
  display: flex;
  align-items: center;
  gap: 12px;
  flex: 1;
  min-width: 0;
  cursor: pointer;
}

.cag-result-info {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.cag-result-name {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 14px;
  font-weight: 600;
  color: var(--cag-text);
}

.cag-result-desc {
  font-size: 12px;
  color: var(--cag-text-3);
  margin-top: 2px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.cag-result-desc i {
  margin-right: 3px;
}

/* ==================== 全屏弹窗 ==================== */
/* 遮罩仍挂在组件根节点上：覆盖整个通讯录页面，但不会盖住 MainLayout 的全局侧边栏 */
.cag-modal.fullscreen {
  padding: 0;
  background: rgba(240, 242, 245, 0.94);
  backdrop-filter: blur(2px);
}

.cag-modal-content.fullscreen {
  max-width: none;
  width: 100%;
  height: 100%;
  border: none;
  border-radius: 0;
  box-shadow: none;
}

.cag-modal-content.fullscreen .cag-modal-header {
  padding: 16px 28px;
}

.cag-modal-content.fullscreen .cag-modal-body {
  padding: 20px 28px 28px;
  background: var(--cag-bg);
}

.cag-modal-content.fullscreen .cag-modal-footer {
  padding: 14px 28px;
}

.cag-modal-content.fullscreen .cag-search-bar {
  width: 90%;
  max-width: none;
  margin: 0 auto 16px;
}

/* 全屏弹窗里的表单：输入框统一占 90% 并居中 */
.cag-modal-content.fullscreen .cag-create-card .cag-form-group {
  width: 90%;
  margin: 0 auto 16px;
}

/* ==================== 卡片网格（用户 / 好友） ==================== */
.cag-card-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
  gap: 12px;
}

.cag-card-grid.sm {
  grid-template-columns: repeat(auto-fill, minmax(200px, 1fr));
}

.cag-entity-card {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 14px;
  background: var(--cag-panel);
  border: 1px solid var(--cag-border);
  border-radius: var(--cag-radius);
  transition: var(--cag-transition);
}

.cag-entity-card:hover {
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.08);
  border-color: #dadce0;
}

.cag-entity-card.selectable {
  cursor: pointer;
}

.cag-entity-card.selected {
  border-color: var(--cag-accent);
  background: #f8faff;
  box-shadow: 0 0 0 2px var(--cag-accent-soft);
}

.cag-entity-card-top {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
  cursor: pointer;
}

.cag-entity-card-info {
  flex: 1;
  min-width: 0;
}

.cag-entity-card-name {
  font-size: 14px;
  font-weight: 600;
  color: var(--cag-text);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.cag-entity-card-desc {
  margin-top: 2px;
  font-size: 12px;
  color: var(--cag-text-3);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.cag-entity-card-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 10px;
  margin-top: 6px;
  font-size: 12px;
  color: var(--cag-text-2);
}

.cag-entity-card-meta i {
  color: var(--cag-text-3);
  margin-right: 3px;
}

.cag-entity-card-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  padding-top: 10px;
  border-top: 1px solid var(--cag-border-soft);
}

.cag-entity-card-actions .cag-btn {
  width: 100%;
}

.cag-pick-flag {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--cag-text-2);
}

.cag-entity-card.selected .cag-pick-flag {
  color: var(--cag-accent);
}

.cag-tag.level {
  background: var(--cag-accent-soft);
  color: var(--cag-accent);
}

.cag-avatar.xl {
  width: 52px;
  height: 52px;
  font-size: 19px;
}

/* ==================== 创建群聊 / 群设置 ==================== */
/* 单列铺满，保证里面的表单能按 90% 居中排布 */
.cag-create-grid {
  display: grid;
  grid-template-columns: 1fr;
  gap: 14px;
  align-items: start;
}

.cag-create-card {
  padding: 16px;
  background: var(--cag-panel);
  border: 1px solid var(--cag-border);
  border-radius: var(--cag-radius);
}

.cag-create-card.span-all {
  grid-column: 1 / -1;
}

.cag-create-card-title {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 0 0 12px;
  font-size: 14px;
  font-weight: 600;
  color: var(--cag-text);
}

/* ---- 群机器人 · 小悠 ---- */
.cag-bot-loading {
  font-size: 12.5px;
  color: var(--cag-text-2);
}

.cag-bot-row {
  display: flex;
  align-items: flex-start;
  gap: 12px;
}

.cag-bot-avatar {
  width: 40px;
  height: 40px;
  border-radius: 12px;
  background: linear-gradient(135deg, #8b5cf6 0%, #6366f1 100%);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 16px;
  flex-shrink: 0;
}

.cag-bot-meta {
  flex: 1;
  min-width: 0;
}

.cag-bot-name {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13.5px;
  font-weight: 600;
  color: var(--cag-text);
}

.cag-bot-badge {
  padding: 0 5px;
  border-radius: 4px;
  background: #8b5cf6;
  color: #fff;
  font-size: 9px;
  line-height: 14px;
  letter-spacing: 0.5px;
}

.cag-bot-desc {
  margin: 6px 0 0;
  font-size: 12px;
  line-height: 1.65;
  color: var(--cag-text-2);
}

.cag-bot-hint {
  margin: 6px 0 0;
  font-size: 12px;
  color: var(--cag-online);
}

.cag-bot-hint.warn {
  color: #b26a00;
}

.cag-bot-actions {
  flex-shrink: 0;
}

.cag-avatar-uploader {
  position: relative;
  width: 108px;
  margin: 0 auto;
  cursor: pointer;
}

.cag-avatar-uploader .cag-avatar {
  width: 108px;
  height: 108px;
  border-radius: 16px;
  font-size: 34px;
}

.cag-avatar-uploader-mask {
  position: absolute;
  right: -4px;
  bottom: -4px;
  width: 32px;
  height: 32px;
  border-radius: 50%;
  background: var(--cag-accent);
  color: #fff;
  font-size: 13px;
  display: flex;
  align-items: center;
  justify-content: center;
  border: 2px solid var(--cag-panel);
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.2);
  transition: var(--cag-transition);
}

.cag-avatar-uploader:hover .cag-avatar-uploader-mask {
  background: var(--cag-accent-hover);
}

.cag-hidden-file {
  display: none;
}

.cag-form-hint {
  margin: 10px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--cag-text-3);
}

.cag-inline-input {
  min-width: 160px;
  padding: 6px 12px;
  border: 1px solid var(--cag-border);
  border-radius: 14px;
  background: var(--cag-panel);
  font-size: 12px;
  font-family: inherit;
  color: var(--cag-text);
  outline: none;
  transition: var(--cag-transition);
}

.cag-inline-input:focus {
  border-color: var(--cag-accent);
  box-shadow: 0 0 0 3px var(--cag-accent-soft);
}

/* ==================== 滚动条 ==================== */
.cag-form-group {
  margin-bottom: 16px;
}

.cag-form-group:last-child {
  margin-bottom: 0;
}

.cag-form-group label {
  display: block;
  margin-bottom: 6px;
  font-size: 13px;
  font-weight: 600;
  color: var(--cag-text-2);
}

.cag-form-input {
  width: 100%;
  padding: 10px 14px;
  border: 1px solid var(--cag-border);
  border-radius: 8px;
  font-size: 14px;
  font-family: inherit;
  color: var(--cag-text);
  background: var(--cag-bg);
  outline: none;
  box-sizing: border-box;
  transition: var(--cag-transition);
}

.cag-form-input:focus {
  background: var(--cag-panel);
  border-color: var(--cag-accent);
  box-shadow: 0 0 0 3px var(--cag-accent-soft);
}

.cag-form-input::placeholder {
  color: var(--cag-text-3);
}

textarea.cag-form-input {
  resize: vertical;
}

/* 成员列表 */
.cag-member-list {
  max-height: 340px;
  overflow-y: auto;
}

.cag-members-summary {
  padding: 8px 16px 0;
  font-size: 12px;
  color: var(--cag-text-2);
}

.cag-member-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 6px 10px;
  border-radius: 8px;
  transition: var(--cag-transition);
}

.cag-member-item:hover {
  background: var(--cag-hover);
}

/* 头像 + 名字整体可点：跳个人中心 */
.cag-member-main {
  display: flex;
  align-items: center;
  gap: 10px;
  flex: 1;
  min-width: 0;
  cursor: pointer;
}

.cag-member-info {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.cag-member-name {
  font-size: 14px;
  color: var(--cag-text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cag-member-arrow {
  margin-left: auto;
  font-size: 11px;
  color: var(--cag-text-3, #9aa0a6);
  opacity: 0;
  transition: var(--cag-transition);
}

.cag-member-main:hover .cag-member-arrow {
  opacity: 1;
}

/* 确认弹窗 */
.cag-confirm-body {
  padding: 26px 24px 22px;
  text-align: center;
}

.cag-confirm-icon {
  width: 48px;
  height: 48px;
  margin: 0 auto 14px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 20px;
}

.cag-confirm-icon.danger {
  background: var(--cag-danger-soft);
  color: var(--cag-danger);
}

.cag-confirm-icon.warn {
  background: #fef7e0;
  color: #b06000;
}

.cag-confirm-icon.ok {
  background: var(--cag-accent-soft);
  color: var(--cag-accent);
}

.cag-confirm-body h3 {
  margin: 0 0 8px;
  font-size: 16px;
  font-weight: 600;
  color: var(--cag-text);
}

.cag-confirm-body p {
  margin: 0;
  font-size: 13px;
  line-height: 1.7;
  color: var(--cag-text-2);
}

/* 滚动条 */
.cag-nav::-webkit-scrollbar,
.cag-main-body::-webkit-scrollbar,
.cag-modal-body::-webkit-scrollbar,
.cag-member-list::-webkit-scrollbar {
  width: 8px;
}

.cag-nav::-webkit-scrollbar-thumb,
.cag-main-body::-webkit-scrollbar-thumb,
.cag-modal-body::-webkit-scrollbar-thumb,
.cag-member-list::-webkit-scrollbar-thumb {
  background: #dadce0;
  border-radius: 4px;
}

.cag-nav::-webkit-scrollbar-thumb:hover,
.cag-main-body::-webkit-scrollbar-thumb:hover,
.cag-modal-body::-webkit-scrollbar-thumb:hover,
.cag-member-list::-webkit-scrollbar-thumb:hover {
  background: #bdc1c6;
}

.cag-nav::-webkit-scrollbar-track,
.cag-main-body::-webkit-scrollbar-track,
.cag-modal-body::-webkit-scrollbar-track,
.cag-member-list::-webkit-scrollbar-track {
  background: transparent;
}

/* 窄屏适配 */
@media (max-width: 900px) {
  .cag-sidebar {
    width: 200px;
    min-width: 180px;
  }

  .cag-main-header {
    padding: 16px 18px 14px;
  }

  .cag-main-body {
    padding: 16px 18px 28px;
  }

  .cag-main-tools {
    width: 100%;
  }

  .cag-inline-search {
    flex: 1;
  }
}
</style>
