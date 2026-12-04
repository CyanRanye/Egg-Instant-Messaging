import * as THREE from 'three'

export const clamp = (v, min, max) => (v < min ? min : v > max ? max : v)

export function isWebGLAvailable() {
  try {
    const c = document.createElement('canvas')
    return !!(window.WebGLRenderingContext && (c.getContext('webgl2') || c.getContext('webgl')))
  } catch (e) {
    return false
  }
}

/** 生成一个居中的圆角矩形 Shape（用于卡片 / 屏幕框 / 文字条） */
export function roundedRectShape(w, h, r) {
  const radius = Math.min(r, w / 2, h / 2)
  const s = new THREE.Shape()
  const x = -w / 2
  const y = -h / 2
  s.moveTo(x + radius, y)
  s.lineTo(x + w - radius, y)
  s.quadraticCurveTo(x + w, y, x + w, y + radius)
  s.lineTo(x + w, y + h - radius)
  s.quadraticCurveTo(x + w, y + h, x + w - radius, y + h)
  s.lineTo(x + radius, y + h)
  s.quadraticCurveTo(x, y + h, x, y + h - radius)
  s.lineTo(x, y + radius)
  s.quadraticCurveTo(x, y, x + radius, y)
  return s
}

/**
 * 把一层「假的」方向光烘焙进顶点色。
 * 这样全场都可以用无光照材质（MeshBasicMaterial），
 * 既省性能又不会受 three 光照单位变更影响。
 */
export function bakeShading(geometry, baseColor, lightDir = new THREE.Vector3(0.45, 0.85, 0.5)) {
  if (!geometry.attributes.normal) geometry.computeVertexNormals()
  const light = new THREE.Color(baseColor).lerp(new THREE.Color(0xffffff), 0.5)
  const dark = new THREE.Color(baseColor).lerp(new THREE.Color(0x0c4a6e), 0.45)
  const n = geometry.attributes.normal
  const pos = geometry.attributes.position
  const colors = new Float32Array(pos.count * 3)
  const dir = lightDir.clone().normalize()
  const nv = new THREE.Vector3()
  const c = new THREE.Color()
  for (let i = 0; i < pos.count; i++) {
    nv.set(n.getX(i), n.getY(i), n.getZ(i))
    const f = clamp(nv.dot(dir) * 0.5 + 0.5, 0, 1)
    c.copy(dark).lerp(light, f)
    colors[i * 3] = c.r
    colors[i * 3 + 1] = c.g
    colors[i * 3 + 2] = c.b
  }
  geometry.setAttribute('color', new THREE.BufferAttribute(colors, 3))
  return geometry
}

export function makeLine(points, color, opacity = 1) {
  const geo = new THREE.BufferGeometry().setFromPoints(points)
  return new THREE.Line(
    geo,
    new THREE.LineBasicMaterial({ color, transparent: opacity < 1, opacity })
  )
}

export function shapeOutline(shape, z, color, opacity = 1) {
  const pts = shape.getPoints(24).map((p) => new THREE.Vector3(p.x, p.y, z))
  pts.push(pts[0].clone())
  return makeLine(pts, color, opacity)
}

/**
 * 所有 3D 分区共用的舞台：
 * - 自适应容器尺寸（ResizeObserver）
 * - 鼠标 / 触摸拖拽旋转 + 惯性阻尼 + 空闲自转
 * - 仅在进入视口时渲染（IntersectionObserver）
 * - 统一销毁，避免 WebGL 上下文泄漏
 */
export class Stage {
  constructor(canvas, options = {}) {
    this.o = Object.assign(
      {
        fov: 42,
        cameraZ: 8,
        autoRotate: true,
        autoRotateSpeed: 0.13,
        damping: 0.1,
        maxPitch: 0.7,
        baseYaw: 0,
        basePitch: 0.12,
      },
      options
    )

    this.canvas = canvas
    this.reduced =
      typeof window !== 'undefined' &&
      !!window.matchMedia &&
      window.matchMedia('(prefers-reduced-motion: reduce)').matches

    this.renderer = new THREE.WebGLRenderer({
      canvas,
      antialias: true,
      alpha: true,
      powerPreference: 'high-performance',
    })
    this.renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2))
    this.renderer.outputColorSpace = THREE.SRGBColorSpace
    this.renderer.setClearColor(0x000000, 0)

    this.scene = new THREE.Scene()
    this.camera = new THREE.PerspectiveCamera(this.o.fov, 1, 0.1, 200)
    this.camera.position.set(0, 0, this.o.cameraZ)

    this.root = new THREE.Group()
    this.scene.add(this.root)

    this.clock = new THREE.Clock()
    this.time = 0
    this.raycaster = new THREE.Raycaster()

    this.pointer = new THREE.Vector2(-2, -2)
    this.pointerInside = false
    this.dragging = false
    this.userActive = false

    this.rot = { x: this.o.basePitch, y: this.o.baseYaw }
    this.target = { x: this.o.basePitch, y: this.o.baseYaw }

    this.running = false
    this.inView = true
    this._raf = 0

    this._bindEvents()
    this.resize()
  }

  /* ---------------- 尺寸 ---------------- */

  resize() {
    const host = this.canvas.parentElement
    const w = Math.max(1, (host ? host.clientWidth : this.canvas.clientWidth) || 1)
    const h = Math.max(1, (host ? host.clientHeight : this.canvas.clientHeight) || 1)
    this.width = w
    this.height = h
    this.renderer.setSize(w, h, false)
    this.camera.aspect = w / h
    this.camera.updateProjectionMatrix()
  }

  /* ---------------- 事件 ---------------- */

  _bindEvents() {
    const el = this.canvas

    this._onResize = () => this.resize()
    window.addEventListener('resize', this._onResize)

    if (typeof ResizeObserver !== 'undefined') {
      this._ro = new ResizeObserver(() => this.resize())
      if (el.parentElement) this._ro.observe(el.parentElement)
    }

    this._onDown = (e) => {
      this.dragging = true
      this.userActive = true
      this._downX = e.clientX
      this._downY = e.clientY
      this._lastX = e.clientX
      this._lastY = e.clientY
      try {
        el.setPointerCapture(e.pointerId)
      } catch (err) {
        /* 忽略 */
      }
    }

    this._onMove = (e) => {
      const rect = el.getBoundingClientRect()
      const px = e.clientX - rect.left
      const py = e.clientY - rect.top
      this.pointer.set((px / rect.width) * 2 - 1, -(py / rect.height) * 2 + 1)
      this.pointerInside = px >= 0 && py >= 0 && px <= rect.width && py <= rect.height

      if (this.dragging) {
        const dx = e.clientX - this._lastX
        const dy = e.clientY - this._lastY
        this._lastX = e.clientX
        this._lastY = e.clientY
        this.target.y += dx * 0.006
        this.target.x = clamp(this.target.x + dy * 0.005, -this.o.maxPitch, this.o.maxPitch)
        clearTimeout(this._idle)
        this._idle = setTimeout(() => {
          this.userActive = false
        }, 2200)
      }
    }

    this._onUp = (e) => {
      this.dragging = false
      try {
        el.releasePointerCapture(e.pointerId)
      } catch (err) {
        /* 忽略 */
      }
    }

    this._onLeave = () => {
      this.dragging = false
      this.pointerInside = false
      this.pointer.set(-2, -2)
      if (this.onHover) this.onHover(null)
    }

    this._onClick = (e) => {
      const moved =
        Math.abs(e.clientX - (this._downX ?? 0)) + Math.abs(e.clientY - (this._downY ?? 0))
      if (moved > 5) return
      if (this.handleClick) this.handleClick()
    }

    el.addEventListener('pointerdown', this._onDown)
    el.addEventListener('pointermove', this._onMove)
    el.addEventListener('pointerup', this._onUp)
    el.addEventListener('pointercancel', this._onUp)
    el.addEventListener('pointerleave', this._onLeave)
    el.addEventListener('click', this._onClick)
  }

  /** 监听某个容器是否进入视口，离屏时暂停渲染 */
  observe(target) {
    if (!target || typeof IntersectionObserver === 'undefined') return
    this._io = new IntersectionObserver(
      (entries) => {
        this.inView = entries[0].isIntersecting
      },
      { rootMargin: '160px 0px' }
    )
    this._io.observe(target)
  }

  /* ---------------- 循环 ---------------- */

  start() {
    if (this.running) return
    this.running = true
    this.clock.start()
    const loop = () => {
      if (!this.running) return
      this._raf = requestAnimationFrame(loop)
      const dt = Math.min(this.clock.getDelta(), 0.05)
      this.time += dt
      if (!this.inView || document.hidden) return
      this._tick(dt)
      this.renderer.render(this.scene, this.camera)
    }
    this._raf = requestAnimationFrame(loop)
  }

  stop() {
    this.running = false
    cancelAnimationFrame(this._raf)
  }

  _tick(dt) {
    const d = 1 - Math.pow(1 - this.o.damping, dt * 60)

    if (!this.dragging && this.o.autoRotate && !this.reduced && !this.userActive) {
      this.target.y += this.o.autoRotateSpeed * dt
    }
    this.target.x = clamp(this.target.x, -this.o.maxPitch, this.o.maxPitch)

    this.rot.x += (this.target.x - this.rot.x) * d
    this.rot.y += (this.target.y - this.rot.y) * d

    const floatX = this.reduced ? 0 : Math.sin(this.time * 0.55) * 0.035
    const floatZ = this.reduced ? 0 : Math.sin(this.time * 0.4) * 0.025
    this.root.rotation.set(this.rot.x + floatX, this.rot.y, floatZ)

    if (this.update) this.update(dt, this.time)
  }

  /* ---------------- 工具 ---------------- */

  /** 世界坐标 -> 画布内像素坐标（用于 HTML 浮层标签） */
  projectToScreen(worldVec) {
    const rect = this.canvas.getBoundingClientRect()
    const v = worldVec.clone().project(this.camera)
    return {
      x: (v.x * 0.5 + 0.5) * rect.width,
      y: (-v.y * 0.5 + 0.5) * rect.height,
    }
  }

  /* ---------------- 销毁 ---------------- */

  dispose() {
    this.stop()
    clearTimeout(this._idle)
    window.removeEventListener('resize', this._onResize)
    if (this._ro) this._ro.disconnect()
    if (this._io) this._io.disconnect()

    const el = this.canvas
    el.removeEventListener('pointerdown', this._onDown)
    el.removeEventListener('pointermove', this._onMove)
    el.removeEventListener('pointerup', this._onUp)
    el.removeEventListener('pointercancel', this._onUp)
    el.removeEventListener('pointerleave', this._onLeave)
    el.removeEventListener('click', this._onClick)

    this.scene.traverse((obj) => {
      if (obj.geometry) obj.geometry.dispose()
      const m = obj.material
      if (Array.isArray(m)) m.forEach((x) => x && x.dispose())
      else if (m) m.dispose()
    })
    this.renderer.dispose()
  }
}
