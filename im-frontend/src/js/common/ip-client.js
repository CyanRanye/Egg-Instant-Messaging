// 客户端公网出口 IP 获取工具
// 用途：内网部署时服务器只能看到内网 IP（无地理信息），由客户端从免费公网 IP 服务
// 获取本机宽带出口的公网 IP，随请求上报后端，后端再用 ip2region 离线库查询属地。
// 结果缓存 24h，避免频繁请求外部服务。

const CACHE_KEY = 'clientPublicIp';
const CACHE_TTL = 24 * 60 * 60 * 1000;

// 免费公网 IP 服务（依次尝试，第一个成功的生效）
// 注意：必须用"强制 IPv4"的服务。ip2region 的 Java 离线库只支持 IPv4 查询，
// 若拿到 IPv6 地址（如 api.ip.sb 在双栈网络下返回的 v6），v4 库无法解析。
// 双栈/纯 IPv4 网络下，以下 v4 专用服务均返回 IPv4 出口地址。
const SERVICES = [
    'https://api-ipv4.ip.sb/ip',
    'https://ipinfo.io/ip',
    'https://ip.3322.net',
    'https://ipv4.icanhazip.com'
];

const IPV4_RE = /^\d{1,3}(\.\d{1,3}){3}$/;

function isValidIp(ip) {
    if (!ip || !IPV4_RE.test(ip)) return false;
    const seg = ip.split('.').map(Number);
    return seg.every(n => n >= 0 && n <= 255);
}

// 同步读取缓存的公网 IP（可能为 null）
export function getCachedPublicIp() {
    try {
        const raw = localStorage.getItem(CACHE_KEY);
        if (!raw) return null;
        const { ip, ts } = JSON.parse(raw);
        if (!isValidIp(ip)) return null;
        if (Date.now() - ts > CACHE_TTL) return null;
        return ip;
    } catch (e) {
        return null;
    }
}

// 异步获取公网 IP：有未过期缓存直接用，否则请求免费服务并缓存
let pendingPromise = null;

export async function refreshPublicIp() {
    const cached = getCachedPublicIp();
    if (cached) return cached;

    // 并发调用去重：多个请求同时触发时复用同一个获取过程
    if (pendingPromise) return pendingPromise;

    pendingPromise = (async () => {
        for (const url of SERVICES) {
            try {
                const controller = new AbortController();
                const timer = setTimeout(() => controller.abort(), 5000);
                const res = await fetch(url, { signal: controller.signal });
                clearTimeout(timer);
                if (!res.ok) continue;

                const text = (await res.text()).trim();
                let ip = null;
                try {
                    ip = JSON.parse(text).ip || null;
                } catch (e) {
                    ip = text;
                }
                if (isValidIp(ip)) {
                    localStorage.setItem(CACHE_KEY, JSON.stringify({ ip, ts: Date.now() }));
                    return ip;
                }
            } catch (e) {
                // 该服务不可达，尝试下一个
            }
        }
        return getCachedPublicIp() || null;
    })();

    try {
        return await pendingPromise;
    } finally {
        pendingPromise = null;
    }
}

// 模块加载即后台刷新（不阻塞首屏）
refreshPublicIp();
