import * as THREE from 'three'
import { createStage } from './createStage.js'

/**
 * 多节点网络图（蓝白风格）
 * ------------------------------------------------------------
 * 线框球体 + 若干通用节点 + 节点间链路
 * 交互：拖拽旋转 / 悬停高亮节点 / 点击点亮与该节点相连的链路
 * 说明：不展示任何地点名称、编号或延迟数据，只呈现“多节点互连”的结构。
 */

const RADIUS = 2.0

// 仅用于在球面上均匀布点，不对外展示任何地点信息
const NODE_POINTS = [
  { lat: 34, lon: 118 },
  { lat: 12, lon: 78 },
  { lat: 46, lon: 148 },
  { lat: -18, lon: 172 },
  { lat: 52, lon: -22 },
  { lat: 16, lon: -74 },
  { lat: -34, lon: -118 },
  { lat: 38, lon: -156 },
  { lat: -6, lon: 36 },
]

const ROUTES = [
  [0, 1],
  [0, 2],
  [0, 4],
  [1, 5],
  [2, 3],
  [3, 4],
  [4, 5],
  [5, 6],
  [6, 7],
  [7, 8],
]

function latLonToVec3(lat, lon, radius) {
  const phi = ((90 - lat) * Math.PI) / 180
  const theta = ((lon + 180) * Math.PI) / 180
  return new THREE.Vector3(
    -radius * Math.sin(phi) * Math.cos(theta),
    radius * Math.cos(phi),
    radius * Math.sin(phi) * Math.sin(theta)
  )
}

export function createNetworkScene(container) {
  const stage = createStage(container, {
    fov: 40,
    cameraPosition: [0, 0.3, 7.2],
    lookAt: [0, 0, 0],
    environmentIntensity: 0.75,
  })
  if (!stage) return null

  const { scene, camera, pointer } = stage

  scene.add(new THREE.AmbientLight(0xffffff, 1.5))

  const keyLight = new THREE.DirectionalLight(0xffffff, 2.2)
  keyLight.position.set(4, 5, 6)
  scene.add(keyLight)

  const fillLight = new THREE.DirectionalLight(0xdbeafe, 1.2)
  fillLight.position.set(-5, -2, 3)
  scene.add(fillLight)

  const globe = new THREE.Group()
  globe.rotation.y = Math.PI
  globe.rotation.x = -0.14
  scene.add(globe)

  /* ---------------- 球体 ---------------- */
  const sphere = new THREE.Mesh(
    new THREE.SphereGeometry(RADIUS * 0.985, 64, 48),
    new THREE.MeshStandardMaterial({
      color: 0xf7fbff,
      metalness: 0.08,
      roughness: 0.72,
    })
  )
  globe.add(sphere)

  // 边缘光晕
  const atmosphere = new THREE.Mesh(
    new THREE.SphereGeometry(RADIUS * 1.02, 48, 32),
    new THREE.ShaderMaterial({
      uniforms: { uColor: { value: new THREE.Color(0x60a5fa) } },
      vertexShader: `
        varying vec3 vNormal;
        varying vec3 vView;
        void main() {
          vec4 mv = modelViewMatrix * vec4(position, 1.0);
          vNormal = normalize(normalMatrix * normal);
          vView = normalize(-mv.xyz);
          gl_Position = projectionMatrix * mv;
        }
      `,
      fragmentShader: `
        uniform vec3 uColor;
        varying vec3 vNormal;
        varying vec3 vView;
        void main() {
          float rim = 1.0 - abs(dot(vNormal, vView));
          rim = pow(rim, 3.2);
          gl_FragColor = vec4(uColor, rim * 0.45);
        }
      `,
      transparent: true,
      side: THREE.BackSide,
      depthWrite: false,
    })
  )
  globe.add(atmosphere)

  /* ---------------- 经纬线 ---------------- */
  const makeLineMaterial = (color, opacity) =>
    new THREE.LineBasicMaterial({ color, transparent: true, opacity, depthWrite: false })

  for (let i = 1; i < 7; i++) {
    const phi = (i / 7) * Math.PI
    const y = Math.cos(phi) * RADIUS
    const r = Math.sin(phi) * RADIUS
    if (r < 0.02) continue
    const points = []
    for (let j = 0; j <= 96; j++) {
      const t = (j / 96) * Math.PI * 2
      points.push(new THREE.Vector3(Math.cos(t) * r, y, Math.sin(t) * r))
    }
    globe.add(new THREE.Line(new THREE.BufferGeometry().setFromPoints(points), makeLineMaterial(0x8ec5ee, 0.55)))
  }

  const equatorPoints = []
  for (let j = 0; j <= 128; j++) {
    const t = (j / 128) * Math.PI * 2
    equatorPoints.push(new THREE.Vector3(Math.cos(t) * RADIUS, 0, Math.sin(t) * RADIUS))
  }
  globe.add(
    new THREE.Line(new THREE.BufferGeometry().setFromPoints(equatorPoints), makeLineMaterial(0x3b9fe0, 0.8))
  )

  for (let i = 0; i < 14; i++) {
    const theta = (i / 14) * Math.PI * 2
    const points = []
    for (let j = 0; j <= 96; j++) {
      const phi = (j / 96) * Math.PI
      points.push(
        new THREE.Vector3(
          Math.sin(phi) * Math.cos(theta) * RADIUS,
          Math.cos(phi) * RADIUS,
          Math.sin(phi) * Math.sin(theta) * RADIUS
        )
      )
    }
    globe.add(new THREE.Line(new THREE.BufferGeometry().setFromPoints(points), makeLineMaterial(0x8ec5ee, 0.55)))
  }

  /* ---------------- 节点 ---------------- */
  const dotGeo = new THREE.SphereGeometry(0.05, 14, 12)
  const ringGeo = new THREE.RingGeometry(0.085, 0.108, 28)
  const hitGeo = new THREE.SphereGeometry(0.2, 8, 6)
  const hitMaterial = new THREE.MeshBasicMaterial({ transparent: true, opacity: 0, depthWrite: false })

  const markers = []
  const hitMeshes = []

  NODE_POINTS.forEach((point, index) => {
    const marker = new THREE.Group()
    marker.position.copy(latLonToVec3(point.lat, point.lon, RADIUS + 0.02))

    const dotMaterial = new THREE.MeshStandardMaterial({
      color: 0x0284c7,
      metalness: 0.3,
      roughness: 0.35,
      emissive: 0x38bdf8,
      emissiveIntensity: 0.3,
    })
    const dot = new THREE.Mesh(dotGeo, dotMaterial)

    const ringMaterial = new THREE.MeshBasicMaterial({
      color: 0x38bdf8,
      transparent: true,
      opacity: 0.55,
      side: THREE.DoubleSide,
      depthWrite: false,
    })
    const ring = new THREE.Mesh(ringGeo, ringMaterial)
    ring.lookAt(0, 0, 0)

    const hit = new THREE.Mesh(hitGeo, hitMaterial)
    hit.userData.nodeIndex = index

    marker.add(dot, ring, hit)
    globe.add(marker)

    markers.push({ dot, ring, dotMaterial, ringMaterial, hover: 0, hoverTarget: 0 })
    hitMeshes.push(hit)
  })

  /* ---------------- 链路 ---------------- */
  const curves = []
  for (const [a, b] of ROUTES) {
    const start = latLonToVec3(NODE_POINTS[a].lat, NODE_POINTS[a].lon, RADIUS + 0.01)
    const end = latLonToVec3(NODE_POINTS[b].lat, NODE_POINTS[b].lon, RADIUS + 0.01)
    const mid = start.clone().add(end).multiplyScalar(0.5)
    const distance = start.distanceTo(end)
    mid.setLength(RADIUS + distance * 0.34)

    const curve = new THREE.QuadraticBezierCurve3(start, mid, end)
    const material = makeLineMaterial(0x3b9fe0, 0.32)
    const line = new THREE.Line(new THREE.BufferGeometry().setFromPoints(curve.getPoints(64)), material)
    globe.add(line)
    curves.push({ curve, material, a, b, base: 0.32 })
  }

  const packetGeo = new THREE.SphereGeometry(0.032, 10, 8)
  const packets = []
  curves.slice(0, 5).forEach((item, index) => {
    const mesh = new THREE.Mesh(
      packetGeo,
      new THREE.MeshBasicMaterial({ color: 0x0ea5e9, transparent: true, opacity: 0.9, depthWrite: false })
    )
    globe.add(mesh)
    packets.push({ mesh, curve: item.curve, offset: index / 5 })
  })

  /* ---------------- 交互 ---------------- */
  let hoveredIndex = -1
  let selectedIndex = -1
  const spin = { velocity: 0 }
  let hoverTimer = 0
  let dragging = false

  stage.onClick(() => {
    if (hoveredIndex < 0) return
    selectedIndex = selectedIndex === hoveredIndex ? -1 : hoveredIndex
  })

  stage.onUpdate((dt, t) => {
    const drag = stage.takeDrag()
    if (drag.dx || drag.dy) {
      dragging = true
      spin.velocity += drag.dx * 0.0045
      globe.rotation.x = THREE.MathUtils.clamp(globe.rotation.x + drag.dy * 0.003, -0.8, 0.8)
    } else {
      dragging = false
    }

    if (!dragging && hoveredIndex < 0) globe.rotation.y += dt * 0.06
    globe.rotation.y += spin.velocity
    spin.velocity *= 0.93

    hoverTimer += dt
    if (hoverTimer > 0.07) {
      hoverTimer = 0
      const hit = pointer.inside ? stage.raycast(hitMeshes)[0] : null
      hoveredIndex = hit ? hit.object.userData.nodeIndex : -1
    }

    markers.forEach((marker, index) => {
      const active = index === hoveredIndex || index === selectedIndex
      marker.hoverTarget = active ? 1 : 0
      marker.hover += (marker.hoverTarget - marker.hover) * Math.min(1, dt * 10)

      marker.dot.scale.setScalar(1 + marker.hover * 0.45)
      marker.ring.scale.setScalar(1 + marker.hover * 1.3)
      marker.ring.rotation.z += dt * (0.35 + marker.hover * 1.2)
      marker.ringMaterial.opacity = 0.4 + marker.hover * 0.6
      marker.dotMaterial.color.setHex(active ? 0x0369a1 : 0x0284c7)
    })

    for (const item of curves) {
      const linked = selectedIndex >= 0 && (item.a === selectedIndex || item.b === selectedIndex)
      const target = linked ? 0.85 : item.base
      item.material.opacity += (target - item.material.opacity) * Math.min(1, dt * 5)
      item.material.color.setHex(linked ? 0x0284c7 : 0x3b9fe0)
    }

    for (const packet of packets) {
      const p = (t * 0.2 + packet.offset) % 1
      packet.curve.getPointAt(p, packet.mesh.position)
      packet.mesh.material.opacity = 0.25 + Math.sin(p * Math.PI) * 0.7
    }

    globe.position.y = Math.sin(t * 0.6) * 0.04
    camera.position.x = THREE.MathUtils.lerp(camera.position.x, pointer.x * 0.35, 0.045)
    camera.position.y = THREE.MathUtils.lerp(camera.position.y, 0.3 - pointer.y * 0.25, 0.045)
    camera.lookAt(0, 0, 0)
  })

  return {
    setActive: stage.setActive,
    dispose: stage.dispose,
  }
}
