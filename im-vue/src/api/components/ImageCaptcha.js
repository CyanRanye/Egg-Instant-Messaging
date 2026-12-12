/** 登录图形验证码接口（对应组件：src/components/ImageCaptcha.vue） */
import { request } from '@/api/request.js'

/** 获取验证码图片；带时间戳避免浏览器缓存 */
export function getCaptchaImage() {
    return request.get(`/captcha/image?t=${Date.now()}`, { skipAuth: true })
}
