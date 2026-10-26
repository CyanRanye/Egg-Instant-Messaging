import * as THREE from 'three'
import { RoundedBoxGeometry } from 'three/addons/geometries/RoundedBoxGeometry.js'
import { createStage } from './createStage.js'

const SCREEN_W = 4.4
const SCREEN_H = 2.75

const screenVertex = /* glsl */ `
  varying vec2 vUv;
  void main() {
    vUv = uv;
    gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0);
  }
`

const screenFragment = /* glsl */ `
  uniform float uTime;
  uniform vec2 uMouse;
  uniform float uHover;
  uniform vec3 uColor;
  varying vec2 vUv;

  float lines(vec2 uv, vec2 count) {
    vec2 g = abs(fract(uv * count) - 0.5);
    return smoothstep(0.46, 0.5, max(g.x, g.y));
  }

  void main() {
    vec2 uv = vUv;
    float fine = lines(uv, vec2(28.0, 17.0)) * 0.32;
    float coarse = lines(uv, vec2(7.0, 4.0)) * 0.55;

    float d = distance(uv, uMouse);
    float glow = smoothstep(0.36, 0.0, d) * (0.22 + uHover * 0.45);

    float bandY = fract(uv.y - uTime * 0.08);
    float band = smoothstep(0.07, 0.0, abs(bandY - 0.5)) * 0.28;

    float edge = min(min(uv.x, 1.0 - uv.x), min(uv.y, 1.0 - uv.y));
    float edgeGlow = smoothstep(0.018, 0.0, edge);

    float vig = smoothstep(1.3, 0.25, length((uv - 0.5) * 2.0));
    float ink = clamp((fine + coarse * 0.6 + glow + band + edgeGlow * 0.85) * vig, 0.0, 1.0);

    vec3 paper = vec3(0.925, 0.962, 0.998);
    vec3 col = mix(paper, uColor, ink * 0.85);
    col = mix(col, vec3(0.02, 0.25, 0.44), edgeGlow * 0.45);

    gl_FragColor = vec4(col, 0.95);
  }
`

/**
 * 远程控屏区：被控屏幕（蓝白风格）
 * ------------------------------------------------------------
 * 浅色全息屏幕（着色器网格 + 扫描线）+ 跟随指针的三维光标 + 点击涟漪
 * 交互：鼠标在屏幕上移动控制光标 / 点击产生点击涟漪
 */
export function createRemoteScene(container) {
  const stage = createStage(container, {
    fov: 42,
    cameraPosition: [0, 0.1, 6.9],
    lookAt: [0, 0, 0],
    environmentIntensity: 0.8,
  })
  if (!stage) return null

  const { scene, camera, pointer } = stage

  scene.add(new THREE.AmbientLight(0xffffff, 1.5))

  const keyLight = new THREE.DirectionalLight(0xffffff, 2)
  keyLight.position.set(4, 6, 7)
  scene.add(keyLight)

  const rimLight = new THREE.PointLight(0x38bdf8, 18, 22, 2)
  rimLight.position.set(-4, -2, 4)
  scene.add(rimLight)

  const group = new THREE.Group()
  group.rotation.set(0.06, -0.26, 0)
  scene.add(group)

  /* ---------------- 屏幕 ---------------- */
  const uniforms = {
    uTime: { value: 0 },
    uMouse: { value: new THREE.Vector2(0.5, 0.5) },
    uHover: { value: 0 },
    uColor: { value: new THREE.Color(0x0ea5e9) },
  }

  const screen = new THREE.Mesh(
    new THREE.PlaneGeometry(SCREEN_W, SCREEN_H),
    new THREE.ShaderMaterial({
      uniforms,
      vertexShader: screenVertex,
      fragmentShader: screenFragment,
      transparent: true,
      depthWrite: false,
      side: THREE.DoubleSide,
    })
  )
  group.add(screen)

  // 屏幕边框
  const frameGeo = new RoundedBoxGeometry(SCREEN_W + 0.16, SCREEN_H + 0.16, 0.1, 3, 0.05)
  const frame = new THREE.Mesh(
    frameGeo,
    new THREE.MeshStandardMaterial({
      color: 0xf1f8ff,
      metalness: 0.35,
      roughness: 0.45,
      emissive: 0xbfdbfe,
      emissiveIntensity: 0.15,
    })
  )
  frame.position.z = -0.07
  group.add(frame)

  const frameEdges = new THREE.LineSegments(
    new THREE.EdgesGeometry(frameGeo),
    new THREE.LineBasicMaterial({ color: 0x60a5fa, transparent: true, opacity: 0.55 })
  )
  frameEdges.position.z = -0.07
  group.add(frameEdges)

  // 背景薄板
  const backPanel = new THREE.Mesh(
    new RoundedBoxGeometry(5.6, 3.5, 0.04, 2, 0.04),
    new THREE.MeshBasicMaterial({ color: 0xdbeafe, transparent: true, opacity: 0.7, depthWrite: false })
  )
  backPanel.position.set(0.35, 0.28, -0.9)
  backPanel.rotation.set(0.02, 0.12, 0.02)
  group.add(backPanel)

  const backPanel2 = new THREE.Mesh(
    new RoundedBoxGeometry(4.9, 3.05, 0.04, 2, 0.04),
    new THREE.MeshBasicMaterial({ color: 0xeaf4ff, transparent: true, opacity: 0.6, depthWrite: false })
  )
  backPanel2.position.set(-0.4, -0.22, -1.5)
  backPanel2.rotation.set(-0.02, -0.16, -0.02)
  group.add(backPanel2)

  /* ---------------- 四角标记 ---------------- */
  const halfW = SCREEN_W / 2 + 0.1
  const halfH = SCREEN_H / 2 + 0.1
  const tick = 0.3
  const cornerPoints = []
  for (const sx of [-1, 1]) {
    for (const sy of [-1, 1]) {
      cornerPoints.push(sx * halfW, sy * halfH, 0.03, sx * (halfW - tick), sy * halfH, 0.03)
      cornerPoints.push(sx * halfW, sy * halfH, 0.03, sx * halfW, sy * (halfH - tick), 0.03)
    }
  }
  const cornerGeo = new THREE.BufferGeometry()
  cornerGeo.setAttribute('position', new THREE.Float32BufferAttribute(cornerPoints, 3))
  const corners = new THREE.LineSegments(
    cornerGeo,
    new THREE.LineBasicMaterial({ color: 0x0ea5e9, transparent: true, opacity: 0.85, depthWrite: false })
  )
  group.add(corners)

  /* ---------------- 光标 ---------------- */
  const cursor = new THREE.Group()
  const cursorRing = new THREE.Mesh(
    new THREE.RingGeometry(0.055, 0.075, 36),
    new THREE.MeshBasicMaterial({
      color: 0x0284c7,
      transparent: true,
      opacity: 0.95,
      depthWrite: false,
      side: THREE.DoubleSide,
    })
  )
  const cursorDot = new THREE.Mesh(
    new THREE.CircleGeometry(0.014, 20),
    new THREE.MeshBasicMaterial({ color: 0x0369a1, transparent: true, opacity: 0.95, depthWrite: false })
  )
  cursor.add(cursorRing, cursorDot)
  cursor.position.set(0, 0, 0.04)
  screen.add(cursor)

  /* ---------------- 点击涟漪 ---------------- */
  const ripples = []
  let lastHitLocal = null
  let clickFlash = 0

  function spawnRipple(localPoint) {
    const mesh = new THREE.Mesh(
      new THREE.RingGeometry(0.75, 1, 64),
      new THREE.MeshBasicMaterial({
        color: 0x0ea5e9,
        transparent: true,
        opacity: 0.85,
        depthWrite: false,
        side: THREE.DoubleSide,
      })
    )
    mesh.position.set(localPoint.x, localPoint.y, 0.03)
    mesh.scale.setScalar(0.06)
    screen.add(mesh)
    ripples.push({ mesh, life: 0, duration: 0.9 })
    clickFlash = 1
  }

  stage.onClick(() => {
    if (lastHitLocal) spawnRipple(lastHitLocal)
  })

  /* ---------------- 帧循环 ---------------- */
  const localPoint = new THREE.Vector3()
  const targetUv = new THREE.Vector2(0.5, 0.5)
  let cursorTargetX = 0
  let cursorTargetY = 0
  let hoverValue = 0

  stage.onUpdate((dt, t) => {
    uniforms.uTime.value = t

    if (pointer.inside) {
      const hits = stage.raycast([screen])
      if (hits.length) {
        localPoint.copy(hits[0].point)
        screen.worldToLocal(localPoint)
        cursorTargetX = THREE.MathUtils.clamp(localPoint.x, -SCREEN_W / 2, SCREEN_W / 2)
        cursorTargetY = THREE.MathUtils.clamp(localPoint.y, -SCREEN_H / 2, SCREEN_H / 2)
        lastHitLocal = { x: cursorTargetX, y: cursorTargetY }
        targetUv.set(cursorTargetX / SCREEN_W + 0.5, cursorTargetY / SCREEN_H + 0.5)
        hoverValue = 1
      }
    } else {
      hoverValue = 0
      targetUv.set(0.5 + Math.sin(t * 0.5) * 0.22, 0.5 + Math.cos(t * 0.37) * 0.18)
      cursorTargetX = THREE.MathUtils.lerp(cursorTargetX, Math.sin(t * 0.6) * 1.1, 0.02)
      cursorTargetY = THREE.MathUtils.lerp(cursorTargetY, Math.cos(t * 0.45) * 0.6, 0.02)
    }

    cursor.position.x = THREE.MathUtils.lerp(cursor.position.x, cursorTargetX, 0.16)
    cursor.position.y = THREE.MathUtils.lerp(cursor.position.y, cursorTargetY, 0.16)

    uniforms.uMouse.value.lerp(targetUv, 0.12)
    uniforms.uHover.value = THREE.MathUtils.lerp(uniforms.uHover.value, hoverValue, 0.08)

    clickFlash = Math.max(0, clickFlash - dt * 2)
    cursorRing.scale.setScalar(1 + Math.sin(t * 3) * 0.08 + clickFlash * 0.6)
    cursorRing.material.opacity = 0.7 + Math.sin(t * 3) * 0.2
    cursor.rotation.z += dt * 0.6

    for (let i = ripples.length - 1; i >= 0; i--) {
      const item = ripples[i]
      item.life += dt
      const p = item.life / item.duration
      if (p >= 1) {
        screen.remove(item.mesh)
        item.mesh.geometry.dispose()
        item.mesh.material.dispose()
        ripples.splice(i, 1)
        continue
      }
      const eased = 1 - Math.pow(1 - p, 3)
      item.mesh.scale.setScalar(0.06 + eased * 0.5)
      item.mesh.material.opacity = Math.pow(1 - p, 1.5) * 0.8
    }

    group.position.y = Math.sin(t * 0.7) * 0.06
    group.rotation.y = THREE.MathUtils.lerp(group.rotation.y, -0.26 + pointer.x * 0.16, 0.05)
    group.rotation.x = THREE.MathUtils.lerp(group.rotation.x, 0.06 - pointer.y * 0.1, 0.05)

    camera.position.x = THREE.MathUtils.lerp(camera.position.x, pointer.x * 0.35, 0.04)
    camera.position.y = THREE.MathUtils.lerp(camera.position.y, 0.1 - pointer.y * 0.25, 0.04)
    camera.lookAt(0, 0, 0)
  })

  return {
    setActive: stage.setActive,
    dispose: stage.dispose,
  }
}
