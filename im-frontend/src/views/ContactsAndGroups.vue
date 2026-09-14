<template>
  <div class="contacts-groups-page">
    <!-- 顶部导航栏 -->
    <div class="page-header">
      <div class="header-left">
        <div class="logo-icon">
          <i class="fas fa-address-book"></i>
        </div>
        <div class="header-title">
          <h1>通讯录与群组</h1>
          <span class="header-subtitle">{{ allContacts.length }} 位好友 · {{ myGroups.length + managedGroups.length }} 个群聊</span>
        </div>
      </div>
      <div class="header-actions">
        <button class="header-action-btn" @click="openAddFriendModal" title="添加好友">
          <i class="fas fa-user-plus"></i>
        </button>
        <button class="header-action-btn" @click="openJoinGroupModal" title="加入群聊">
          <i class="fas fa-plus"></i>
        </button>
      </div>
    </div>

    <!-- 全局消息 -->
    <div v-if="globalMessage" class="global-message" :class="globalMessageType" v-html="globalMessage"></div>

    <!-- 主导航 Tab -->
    <div class="main-tabs">
      <div
          class="main-tab-item"
          :class="{ active: mainTab === 'contacts' }"
          @click="switchMainTab('contacts')"
      >
        <i class="fas fa-user-friends"></i>
        <span>好友</span>
        <div v-if="friendRequests.length > 0" class="tab-badge">{{ friendRequests.length }}</div>
      </div>
      <div
          class="main-tab-item"
          :class="{ active: mainTab === 'groups' }"
          @click="switchMainTab('groups')"
      >
        <i class="fas fa-users"></i>
        <span>群组</span>
        <div v-if="pendingRequests.length > 0" class="tab-badge">{{ pendingRequests.length }}</div>
      </div>
    </div>

    <!-- ==================== 好友模块 ==================== -->
    <template v-if="mainTab === 'contacts'">
      <!-- 好友子 Tab -->
      <div class="sub-tabs">
        <div
            v-for="tab in contactSubTabs"
            :key="tab.key"
            class="sub-tab-item"
            :class="{ active: contactSubTab === tab.key }"
            @click="switchContactSubTab(tab.key)"
        >
          <i :class="tab.icon"></i>
          <span>{{ tab.label }}</span>
          <div v-if="tab.key === 'requests' && friendRequests.length > 0" class="tab-badge">{{ friendRequests.length }}</div>
        </div>
      </div>

      <!-- 好友列表过滤器 -->
      <div v-if="contactSubTab === 'contacts'" class="filter-bar">
        <button
            v-for="filter in statusFilters"
            :key="filter.key"
            class="filter-btn"
            :class="{ active: currentFilter === filter.key }"
            @click="setFilter(filter.key)"
        >
          <i :class="filter.icon"></i>
          <span>{{ filter.label }}</span>
        </button>
        <div class="inline-search">
          <i class="fas fa-search"></i>
          <input type="text" v-model="friendSearch" placeholder="搜索好友..." />
        </div>
      </div>

      <!-- 好友内容区域 -->
      <div class="page-content">
        <!-- 好友列表 -->
        <div v-if="contactSubTab === 'contacts'" class="content-panel">
          <div v-if="isLoading" class="empty-state">
            <div class="loading-spinner"><i class="fas fa-spinner fa-spin"></i></div>
            <p>加载中...</p>
          </div>
          <div v-else-if="filteredGroupedContacts.length === 0" class="empty-state">
            <i :class="friendSearch ? 'fas fa-search' : 'fas fa-user-slash'"></i>
            <p>{{ friendSearch ? '没有找到匹配的好友' : '暂无好友' }}</p>
          </div>
          <div v-else class="contact-groups">
            <div v-for="group in filteredGroupedContacts" :key="group.key" class="contact-group">
              <div class="group-header" @click="toggleGroup(group.key)">
                <span class="group-key">{{ group.key }}</span>
                <span class="group-count">{{ group.contacts.length }}</span>
                <i :class="['fas', collapsedGroups.includes(group.key) ? 'fa-chevron-right' : 'fa-chevron-down']"></i>
              </div>
              <div v-show="!collapsedGroups.includes(group.key)" class="group-list">
                <div
                    v-for="contact in group.contacts"
                    :key="contact.username"
                    class="contact-row"
                >
                  <div class="contact-main" @click="openChat(contact.username)">
                    <div class="avatar-wrapper">
                      <div
                          class="contact-avatar"
                          :style="getAvatarStyle(contact.username)"
                      >
                        <template v-if="!avatarCache[contact.username]">
                          {{ getAvatarLetter(contact.username) }}
                        </template>
                      </div>
                      <div class="status-dot" :class="contact.online ? 'online' : 'offline'"></div>
                    </div>
                    <div class="contact-info">
                      <span class="contact-name">{{ contact.username }}</span>
                      <span class="contact-status">{{ contact.online ? '在线' : '离线' }}</span>
                    </div>
                  </div>
                  <div class="contact-actions">
                    <button class="action-btn chat-btn" @click.stop="openChat(contact.username)" title="聊天">
                      <i class="fas fa-comment"></i>
                    </button>
                    <button class="action-btn delete-btn" @click.stop="showDeleteConfirmation(contact.username)" title="删除好友">
                      <i class="fas fa-trash-alt"></i>
                    </button>
                    <button class="action-btn block-btn" @click.stop="showBlockConfirmation(contact.username)" title="拉黑">
                      <i class="fas fa-ban"></i>
                    </button>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>

        <!-- 好友请求 -->
        <div v-if="contactSubTab === 'requests'" class="content-panel">
          <div v-if="friendRequests.length === 0" class="empty-state">
            <i class="fas fa-bell-slash"></i>
            <p>暂无好友请求</p>
          </div>
          <div v-else class="request-list">
            <div v-for="request in friendRequests" :key="request.requestId" class="request-row">
              <div class="request-info">
                <div
                    class="contact-avatar"
                    :style="getAvatarStyle(request.fromUser)"
                >
                  <template v-if="!avatarCache[request.fromUser]">
                    {{ getAvatarLetter(request.fromUser) }}
                  </template>
                </div>
                <div class="request-detail">
                  <span class="request-name">{{ request.fromUser }}</span>
                  <span class="request-text">请求添加你为好友</span>
                  <span class="request-time">{{ formatTime(request.createdAt) }}</span>
                </div>
              </div>
              <div class="request-btn-group">
                <button class="btn btn-accept" @click="handleFriendRequest(request.requestId, true)">
                  <i class="fas fa-check"></i> 接受
                </button>
                <button class="btn btn-reject" @click="handleFriendRequest(request.requestId, false)">
                  <i class="fas fa-times"></i> 拒绝
                </button>
              </div>
            </div>
          </div>
        </div>

        <!-- 黑名单 -->
        <div v-if="contactSubTab === 'blacklist'" class="content-panel">
          <div v-if="blacklistUsers.length === 0" class="empty-state">
            <i class="fas fa-user-slash"></i>
            <p>黑名单为空</p>
          </div>
          <div v-else class="blacklist-list">
            <div v-for="user in blacklistUsers" :key="user.username" class="contact-row">
              <div class="contact-main">
                <div class="avatar-wrapper">
                  <div
                      class="contact-avatar"
                      :style="getAvatarStyle(user.username)"
                  >
                    <template v-if="!avatarCache[user.username]">
                      {{ getAvatarLetter(user.username) }}
                    </template>
                  </div>
                  <div class="status-dot offline"></div>
                </div>
                <div class="contact-info">
                  <span class="contact-name">{{ user.username }}</span>
                  <span class="contact-status">已拉黑</span>
                </div>
              </div>
              <div class="contact-actions">
                <button class="action-btn unblock-btn" @click.stop="showUnblockConfirmation(user.username)" title="解除拉黑">
                  <i class="fas fa-user-check"></i>
                </button>
              </div>
            </div>
          </div>
        </div>
      </div>
    </template>

    <!-- ==================== 群组模块 ==================== -->
    <template v-if="mainTab === 'groups'">
      <!-- 群组子 Tab -->
      <div class="sub-tabs">
        <div
            v-for="tab in groupSubTabs"
            :key="tab.key"
            class="sub-tab-item"
            :class="{ active: groupSubTab === tab.key }"
            @click="switchGroupSubTab(tab.key)"
        >
          <i :class="tab.icon"></i>
          <span>{{ tab.label }}</span>
          <div v-if="tab.key === 'pending-requests' && pendingRequests.length > 0" class="tab-badge">{{ pendingRequests.length }}</div>
        </div>
      </div>

      <!-- 创建群聊按钮（管理群聊tab） -->
      <div v-if="groupSubTab === 'managed-groups'" class="create-bar">
        <button class="create-group-btn" @click="openCreateGroupModal">
          <i class="fas fa-plus-circle"></i>
          <span>创建群聊</span>
        </button>
      </div>

      <!-- 群组内容区域 -->
      <div class="page-content">
        <!-- 我的群聊 -->
        <div v-if="groupSubTab === 'my-groups'" class="content-panel">
          <div v-if="isLoadingMyGroups" class="empty-state">
            <div class="loading-spinner"><i class="fas fa-spinner fa-spin"></i></div>
            <p>加载中...</p>
          </div>
          <div v-else-if="myGroups.length === 0" class="empty-state">
            <i class="fas fa-users-slash"></i>
            <p>您还没有加入任何群聊</p>
          </div>
          <div v-else class="group-grid">
            <div v-for="group in myGroups" :key="group.id" class="group-card">
              <div class="group-card-body">
                <div class="group-name">
                  {{ group.name }}
                  <span v-if="group.isOwner" class="badge badge-owner">群主</span>
                </div>
                <div class="group-meta">
                  <span><i class="fas fa-users"></i> {{ group.totalMembers }}人</span>
                  <span><i class="fas fa-user"></i> 群主: {{ group.owner }}</span>
                  <span><i class="fas fa-calendar-alt"></i> {{ formatDate(group.createdAt) }}</span>
                </div>
                <div v-if="group.description" class="group-description">{{ group.description }}</div>
              </div>
              <div class="group-card-actions">
                <button class="btn btn-chat" @click="openGroupChat(group.id)">
                  <i class="fas fa-comment"></i> 聊天
                </button>
                <button class="btn btn-leave" @click="showLeaveOrDisband(group)">
                  <i class="fas fa-sign-out-alt"></i> {{ group.isOwner ? '解散' : '退出' }}
                </button>
              </div>
            </div>
          </div>
        </div>

        <!-- 我管理的群聊 -->
        <div v-if="groupSubTab === 'managed-groups'" class="content-panel">
          <div v-if="isLoadingManagedGroups" class="empty-state">
            <div class="loading-spinner"><i class="fas fa-spinner fa-spin"></i></div>
            <p>加载中...</p>
          </div>
          <div v-else-if="managedGroups.length === 0" class="empty-state">
            <i class="fas fa-crown"></i>
            <p>您还没有创建任何群聊</p>
          </div>
          <div v-else class="group-grid">
            <div v-for="group in managedGroups" :key="group.id" class="group-card">
              <div class="group-card-body">
                <div class="group-name">
                  {{ group.name }}
                  <span class="badge badge-owner">群主</span>
                </div>
                <div class="group-meta">
                  <span><i class="fas fa-users"></i> {{ group.totalMembers }}人</span>
                  <span><i class="fas fa-calendar-alt"></i> {{ formatDate(group.createdAt) }}</span>
                </div>
                <div v-if="group.description" class="group-description">{{ group.description }}</div>
              </div>
              <div class="group-card-actions">
                <button class="btn btn-chat" @click="openGroupChat(group.id)">
                  <i class="fas fa-comment"></i> 聊天
                </button>
                <button class="btn btn-manage" @click="openManageMembers(group.id)">
                  <i class="fas fa-user-cog"></i> 管理
                </button>
                <button class="btn btn-leave" @click="showDisbandConfirmation(group)">
                  <i class="fas fa-sign-out-alt"></i> 解散
                </button>
              </div>
            </div>
          </div>
        </div>

        <!-- 我的申请 -->
        <div v-if="groupSubTab === 'my-requests'" class="content-panel">
          <div v-if="isLoadingMyRequests" class="empty-state">
            <div class="loading-spinner"><i class="fas fa-spinner fa-spin"></i></div>
            <p>加载中...</p>
          </div>
          <div v-else-if="myRequests.length === 0" class="empty-state">
            <i class="fas fa-bell-slash"></i>
            <p>没有待处理的申请</p>
          </div>
          <div v-else class="request-list">
            <div v-for="request in myRequests" :key="request.id" class="request-card">
              <div class="request-card-info">
                <strong>{{ request.groupName }}</strong>
                <span class="request-meta">群主: {{ request.groupOwner }}</span>
                <span class="request-time">申请时间: {{ formatDate(request.createdAt) }}</span>
              </div>
              <div class="request-btn-group">
                <button class="btn btn-reject" @click="cancelJoinRequest(request.id)">
                  <i class="fas fa-times"></i> 取消
                </button>
              </div>
            </div>
          </div>
        </div>

        <!-- 待处理申请 -->
        <div v-if="groupSubTab === 'pending-requests'" class="content-panel">
          <div v-if="isLoadingPendingRequests" class="empty-state">
            <div class="loading-spinner"><i class="fas fa-spinner fa-spin"></i></div>
            <p>加载中...</p>
          </div>
          <div v-else-if="pendingRequests.length === 0" class="empty-state">
            <i class="fas fa-inbox"></i>
            <p>没有待处理的申请</p>
          </div>
          <div v-else class="request-list">
            <div v-for="request in pendingRequests" :key="request.id" class="request-card">
              <div class="request-card-info">
                <strong>{{ request.applicant }}</strong> 申请加入 <strong>{{ request.groupName }}</strong>
                <span class="request-time">申请时间: {{ formatDate(request.createdAt) }}</span>
              </div>
              <div class="request-btn-group">
                <button class="btn btn-accept" @click="handleJoinRequest(request.id, true)">
                  <i class="fas fa-check"></i> 接受
                </button>
                <button class="btn btn-reject" @click="handleJoinRequest(request.id, false)">
                  <i class="fas fa-times"></i> 拒绝
                </button>
              </div>
            </div>
          </div>
        </div>
      </div>
    </template>
  </div>

  <!-- ==================== 弹窗 ==================== -->
  <teleport to="body">
    <!-- 添加好友弹窗 -->
    <div v-if="showAddFriendModal" class="modal" @click="onModalOverlayClick($event, 'addFriend')">
      <div class="modal-content add-friend-modal">
        <div class="modal-header">
          <h2><i class="fas fa-user-plus"></i> 添加好友</h2>
          <button class="close-modal" @click="closeAddFriendModal">
            <i class="fas fa-times"></i>
          </button>
        </div>
        <div class="modal-body">
          <div class="add-friend-search">
            <div class="add-friend-search-bar">
              <i class="fas fa-search search-icon"></i>
              <input
                  type="text"
                  class="add-friend-search-input"
                  v-model="addFriendSearchInput"
                  placeholder="输入用户名搜索您想添加的好友..."
                  @keydown="handleAddFriendSearchKeydown"
                  @input="handleAddFriendSearchInput"
              >
              <button
                  class="add-friend-search-btn"
                  @click="searchUsers"
                  :disabled="isSearchingUsers || !addFriendSearchInput.trim()"
              >
                <i v-if="isSearchingUsers" class="fas fa-spinner fa-spin"></i>
                <span v-else>搜索</span>
              </button>
            </div>
          </div>
          <!-- 推荐用户区域 (未搜索时显示) -->
          <template v-if="!hasSearched">
            <div v-if="isLoadingRecommend" class="empty-state">
              <div class="loading-spinner"><i class="fas fa-spinner fa-spin"></i></div>
              <p>加载推荐用户...</p>
            </div>
            <div v-else-if="recommendedUsers.length === 0" class="add-friend-hint">
              <i class="fas fa-search"></i>
              <h3>搜索并添加好友</h3>
              <p>输入用户名，搜索您想要添加的好友</p>
            </div>
            <div v-else class="add-friend-results">
              <div class="results-header recommend-header">
                <span><i class="fas fa-wand-magic-sparkles"></i> 为你推荐</span>
                <button class="refresh-btn" @click="fetchRecommendedUsers" :disabled="isLoadingRecommend">
                  <i class="fas fa-refresh" :class="{ 'fa-spin': isLoadingRecommend }"></i> 换一批
                </button>
              </div>
              <div v-for="user in recommendedUsers" :key="user.username" class="add-friend-item">
                <div class="add-friend-user-info" @click="viewUserProfile(user.username)">
                  <div class="avatar-wrapper">
                    <div
                        class="contact-avatar"
                        :style="getAvatarStyle(user.username)"
                    >
                      <template v-if="!avatarCache[user.username]">
                        {{ getAvatarLetter(user.username) }}
                      </template>
                    </div>
                    <div class="status-dot" :class="user.online ? 'online' : 'offline'"></div>
                  </div>
                  <div class="add-friend-user-detail">
                    <span class="add-friend-username">{{ user.username }}</span>
                    <span class="add-friend-status" v-if="user.bio">{{ user.bio }}</span>
                    <span class="add-friend-status" v-else>{{ user.online ? '在线' : '离线' }}</span>
                  </div>
                </div>
                <div class="add-friend-action">
                  <button v-if="user.isCurrentUser" class="btn btn-disabled" disabled>
                    <i class="fas fa-user"></i> 当前用户
                  </button>
                  <button v-else-if="user.isFriend" class="btn btn-disabled" disabled>
                    <i class="fas fa-check"></i> 已是好友
                  </button>
                  <button v-else class="btn btn-add" @click.stop="sendFriendRequest(user.username)">
                    <i class="fas fa-user-plus"></i> 添加好友
                  </button>
                </div>
              </div>
            </div>
          </template>
          <!-- 搜索结果区域 -->
          <template v-else>
            <div v-if="isSearchingUsers" class="empty-state">
              <div class="loading-spinner"><i class="fas fa-spinner fa-spin"></i></div>
              <p>搜索中...</p>
            </div>
            <div v-else-if="searchResults.length === 0" class="empty-state">
              <i class="fas fa-search-minus"></i>
              <p>未找到匹配的用户</p>
            </div>
            <div v-else class="add-friend-results">
              <div class="results-header">
                <span>共找到 <strong>{{ userSearchTotal }}</strong> 个用户</span>
              </div>
              <div v-for="user in searchResults" :key="user.username" class="add-friend-item">
                <div class="add-friend-user-info" @click="viewUserProfile(user.username)">
                  <div class="avatar-wrapper">
                    <div
                        class="contact-avatar"
                        :style="getAvatarStyle(user.username)"
                    >
                      <template v-if="!avatarCache[user.username]">
                        {{ getAvatarLetter(user.username) }}
                      </template>
                    </div>
                    <div class="status-dot" :class="user.online ? 'online' : 'offline'"></div>
                  </div>
                  <div class="add-friend-user-detail">
                    <span class="add-friend-username">{{ user.username }}</span>
                    <span class="add-friend-status">{{ user.online ? '在线' : '离线' }}</span>
                  </div>
                </div>
                <div class="add-friend-action">
                  <button v-if="user.isCurrentUser" class="btn btn-disabled" disabled>
                    <i class="fas fa-user"></i> 当前用户
                  </button>
                  <button v-else-if="user.isFriend" class="btn btn-disabled" disabled>
                    <i class="fas fa-check"></i> 已是好友
                  </button>
                  <button v-else class="btn btn-add" @click.stop="sendFriendRequest(user.username)">
                    <i class="fas fa-user-plus"></i> 添加好友
                  </button>
                </div>
              </div>
              <div v-if="userSearchTotalPages > 1" class="pagination-bar">
                <button class="pager-btn" :disabled="userSearchPage <= 1 || isSearchingUsers"
                        @click="searchUsers(userSearchPage - 1)">
                  <i class="fas fa-chevron-left"></i> 上一页
                </button>
                <span class="pager-info">{{ userSearchPage }} / {{ userSearchTotalPages }}</span>
                <button class="pager-btn" :disabled="userSearchPage >= userSearchTotalPages || isSearchingUsers"
                        @click="searchUsers(userSearchPage + 1)">
                  下一页 <i class="fas fa-chevron-right"></i>
                </button>
              </div>
            </div>
          </template>
        </div>
      </div>
    </div>

    <!-- 加入群聊弹窗 -->
    <div v-if="showJoinGroupModal" class="modal" @click="onModalOverlayClick($event, 'joinGroup')">
      <div class="modal-content add-friend-modal">
        <div class="modal-header">
          <h2><i class="fas fa-sign-in-alt"></i> 加入群聊</h2>
          <button class="close-modal" @click="closeJoinGroupModal">
            <i class="fas fa-times"></i>
          </button>
        </div>
        <div class="modal-body">
          <div class="add-friend-search">
            <div class="add-friend-search-bar">
              <i class="fas fa-search search-icon"></i>
              <input
                  type="text"
                  class="add-friend-search-input"
                  v-model="joinGroupSearchInput"
                  placeholder="输入群聊名称搜索您想加入的群聊..."
                  @keydown="handleJoinGroupSearchKeydown"
              >
              <button
                  class="add-friend-search-btn"
                  @click="searchGroups"
                  :disabled="isSearchingGroups || !joinGroupSearchInput.trim()"
              >
                <i v-if="isSearchingGroups" class="fas fa-spinner fa-spin"></i>
                <span v-else>搜索</span>
              </button>
            </div>
          </div>
          <div v-if="!hasSearchedGroups" class="add-friend-hint">
            <i class="fas fa-users"></i>
            <h3>搜索并加入群聊</h3>
            <p>输入群聊名称，搜索您想要加入的群聊</p>
          </div>
          <div v-else-if="isSearchingGroups" class="empty-state">
            <div class="loading-spinner"><i class="fas fa-spinner fa-spin"></i></div>
            <p>搜索中...</p>
          </div>
          <div v-else-if="groupSearchResults.length === 0" class="empty-state">
            <i class="fas fa-search-minus"></i>
            <p>未找到匹配的群聊</p>
          </div>
          <div v-else class="add-friend-results">
            <div class="results-header">
              <span>共找到 <strong>{{ groupSearchTotal }}</strong> 个群聊</span>
            </div>
            <div v-for="group in groupSearchResults" :key="group.id" class="add-friend-item">
                <div class="add-friend-user-info">
                  <div class="avatar-wrapper">
                    <div class="contact-avatar group-avatar" :style="getGroupAvatarStyle(group.name)">
                      {{ getGroupAvatarLetter(group.name) }}
                    </div>
                  </div>
                  <div class="add-friend-user-detail">
                    <span class="add-friend-username">
                      {{ group.name }}
                      <span v-if="group.isFull" class="badge badge-full">已满</span>
                    </span>
                    <span class="add-friend-status">
                      <i class="fas fa-users"></i> {{ group.totalMembers }}人 · 群主: {{ group.owner }}
                    </span>
                  </div>
                </div>
                <div class="add-friend-action">
                  <button
                      v-if="group.isFull"
                      class="btn btn-disabled"
                      disabled
                  >
                    <i class="fas fa-ban"></i> 已满
                  </button>
                  <button
                      v-else
                      class="btn btn-add"
                      @click="requestJoinGroup(group.id)"
                  >
                    <i class="fas fa-user-plus"></i> 申请加入
                  </button>
                </div>
              </div>
              <div v-if="groupSearchTotalPages > 1" class="pagination-bar">
                <button class="pager-btn" :disabled="groupSearchPage <= 1 || isSearchingGroups"
                        @click="searchGroups(groupSearchPage - 1)">
                  <i class="fas fa-chevron-left"></i> 上一页
                </button>
                <span class="pager-info">{{ groupSearchPage }} / {{ groupSearchTotalPages }}</span>
                <button class="pager-btn" :disabled="groupSearchPage >= groupSearchTotalPages || isSearchingGroups"
                        @click="searchGroups(groupSearchPage + 1)">
                  下一页 <i class="fas fa-chevron-right"></i>
                </button>
              </div>
            </div>
        </div>
      </div>
    </div>

    <!-- 创建群聊弹窗 -->
    <div v-if="showCreateModal" class="modal" @click="onModalOverlayClick($event, 'create')">
      <div class="modal-content">
        <div class="modal-header">
          <h2><i class="fas fa-plus-circle"></i> 创建新群聊</h2>
          <button class="close-modal" @click="showCreateModal = false">
            <i class="fas fa-times"></i>
          </button>
        </div>
        <div class="modal-body">
          <div class="form-group">
            <label><i class="fas fa-signature"></i> 群聊名称</label>
            <input type="text" v-model="createGroupName" placeholder="输入群聊名称" class="form-input">
          </div>
          <div class="form-group">
            <label><i class="fas fa-align-left"></i> 群聊描述 (可选)</label>
            <textarea v-model="createGroupDesc" rows="3" placeholder="输入群聊描述" class="form-input"></textarea>
          </div>
          <div class="modal-footer">
            <button class="btn btn-reject" @click="showCreateModal = false">取消</button>
            <button class="btn btn-accept" @click="createGroup">创建</button>
          </div>
        </div>
      </div>
    </div>

    <!-- 管理成员弹窗 -->
    <div v-if="showMembersModal" class="modal" @click="onModalOverlayClick($event, 'members')">
      <div class="modal-content">
        <div class="modal-header">
          <h2><i class="fas fa-user-cog"></i> 管理群成员</h2>
          <button class="close-modal" @click="showMembersModal = false">
            <i class="fas fa-times"></i>
          </button>
        </div>
        <div class="modal-body">
          <div v-if="isLoadingMembers" class="empty-state">
            <div class="loading-spinner"><i class="fas fa-spinner fa-spin"></i></div>
            <p>加载中...</p>
          </div>
          <div v-else-if="groupMembers.length === 0" class="empty-state">
            <i class="fas fa-users-slash"></i>
            <p>没有成员</p>
          </div>
          <div v-else class="members-list">
            <div v-for="member in groupMembers" :key="member.username" class="member-item">
              <div class="member-info">
                <span class="member-username">{{ member.username }}</span>
                <span v-if="member.isOwner" class="badge badge-owner">群主</span>
              </div>
              <button
                  v-if="!member.isOwner"
                  class="btn btn-kick"
                  @click="kickMember(member.username)"
              >
                <i class="fas fa-user-minus"></i> 踢出
              </button>
            </div>
          </div>
          <div class="modal-footer">
            <button class="btn btn-reject" @click="showMembersModal = false">关闭</button>
          </div>
        </div>
      </div>
    </div>

    <!-- 退出/解散确认弹窗 -->
    <div v-if="showLeaveModal" class="confirmation-modal" @click="onConfirmationOverlayClick($event, 'leave')">
      <div class="confirmation-content">
        <h3><i class="fas fa-exclamation-circle"></i> {{ leaveTargetIsOwner ? '确认解散' : '确认退出' }}</h3>
        <p>{{ leaveTargetIsOwner ? '确定要解散群聊 ' + leaveTargetName + ' 吗？这将删除所有群聊数据！' : '确定要退出群聊 ' + leaveTargetName + ' 吗？' }}</p>
        <div class="confirmation-buttons">
          <button class="btn btn-reject" @click="showLeaveModal = false">取消</button>
          <button class="btn btn-delete" @click="confirmLeaveGroup">{{ leaveTargetIsOwner ? '确认解散' : '确认退出' }}</button>
        </div>
      </div>
    </div>

    <!-- 删除好友确认弹窗 -->
    <div v-if="showDeleteModal" class="confirmation-modal" @click="onConfirmationOverlayClick($event, 'delete')">
      <div class="confirmation-content">
        <h3><i class="fas fa-exclamation-circle"></i> 确认删除</h3>
        <p>确定要删除好友 {{ confirmTarget }} 吗？此操作不可恢复。</p>
        <div class="confirmation-buttons">
          <button class="btn btn-reject" @click="showDeleteModal = false">取消</button>
          <button class="btn btn-delete" @click="deleteContact">确认删除</button>
        </div>
      </div>
    </div>

    <!-- 拉黑确认弹窗 -->
    <div v-if="showBlockModal" class="confirmation-modal" @click="onConfirmationOverlayClick($event, 'block')">
      <div class="confirmation-content">
        <h3><i class="fas fa-ban"></i> 确认拉黑</h3>
        <p>确定要拉黑用户 {{ confirmTarget }} 吗？拉黑后将无法接收对方消息。</p>
        <div class="confirmation-buttons">
          <button class="btn btn-reject" @click="showBlockModal = false">取消</button>
          <button class="btn btn-delete" @click="blockUser">确认拉黑</button>
        </div>
      </div>
    </div>

    <!-- 解除拉黑弹窗 -->
    <div v-if="showUnblockModal" class="confirmation-modal" @click="onConfirmationOverlayClick($event, 'unblock')">
      <div class="confirmation-content">
        <h3><i class="fas fa-user-check"></i> 解除拉黑</h3>
        <p>确定要解除对 {{ confirmTarget }} 的拉黑吗？</p>
        <div class="confirmation-buttons">
          <button class="btn btn-reject" @click="showUnblockModal = false">取消</button>
          <button class="btn btn-accept" @click="unblockUser">解除拉黑</button>
        </div>
      </div>
    </div>
  </teleport>
</template>

<script setup>
import { ref, reactive, computed, onMounted, inject } from 'vue'
import { api } from '@/js/common/api-client.js'

const navigateTo = inject('navigateTo')
const mainTab = ref('contacts')

// ==================== 好友模块 ====================
const contactSubTabs = [
  { key: 'contacts', label: '好友列表', icon: 'fas fa-user-friends' },
  { key: 'requests', label: '好友请求', icon: 'fas fa-user-plus' },
  { key: 'blacklist', label: '黑名单', icon: 'fas fa-ban' },
]

const statusFilters = [
  { key: 'all', label: '全部', icon: 'fas fa-users' },
  { key: 'online', label: '在线', icon: 'fas fa-circle online-icon' },
  { key: 'offline', label: '离线', icon: 'fas fa-circle offline-icon' },
]

const contactSubTab = ref('contacts')
const addFriendSearchInput = ref('')
const friendSearch = ref('')
const currentFilter = ref('all')
const isLoading = ref(false)
const allContacts = ref([])
const friendRequests = ref([])
const blacklistUsers = ref([])
const searchResults = ref([])
const collapsedGroups = ref([])
const avatarCache = reactive({})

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
const showDeleteModal = ref(false)
const showBlockModal = ref(false)
const showUnblockModal = ref(false)
const confirmTarget = ref('')

// ==================== 群组模块 ====================
const groupSubTabs = [
  { key: 'my-groups', label: '我的群聊', icon: 'fas fa-user-friends' },
  { key: 'managed-groups', label: '我管理的群聊', icon: 'fas fa-crown' },
  { key: 'my-requests', label: '我的申请', icon: 'fas fa-bell' },
  { key: 'pending-requests', label: '待处理申请', icon: 'fas fa-inbox' },
]

const groupSubTab = ref('my-groups')
const joinGroupSearchInput = ref('')
const myGroups = ref([])
const managedGroups = ref([])
const myRequests = ref([])
const pendingRequests = ref([])
const groupSearchResults = ref([])
const groupSearchPage = ref(1)
const groupSearchTotalPages = ref(1)
const groupSearchTotal = ref(0)
const GROUP_SEARCH_SIZE = 20
const groupMembers = ref([])

const isLoadingMyGroups = ref(false)
const isLoadingManagedGroups = ref(false)
const isLoadingMyRequests = ref(false)
const isLoadingPendingRequests = ref(false)
const isLoadingMembers = ref(false)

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

// ==================== 通用 ====================
const globalMessage = ref('')
const globalMessageType = ref('success')

function showMessage(message, isSuccess) {
  globalMessage.value = message
  globalMessageType.value = isSuccess ? 'success' : 'error'
  setTimeout(() => { globalMessage.value = '' }, 3000)
}

function switchMainTab(tab) {
  mainTab.value = tab
  if (tab === 'contacts') {
    loadContacts()
  } else if (tab === 'groups') {
    loadMyGroups()
  }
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
    filtered = filtered.filter(c => c.username && c.username.toLowerCase().includes(term))
  }

  filtered = [...filtered].sort((a, b) => (a.username || '').localeCompare(b.username || ''))

  const groups = {}
  filtered.forEach(contact => {
    const firstChar = (contact.username || '#')[0].toUpperCase()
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

function getAvatarLetter(username) {
  return (username || '?').charAt(0).toUpperCase()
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

function getGroupAvatarLetter(name) {
  return (name || '?').charAt(0).toUpperCase()
}

function getGroupAvatarStyle(name) {
  const colors = [
    '#10b981', '#f59e0b', '#8b5cf6', '#ec4899', '#06b6d4',
    '#f97316', '#6366f1', '#14b8a6', '#e11d48', '#3b82f6',
  ]
  const hash = (name || '').split('').reduce((acc, c) => acc + c.charCodeAt(0), 0)
  const color = colors[hash % colors.length]
  return {
    background: `linear-gradient(135deg, ${color}, ${color}dd)`,
    color: '#ffffff',
  }
}

async function fetchAvatar(username) {
  if (avatarCache[username] !== undefined) return avatarCache[username]
  try {
    const response = await api.get('/profile/by-username?username=' + encodeURIComponent(username))
    if (response.ok) {
      const profile = await response.json()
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

function switchContactSubTab(tab) {
  contactSubTab.value = tab
  if (tab === 'requests') loadFriendRequests()
  if (tab === 'blacklist') loadBlacklist()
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

async function loadContacts() {
  try {
    const response = await api.post('/v1/contacts/list', {})
    const data = await response.json().catch(() => [])
    allContacts.value = data || []
    allContacts.value.forEach(c => { if (c.username) fetchAvatar(c.username) })
  } catch (error) {
    console.error('加载好友失败:', error)
    showMessage('<i class="fas fa-exclamation-triangle"></i> 加载好友失败', false)
  }
}

async function loadFriendRequests() {
  try {
    const response = await api.post('/v1/contacts/request-list', {})
    const data = await response.json().catch(() => [])
    friendRequests.value = data || []
    friendRequests.value.forEach(r => { if (r.fromUser) fetchAvatar(r.fromUser) })
  } catch (error) {
    console.error('加载好友请求失败:', error)
    showMessage('<i class="fas fa-exclamation-triangle"></i> 加载好友请求失败', false)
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
    showMessage('<i class="fas fa-exclamation-triangle"></i> 加载黑名单失败', false)
  }
}

async function fetchRecommendedUsers() {
  const currentUsername = localStorage.getItem('username') || ''
  isLoadingRecommend.value = true
  recommendedUsers.value = []
  try {
    const response = await api.post('/users/recommend', {
      page: 1,
      currentUsername: currentUsername,
      seed: null
    })
    if (!response.ok) {
      const error = await response.text().catch(() => '获取推荐用户失败')
      throw new Error(error)
    }
    const data = await response.json()
    recommendSeed.value = data.seed || null
    const users = (data.users || []).filter(u =>
        u.username !== currentUsername
    ).map(u => ({
      ...u,
      online: false,
      isCurrentUser: u.username === currentUsername,
      isFriend: false
    }))
    recommendedUsers.value = users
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
  hasSearched.value = true
  isSearchingUsers.value = true
  searchResults.value = []
  try {
    const response = await api.post('/v1/contacts/search', {
      searchQuery: query,
      page,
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
    showMessage('<i class="fas fa-times-circle"></i> ' + error.message, false)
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
  showAddFriendModal.value = true
  fetchRecommendedUsers()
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
    showMessage('<i class="fas fa-paper-plane"></i> ' + message, true)
    showAddFriendModal.value = false
  } catch (error) {
    showMessage('<i class="fas fa-times-circle"></i> ' + error.message, false)
  }
}

async function handleFriendRequest(requestId, accept) {
  try {
    await api.post('/v1/contacts/handle-request', { requestId, accept })
    showMessage(
        accept ? '<i class="fas fa-check-circle"></i> 好友请求已接受' : '<i class="fas fa-times-circle"></i> 好友请求已拒绝',
        true
    )
    loadFriendRequests()
    loadContacts()
  } catch (error) {
    showMessage('<i class="fas fa-times-circle"></i> ' + (error.message || '处理好友请求失败'), false)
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
    showMessage('<i class="fas fa-times-circle"></i> ' + error.message, false)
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
    showMessage('<i class="fas fa-times-circle"></i> ' + error.message, false)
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
    showMessage('<i class="fas fa-times-circle"></i> ' + error.message, false)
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
function switchGroupSubTab(tab) {
  groupSubTab.value = tab
  if (tab === 'my-groups') loadMyGroups()
  if (tab === 'managed-groups') loadManagedGroups()
  if (tab === 'my-requests') loadMyRequests()
  if (tab === 'pending-requests') loadPendingRequests()
}

function formatDate(dateString) {
  const date = new Date(dateString)
  return date.getFullYear() + '-' +
      (date.getMonth() + 1).toString().padStart(2, '0') + '-' +
      date.getDate().toString().padStart(2, '0') + ' ' +
      date.getHours().toString().padStart(2, '0') + ':' +
      date.getMinutes().toString().padStart(2, '0')
}

async function loadMyGroups() {
  isLoadingMyGroups.value = true
  try {
    const response = await api.get('/groups/my-groups')
    if (!response.ok) throw new Error('获取群聊失败')
    const data = await response.json()
    myGroups.value = data || []
  } catch (error) {
    showMessage('<i class="fas fa-times-circle"></i> 加载群聊失败: ' + error.message, false)
  } finally {
    isLoadingMyGroups.value = false
  }
}

async function loadManagedGroups() {
  isLoadingManagedGroups.value = true
  try {
    const response = await api.get('/groups/managed-groups')
    if (!response.ok) throw new Error('获取管理的群聊失败')
    const data = await response.json()
    managedGroups.value = data || []
  } catch (error) {
    showMessage('<i class="fas fa-times-circle"></i> 加载管理的群聊失败: ' + error.message, false)
  } finally {
    isLoadingManagedGroups.value = false
  }
}

async function loadMyRequests() {
  isLoadingMyRequests.value = true
  try {
    const response = await api.get('/groups/my-requests')
    if (!response.ok) throw new Error('获取我的申请失败')
    const data = await response.json()
    myRequests.value = data || []
  } catch (error) {
    showMessage('<i class="fas fa-times-circle"></i> 加载我的申请失败: ' + error.message, false)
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
    showMessage('<i class="fas fa-times-circle"></i> 加载待处理申请失败: ' + error.message, false)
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
    showMessage('<i class="fas fa-times-circle"></i> 操作失败: ' + error.message, false)
  }
}

function openCreateGroupModal() {
  createGroupName.value = ''
  createGroupDesc.value = ''
  showCreateModal.value = true
}

async function createGroup() {
  const name = createGroupName.value.trim()
  if (!name) {
    showMessage('<i class="fas fa-exclamation-circle"></i> 请输入群聊名称', false)
    return
  }
  try {
    const response = await api.post('/groups', { name, description: createGroupDesc.value.trim() })
    if (!response.ok) throw new Error('该群名已存在')
    showMessage('<i class="fas fa-check-circle"></i> 群聊创建成功', true)
    showCreateModal.value = false
    loadManagedGroups()
    loadMyGroups()
  } catch (error) {
    showMessage('<i class="fas fa-times-circle"></i> 创建群聊失败: ' + error.message, false)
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
  hasSearchedGroups.value = true
  isSearchingGroups.value = true
  groupSearchResults.value = []
  try {
    const response = await api.get(
      '/groups/search?query=' + encodeURIComponent(query) + '&page=' + page + '&size=' + GROUP_SEARCH_SIZE,
    )
    if (!response.ok) throw new Error('搜索群聊失败')
    const data = await response.json()
    groupSearchResults.value = data.records || []
    groupSearchPage.value = data.page || 1
    groupSearchTotalPages.value = data.totalPages || 1
    groupSearchTotal.value = data.total != null ? data.total : groupSearchResults.value.length
  } catch (error) {
    showMessage('<i class="fas fa-times-circle"></i> 搜索群聊失败: ' + error.message, false)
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
    showMessage('<i class="fas fa-times-circle"></i> 申请加入失败: ' + error.message, false)
  }
}

async function cancelJoinRequest(requestId) {
  try {
    const response = await api.post('/groups/cancel-request', { requestId: parseInt(requestId) })
    if (!response.ok) throw new Error('取消申请失败')
    showMessage('<i class="fas fa-check-circle"></i> 已取消加入申请', true)
    loadMyRequests()
  } catch (error) {
    showMessage('<i class="fas fa-times-circle"></i> 取消申请失败: ' + error.message, false)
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
    showMessage('<i class="fas fa-times-circle"></i> 处理申请失败: ' + error.message, false)
  }
}

async function openManageMembers(groupId) {
  currentManageGroupId.value = groupId
  showMembersModal.value = true
  await loadGroupMembers(groupId)
}

async function loadGroupMembers(groupId) {
  isLoadingMembers.value = true
  groupMembers.value = []
  try {
    const response = await api.get('/groups/' + groupId + '/members')
    if (!response.ok) throw new Error('获取群成员失败')
    const data = await response.json()
    groupMembers.value = data || []
  } catch (error) {
    showMessage('<i class="fas fa-times-circle"></i> 加载成员失败: ' + error.message, false)
  } finally {
    isLoadingMembers.value = false
  }
}

async function kickMember(username) {
  try {
    const response = await api.post('/groups/' + currentManageGroupId.value + '/kick', { username })
    if (!response.ok) throw new Error('踢出成员失败')
    showMessage('<i class="fas fa-check-circle"></i> 已成功踢出成员 ' + username, true)
    loadGroupMembers(currentManageGroupId.value)
    loadManagedGroups()
    loadMyGroups()
  } catch (error) {
    showMessage('<i class="fas fa-times-circle"></i> 踢出成员失败: ' + error.message, false)
  }
}

// ==================== 弹窗通用 ====================
function onModalOverlayClick(e, modal) {
  if (e.target === e.currentTarget) {
    if (modal === 'addFriend') showAddFriendModal.value = false
    if (modal === 'joinGroup') showJoinGroupModal.value = false
    if (modal === 'create') showCreateModal.value = false
    if (modal === 'members') showMembersModal.value = false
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
})
</script>

<style scoped>
/* 蓝绿主题 - 专业IM风格 */
.contacts-groups-page {
  --primary-color: #2563eb;
  --primary-dark: #1d4ed8;
  --primary-light: rgba(37, 99, 235, 0.08);
  --primary-glow: rgba(37, 99, 235, 0.15);
  --accent-color: #10b981;
  --accent-light: rgba(16, 185, 129, 0.1);
  --accent-dark: #059669;
  --bg-color: #f0f4ff;
  --card-bg: #ffffff;
  --text-primary: #1e293b;
  --text-secondary: #64748b;
  --text-muted: #94a3b8;
  --border-color: #e2e8f0;
  --online-color: #10b981;
  --offline-color: #94a3b8;
  --danger-color: #ef4444;
  --danger-light: rgba(239, 68, 68, 0.1);
  --danger-dark: #dc2626;
  --success-color: #10b981;
  --warning-color: #f59e0b;
  --shadow-sm: 0 1px 2px rgba(0, 0, 0, 0.05);
  --shadow-md: 0 4px 6px -1px rgba(0, 0, 0, 0.07), 0 2px 4px -2px rgba(0, 0, 0, 0.05);
  --shadow-lg: 0 10px 15px -3px rgba(0, 0, 0, 0.08), 0 4px 6px -4px rgba(0, 0, 0, 0.04);
  --transition: all 0.25s cubic-bezier(0.4, 0, 0.2, 1);
  min-height: 100vh;
  background: linear-gradient(180deg, #eff6ff 0%, #f0f4ff 30%, #f8fafc 100%);
  display: flex;
  flex-direction: column;
}

/* 顶部导航栏 */
.page-header {
  background: linear-gradient(135deg, #2563eb 0%, #1d4ed8 50%, #1e40af 100%);
  padding: 16px 20px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  position: sticky;
  top: 0;
  z-index: 100;
  box-shadow: 0 4px 20px rgba(37, 99, 235, 0.3);
}

.header-left {
  display: flex;
  align-items: center;
  gap: 12px;
}

.logo-icon {
  width: 42px;
  height: 42px;
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.2);
  backdrop-filter: blur(10px);
  display: flex;
  align-items: center;
  justify-content: center;
  color: white;
  font-size: 20px;
  border: 1px solid rgba(255, 255, 255, 0.25);
}

.header-title {
  display: flex;
  flex-direction: column;
}

.header-title h1 {
  margin: 0;
  font-size: 18px;
  font-weight: 700;
  color: #ffffff;
  letter-spacing: 0.5px;
}

.header-subtitle {
  font-size: 12px;
  color: rgba(255, 255, 255, 0.75);
  margin-top: 2px;
}

.header-actions {
  display: flex;
  gap: 8px;
}

.header-action-btn {
  width: 38px;
  height: 38px;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.2);
  backdrop-filter: blur(10px);
  border: 1px solid rgba(255, 255, 255, 0.25);
  color: white;
  font-size: 16px;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: var(--transition);
}

.header-action-btn:hover {
  background: rgba(255, 255, 255, 0.35);
  transform: scale(1.1);
  box-shadow: 0 0 20px rgba(255, 255, 255, 0.3);
}

/* 全局消息 */
.global-message {
  padding: 12px 16px;
  font-size: 13px;
  display: flex;
  align-items: center;
  gap: 8px;
  animation: fadeIn 0.3s ease;
  margin: 8px 12px 0;
  border-radius: 8px;
  font-weight: 500;
}

.global-message.success {
  background: linear-gradient(135deg, rgba(16, 185, 129, 0.1), rgba(16, 185, 129, 0.05));
  color: #059669;
  border: 1px solid rgba(16, 185, 129, 0.2);
}

.global-message.error {
  background: linear-gradient(135deg, rgba(239, 68, 68, 0.1), rgba(239, 68, 68, 0.05));
  color: #dc2626;
  border: 1px solid rgba(239, 68, 68, 0.2);
}

/* 主导航 Tab */
.main-tabs {
  display: flex;
  background: var(--card-bg);
  border-bottom: 2px solid var(--border-color);
  padding: 0;
  box-shadow: var(--shadow-sm);
}

.main-tab-item {
  flex: 1;
  padding: 14px 0;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  font-size: 15px;
  color: var(--text-secondary);
  cursor: pointer;
  position: relative;
  transition: var(--transition);
  font-weight: 600;
  letter-spacing: 0.5px;
}

.main-tab-item:hover {
  color: var(--primary-color);
  background: var(--primary-light);
}

.main-tab-item.active {
  color: var(--primary-color);
}

.main-tab-item.active::after {
  content: '';
  position: absolute;
  bottom: 0;
  left: 50%;
  transform: translateX(-50%);
  width: 48px;
  height: 3px;
  background: linear-gradient(90deg, var(--primary-color), var(--accent-color));
  border-radius: 3px;
}

/* 搜索栏 */
.search-bar {
  margin: 12px 16px;
  padding: 10px 16px;
  background: var(--card-bg);
  border-radius: 12px;
  border: 1px solid var(--border-color);
  display: flex;
  align-items: center;
  gap: 10px;
  box-shadow: var(--shadow-sm);
  transition: var(--transition);
}

.search-bar:focus-within {
  border-color: var(--primary-color);
  box-shadow: 0 0 0 3px var(--primary-glow);
}

.search-icon {
  color: var(--primary-color);
  font-size: 15px;
}

.search-input {
  flex: 1;
  border: none;
  outline: none;
  font-size: 14px;
  background: transparent;
  color: var(--text-primary);
}

.search-input::placeholder {
  color: var(--text-muted);
}

/* 子 Tab */
.sub-tabs {
  display: flex;
  background: var(--card-bg);
  border-bottom: 1px solid var(--border-color);
  padding: 0 8px;
  box-shadow: var(--shadow-sm);
}

.sub-tab-item {
  flex: 1;
  padding: 12px 0;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  font-size: 13px;
  color: var(--text-secondary);
  cursor: pointer;
  position: relative;
  transition: var(--transition);
  font-weight: 500;
}

.sub-tab-item:hover {
  color: var(--primary-color);
  background: var(--primary-light);
}

.sub-tab-item.active {
  color: var(--primary-color);
  font-weight: 600;
}

.sub-tab-item.active::after {
  content: '';
  position: absolute;
  bottom: 0;
  left: 50%;
  transform: translateX(-50%);
  width: 24px;
  height: 3px;
  background: linear-gradient(90deg, var(--primary-color), var(--accent-color));
  border-radius: 3px;
}

.tab-badge {
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border-radius: 9px;
  background: linear-gradient(135deg, #ef4444, #dc2626);
  color: white;
  font-size: 11px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 600;
  box-shadow: 0 2px 6px rgba(239, 68, 68, 0.3);
}

/* 过滤器栏 */
.filter-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 10px 16px;
  background: var(--card-bg);
  border-bottom: 1px solid var(--border-color);
}

.filter-btn {
  padding: 6px 14px;
  border: 1px solid var(--border-color);
  border-radius: 20px;
  background: var(--card-bg);
  font-size: 13px;
  color: var(--text-secondary);
  cursor: pointer;
  display: flex;
  align-items: center;
  gap: 6px;
  transition: var(--transition);
  margin-right: 8px;
  font-weight: 500;
}

.filter-btn:hover {
  border-color: var(--primary-color);
  color: var(--primary-color);
  background: var(--primary-light);
}

.filter-btn.active {
  background: linear-gradient(135deg, var(--primary-light), rgba(37, 99, 235, 0.12));
  border-color: var(--primary-color);
  color: var(--primary-color);
  font-weight: 600;
  box-shadow: 0 2px 8px rgba(37, 99, 235, 0.15);
}

.filter-btn .online-icon {
  color: var(--online-color);
}

.filter-btn .offline-icon {
  color: var(--offline-color);
}

.inline-search {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 12px;
  background: var(--bg-color);
  border-radius: 20px;
  border: 1px solid transparent;
  transition: var(--transition);
}

.inline-search:focus-within {
  border-color: var(--primary-color);
  background: var(--card-bg);
}

.inline-search i {
  color: var(--text-muted);
  font-size: 12px;
}

.inline-search input {
  border: none;
  outline: none;
  font-size: 13px;
  background: transparent;
  width: 120px;
  color: var(--text-primary);
}

.inline-search input::placeholder {
  color: var(--text-muted);
}

/* 创建群聊按钮栏 */
.create-bar {
  padding: 10px 16px;
  background: var(--card-bg);
  border-bottom: 1px solid var(--border-color);
  display: flex;
  justify-content: flex-end;
}

.create-group-btn {
  padding: 8px 18px;
  border: none;
  border-radius: 10px;
  background: linear-gradient(135deg, var(--primary-color), var(--primary-dark));
  color: white;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  display: flex;
  align-items: center;
  gap: 6px;
  transition: var(--transition);
  box-shadow: 0 4px 12px rgba(37, 99, 235, 0.3);
}

.create-group-btn:hover {
  box-shadow: 0 6px 20px rgba(37, 99, 235, 0.4);
  transform: translateY(-1px);
}

/* 内容区域 */
.page-content {
  flex: 1;
  overflow-y: auto;
}

.content-panel {
  padding: 8px 0;
}

/* 空状态 */
.empty-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 60px 20px;
  color: var(--text-secondary);
}

.empty-state i {
  font-size: 48px;
  margin-bottom: 16px;
  opacity: 0.4;
  background: linear-gradient(135deg, var(--primary-color), var(--accent-color));
  -webkit-background-clip: text;
  -webkit-text-fill-color: transparent;
  background-clip: text;
}

.empty-state p {
  font-size: 14px;
  margin: 0;
  color: var(--text-muted);
}

.loading-spinner {
  font-size: 32px;
  margin-bottom: 16px;
  color: var(--primary-color);
}

/* 联系人分组 */
.contact-groups {
  padding: 0 8px;
}

.contact-group {
  margin-bottom: 6px;
}

.group-header {
  padding: 10px 12px;
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  font-weight: 700;
  color: var(--primary-color);
  cursor: pointer;
  background: transparent;
  transition: var(--transition);
  border-radius: 8px;
  letter-spacing: 0.5px;
  text-transform: uppercase;
}

.group-header:hover {
  background: var(--primary-light);
}

.group-key {
  min-width: 24px;
  text-align: center;
  background: linear-gradient(135deg, var(--primary-color), var(--primary-dark));
  color: white;
  border-radius: 6px;
  padding: 2px 8px;
  font-size: 11px;
}

.group-count {
  font-size: 11px;
  font-weight: 500;
  color: var(--text-muted);
}

.group-header i {
  font-size: 12px;
  color: var(--text-muted);
  transition: var(--transition);
}

.group-header:hover i {
  color: var(--primary-color);
}

.group-list {
  display: block;
}

/* 联系人行 */
.contact-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 12px;
  background: var(--card-bg);
  margin: 0 4px 2px;
  cursor: pointer;
  transition: var(--transition);
  border-radius: 10px;
  border: 1px solid transparent;
  box-shadow: var(--shadow-sm);
}

.contact-row:hover {
  background: var(--primary-light);
  border-color: rgba(37, 99, 235, 0.15);
  box-shadow: var(--shadow-md);
  transform: translateX(2px);
}

.contact-main {
  display: flex;
  align-items: center;
  flex: 1;
  min-width: 0;
}

.avatar-wrapper {
  position: relative;
  margin-right: 12px;
}

.contact-avatar {
  width: 38px;
  height: 38px;
  border-radius: 50%;
  background: linear-gradient(135deg, var(--primary-color), var(--accent-color));
  color: white;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 15px;
  font-weight: 600;
  background-size: cover;
  background-position: center;
  flex-shrink: 0;
  box-shadow: 0 2px 8px rgba(37, 99, 235, 0.2);
}

.group-avatar {
  box-shadow: 0 2px 8px rgba(16, 185, 129, 0.25);
}

.status-dot {
  position: absolute;
  bottom: 0;
  right: 0;
  width: 11px;
  height: 11px;
  border-radius: 50%;
  border: 2px solid var(--card-bg);
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.15);
}

.status-dot.online {
  background: var(--online-color);
  box-shadow: 0 0 8px rgba(16, 185, 129, 0.5);
}

.status-dot.offline {
  background: var(--offline-color);
}

.contact-info {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.contact-name {
  font-size: 15px;
  color: var(--text-primary);
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.contact-status {
  font-size: 12px;
  color: var(--text-secondary);
  margin-top: 2px;
}

.contact-actions {
  display: flex;
  gap: 6px;
  opacity: 0;
  transform: translateX(8px);
  transition: var(--transition);
}

.contact-row:hover .contact-actions {
  opacity: 1;
  transform: translateX(0);
}

.action-btn {
  width: 32px;
  height: 32px;
  border-radius: 8px;
  border: none;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 14px;
  transition: var(--transition);
}

.chat-btn {
  color: var(--primary-color);
  background: var(--primary-light);
}

.chat-btn:hover {
  background: var(--primary-color);
  color: white;
  box-shadow: 0 4px 12px rgba(37, 99, 235, 0.3);
}

.delete-btn {
  color: var(--danger-color);
  background: var(--danger-light);
}

.delete-btn:hover {
  background: var(--danger-color);
  color: white;
  box-shadow: 0 4px 12px rgba(239, 68, 68, 0.3);
}

.block-btn {
  color: var(--text-secondary);
  background: rgba(148, 163, 184, 0.1);
}

.block-btn:hover {
  background: #f59e0b;
  color: white;
  box-shadow: 0 4px 12px rgba(245, 158, 11, 0.3);
}

.unblock-btn {
  color: var(--accent-color);
  background: var(--accent-light);
}

.unblock-btn:hover {
  background: var(--accent-color);
  color: white;
  box-shadow: 0 4px 12px rgba(16, 185, 129, 0.3);
}

/* 请求列表 */
.request-list {
  padding: 8px;
}

.request-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px;
  background: var(--card-bg);
  margin-bottom: 6px;
  border-radius: 12px;
  border: 1px solid var(--border-color);
  box-shadow: var(--shadow-sm);
  transition: var(--transition);
}

.request-row:hover {
  box-shadow: var(--shadow-md);
  border-color: rgba(37, 99, 235, 0.15);
}

.request-info {
  display: flex;
  align-items: center;
  flex: 1;
  min-width: 0;
}

.request-info .contact-avatar {
  margin-right: 12px;
}

.request-detail {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.request-name {
  font-size: 15px;
  color: var(--text-primary);
  font-weight: 600;
}

.request-text {
  font-size: 13px;
  color: var(--text-secondary);
  margin-top: 2px;
}

.request-time {
  font-size: 12px;
  color: var(--text-muted);
  margin-top: 4px;
}

.request-btn-group {
  display: flex;
  gap: 8px;
  margin-left: 12px;
  flex-shrink: 0;
}

/* 群组请求卡片 */
.request-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 16px;
  background: var(--card-bg);
  border-radius: 12px;
  border: 1px solid var(--border-color);
  box-shadow: var(--shadow-sm);
  transition: var(--transition);
  margin: 0 8px 8px;
}

.request-card:hover {
  box-shadow: var(--shadow-md);
  border-color: rgba(37, 99, 235, 0.15);
}

.request-card-info {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.request-card-info strong {
  font-size: 14px;
  color: var(--text-primary);
}

.request-meta {
  font-size: 12px;
  color: var(--text-secondary);
}

/* 按钮样式 */
.btn {
  padding: 8px 16px;
  border: none;
  border-radius: 8px;
  cursor: pointer;
  font-size: 13px;
  font-weight: 600;
  display: flex;
  align-items: center;
  gap: 6px;
  transition: var(--transition);
  letter-spacing: 0.3px;
}

.btn-accept {
  background: linear-gradient(135deg, var(--primary-color), var(--primary-dark));
  color: white;
  box-shadow: 0 4px 12px rgba(37, 99, 235, 0.3);
}

.btn-accept:hover {
  box-shadow: 0 6px 20px rgba(37, 99, 235, 0.4);
  transform: translateY(-1px);
}

.btn-reject {
  background: #f1f5f9;
  color: var(--text-secondary);
}

.btn-reject:hover {
  background: #e2e8f0;
  color: var(--text-primary);
}

.btn-delete {
  background: linear-gradient(135deg, var(--danger-color), var(--danger-dark));
  color: white;
  box-shadow: 0 4px 12px rgba(239, 68, 68, 0.3);
}

.btn-delete:hover {
  box-shadow: 0 6px 20px rgba(239, 68, 68, 0.4);
  transform: translateY(-1px);
}

.btn-chat {
  background: linear-gradient(135deg, #3b82f6, #2563eb);
  color: white;
  box-shadow: 0 4px 12px rgba(59, 130, 246, 0.3);
}

.btn-chat:hover {
  box-shadow: 0 6px 20px rgba(59, 130, 246, 0.4);
  transform: translateY(-1px);
}

.btn-leave {
  background: linear-gradient(135deg, var(--danger-color), var(--danger-dark));
  color: white;
  box-shadow: 0 4px 12px rgba(239, 68, 68, 0.3);
}

.btn-leave:hover {
  box-shadow: 0 6px 20px rgba(239, 68, 68, 0.4);
  transform: translateY(-1px);
}

.btn-manage {
  background: linear-gradient(135deg, #f59e0b, #d97706);
  color: white;
  box-shadow: 0 4px 12px rgba(245, 158, 11, 0.3);
}

.btn-manage:hover {
  box-shadow: 0 6px 20px rgba(245, 158, 11, 0.4);
  transform: translateY(-1px);
}

.btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
  box-shadow: none;
}

.btn-kick {
  background: linear-gradient(135deg, var(--danger-color), var(--danger-dark));
  color: white;
  padding: 6px 12px;
  font-size: 12px;
  box-shadow: 0 2px 8px rgba(239, 68, 68, 0.3);
}

.btn-kick:hover {
  box-shadow: 0 4px 12px rgba(239, 68, 68, 0.4);
  transform: translateY(-1px);
}

.btn-disabled {
  background: #e2e8f0;
  color: #94a3b8;
  cursor: not-allowed;
  box-shadow: none;
}

.btn-disabled i {
  color: #94a3b8;
}

.btn-add {
  background: linear-gradient(135deg, var(--primary-color), var(--primary-dark));
  color: white;
  box-shadow: 0 4px 12px rgba(37, 99, 235, 0.3);
  font-weight: 600;
  letter-spacing: 0.3px;
}

.btn-add:hover {
  background: linear-gradient(135deg, #3b82f6, #2563eb);
  box-shadow: 0 6px 20px rgba(37, 99, 235, 0.5);
  transform: translateY(-1px);
}

.btn-add:active {
  transform: translateY(0);
  box-shadow: 0 2px 8px rgba(37, 99, 235, 0.3);
}

/* 黑名单列表 */
.blacklist-list {
  padding: 8px;
}

/* 群组卡片网格 */
.group-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(340px, 1fr));
  gap: 12px;
  padding: 12px 16px;
}

.group-card {
  background: var(--card-bg);
  border-radius: 12px;
  padding: 16px;
  border: 1px solid var(--border-color);
  box-shadow: var(--shadow-sm);
  transition: var(--transition);
  display: flex;
  flex-direction: column;
}

.group-card:hover {
  box-shadow: var(--shadow-md);
  border-color: rgba(37, 99, 235, 0.15);
  transform: translateY(-2px);
}

.group-card-body {
  flex: 1;
}

.group-name {
  font-size: 16px;
  font-weight: 700;
  color: var(--text-primary);
  margin-bottom: 8px;
  display: flex;
  align-items: center;
  gap: 8px;
}

.badge {
  padding: 2px 8px;
  border-radius: 4px;
  font-size: 11px;
  font-weight: 600;
}

.badge-owner {
  background: linear-gradient(135deg, #f59e0b, #d97706);
  color: white;
}

.badge-full {
  background: linear-gradient(135deg, var(--danger-color), var(--danger-dark));
  color: white;
}

.group-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  font-size: 12px;
  color: var(--text-secondary);
  margin-bottom: 8px;
}

.group-meta i {
  margin-right: 3px;
  color: var(--text-muted);
}

.group-description {
  font-size: 13px;
  color: var(--text-secondary);
  line-height: 1.5;
  margin-top: 6px;
  padding: 8px 12px;
  background: var(--bg-color);
  border-radius: 8px;
}

.group-card-actions {
  display: flex;
  gap: 8px;
  margin-top: 12px;
  padding-top: 12px;
  border-top: 1px solid var(--border-color);
}

.group-card-actions .btn {
  flex: 1;
  justify-content: center;
}

/* 弹窗样式 */
.modal {
  --primary-color: #2563eb;
  --primary-dark: #1d4ed8;
  --primary-light: rgba(37, 99, 235, 0.08);
  --primary-glow: rgba(37, 99, 235, 0.15);
  --accent-color: #10b981;
  --accent-light: rgba(16, 185, 129, 0.1);
  --accent-dark: #059669;
  --bg-color: #f0f4ff;
  --card-bg: #ffffff;
  --text-primary: #1e293b;
  --text-secondary: #64748b;
  --text-muted: #94a3b8;
  --border-color: #e2e8f0;
  --online-color: #10b981;
  --offline-color: #94a3b8;
  --danger-color: #ef4444;
  --danger-light: rgba(239, 68, 68, 0.1);
  --danger-dark: #dc2626;
  --success-color: #10b981;
  --warning-color: #f59e0b;
  --shadow-sm: 0 1px 2px rgba(0, 0, 0, 0.05);
  --shadow-md: 0 4px 6px -1px rgba(0, 0, 0, 0.07), 0 2px 4px -2px rgba(0, 0, 0, 0.05);
  --shadow-lg: 0 10px 15px -3px rgba(0, 0, 0, 0.08), 0 4px 6px -4px rgba(0, 0, 0, 0.04);
  --transition: all 0.25s cubic-bezier(0.4, 0, 0.2, 1);
  position: fixed;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  background: rgba(15, 23, 42, 0.6);
  backdrop-filter: blur(4px);
  display: flex;
  justify-content: center;
  align-items: center;
  z-index: 1000;
  animation: fadeIn 0.2s ease;
}

.modal-content {
  background: #ffffff;
  width: 90%;
  max-width: 480px;
  border-radius: 16px;
  overflow: hidden;
  animation: slideUp 0.3s ease;
  box-shadow: 0 25px 50px rgba(0, 0, 0, 0.15);
  max-height: 90vh;
  display: flex;
  flex-direction: column;
}

.modal-header {
  padding: 16px 20px;
  background: linear-gradient(135deg, #2563eb, #1d4ed8);
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.modal-header h2 {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  color: #ffffff;
  display: flex;
  align-items: center;
  gap: 8px;
}

.close-modal {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  border: none;
  background: rgba(255, 255, 255, 0.2);
  color: white;
  cursor: pointer;
  font-size: 16px;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: all 0.25s cubic-bezier(0.4, 0, 0.2, 1);
}

.close-modal:hover {
  background: rgba(255, 255, 255, 0.35);
  transform: rotate(90deg);
}

.modal-body {
  padding: 10px;
  overflow-y: auto;
  flex: 1;
}

/* 添加好友弹窗 */
.add-friend-modal {
  max-width: 560px;
  min-height: 440px;
  max-height: 80vh;
}

.add-friend-search {
  padding: 6px 8px 14px;
}

.add-friend-search-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 16px;
  background: #f0f4ff;
  border-radius: 12px;
  border: 1px solid #e2e8f0;
  transition: all 0.25s cubic-bezier(0.4, 0, 0.2, 1);
}

.add-friend-search-bar:focus-within {
  border-color: #2563eb;
  box-shadow: 0 0 0 3px rgba(37, 99, 235, 0.15);
  background: #ffffff;
}

.add-friend-search-bar .search-icon {
  color: #2563eb;
  font-size: 16px;
  flex-shrink: 0;
}

.add-friend-search-input {
  flex: 1;
  border: none;
  outline: none;
  font-size: 14px;
  background: transparent;
  color: #1e293b;
}

.add-friend-search-input::placeholder {
  color: #94a3b8;
}

.add-friend-search-btn {
  padding: 8px 20px;
  border: none;
  border-radius: 8px;
  background: linear-gradient(135deg, #2563eb, #1d4ed8);
  color: white;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.25s cubic-bezier(0.4, 0, 0.2, 1);
  white-space: nowrap;
  box-shadow: 0 4px 12px rgba(37, 99, 235, 0.3);
}

.add-friend-search-btn:hover:not(:disabled) {
  box-shadow: 0 6px 20px rgba(37, 99, 235, 0.4);
  transform: translateY(-1px);
}

.add-friend-search-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
  box-shadow: none;
}

.add-friend-hint {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 48px 20px;
  color: #94a3b8;
}

.add-friend-hint i {
  font-size: 56px;
  margin-bottom: 20px;
  opacity: 0.3;
  background: linear-gradient(135deg, #2563eb, #10b981);
  -webkit-background-clip: text;
  -webkit-text-fill-color: transparent;
  background-clip: text;
}

.add-friend-hint h3 {
  margin: 0 0 8px;
  font-size: 16px;
  font-weight: 600;
  color: #64748b;
}

.add-friend-hint p {
  margin: 0;
  font-size: 13px;
  color: #94a3b8;
}

.add-friend-results {
  padding: 0 8px;
}

.pagination-bar {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
  margin-top: 10px;
  padding: 12px 8px 2px;
  border-top: 1px solid #e2e8f0;
}

.pager-btn {
  background: #ffffff;
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  color: #475569;
  padding: 5px 14px;
  font-size: 12px;
  cursor: pointer;
  display: flex;
  align-items: center;
  gap: 5px;
  transition: all 0.2s ease;
}

.pager-btn:hover:not(:disabled) {
  border-color: #2563eb;
  color: #2563eb;
  background: #eff6ff;
}

.pager-btn:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

.pager-info {
  font-size: 13px;
  color: #64748b;
  min-width: 64px;
  text-align: center;
}

.results-header {
  padding: 8px 8px 12px;
  font-size: 13px;
  color: #64748b;
  border-bottom: 1px solid #e2e8f0;
  margin-bottom: 4px;
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.results-header strong {
  color: #2563eb;
  font-weight: 700;
}

.results-header i {
  color: #f59e0b;
  margin-right: 4px;
}

.recommend-header {
  border-bottom-color: rgba(245, 158, 11, 0.2);
}

.refresh-btn {
  padding: 5px 12px;
  border: 1px solid #e2e8f0;
  border-radius: 16px;
  background: linear-gradient(135deg, #fffbeb, #fef3c7);
  color: #d97706;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  display: flex;
  align-items: center;
  gap: 5px;
  transition: all 0.25s cubic-bezier(0.4, 0, 0.2, 1);
}

.refresh-btn:hover:not(:disabled) {
  background: linear-gradient(135deg, #fef3c7, #fde68a);
  border-color: #f59e0b;
  color: #b45309;
  transform: translateY(-1px);
  box-shadow: 0 2px 8px rgba(245, 158, 11, 0.25);
}

.refresh-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.refresh-btn i.fa-spin {
  animation: fa-spin 1s infinite linear;
}

.add-friend-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 14px;
  background: #ffffff;
  border-radius: 12px;
  border: 1px solid #e2e8f0;
  margin-bottom: 8px;
  transition: all 0.25s cubic-bezier(0.4, 0, 0.2, 1);
}

.add-friend-item:hover {
  box-shadow: 0 4px 6px -1px rgba(0, 0, 0, 0.07), 0 2px 4px -2px rgba(0, 0, 0, 0.05);
  border-color: rgba(37, 99, 235, 0.2);
}

.add-friend-user-info {
  display: flex;
  align-items: center;
  flex: 1;
  min-width: 0;
  cursor: pointer;
}

.add-friend-user-info .avatar-wrapper {
  margin-right: 12px;
}

.add-friend-user-detail {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.add-friend-username {
  font-size: 15px;
  font-weight: 600;
  color: #1e293b;
}

.add-friend-status {
  font-size: 12px;
  color: #64748b;
  margin-top: 2px;
}

.add-friend-action {
  flex-shrink: 0;
  margin-left: 12px;
}

.form-group {
  margin-bottom: 16px;
}

.form-group label {
  display: block;
  margin-bottom: 6px;
  font-size: 13px;
  font-weight: 600;
  color: #1e293b;
}

.form-group label i {
  margin-right: 6px;
  color: #2563eb;
}

.form-input {
  width: 100%;
  padding: 10px 14px;
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  font-size: 14px;
  color: #1e293b;
  background: #f0f4ff;
  transition: all 0.25s cubic-bezier(0.4, 0, 0.2, 1);
  outline: none;
  box-sizing: border-box;
}

.form-input:focus {
  border-color: #2563eb;
  box-shadow: 0 0 0 3px rgba(37, 99, 235, 0.15);
  background: #ffffff;
}

.form-input::placeholder {
  color: #94a3b8;
}

textarea.form-input {
  resize: vertical;
  font-family: inherit;
}

.modal-footer {
  padding: 12px 0 0;
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  border-top: 1px solid #e2e8f0;
  margin-top: 4px;
}

/* 确认弹窗 */
.confirmation-modal {
  --primary-color: #2563eb;
  --primary-dark: #1d4ed8;
  --primary-light: rgba(37, 99, 235, 0.08);
  --primary-glow: rgba(37, 99, 235, 0.15);
  --accent-color: #10b981;
  --accent-light: rgba(16, 185, 129, 0.1);
  --accent-dark: #059669;
  --bg-color: #f0f4ff;
  --card-bg: #ffffff;
  --text-primary: #1e293b;
  --text-secondary: #64748b;
  --text-muted: #94a3b8;
  --border-color: #e2e8f0;
  --online-color: #10b981;
  --offline-color: #94a3b8;
  --danger-color: #ef4444;
  --danger-light: rgba(239, 68, 68, 0.1);
  --danger-dark: #dc2626;
  --success-color: #10b981;
  --warning-color: #f59e0b;
  --shadow-sm: 0 1px 2px rgba(0, 0, 0, 0.05);
  --shadow-md: 0 4px 6px -1px rgba(0, 0, 0, 0.07), 0 2px 4px -2px rgba(0, 0, 0, 0.05);
  --shadow-lg: 0 10px 15px -3px rgba(0, 0, 0, 0.08), 0 4px 6px -4px rgba(0, 0, 0, 0.04);
  --transition: all 0.25s cubic-bezier(0.4, 0, 0.2, 1);
  position: fixed;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  background: rgba(15, 23, 42, 0.6);
  backdrop-filter: blur(4px);
  display: flex;
  justify-content: center;
  align-items: center;
  z-index: 1000;
  animation: fadeIn 0.2s ease;
}

.confirmation-content {
  background: #ffffff;
  width: 90%;
  max-width: 380px;
  border-radius: 16px;
  padding: 28px 24px;
  text-align: center;
  animation: slideUp 0.3s ease;
  box-shadow: 0 25px 50px rgba(0, 0, 0, 0.15);
}

.confirmation-content h3 {
  margin: 0 0 12px;
  font-size: 17px;
  font-weight: 700;
  color: #1e293b;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
}

.confirmation-content h3 i {
  color: #f59e0b;
  font-size: 20px;
}

.confirmation-content p {
  margin: 0 0 24px;
  font-size: 14px;
  color: #64748b;
  line-height: 1.6;
}

.confirmation-buttons {
  display: flex;
  gap: 12px;
}

.confirmation-buttons .btn {
  flex: 1;
  justify-content: center;
  padding: 10px 16px;
}

/* 搜索结果弹窗列表 */
.contact-list {
  padding: 0;
  max-height: 400px;
  overflow-y: auto;
}

.contact-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 16px;
  border-bottom: 1px solid #e2e8f0;
  cursor: pointer;
  transition: all 0.25s cubic-bezier(0.4, 0, 0.2, 1);
}

.contact-item:last-child {
  border-bottom: none;
}

.contact-item:hover {
  background: rgba(37, 99, 235, 0.08);
}

.contact-item .contact-actions {
  opacity: 1;
  transform: translateX(0);
}

.contact-item .contact-info {
  flex-direction: row;
  align-items: center;
  gap: 12px;
}

.contact-item .contact-avatar {
  margin-right: 0;
}

.contact-detail {
  display: flex;
  flex-direction: column;
}

.search-result-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.search-result-item {
  padding: 14px;
  background: #f0f4ff;
  border-radius: 12px;
  border: 1px solid #e2e8f0;
  transition: all 0.25s cubic-bezier(0.4, 0, 0.2, 1);
}

.search-result-item:hover {
  border-color: rgba(37, 99, 235, 0.2);
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.05);
}

.search-result-item .group-info {
  margin-bottom: 10px;
}

.search-result-item .group-actions {
  display: flex;
  justify-content: flex-end;
}

/* 成员列表 */
.members-list {
  max-height: 360px;
  overflow-y: auto;
  margin-bottom: 8px;
}

.member-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 10px 12px;
  border-bottom: 1px solid #e2e8f0;
  transition: all 0.25s cubic-bezier(0.4, 0, 0.2, 1);
  border-radius: 8px;
}

.member-item:hover {
  background: rgba(37, 99, 235, 0.08);
}

.member-info {
  display: flex;
  align-items: center;
  gap: 8px;
}

.member-username {
  font-size: 14px;
  font-weight: 500;
  color: #1e293b;
}

/* 动画 */
@keyframes fadeIn {
  from { opacity: 0; }
  to { opacity: 1; }
}

@keyframes slideUp {
  from { transform: translateY(20px) scale(0.97); opacity: 0; }
  to { transform: translateY(0) scale(1); opacity: 1; }
}
</style>