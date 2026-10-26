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
          <span class="cag-stat-num">{{ allContacts.length }}</span>
          <span class="cag-stat-label">好友</span>
        </div>
        <span class="cag-stat-sep"></span>
        <div class="cag-stat">
          <span class="cag-stat-num">{{ myGroups.length }}</span>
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

      <div class="cag-main-body">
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
                          {{ getAvatarLetter(contact.username) }}
                        </template>
                      </div>
                      <span class="cag-status-dot" :class="contact.online ? 'online' : 'offline'"></span>
                    </div>
                    <div class="cag-contact-info">
                      <span class="cag-contact-name">{{ contact.username }}</span>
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
                      {{ getAvatarLetter(request.fromUser) }}
                    </template>
                  </div>
                </div>
                <div class="cag-request-info">
                  <span class="cag-request-name">{{ request.fromUser }}</span>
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
                      {{ getAvatarLetter(user.username) }}
                    </template>
                  </div>
                  <span class="cag-status-dot offline"></span>
                </div>
                <div class="cag-contact-info">
                  <span class="cag-contact-name">{{ user.username }}</span>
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
                  <div class="cag-avatar lg" :style="getGroupAvatarStyle(group.name)">
                    {{ getGroupAvatarLetter(group.name) }}
                  </div>
                  <div class="cag-group-card-info">
                    <div class="cag-group-card-name">
                      {{ group.name }}
                      <span v-if="group.isOwner" class="cag-tag owner">群主</span>
                    </div>
                    <div class="cag-group-meta">
                      <span><i class="fas fa-users"></i> {{ group.totalMembers }} 人</span>
                      <span><i class="fas fa-user"></i> {{ group.owner }}</span>
                      <span><i class="fas fa-clock"></i> {{ formatDate(group.createdAt) }}</span>
                    </div>
                  </div>
                </div>
                <div v-if="group.description" class="cag-group-desc">{{ group.description }}</div>
                <div class="cag-group-card-actions">
                  <button class="cag-btn primary" @click="openGroupChat(group.id)">
                    <i class="fas fa-comment"></i> 聊天
                  </button>
                  <button class="cag-btn ghost danger-text" @click="showLeaveOrDisband(group)">
                    <i class="fas fa-sign-out-alt"></i> {{ group.isOwner ? '解散' : '退出' }}
                  </button>
                </div>
              </div>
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
                  <div class="cag-avatar lg" :style="getGroupAvatarStyle(group.name)">
                    {{ getGroupAvatarLetter(group.name) }}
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
                  <button class="cag-btn ghost" @click="openManageMembers(group.id)">
                    <i class="fas fa-user-cog"></i> 管理
                  </button>
                  <button class="cag-btn ghost danger-text" @click="showDisbandConfirmation(group)">
                    <i class="fas fa-trash-alt"></i> 解散
                  </button>
                </div>
              </div>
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
                  <div class="cag-avatar" :style="getGroupAvatarStyle(request.groupName)">
                    {{ getGroupAvatarLetter(request.groupName) }}
                  </div>
                </div>
                <div class="cag-request-info">
                  <span class="cag-request-name">{{ request.groupName }}</span>
                  <span class="cag-request-text">群主：{{ request.groupOwner }}</span>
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
                      {{ getAvatarLetter(request.applicant) }}
                    </template>
                  </div>
                </div>
                <div class="cag-request-info">
                  <span class="cag-request-name">
                    <strong>{{ request.applicant }}</strong> 申请加入 <strong>{{ request.groupName }}</strong>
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

      <!-- ==================== 弹窗（蒙层限制在内容区内） ==================== -->
      <!-- 添加好友弹窗 -->
      <div v-if="showAddFriendModal" class="cag-modal" @click="onModalOverlayClick($event, 'addFriend')">
        <div class="cag-modal-content lg">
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
                  placeholder="输入用户名搜索您想添加的好友"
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
                <span class="cag-empty-hint">试试直接搜索用户名</span>
              </div>
              <template v-else>
                <div class="cag-results-header">
                  <span><i class="fas fa-wand-magic-sparkles"></i> 为你推荐</span>
                  <button class="cag-text-btn" @click="fetchRecommendedUsers" :disabled="isLoadingRecommend">
                    <i class="fas fa-refresh" :class="{ 'fa-spin': isLoadingRecommend }"></i> 换一批
                  </button>
                </div>
                <div class="cag-result-list">
                  <div v-for="user in recommendedUsers" :key="user.username" class="cag-result-item">
                    <div class="cag-result-main" @click="viewUserProfile(user.username)">
                      <div class="cag-avatar-wrap">
                        <div class="cag-avatar" :style="getAvatarStyle(user.username)">
                          <template v-if="!avatarCache[user.username]">
                            {{ getAvatarLetter(user.username) }}
                          </template>
                        </div>
                        <span class="cag-status-dot" :class="user.online ? 'online' : 'offline'"></span>
                      </div>
                      <div class="cag-result-info">
                        <span class="cag-result-name">{{ user.username }}</span>
                        <span class="cag-result-desc">{{ user.bio || (user.online ? '在线' : '离线') }}</span>
                      </div>
                    </div>
                    <button v-if="user.isCurrentUser" class="cag-btn ghost" disabled>当前用户</button>
                    <button v-else-if="user.isFriend" class="cag-btn ghost" disabled>
                      <i class="fas fa-check"></i> 已是好友
                    </button>
                    <button v-else class="cag-btn primary sm" @click="sendFriendRequest(user.username)">
                      <i class="fas fa-user-plus"></i> 添加
                    </button>
                  </div>
                </div>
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
                <div class="cag-result-list">
                  <div v-for="user in searchResults" :key="user.username" class="cag-result-item">
                    <div class="cag-result-main" @click="viewUserProfile(user.username)">
                      <div class="cag-avatar-wrap">
                        <div class="cag-avatar" :style="getAvatarStyle(user.username)">
                          <template v-if="!avatarCache[user.username]">
                            {{ getAvatarLetter(user.username) }}
                          </template>
                        </div>
                        <span class="cag-status-dot" :class="user.online ? 'online' : 'offline'"></span>
                      </div>
                      <div class="cag-result-info">
                        <span class="cag-result-name">{{ user.username }}</span>
                        <span class="cag-result-desc">{{ user.online ? '在线' : '离线' }}</span>
                      </div>
                    </div>
                    <button v-if="user.isCurrentUser" class="cag-btn ghost" disabled>当前用户</button>
                    <button v-else-if="user.isFriend" class="cag-btn ghost" disabled>
                      <i class="fas fa-check"></i> 已是好友
                    </button>
                    <button v-else class="cag-btn primary sm" @click="sendFriendRequest(user.username)">
                      <i class="fas fa-user-plus"></i> 添加
                    </button>
                  </div>
                </div>
                <div v-if="userSearchTotalPages > 1" class="cag-pagination">
                  <button
                      class="cag-pager-btn"
                      :disabled="userSearchPage <= 1 || isSearchingUsers"
                      @click="searchUsers(userSearchPage - 1)"
                  >
                    <i class="fas fa-chevron-left"></i>
                  </button>
                  <span class="cag-pager-info">{{ userSearchPage }} / {{ userSearchTotalPages }}</span>
                  <button
                      class="cag-pager-btn"
                      :disabled="userSearchPage >= userSearchTotalPages || isSearchingUsers"
                      @click="searchUsers(userSearchPage + 1)"
                  >
                    <i class="fas fa-chevron-right"></i>
                  </button>
                </div>
              </template>
            </template>
          </div>
        </div>
      </div>

      <!-- 加入群聊弹窗 -->
      <div v-if="showJoinGroupModal" class="cag-modal" @click="onModalOverlayClick($event, 'joinGroup')">
        <div class="cag-modal-content lg">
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
              <div class="cag-result-list">
                <div v-for="group in groupSearchResults" :key="group.id" class="cag-result-item">
                  <div class="cag-result-main">
                    <div class="cag-avatar-wrap">
                      <div class="cag-avatar" :style="getGroupAvatarStyle(group.name)">
                        {{ getGroupAvatarLetter(group.name) }}
                      </div>
                    </div>
                    <div class="cag-result-info">
                      <span class="cag-result-name">
                        {{ group.name }}
                        <span v-if="group.isFull" class="cag-tag full">已满</span>
                      </span>
                      <span class="cag-result-desc">
                        <i class="fas fa-users"></i> {{ group.totalMembers }} 人 · 群主：{{ group.owner }}
                      </span>
                    </div>
                  </div>
                  <button v-if="group.isFull" class="cag-btn ghost" disabled>
                    <i class="fas fa-ban"></i> 已满
                  </button>
                  <button v-else class="cag-btn primary sm" @click="requestJoinGroup(group.id)">
                    <i class="fas fa-paper-plane"></i> 申请加入
                  </button>
                </div>
              </div>
              <div v-if="groupSearchTotalPages > 1" class="cag-pagination">
                <button
                    class="cag-pager-btn"
                    :disabled="groupSearchPage <= 1 || isSearchingGroups"
                    @click="searchGroups(groupSearchPage - 1)"
                >
                  <i class="fas fa-chevron-left"></i>
                </button>
                <span class="cag-pager-info">{{ groupSearchPage }} / {{ groupSearchTotalPages }}</span>
                <button
                    class="cag-pager-btn"
                    :disabled="groupSearchPage >= groupSearchTotalPages || isSearchingGroups"
                    @click="searchGroups(groupSearchPage + 1)"
                >
                  <i class="fas fa-chevron-right"></i>
                </button>
              </div>
            </template>
          </div>
        </div>
      </div>

      <!-- 创建群聊弹窗 -->
      <div v-if="showCreateModal" class="cag-modal" @click="onModalOverlayClick($event, 'create')">
        <div class="cag-modal-content">
          <div class="cag-modal-header">
            <h2><i class="fas fa-plus-circle"></i> 创建新群聊</h2>
            <button class="cag-modal-close" @click="showCreateModal = false">
              <i class="fas fa-times"></i>
            </button>
          </div>
          <div class="cag-modal-body">
            <div class="cag-form-group">
              <label>群聊名称</label>
              <input type="text" v-model="createGroupName" placeholder="输入群聊名称" class="cag-form-input">
            </div>
            <div class="cag-form-group">
              <label>群聊描述（可选）</label>
              <textarea v-model="createGroupDesc" rows="3" placeholder="输入群聊描述" class="cag-form-input"></textarea>
            </div>
          </div>
          <div class="cag-modal-footer">
            <button class="cag-btn ghost" @click="showCreateModal = false">取消</button>
            <button class="cag-btn primary" @click="createGroup">创建</button>
          </div>
        </div>
      </div>

      <!-- 管理成员弹窗 -->
      <div v-if="showMembersModal" class="cag-modal" @click="onModalOverlayClick($event, 'members')">
        <div class="cag-modal-content">
          <div class="cag-modal-header">
            <h2><i class="fas fa-user-cog"></i> 管理群成员</h2>
            <button class="cag-modal-close" @click="showMembersModal = false">
              <i class="fas fa-times"></i>
            </button>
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
            <div v-else class="cag-member-list">
              <div v-for="member in groupMembers" :key="member.username" class="cag-member-item">
                <div class="cag-member-info">
                  <span class="cag-member-name">{{ member.username }}</span>
                  <span v-if="member.isOwner" class="cag-tag owner">群主</span>
                </div>
                <button v-if="!member.isOwner" class="cag-btn ghost danger-text sm" @click="kickMember(member.username)">
                  <i class="fas fa-user-minus"></i> 踢出
                </button>
              </div>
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
import { ref, reactive, computed, onMounted, inject } from 'vue'
import { api } from '@/js/common/api-client.js'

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
        desc: () => `${allContacts.value.length} 位好友`,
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
        desc: () => `已加入 ${myGroups.value.length} 个群聊`,
      },
      {
        key: 'managed-groups',
        main: 'groups',
        sub: 'managed-groups',
        title: '我管理的群聊',
        icon: 'fas fa-crown',
        desc: () => `由你创建 ${managedGroups.value.length} 个群聊`,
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
    '#1a73e8', '#12b5cb', '#7b5ea7', '#e8710a', '#0b9d58',
    '#c5221f', '#a142f4', '#188038', '#1967d2', '#f9ab00',
  ]
  const hash = (name || '').split('').reduce((acc, c) => acc + c.charCodeAt(0), 0)
  const color = colors[hash % colors.length]
  return { background: color }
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
    showMessage('<i class="fas fa-exclamation-circle"></i> 加载好友失败', false)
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

async function loadMyGroups() {
  isLoadingMyGroups.value = true
  try {
    const response = await api.get('/groups/my-groups')
    if (!response.ok) throw new Error('获取群聊失败')
    const data = await response.json()
    myGroups.value = data || []
  } catch (error) {
    showMessage('<i class="fas fa-exclamation-circle"></i> 加载群聊失败: ' + error.message, false)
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
    showMessage('<i class="fas fa-exclamation-circle"></i> 加载管理的群聊失败: ' + error.message, false)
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
    showMessage('<i class="fas fa-exclamation-circle"></i> 创建群聊失败: ' + error.message, false)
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
    showMessage('<i class="fas fa-exclamation-circle"></i> 加载成员失败: ' + error.message, false)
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
    showMessage('<i class="fas fa-exclamation-circle"></i> 踢出成员失败: ' + error.message, false)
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
  position: relative;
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
  gap: 8px;
  margin-top: 14px;
  padding-top: 14px;
  border-top: 1px solid var(--cag-border-soft);
}

.cag-group-card-actions .cag-btn {
  flex: 1;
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

/* 分页 */
.cag-pagination {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
  padding-top: 14px;
  margin-top: 6px;
  border-top: 1px solid var(--cag-border-soft);
}

.cag-pager-btn {
  width: 30px;
  height: 30px;
  border: 1px solid var(--cag-border);
  border-radius: 6px;
  background: var(--cag-panel);
  color: var(--cag-text-2);
  cursor: pointer;
  font-size: 11px;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: var(--cag-transition);
}

.cag-pager-btn:hover:not(:disabled) {
  border-color: var(--cag-accent);
  color: var(--cag-accent);
  background: var(--cag-accent-soft);
}

.cag-pager-btn:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

.cag-pager-info {
  font-size: 13px;
  color: var(--cag-text-2);
  min-width: 56px;
  text-align: center;
}

/* 表单 */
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

.cag-member-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 9px 10px;
  border-radius: 8px;
  transition: var(--cag-transition);
}

.cag-member-item:hover {
  background: var(--cag-hover);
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
