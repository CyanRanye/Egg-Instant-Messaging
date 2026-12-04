<template>
  <div v-if="visible" class="terms-overlay" :class="{ 'is-fullscreen': fullscreen }" @click.self="close">
    <div class="terms-modal">
      <div class="terms-header">
        <h3 class="terms-title">{{ activeTab === 'user' ? '用户协议' : '隐私政策' }}</h3>
        <button class="terms-close" @click="close" title="关闭">
          <i class="fas fa-times"></i>
        </button>
      </div>
      <div class="terms-tabs">
        <button
          class="terms-tab"
          :class="{ active: activeTab === 'user' }"
          @click="activeTab = 'user'"
        >用户协议</button>
        <button
          class="terms-tab"
          :class="{ active: activeTab === 'privacy' }"
          @click="activeTab = 'privacy'"
        >隐私政策</button>
      </div>
      <div class="terms-body" v-html="activeTab === 'user' ? userAgreement : privacyPolicy"></div>
    </div>
  </div>
</template>

<script setup>
import { ref, watch } from 'vue'

const props = defineProps({
  visible: { type: Boolean, default: false },
  initialTab: { type: String, default: 'user' },
  fullscreen: { type: Boolean, default: false }
})
const emit = defineEmits(['close'])

const activeTab = ref(props.initialTab)

watch(() => props.visible, (val) => {
  if (val) activeTab.value = props.initialTab
})

function close() {
  emit('close')
}

const userAgreement = `
<h4>EIM即时通讯平台用户协议</h4>
<p>欢迎使用 EIM 即时通讯平台（以下简称"本平台"）。在使用本平台服务前，请您仔细阅读并充分理解本协议的全部内容。您勾选同意并完成登录，即视为您已阅读并同意接受本协议的全部条款。</p>

<h5>一、服务说明</h5>
<p>本平台为用户提供即时通讯（私聊、群聊、世界频道）、音视频通话、直播、文件传输、社区互动等功能。平台有权根据业务发展需要，对服务内容进行增加、调整或变更。</p>

<h5>二、账号注册与安全</h5>
<p>1. 用户应提供真实、准确、完整的注册信息，并对账号下的所有行为承担法律责任。</p>
<p>2. 用户应妥善保管账号密码及登录凭证，不得转让、出借账号；因保管不善导致的损失由用户自行承担。</p>
<p>3. 如发现账号存在安全风险或异常登录，平台有权采取限制登录、冻结账号等措施以保障账号安全。</p>

<h5>三、用户行为规范</h5>
<p>用户在使用本平台过程中，不得从事以下行为：</p>
<p>1. 发布、传播违反法律法规、公序良俗的内容，包括但不限于色情低俗、暴力恐怖、谣言、诈骗、赌博等信息；</p>
<p>2. 侵犯他人知识产权、隐私权、名誉权等合法权益；</p>
<p>3. 实施网络攻击、恶意刷屏、发送垃圾信息等扰乱平台秩序的行为；</p>
<p>4. 利用平台从事任何违法犯罪活动或为违法犯罪活动提供帮助。</p>
<p>平台有权对违规账号视情节采取警告、禁言、封禁等措施，并保留追究法律责任的权利。</p>

<h5>四、知识产权</h5>
<p>平台所提供服务的软件、界面设计、商标等知识产权归平台所有；用户在平台发布的原创内容，其知识产权归用户本人所有，但用户授权平台在平台范围内进行展示与传播。</p>

<h5>五、隐私保护</h5>
<p>平台高度重视用户个人信息保护，具体收集、使用、存储规则详见《隐私政策》。用户登录即表示同意平台按照《隐私政策》处理相关个人信息。</p>

<h5>六、免责声明</h5>
<p>1. 因不可抗力、系统维护、网络故障、第三方服务中断等原因导致的服务暂停或数据丢失，平台不承担相应责任；</p>
<p>2. 用户之间因交流内容产生的纠纷，由双方自行解决，平台将依法提供必要协助。</p>

<h5>七、协议变更与终止</h5>
<p>平台有权根据法律法规变化或业务需要修订本协议，修订后的协议将在平台内公布。用户继续使用服务即视为接受修订后的协议。平台有权在用户严重违约时终止提供服务并注销账号。</p>

<p class="terms-footer">本协议自用户勾选同意之日起生效。</p>
`

const privacyPolicy = `
<h4>EIM即时通讯平台隐私政策</h4>
<p>本隐私政策旨在向您说明，在使用 EIM 即时通讯平台（以下简称"本平台"）的过程中，我们如何收集、使用、存储和保护您的个人信息。请您仔细阅读并充分理解本政策的内容。</p>

<h5>一、我们收集的信息</h5>
<p>1. <strong>账号信息</strong>：您在注册时提供的用户名、密码（加密存储）、邮箱、手机号、头像、年龄、性别等个人资料信息。</p>
<p>2. <strong>设备信息</strong>：为保障账号安全与识别异常登录，我们可能收集设备标识等信息。</p>
<p>3. <strong>IP 地址信息</strong>：您登录、注册或发送公开消息时，我们会获取您的 IP 地址，用于以下用途：</p>
<p>&nbsp;&nbsp;（1）依据《互联网用户账号信息管理规定》等法律法规的要求，在公开频道、评论等场景展示您的<b>IP 属地（仅省级区域）</b>；</p>
<p>&nbsp;&nbsp;（2）安全风控：检测异常登录、防范恶意注册与网络攻击。</p>
<p>4. <strong>消息内容</strong>：您发送的聊天消息、上传的图片与文件，用于实现消息收发与存储。</p>

<h5>二、信息的使用</h5>
<p>1. 提供、维护和改进平台功能（消息收发、群组、音视频、文件传输等）；</p>
<p>2. 依据法律法规要求展示 IP 属地等必要信息；</p>
<p>3. 安全保障与风险控制（异常登录检测、违规内容治理、账号封禁）；</p>
<p>4. 在法律允许的范围内，用于改进产品体验与开展安全研究。</p>

<h5>三、IP 属地的展示与保护</h5>
<p>1. 平台仅在<b>省级粒度</b>展示 IP 属地（如"广西"），<b>不会公开展示您的完整 IP 地址</b>；</p>
<p>2. 私聊、群聊等非公开场景的消息属地展示，同样仅显示省级信息；</p>
<p>3. 您的 IP 地址仅在平台服务器内部用于查询属地与安全风控，<b>不会向任何第三方提供</b>，亦不用于广告定向等商业用途；</p>
<p>4. 属地查询基于本地离线数据库完成，查询过程不向外部服务发送您的 IP 地址。</p>

<h5>四、信息的存储</h5>
<p>1. 您的账号与消息数据存储于平台服务器（境内），并采取加密等安全措施；</p>
<p>2. 登录属地信息仅临时缓存，定期自动清理；</p>
<p>3. 我们仅在实现本政策所述目的所必需的期限内保留您的个人信息，超出期限后将予以删除或匿名化处理。</p>

<h5>五、信息的共享与披露</h5>
<p>1. 我们不会向任何第三方出售您的个人信息；</p>
<p>2. 仅在以下情形下可能共享或披露：获得您的明确同意；依据法律法规、司法或行政机关的要求；为维护平台合法权益或公共安全所必需。</p>

<h5>六、您的权利</h5>
<p>1. 您有权查询、更正您的个人资料信息；</p>
<p>2. 您有权注销账号，注销后我们将依法删除或匿名化处理您的个人信息（法律法规要求保留的除外）；</p>
<p>3. 如您对本政策或个人信息处理有任何疑问，可通过平台客服渠道联系我们。</p>

<h5>七、未成年人保护</h5>
<p>本平台主要面向成年人提供服务。若您是未满 18 周岁的未成年人，请在监护人陪同下阅读本政策，并在监护人同意后使用本平台。</p>

<h5>八、政策更新</h5>
<p>本政策可能适时更新。重大变更将在平台内显著位置公布。您继续使用本平台服务，即视为接受更新后的政策。</p>

<p class="terms-footer">本政策自您勾选同意之日起生效。</p>
`
</script>

<style scoped>
.terms-overlay {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  background: rgba(0, 0, 0, 0.55);
  display: flex;
  justify-content: center;
  align-items: center;
  z-index: 2000;
  animation: termsFadeIn 0.2s ease;
}

@keyframes termsFadeIn {
  from { opacity: 0; }
  to { opacity: 1; }
}

.terms-overlay.is-fullscreen {
  background: #f5f7fa;
  align-items: stretch;
  padding-top: env(safe-area-inset-top, 0px);
  padding-bottom: env(safe-area-inset-bottom, 0px);
}
.terms-overlay.is-fullscreen .terms-modal {
  width: 100%;
  max-width: none;
  max-height: none;
  height: 100%;
  border-radius: 0;
  box-shadow: none;
  animation: termsFadeIn 0.2s ease;
}

.terms-modal {
  background: #fff;
  border-radius: 12px;
  width: 90%;
  max-width: 720px;
  max-height: 82vh;
  display: flex;
  flex-direction: column;
  box-shadow: 0 10px 40px rgba(0, 0, 0, 0.25);
  animation: termsSlideUp 0.25s ease;
  overflow: hidden;
}

@keyframes termsSlideUp {
  from { opacity: 0; transform: translateY(20px); }
  to { opacity: 1; transform: translateY(0); }
}

.terms-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px 24px;
  border-bottom: 1px solid #eef0f3;
  flex-shrink: 0;
}

.terms-title {
  font-size: 1.15rem;
  font-weight: 600;
  color: #1e293b;
  margin: 0;
}

.terms-close {
  background: none;
  border: none;
  font-size: 1.2rem;
  color: #94a3b8;
  cursor: pointer;
  padding: 4px 8px;
  border-radius: 6px;
  transition: all 0.2s;
}

.terms-close:hover {
  color: #ef4444;
  background: #fef2f2;
}

.terms-tabs {
  display: flex;
  gap: 4px;
  padding: 12px 24px 0;
  border-bottom: 1px solid #eef0f3;
  flex-shrink: 0;
}

.terms-tab {
  padding: 8px 18px;
  border: none;
  background: none;
  font-size: 0.9rem;
  color: #64748b;
  cursor: pointer;
  border-bottom: 2px solid transparent;
  margin-bottom: -1px;
  transition: all 0.2s;
}

.terms-tab:hover {
  color: #1e293b;
}

.terms-tab.active {
  color: #1a73e8;
  font-weight: 600;
  border-bottom-color: #1a73e8;
}

.terms-body {
  flex: 1;
  min-height: 0;
  padding: 20px 24px 28px;
  overflow-y: auto;
  line-height: 1.75;
  color: #334155;
  font-size: 0.92rem;
}

.terms-body h4 {
  font-size: 1.1rem;
  color: #1e293b;
  margin: 0 0 12px;
  text-align: center;
}

.terms-body h5 {
  font-size: 0.98rem;
  color: #1e293b;
  margin: 18px 0 8px;
}

.terms-body p {
  margin: 6px 0;
  text-align: justify;
}

.terms-body :deep(strong) {
  color: #1e293b;
}

.terms-footer {
  margin-top: 18px;
  padding-top: 12px;
  border-top: 1px dashed #e2e8f0;
  color: #94a3b8;
  font-size: 0.85rem;
  text-align: center;
}

@media (max-width: 576px) {
  .terms-modal {
    width: calc(100% - 24px);
    max-height: 90vh;
  }
  .terms-header {
    padding: 14px 16px;
  }
  .terms-tabs {
    padding: 10px 16px 0;
  }
  .terms-tab {
    padding: 8px 14px;
    font-size: 0.85rem;
  }
  .terms-body {
    padding: 16px;
  }
}
</style>
