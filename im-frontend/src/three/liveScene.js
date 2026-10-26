import * as THREE from 'three'
import { createStage } from './createStage.js'

/**
 * 实时直播区：信号球（蓝白风格）
 * ------------------------------------------------------------
 * 悬浮信号球 + 地面网格 + 向外扩散的声波环
 * 交互：指针牵引核心位置 / 点击激波扩散
 */
export function createLiveScene(container) {
  const stage = createStage(container, {
    fov: 46,
    cameraPosition: [0, 1.8, 7.6],
    lookAt: [0, 0.1, 0],
    environmentIntensity: 0.7,
    fog: { color: 0xf4f9ff, near: 10, far: 26 },
  })
  if (!stage) return null

  const { scene, camera, pointer } = stage

  scene.add(new THREE.AmbientLight(0xffffff, 1.4))

  const keyLight = new THREE.DirectionalLight(0xffffff, 1.9)
  keyLight.position.set(4, 8, 5)
  scene.add(keyLight)

  const softLight = new THREE.PointLight(0x38bdf8, 20, 22, 2)
  softLight.position.set(-3, 1.5, 4)
  scene.add(softLight)

  /* ---------------- 地面网格 ---------------- */
  const grid = new THREE.GridHelper(34, 34, 0x3b9fe0, 0xc7e0f5)
  grid.position.y = -1.55
  grid.material.transparent = true
  grid.material.opacity = 0.6
  grid.material.depthWrite = false
  scene.add(grid)

  const platformRing = new THREE.Mesh(
    new THREE.TorusGeometry(2.5, 0.008, 6, 160),
    new THREE.MeshBasicMaterial({ color: 0x0ea5e9, transparent: true, opacity: 0.55, depthWrite: false })
  )
  platformRing.rotation.x = -Math.PI / 2
  platformRing.position.y = -1.53
  scene.add(platformRing)

  /* ---------------- 信号球 ---------------- */
  const coreGeo = new THREE.IcosahedronGeometry(0.82, 2)
  const coreMat = new THREE.MeshStandardMaterial({
    color: 0x0b4a70,
    metalness: 0.9,
    roughness: 0.24,
    emissive: 0x0284c7,
    emissiveIntensity: 0.2,
  })
  const core = new THREE.Mesh(coreGeo, coreMat)
  core.position.y = 0.32
  scene.add(core)

  const coreWire = new THREE.LineSegments(
    new THREE.WireframeGeometry(new THREE.SphereGeometry(0.92, 16, 12)),
    new THREE.LineBasicMaterial({ color: 0x38bdf8, transparent: true, opacity: 0.4, depthWrite: false })
  )
  core.add(coreWire)

  const satRings = []
  for (let i = 0; i < 2; i++) {
    const ring = new THREE.Mesh(
      new THREE.TorusGeometry(1.05 + i * 0.22, 0.007, 6, 140),
      new THREE.MeshBasicMaterial({
        color: i === 0 ? 0x0ea5e9 : 0x38bdf8,
        transparent: true,
        opacity: i === 0 ? 0.6 : 0.45,
        depthWrite: false,
      })
    )
    ring.rotation.set(Math.PI / 2.4 + i * 0.35, i * 0.6, 0.2)
    core.add(ring)
    satRings.push(ring)
  }

  /* ---------------- 涟漪 ---------------- */
  const rippleGeo = new THREE.TorusGeometry(1, 0.01, 6, 128)
  const ripples = []
  const RIPPLE_COUNT = 6

  for (let i = 0; i < RIPPLE_COUNT; i++) {
    const ring = new THREE.Mesh(
      rippleGeo,
      new THREE.MeshBasicMaterial({
        color: i % 2 === 0 ? 0x0ea5e9 : 0x7dd3fc,
        transparent: true,
        opacity: 0,
        depthWrite: false,
      })
    )
    ring.rotation.x = -Math.PI / 2
    ring.position.y = -1.52
    scene.add(ring)
    ripples.push({ ring, offset: i / RIPPLE_COUNT })
  }

  /* ---------------- 点击激波 ---------------- */
  const bursts = []
  let flash = 0

  function spawnBurst() {
    const mesh = new THREE.Mesh(
      new THREE.TorusGeometry(1, 0.016, 6, 140),
      new THREE.MeshBasicMaterial({ color: 0x0284c7, transparent: true, opacity: 1, depthWrite: false })
    )
    mesh.rotation.x = -Math.PI / 2
    mesh.position.set(core.position.x, -1.51, core.position.z)
    scene.add(mesh)
    bursts.push({ mesh, life: 0, duration: 1.2 })
    flash = 1
  }

  stage.onClick(spawnBurst)

  /* ---------------- 帧循环 ---------------- */
  stage.onUpdate((dt, t) => {
    const targetX = pointer.inside ? pointer.x * 1.25 : Math.sin(t * 0.5) * 0.5
    const targetY = 0.32 + (pointer.inside ? pointer.y * 0.42 : Math.sin(t * 0.8) * 0.12)

    core.position.x = THREE.MathUtils.lerp(core.position.x, targetX, 0.05)
    core.position.y = THREE.MathUtils.lerp(core.position.y, targetY, 0.05)

    flash = Math.max(0, flash - dt * 1.5)
    coreMat.emissiveIntensity = 0.18 + Math.sin(t * 2.2) * 0.05 + flash * 0.4
    core.rotation.y += dt * 0.3
    core.rotation.x = Math.sin(t * 0.6) * 0.2
    coreWire.rotation.y -= dt * 0.18

    satRings[0].rotation.z += dt * 0.4
    satRings[1].rotation.z -= dt * 0.28

    for (const item of ripples) {
      const p = (t * 0.28 + item.offset) % 1
      item.ring.scale.setScalar(0.55 + p * 8.2)
      item.ring.position.x = core.position.x
      item.ring.position.z = core.position.z
      item.ring.material.opacity = Math.pow(1 - p, 1.6) * 0.42
    }

    for (let i = bursts.length - 1; i >= 0; i--) {
      const item = bursts[i]
      item.life += dt
      const p = item.life / item.duration
      if (p >= 1) {
        scene.remove(item.mesh)
        item.mesh.geometry.dispose()
        item.mesh.material.dispose()
        bursts.splice(i, 1)
        continue
      }
      const eased = 1 - Math.pow(1 - p, 3)
      item.mesh.scale.setScalar(1 + eased * 9)
      item.mesh.material.opacity = Math.pow(1 - p, 1.6) * 0.75
    }

    camera.position.x = THREE.MathUtils.lerp(camera.position.x, pointer.x * 0.5, 0.04)
    camera.position.y = THREE.MathUtils.lerp(camera.position.y, 1.8 - pointer.y * 0.35, 0.04)
    camera.lookAt(0, 0.1, 0)
  })

  return {
    setActive: stage.setActive,
    dispose: stage.dispose,
  }
}
