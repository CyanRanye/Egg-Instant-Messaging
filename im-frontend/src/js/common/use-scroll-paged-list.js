import { ref, watch, onUnmounted } from 'vue'

/**
 * 侧边栏列表默认每页条数。
 * 20 条足够铺满常见高度侧边栏再多一些，既能触发滚动，单次请求也足够轻。
 */
export const DEFAULT_PAGE_SIZE = 20

/**
 * 后端统一返回 PageResult：{ records, total, page, size, totalPages }。
 * 这里做一次归一化，顺带兼容老接口直接返回数组、以及 content/totalElements 风格的分页体。
 */
function normalizePage(raw) {
    if (Array.isArray(raw)) {
        return { records: raw, page: 1, total: raw.length, totalPages: 1 }
    }
    if (!raw || typeof raw !== 'object') {
        return { records: [], page: 1, total: 0, totalPages: 0 }
    }

    const records = Array.isArray(raw.records)
        ? raw.records
        : (Array.isArray(raw.content) ? raw.content : [])

    const total = Number.isFinite(raw.total)
        ? raw.total
        : (Number.isFinite(raw.totalElements) ? raw.totalElements : records.length)

    const size = Number.isFinite(raw.size)
        ? raw.size
        : (Number.isFinite(raw.pageSize) ? raw.pageSize : records.length)

    const totalPages = Number.isFinite(raw.totalPages) && raw.totalPages > 0
        ? raw.totalPages
        : (size > 0 ? Math.ceil(total / size) : 0)

    return {
        records,
        page: Number.isFinite(raw.page) ? raw.page : 1,
        total,
        totalPages
    }
}

/**
 * 左侧边栏列表的「分页拉取 + 滚动触底加载下一页」。
 *
 * 用法（在 <script setup> 里）：
 *   const {
 *     items,            // ref([]) 列表数据，首页替换、后续页追加（按 keyOf 去重）
 *     loading,          // ref(false) 首页/整表加载中
 *     loadingMore,      // ref(false) 正在加载下一页
 *     hasMore,          // ref(false) 是否还有下一页
 *     total,            // ref(0)    服务端返回的符合条件的总数
 *     reload,           // () => Promise<boolean> 放弃当前进度、重新拉第一页（搜索词变化、刷新时用）
 *     loadMore,         // () => Promise<boolean> 拉下一页
 *     onScroll,         // (event) => void 直接绑到可滚动容器的 @scroll 上
 *   } = useScrollPagedList({ fetchPage, keyOf })
 *
 * fetchPage: ({ page, size }) => Promise<PageResult | Array>，返回原始分页数据即可，
 *            items 里要放什么由 fetchPage 映射好再返回（用 records 字段带回来）。
 *
 * 并发说明：内部维护请求序号 seq，reload 会让在途的旧请求结果作废，
 * 避免快速改搜索词时「先发后到」把旧结果覆盖到新列表上。
 */
export function useScrollPagedList(options = {}) {
    const {
        fetchPage,
        size = DEFAULT_PAGE_SIZE,
        keyOf = null,
        afterLoad = null,
        onError = null,
        threshold = 80
    } = options

    if (typeof fetchPage !== 'function') {
        throw new Error('[useScrollPagedList] fetchPage 必须是函数')
    }

    const items = ref([])
    const loading = ref(false)
    const loadingMore = ref(false)
    const error = ref('')
    const page = ref(0)
    const total = ref(0)
    const totalPages = ref(0)
    const hasMore = ref(false)

    let seq = 0

    function itemKey(item) {
        if (keyOf) return keyOf(item)
        return item.id ?? item.groupId ?? item.username ?? item.groupName ?? item.name
    }

    async function load(targetPage, force = false) {
        const isFirst = targetPage <= 1
        // 首屏只允许一个请求；翻页时还有没画完的页就不重复发
        if (!force && (isFirst ? loading.value : (loading.value || loadingMore.value || !hasMore.value))) {
            return false
        }

        const mySeq = ++seq
        if (isFirst) loading.value = true
        else loadingMore.value = true
        error.value = ''

        try {
            const result = normalizePage(await fetchPage({ page: targetPage, size }))
            if (mySeq !== seq) return false // 期间又发起了新请求，本次结果作废

            if (isFirst) {
                items.value = result.records
            } else {
                const seen = new Set(items.value.map(itemKey))
                items.value = items.value.concat(result.records.filter(i => !seen.has(itemKey(i))))
            }

            page.value = result.page || targetPage
            total.value = result.total
            totalPages.value = result.totalPages
            hasMore.value = result.totalPages > 0
                ? page.value < result.totalPages
                : result.records.length >= size

            if (typeof afterLoad === 'function') {
                await afterLoad({ page: page.value, isFirstPage: isFirst, items: items.value })
            }
            return true
        } catch (e) {
            if (mySeq === seq) {
                error.value = (e && e.message) || '加载失败'
                if (typeof onError === 'function') onError(e)
            }
            return false
        } finally {
            if (mySeq === seq) {
                loading.value = false
                loadingMore.value = false
            }
        }
    }

    /** 丢弃当前进度重新拉第一页（搜索词变化、刷新时用）；在途请求作废并强制重发 */
    function reload() {
        seq++
        // 旧请求的 finally 因序号不匹配不会再改状态，这里先把加载标志清干净
        loading.value = false
        loadingMore.value = false
        return load(1, true)
    }

    /** 拉下一页，没更多或正在加载时直接返回 false */
    function loadMore() {
        return load(page.value + 1)
    }

    /** 滚动触底：绑到列表容器的 @scroll 上 */
    function onScroll(event) {
        const el = event && (event.target || event.currentTarget)
        if (!el || typeof el.scrollHeight !== 'number') return
        const distanceToBottom = el.scrollHeight - el.scrollTop - el.clientHeight
        if (distanceToBottom <= threshold) loadMore()
    }

    /** 清空（退出登录、切换账号等场景） */
    function reset() {
        seq++
        items.value = []
        page.value = 0
        total.value = 0
        totalPages.value = 0
        hasMore.value = false
        loading.value = false
        loadingMore.value = false
        error.value = ''
    }

    /**
     * 把剩余页一次性拉完（个别场景需要完整列表，例如创建群聊时勾选好友）。
     * maxPages 是防护上限，避免接口异常时无限循环。
     */
    async function loadAllRemaining(maxPages = 50) {
        // 首屏可能还在请求中：先等它落地，否则拿不到 hasMore，后面的补拉也就无从开始
        const waitStart = Date.now()
        while (loading.value && Date.now() - waitStart < 5000) {
            await new Promise(resolve => setTimeout(resolve, 50))
        }
        if (page.value === 0) {
            const ok = await load(1)
            if (!ok) return
        }

        let guard = 0
        while (hasMore.value && guard++ < maxPages) {
            const ok = await load(page.value + 1)
            if (!ok) break
        }
    }

    return { items, loading, loadingMore, error, page, total, totalPages, hasMore, load, reload, loadMore, loadAllRemaining, onScroll, reset }
}

/**
 * 搜索框防抖：关键字停止输入 delay 毫秒后触发一次回调。
 * 组件卸载时自动清理定时器。
 */
export function watchDebounced(source, action, delay = 300) {
    let timer = null
    watch(source, (value) => {
        if (timer) clearTimeout(timer)
        timer = setTimeout(() => action(value), delay)
    })
    onUnmounted(() => {
        if (timer) clearTimeout(timer)
    })
}
