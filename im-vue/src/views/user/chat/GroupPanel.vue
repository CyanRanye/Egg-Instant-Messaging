<template>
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

<script setup>
import { inject } from 'vue'

// 状态与方法由父组件 ContactsAndGroups 通过 provide 共享。
// 解构到 setup 顶层后，模板里的变量名与原文件完全一致，无需改动模板。
const { avatarCache, cancelJoinRequest, formatDate, getAvatarLetter, getAvatarStyle, getGroupAvatarLetter, getGroupAvatarStyle, groupSubTab, handleJoinRequest, hasGroupAvatar, isLoadingManagedGroups, isLoadingMyGroups, isLoadingMyRequests, isLoadingPendingRequests, loadMoreManagedGroups, loadMoreMyGroups, managedGroups, managedGroupsHasMore, managedGroupsLoadingMore, myGroups, myGroupsHasMore, myGroupsLoadingMore, myRequests, openGroupChat, openGroupSettings, openManageMembers, openViewMembers, pendingRequests, showDisbandConfirmation, showLeaveOrDisband } = inject('cag')
</script>
