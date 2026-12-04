import * as THREE from 'three'
import { RoundedBoxGeometry } from 'three/addons/geometries/RoundedBoxGeometry.js'
import { createStage } from './createStage.js'

/**
 * 首页主视觉：消息核心
 * ------------------------------------------------------------
 * 多面体金属核心 + 环轨 + 环绕的“消息卡片”
 * 交互：拖拽旋转 / 指针视差 / 悬停高亮卡片 / 点击释放信号脉冲
 */
export function createHeroScene(container) {
  const stage = createStage(container, {
    fov: 42,
    cameraPosition: [0, 0.25, 9],
    lookAt: [0, 0, 0],
    environmentIntensity: 0.6,
  })
  if (!stage) return null

  const { scene, camera, pointer } = stage

  scene.add(new THREE.AmbientLight(0xffffff, 1.35))

  const keyLight = new THREE.DirectionalLight(0xffffff, 2.3)
  keyLight.position.set(5, 7, 6)
  scene.add(keyLight)

  const cyanLight = new THREE.PointLight(0x38bdf8, 22, 26, 2)
  cyanLight.position.set(-4.5, -2.4, 5)
  scene.add(cyanLight)

  const blueLight = new THREE.PointLight(0x93c5fd, 16, 26, 2)
  blueLight.position.set(4.6, 3.4, -4)
  scene.add(blueLight)

  const root = new THREE.Group()
  scene.add(root)

  /* ---------------- 核心多面体 ---------------- */
  const coreGeo = new THREE.IcosahedronGeometry(1.12, 1)
  const coreMat = new THREE.MeshPhysicalMaterial({
    color: 0xd3ecfd,
    metalness: 0.42,
    roughness: 0.16,
    flatShading: true,
    emissive: 0x6fbdea,
    emissiveIntensity: 0.16,
    clearcoat: 1,
    clearcoatRoughness: 0.12,
    envMapIntensity: 1.5,
  })
  const core = new THREE.Mesh(coreGeo, coreMat)
  root.add(core)

  const coreEdges = new THREE.LineSegments(
    new THREE.EdgesGeometry(coreGeo),
    new THREE.LineBasicMaterial({ color: 0x0277bd, transparent: true, opacity: 0.8 })
  )
  coreEdges.scale.setScalar(1.004)
  core.add(coreEdges)

  /* ---------------- 外层线框 ---------------- */
  const haloWire = new THREE.LineSegments(
    new THREE.WireframeGeometry(new THREE.IcosahedronGeometry(1.72, 1)),
    new THREE.LineBasicMaterial({
      color: 0x38bdf8,
      transparent: true,
      opacity: 0.3,
      depthWrite: false,
    })
  )
  root.add(haloWire)

  /* ---------------- 环轨 ---------------- */
  const rings = []
  const ringDefs = [
    { radius: 2.0, tube: 0.006, color: 0x0284c7, tilt: [1.12, 0, 0.34], opacity: 0.55, speed: 0.16 },
    { radius: 2.38, tube: 0.005, color: 0x0ea5e9, tilt: [1.44, 0, 0.92], opacity: 0.45, speed: -0.11 },
    { radius: 2.76, tube: 0.004, color: 0x38bdf8, tilt: [0.96, 0, -0.42], opacity: 0.4, speed: 0.08 },
  ]

  for (const def of ringDefs) {
    const group = new THREE.Group()
    group.rotation.set(def.tilt[0], def.tilt[1], def.tilt[2])

    const mesh = new THREE.Mesh(
      new THREE.TorusGeometry(def.radius, def.tube, 6, 180),
      new THREE.MeshBasicMaterial({
        color: def.color,
        transparent: true,
        opacity: def.opacity,
        depthWrite: false,
      })
    )
    group.add(mesh)
    root.add(group)
    rings.push({ group, speed: def.speed })
  }

  /* ---------------- 环绕消息卡片 ---------------- */
  const slabGeo = new RoundedBoxGeometry(0.86, 0.38, 0.1, 3, 0.055)
  const slabEdgeGeo = new THREE.EdgesGeometry(slabGeo)
  const slabs = []
  const SLAB_COUNT = 6

  for (let i = 0; i < SLAB_COUNT; i++) {
    const material = new THREE.MeshPhysicalMaterial({
      color: 0xdff0ff,
      metalness: 0.2,
      roughness: 0.12,
      clearcoat: 1,
      clearcoatRoughness: 0.1,
      emissive: 0x38bdf8,
      emissiveIntensity: 0.12,
      envMapIntensity: 1.4,
    })

    const mesh = new THREE.Mesh(slabGeo, material)
    const edges = new THREE.LineSegments(
      slabEdgeGeo,
      new THREE.LineBasicMaterial({ color: 0x0284c7, transparent: true, opacity: 0.55 })
    )
    edges.scale.setScalar(1.005)
    mesh.add(edges)

    const angle = (i / SLAB_COUNT) * Math.PI * 2
    mesh.userData = {
      angle,
      radius: 2.0 + (i % 3) * 0.24,
      baseY: (i % 2 === 0 ? 0.34 : -0.4) + (i - 2.5) * 0.06,
      speed: 0.14 + i * 0.018,
      hover: 0,
      hoverTarget: 0,
      baseEmissive: 0.12,
    }

    root.add(mesh)
    slabs.push(mesh)
  }

  /* ---------------- 点击脉冲 ---------------- */
  const pulses = []

  function spawnPulse(strength = 1, tiltX = null) {
    const mesh = new THREE.Mesh(
      new THREE.TorusGeometry(1.3, 0.013, 6, 160),
      new THREE.MeshBasicMaterial({
        color: 0x0ea5e9,
        transparent: true,
        opacity: 0.7,
        depthWrite: false,
      })
    )
    mesh.rotation.set(
      tiltX === null ? Math.random() * Math.PI : tiltX,
      Math.random() * Math.PI,
      Math.random() * Math.PI * 0.4
    )
    root.add(mesh)
    pulses.push({ mesh, life: 0, duration: 1.15 + Math.random() * 0.35, strength })
  }

  let flash = 0

  stage.onClick(() => {
    spawnPulse(1, Math.PI / 2)
    spawnPulse(0.8)
    flash = 1
  })

  /* ---------------- 交互与动画 ---------------- */
  const spinState = { value: 0, velocity: 0, tilt: 0 }
  let hoverTimer = 0

  stage.onUpdate((dt, t) => {
    // 拖拽旋转 + 惯性
    const drag = stage.takeDrag()
    if (drag.dx || drag.dy) {
      spinState.velocity += drag.dx * 0.0045
      spinState.tilt = THREE.MathUtils.clamp(spinState.tilt + drag.dy * 0.0022, -0.55, 0.55)
    }
    spinState.value += spinState.velocity
    spinState.velocity *= 0.93
    spinState.tilt *= 0.995

    root.rotation.y = spinState.value + t * 0.13 + pointer.x * 0.22
    root.rotation.x = THREE.MathUtils.lerp(root.rotation.x, pointer.y * 0.14 + spinState.tilt, 0.08)

    // 核心呼吸
    const pulse = Math.sin(t * 1.6) * 0.5 + 0.5
    flash = Math.max(0, flash - dt * 1.6)
    coreMat.emissiveIntensity = 0.14 + pulse * 0.09 + flash * 0.34
    core.rotation.y += dt * 0.22
    core.rotation.x = Math.sin(t * 0.5) * 0.12
    haloWire.rotation.y -= dt * 0.05
    haloWire.rotation.x = Math.sin(t * 0.35) * 0.1

    for (const ring of rings) ring.group.rotation.y += dt * ring.speed

    // 卡片环绕
    for (const slab of slabs) {
      const data = slab.userData
      const angle = data.angle + t * data.speed
      slab.position.set(
        Math.cos(angle) * data.radius,
        data.baseY + Math.sin(t * 1.1 + data.angle * 1.7) * 0.16,
        Math.sin(angle) * data.radius
      )
      slab.rotation.set(
        Math.sin(t * 0.6 + data.angle) * 0.1,
        Math.PI / 2 - angle,
        Math.cos(t * 0.5 + data.angle) * 0.08
      )

      data.hover += (data.hoverTarget - data.hover) * Math.min(1, dt * 9)
      slab.material.emissiveIntensity = data.baseEmissive + data.hover * 0.55
      const scale = 1 + data.hover * 0.16
      slab.scale.setScalar(scale)
    }

    // 悬停拾取（限频）
    hoverTimer += dt
    if (hoverTimer > 0.07) {
      hoverTimer = 0
      const hovered = pointer.inside ? (stage.raycast(slabs)[0]?.object ?? null) : null
      for (const slab of slabs) slab.userData.hoverTarget = slab === hovered ? 1 : 0
    }

    // 脉冲扩散
    for (let i = pulses.length - 1; i >= 0; i--) {
      const item = pulses[i]
      item.life += dt
      const p = item.life / item.duration
      if (p >= 1) {
        root.remove(item.mesh)
        item.mesh.geometry.dispose()
        item.mesh.material.dispose()
        pulses.splice(i, 1)
        continue
      }
      const eased = 1 - Math.pow(1 - p, 3)
      item.mesh.scale.setScalar(1 + eased * 2.6)
      item.mesh.material.opacity = 0.9 * item.strength * Math.pow(1 - p, 2)
    }

    // 相机视差
    camera.position.x = THREE.MathUtils.lerp(camera.position.x, pointer.x * 0.42, 0.05)
    camera.position.y = THREE.MathUtils.lerp(camera.position.y, 0.25 - pointer.y * 0.3, 0.05)
    camera.lookAt(0, 0, 0)
  })

  return {
    setActive: stage.setActive,
    dispose: stage.dispose,
  }
}
