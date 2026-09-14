<template>
  <div class="route-planner-page">
    <div id="route-planner-map" ref="mapContainerRef" class="route-planner-map"></div>
    <div
      id="route-planner-panel"
      ref="routePanelRef"
      class="route-planner-panel"
      v-show="panelVisible"
    ></div>
    <div class="route-planner-input-bar">
      <input
        v-model="startAddress"
        type="text"
        class="route-planner-input"
        placeholder="请输入起点"
        @keypress="handleEnter"
      />
      <input
        v-model="endAddress"
        type="text"
        class="route-planner-input"
        placeholder="请输入终点"
        @keypress="handleEnter"
      />
      <button class="route-planner-btn" @click="searchRoute">
        <i class="fas fa-search-location"></i> 查询路线
      </button>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted, onUnmounted, nextTick } from 'vue'

const BAIDU_MAP_AK = 'x4zwPoVdcDLikk6831TfkGLLPJqQQGpz'
const BAIDU_MAP_SCRIPT_ID = 'baidu-map-script'

const startAddress = ref('')
const endAddress = ref('')
const panelVisible = ref(false)
const mapContainerRef = ref(null)
const routePanelRef = ref(null)

let mapInstance = null
let walkingRoute = null

function loadBaiduMapScript() {
  return new Promise((resolve, reject) => {
    if (document.getElementById(BAIDU_MAP_SCRIPT_ID)) {
      if (window.BMapGL) {
        resolve()
        return
      }
      const existing = document.getElementById(BAIDU_MAP_SCRIPT_ID)
      existing.addEventListener('load', () => resolve())
      existing.addEventListener('error', () => reject(new Error('百度地图脚本加载失败')))
      return
    }
    const script = document.createElement('script')
    script.id = BAIDU_MAP_SCRIPT_ID
    script.type = 'text/javascript'
    script.src = `https://api.map.baidu.com/api?type=webgl&v=1.0&ak=${BAIDU_MAP_AK}`
    script.onload = () => resolve()
    script.onerror = () => reject(new Error('百度地图脚本加载失败'))
    document.head.appendChild(script)
  })
}

function initMap() {
  if (!mapContainerRef.value) return

  mapInstance = new window.BMapGL.Map(mapContainerRef.value)
  mapInstance.enableScrollWheelZoom()
  mapInstance.centerAndZoom(new window.BMapGL.Point(116.404, 39.915), 11)
  mapInstance.setMapStyleV2({ styleId: 'a1b1c1d1e1f1g1h1' })

  mapInstance.addControl(new window.BMapGL.NavigationControl())
  mapInstance.addControl(new window.BMapGL.ScaleControl())

  walkingRoute = new window.BMapGL.WalkingRoute(mapInstance, {
    renderOptions: {
      map: mapInstance,
      autoViewport: true,
      panel: routePanelRef.value
    },
    onSearchComplete: function () {
      panelVisible.value = true
    }
  })
}

function handleEnter(e) {
  if (e.key === 'Enter') {
    searchRoute()
  }
}

function searchRoute() {
  const start = startAddress.value.trim()
  const end = endAddress.value.trim()

  if (!start || !end) {
    alert('请输入起点和终点')
    return
  }

  if (!walkingRoute) {
    alert('地图尚未初始化完成，请稍候')
    return
  }

  if (routePanelRef.value) {
    routePanelRef.value.innerHTML = ''
  }
  panelVisible.value = false
  walkingRoute.search(start, end)
}

onMounted(async () => {
  try {
    await loadBaiduMapScript()
    await nextTick()
    initMap()
  } catch (e) {
    console.error('百度地图加载失败:', e)
  }
})

onUnmounted(() => {
  if (mapInstance) {
    try {
      mapInstance.destroy()
    } catch (e) {
      // 忽略销毁时的错误
    }
    mapInstance = null
  }
  walkingRoute = null
})
</script>

<style scoped>
.route-planner-page {
  display: flex;
  flex-direction: column;
  height: 100%;
  background: linear-gradient(135deg, #f5f7fa 0%, #c3cfe2 100%);
  overflow: hidden;
  position: relative;
}

.route-planner-map {
  width: 100%;
  flex: 1;
  border-radius: 10px 10px 0 0;
  box-shadow: 0 4px 6px rgba(0, 0, 0, 0.1);
}

.route-planner-panel {
  position: absolute;
  bottom: 80px;
  left: 10px;
  right: 10px;
  max-height: 40%;
  overflow-y: auto;
  background-color: rgba(255, 255, 255, 0.9);
  border-radius: 5px;
  box-shadow: 0 2px 10px rgba(0, 0, 0, 0.2);
  z-index: 999;
}

.route-planner-input-bar {
  display: flex;
  flex-direction: row;
  align-items: center;
  justify-content: center;
  padding: 20px;
  background-color: #fff;
  box-shadow: 0 -4px 6px rgba(0, 0, 0, 0.1);
  border-radius: 0 0 10px 10px;
  flex-shrink: 0;
}

.route-planner-input {
  width: 250px;
  height: 40px;
  margin: 0 10px;
  padding: 0 15px;
  border: 1px solid #e0e0e0;
  border-radius: 5px;
  font-size: 16px;
  box-shadow: inset 0 2px 4px rgba(0, 0, 0, 0.05);
  transition: box-shadow 0.3s ease-in-out;
  box-sizing: border-box;
}

.route-planner-input:focus {
  outline: none;
  box-shadow: inset 0 2px 4px rgba(0, 0, 0, 0.05), 0 0 8px rgba(0, 123, 255, 0.5);
}

.route-planner-btn {
  width: 120px;
  height: 40px;
  margin: 0 10px;
  border: none;
  border-radius: 5px;
  background: linear-gradient(135deg, #3498db, #9b59b6);
  color: #fff;
  font-size: 16px;
  font-weight: 500;
  cursor: pointer;
  transition: all 0.3s ease;
  box-shadow: 0 4px 10px rgba(52, 152, 219, 0.3);
  flex-shrink: 0;
}

.route-planner-btn:hover {
  transform: translateY(-2px);
  box-shadow: 0 6px 15px rgba(52, 152, 219, 0.4);
}

.route-planner-btn:active {
  transform: translateY(0);
}

@media (max-width: 600px) {
  .route-planner-input-bar {
    flex-direction: column;
    padding: 15px;
  }

  .route-planner-input,
  .route-planner-btn {
    width: 100%;
    margin: 5px 0;
  }

  .route-planner-panel {
    bottom: 120px;
    max-height: 30%;
  }
}
</style>