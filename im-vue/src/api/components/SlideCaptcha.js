/** SlideCaptcha 组件接口（对应组件：src/components/SlideCaptcha.vue） */
import { request } from '@/api/request.js'

// ── 提交 ──

/** 申请一次滑动验证挑战（服务端签发缺口坐标） */
export function getCaptchaChallenge(payload) {
    return request.post('/captcha/challenge', payload)
}

/** 提交滑动位置与轨迹，换取免验证凭证 */
export function verifyCaptcha(payload) {
    return request.post('/captcha/verify', payload)
}
