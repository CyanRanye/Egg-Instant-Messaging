import * as THREE from 'three'
import { RoomEnvironment } from 'three/addons/environments/RoomEnvironment.js'

/**
 * 通用 WebGL 舞台
 * ------------------------------------------------------------
 * 负责：渲染器 / 相机 / 环境贴图 / 尺寸自适应 / 指针交互 / 帧循环 / 资源释放
 * 场景模块只需关心“放什么模型、每帧怎么动”。
 */

function disposeMaterial(material) {
  if (!material) return
  for (const key of Object.keys(material)) {
    const value = material[key]
    if (value && value.isTexture) value.dispose()
  }
  material.dispose()
}

export function disposeTree(root) {
  if (!root) return
  root.traverse((child) => {
    if (child.geometry) child.geometry.dispose()
    if (child.material) {
      if (Array.isArray(child.material)) child.material.forEach(disposeMaterial)
      else disposeMaterial(child.material)
    }
  })
}

export function createStage(container, options = {}) {
  if (!container) return null

  const {
    fov = 40,
    cameraPosition = [0, 0.4, 8],
    lookAt = [0, 0, 0],
    maxPixelRatio = 1.75,
    environmentIntensity = 0.6,
    exposure = 1,
    fog = null,
  } = options

  let renderer = null
  try {
    renderer = new THREE.WebGLRenderer({
      antialias: true,
      alpha: true,
      powerPreference: 'high-performance',
    })
  } catch (err) {
    console.warn('[three] 当前环境不支持 WebGL，已降级为静态渐变背景', err)
    return null
  }

  const scene = new THREE.Scene()
  if (fog) scene.fog = new THREE.Fog(fog.color, fog.near, fog.far)

  const camera = new THREE.PerspectiveCamera(fov, 1, 0.1, 200)
  camera.position.set(cameraPosition[0], cameraPosition[1], cameraPosition[2])
  camera.lookAt(lookAt[0], lookAt[1], lookAt[2])

  renderer.setClearAlpha(0)
  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, maxPixelRatio))
  renderer.outputColorSpace = THREE.SRGBColorSpace
  renderer.toneMapping = THREE.NeutralToneMapping
  renderer.toneMappingExposure = exposure

  const canvas = renderer.domElement
  canvas.style.position = 'absolute'
  canvas.style.inset = '0'
  canvas.style.width = '100%'
  canvas.style.height = '100%'
  canvas.style.display = 'block'
  canvas.style.touchAction = 'pan-y'
  container.appendChild(canvas)
  container.classList.add('is-webgl')

  // 用室内环境图提供金属/玻璃反射，避免额外下载 HDR 资源
  const pmrem = new THREE.PMREMGenerator(renderer)
  const envRT = pmrem.fromScene(new RoomEnvironment(), 0.04)
  scene.environment = envRT.texture
  if ('environmentIntensity' in scene) scene.environmentIntensity = environmentIntensity
  pmrem.dispose()

  /* ---------------- 指针状态 ---------------- */
  const pointer = {
    x: 0, // 归一化 -1 ~ 1
    y: 0,
    px: 0, // 容器内像素坐标
    py: 0,
    inside: false,
    down: false,
    dragging: false,
    dragX: 0, // 拖拽增量（由场景消费后清零）
    dragY: 0,
    velocityX: 0,
    velocityY: 0,
  }

  let lastX = 0
  let lastY = 0
  let openX = 0
  let openY = 0

  const updaters = []
  const clickHandlers = []

  function syncPointer(event) {
    const rect = canvas.getBoundingClientRect()
    const width = Math.max(rect.width, 1)
    const height = Math.max(rect.height, 1)
    pointer.px = event.clientX - rect.left
    pointer.py = event.clientY - rect.top
    pointer.x = (pointer.px / width) * 2 - 1
    pointer.y = -((pointer.py / height) * 2 - 1)
  }

  function handlePointerDown(event) {
    syncPointer(event)
    pointer.inside = true
    pointer.down = true
    pointer.dragging = false
    openX = pointer.px
    openY = pointer.py
    lastX = pointer.px
    lastY = pointer.py
    if (event.pointerType === 'mouse' && canvas.setPointerCapture) {
      try {
        canvas.setPointerCapture(event.pointerId)
      } catch (_) {
        /* 忽略 */
      }
    }
  }

  function handlePointerMove(event) {
    const prevX = pointer.px
    const prevY = pointer.py
    const wasInside = pointer.inside
    syncPointer(event)
    pointer.inside = true

    if (!wasInside) {
      lastX = pointer.px
      lastY = pointer.py
      return
    }

    if (pointer.down) {
      if (!pointer.dragging && Math.abs(pointer.px - openX) + Math.abs(pointer.py - openY) > 8) {
        pointer.dragging = true
      }
      if (pointer.dragging) {
        const dx = pointer.px - lastX
        const dy = pointer.py - lastY
        pointer.dragX += dx
        pointer.dragY += dy
        pointer.velocityX = dx
        pointer.velocityY = dy
      }
      lastX = pointer.px
      lastY = pointer.py
    } else {
      pointer.velocityX = pointer.px - prevX
      pointer.velocityY = pointer.py - prevY
    }
  }

  function handlePointerUp() {
    const wasDragging = pointer.dragging
    pointer.down = false
    pointer.dragging = false
    if (!wasDragging && pointer.inside) {
      for (const fn of clickHandlers) fn(pointer)
    }
  }

  function handlePointerLeave() {
    pointer.inside = false
    pointer.velocityX = 0
    pointer.velocityY = 0
  }

  function handlePointerCancel() {
    pointer.down = false
    pointer.dragging = false
  }

  canvas.addEventListener('pointerdown', handlePointerDown)
  canvas.addEventListener('pointermove', handlePointerMove)
  canvas.addEventListener('pointerup', handlePointerUp)
  canvas.addEventListener('pointerleave', handlePointerLeave)
  canvas.addEventListener('pointercancel', handlePointerCancel)

  /* ---------------- 拾取 ---------------- */
  const raycaster = new THREE.Raycaster()
  const ndc = new THREE.Vector2()

  function raycast(objects, recursive = false) {
    if (!objects) return []
    ndc.set(pointer.x, pointer.y)
    raycaster.setFromCamera(ndc, camera)
    return raycaster.intersectObjects(objects, recursive)
  }

  /* ---------------- 尺寸 ---------------- */
  function resize() {
    const width = container.clientWidth || 1
    const height = container.clientHeight || 1
    renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, maxPixelRatio))
    renderer.setSize(width, height, false)
    camera.aspect = width / height
    camera.updateProjectionMatrix()
  }

  const resizeObserver = new ResizeObserver(resize)
  resizeObserver.observe(container)
  resize()

  /* ---------------- 帧循环 ---------------- */
  let rafId = 0
  let lastTime = 0
  let elapsed = 0
  let active = false

  function tick(now) {
    rafId = requestAnimationFrame(tick)
    const dt = Math.min((now - lastTime) / 1000, 0.05) || 0.016
    lastTime = now
    elapsed += dt
    for (const fn of updaters) fn(dt, elapsed)
    renderer.render(scene, camera)
  }

  function start() {
    if (rafId) return
    lastTime = performance.now()
    rafId = requestAnimationFrame(tick)
  }

  function stop() {
    if (rafId) cancelAnimationFrame(rafId)
    rafId = 0
  }

  function handleVisibility() {
    if (document.hidden) stop()
    else if (active) start()
  }
  document.addEventListener('visibilitychange', handleVisibility)

  function setActive(next) {
    active = !!next
    if (active && !document.hidden) start()
    else stop()
  }

  function takeDrag() {
    const dx = pointer.dragX
    const dy = pointer.dragY
    pointer.dragX = 0
    pointer.dragY = 0
    return { dx, dy }
  }

  function onUpdate(fn) {
    if (typeof fn === 'function') updaters.push(fn)
  }

  function onClick(fn) {
    if (typeof fn === 'function') clickHandlers.push(fn)
  }

  function dispose() {
    stop()
    active = false
    resizeObserver.disconnect()
    document.removeEventListener('visibilitychange', handleVisibility)
    canvas.removeEventListener('pointerdown', handlePointerDown)
    canvas.removeEventListener('pointermove', handlePointerMove)
    canvas.removeEventListener('pointerup', handlePointerUp)
    canvas.removeEventListener('pointerleave', handlePointerLeave)
    canvas.removeEventListener('pointercancel', handlePointerCancel)
    disposeTree(scene)
    envRT.dispose()
    renderer.dispose()
    if (renderer.forceContextLoss) renderer.forceContextLoss()
    if (canvas.parentNode) canvas.parentNode.removeChild(canvas)
    container.classList.remove('is-webgl')
  }

  return {
    scene,
    camera,
    renderer,
    canvas,
    container,
    pointer,
    raycast,
    onUpdate,
    onClick,
    takeDrag,
    setActive,
    dispose,
    resize,
  }
}
