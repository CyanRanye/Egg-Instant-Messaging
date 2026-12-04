import * as THREE from 'three'
import { createStage } from './createStage.js'

/**
 * 高清语音区：声波环
 * ------------------------------------------------------------
 * 环形均衡器阵列 + 中央声源
 * 交互：指针扫过时对应方位的柱体被推高 / 点击扩散声波
 */
export function createVoiceScene(container) {
  const stage = createStage(container, {
    fov: 46,
    cameraPosition: [0, 1.45, 6.05],
    lookAt: [0, 0.05, 0],
    environmentIntensity: 0.7,
  })
  if (!stage) return null

  const { scene, camera, pointer } = stage

  scene.add(new THREE.AmbientLight(0xffffff, 1.35))

  const keyLight = new THREE.DirectionalLight(0xffffff, 2)
  keyLight.position.set(4, 7, 6)
  scene.add(keyLight)

  const cyanLight = new THREE.PointLight(0x38bdf8, 24, 22, 2)
  cyanLight.position.set(-3.5, 1.5, 4)
  scene.add(cyanLight)

  const blueLight = new THREE.PointLight(0xbfdbfe, 18, 22, 2)
  blueLight.position.set(3.5, -1, -3)
  scene.add(blueLight)

  const group = new THREE.Group()
  group.rotation.x = -0.04
  scene.add(group)

  /* ---------------- 环形均衡器 ---------------- */
  const COUNT = 64
  const RADIUS = 1.74
  const BASE_Y = -0.9

  const barGeo = new THREE.BoxGeometry(0.056, 1, 0.056)
  barGeo.translate(0, 0.5, 0)

  const barMat = new THREE.MeshStandardMaterial({
    color: 0x0b4a70,
    metalness: 0.7,
    roughness: 0.32,
    emissive: 0x0284c7,
    emissiveIntensity: 0.25,
    envMapIntensity: 1.2,
  })

  const bars = new THREE.InstancedMesh(barGeo, barMat, COUNT)
  bars.instanceMatrix.setUsage(THREE.DynamicDrawUsage)
  bars.frustumCulled = false
  group.add(bars)

  const dummy = new THREE.Object3D()

  // 底座与顶部的光环
  const ringGeo = new THREE.TorusGeometry(RADIUS, 0.009, 6, 160)
  const baseRing = new THREE.Mesh(
    ringGeo,
    new THREE.MeshBasicMaterial({
      color: 0x0284c7,
      transparent: true,
      opacity: 0.6,
      depthWrite: false,
    })
  )
  baseRing.rotation.x = -Math.PI / 2
  baseRing.position.y = BASE_Y
  group.add(baseRing)

  const topRing = new THREE.Mesh(
    new THREE.TorusGeometry(RADIUS * 0.98, 0.005, 6, 160),
    new THREE.MeshBasicMaterial({
      color: 0x38bdf8,
      transparent: true,
      opacity: 0.4,
      depthWrite: false,
    })
  )
  topRing.rotation.x = -Math.PI / 2
  topRing.position.y = 0.55
  group.add(topRing)

  /* ---------------- 中央声源 ---------------- */
  const voiceCore = new THREE.Mesh(
    new THREE.SphereGeometry(0.12, 32, 24),
    new THREE.MeshStandardMaterial({
      color: 0x0284c7,
      emissive: 0x38bdf8,
      emissiveIntensity: 0.4,
      metalness: 0.4,
      roughness: 0.3,
    })
  )
  voiceCore.position.y = -0.05
  group.add(voiceCore)

  const innerRings = []
  for (let i = 0; i < 2; i++) {
    const ring = new THREE.Mesh(
      new THREE.TorusGeometry(0.62 + i * 0.26, 0.006, 6, 120),
      new THREE.MeshBasicMaterial({
        color: i === 0 ? 0x0ea5e9 : 0x38bdf8,
        transparent: true,
        opacity: 0.5,
        depthWrite: false,
      })
    )
    ring.rotation.set(Math.PI / 2.3 + i * 0.3, i * 0.5, 0)
    ring.position.y = -0.05
    group.add(ring)
    innerRings.push(ring)
  }

  /* ---------------- 点击声波 ---------------- */
  const waves = []
  let boostFlash = 0

  function spawnWave() {
    for (let i = 0; i < 2; i++) {
      const mesh = new THREE.Mesh(
        new THREE.TorusGeometry(1, 0.014, 6, 140),
        new THREE.MeshBasicMaterial({
          color: 0x0ea5e9,
          transparent: true,
          opacity: 0.8,
          depthWrite: false,
        })
      )
      mesh.rotation.x = -Math.PI / 2
      mesh.position.y = BASE_Y + 0.02
      mesh.scale.setScalar(0.4)
      group.add(mesh)
      waves.push({ mesh, life: -i * 0.12, duration: 1.25 })
    }
    boostFlash = 1
  }

  stage.onClick(spawnWave)

  /* ---------------- 动画 ---------------- */
  function angleDelta(a, b) {
    let diff = a - b
    while (diff > Math.PI) diff -= Math.PI * 2
    while (diff < -Math.PI) diff += Math.PI * 2
    return diff
  }

  let smoothBoost = 0

  stage.onUpdate((dt, t) => {
    const pointerAngle = Math.atan2(-pointer.y, pointer.x)
    smoothBoost = THREE.MathUtils.lerp(smoothBoost, pointer.inside ? 1 : 0, 0.06)
    boostFlash = Math.max(0, boostFlash - dt * 1.4)

    for (let i = 0; i < COUNT; i++) {
      const angle = (i / COUNT) * Math.PI * 2
      const wave =
        0.5 +
        Math.sin(angle * 5 + t * 2.1) * 0.28 +
        Math.sin(angle * 9 - t * 1.3) * 0.16 +
        Math.sin(t * 0.9) * 0.08

      const delta = angleDelta(angle, pointerAngle)
      const proximity = Math.exp(-delta * delta * 3.2) * smoothBoost
      const height = 0.14 + Math.max(0.06, wave * 0.72 + proximity * 0.95 + boostFlash * 0.28) * 0.62

      dummy.position.set(Math.cos(angle) * RADIUS, BASE_Y, Math.sin(angle) * RADIUS)
      dummy.rotation.set(0, -angle, 0)
      dummy.scale.set(1, height, 1)
      dummy.updateMatrix()
      bars.setMatrixAt(i, dummy.matrix)
    }
    bars.instanceMatrix.needsUpdate = true

    barMat.emissiveIntensity = 0.24 + Math.sin(t * 2.4) * 0.05 + boostFlash * 0.25
    voiceCore.material.emissiveIntensity = 0.35 + Math.sin(t * 5) * 0.12 + boostFlash * 0.3
    voiceCore.scale.setScalar(1 + Math.sin(t * 5) * 0.06 + boostFlash * 0.18)

    innerRings[0].rotation.z += dt * 0.5
    innerRings[1].rotation.z -= dt * 0.34
    topRing.rotation.z += dt * 0.1

    for (let i = waves.length - 1; i >= 0; i--) {
      const item = waves[i]
      item.life += dt
      if (item.life < 0) continue
      const p = item.life / item.duration
      if (p >= 1) {
        group.remove(item.mesh)
        item.mesh.geometry.dispose()
        item.mesh.material.dispose()
        waves.splice(i, 1)
        continue
      }
      const eased = 1 - Math.pow(1 - p, 3)
      item.mesh.scale.setScalar(0.4 + eased * 2.6)
      item.mesh.material.opacity = Math.pow(1 - p, 1.7) * 0.8
    }

    // 整体缓慢自转 + 相机视差
    group.rotation.y += dt * 0.08
    camera.position.x = THREE.MathUtils.lerp(camera.position.x, pointer.x * 0.45, 0.05)
    camera.position.y = THREE.MathUtils.lerp(camera.position.y, 1.55 - pointer.y * 0.3, 0.05)
    camera.lookAt(0, 0.05, 0)
  })

  return {
    setActive: stage.setActive,
    dispose: stage.dispose,
  }
}
