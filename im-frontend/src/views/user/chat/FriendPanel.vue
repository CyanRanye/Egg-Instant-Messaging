<template>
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

<script setup>
import { inject } from 'vue'

// 状态与方法由父组件 ContactsAndGroups 通过 provide 共享。
// 解构到 setup 顶层后，模板里的变量名与原文件完全一致，无需改动模板。
const { avatarCache, blacklistUsers, collapsedGroups, contactSubTab, contactsHasMore, contactsLoadingMore, filteredGroupedContacts, formatTime, friendRequests, friendSearch, getAvatarLetter, getAvatarStyle, handleFriendRequest, isLoading, loadMoreContacts, mainTab, openChat, showBlockConfirmation, showDeleteConfirmation, showUnblockConfirmation, toggleGroup } = inject('cag')
</script>
