// The symbols as glowing lobes on the heading ring (the Symbols level).
//
// A symbol is a persistent peak in the colony's heading distribution (core/SymbolTracker.kt): a
// direction more ants are being sent than an even spread would send. Each one is drawn as a
// petal growing out of the ring at the symbol's direction, as wide as the symbol and as long as
// it is strong. The petal is widest at the ring and tapers to a point, its outline following
// cos² across its width. It glows brightest at the ring and fades outward.
//
// A symbol whose trails are all gone (`voiceIds` empty) still holds its direction: it is the
// colony's belief in food that may no longer be there. It is drawn paler, so a viewer can see a
// belief outliving its evidence.
//
// writeLobe (the shape) is a pure function, tested under Node; createLobes is the three.js part.

import * as THREE from 'three';

export const MAX_LOBES = 16;
/** Angular samples across one lobe. */
export const LOBE_SEGMENTS = 24;
/** A lobe's length in world units: a minimum, plus this much per unit of strength. */
const BASE_LENGTH = 10;
const LENGTH_PER_STRENGTH = 80;
const COLOR = 0xffc861;           // warm amber: not any voice's colour, since a symbol is not a voice
const COLOR_NO_TRAILS = 0x9aa6b2; // pale grey-blue: a belief with no trail behind it now

/** How far a lobe reaches beyond the ring for a symbol of `strength` (0–1). */
export function lobeLength(strength) {
  return BASE_LENGTH + LENGTH_PER_STRENGTH * Math.min(1, Math.max(0, strength));
}

/**
 * Writes one lobe as a triangle strip of (LOBE_SEGMENTS + 1) pairs of vertices, an inner one on
 * the ring (radius `r0`) and an outer one at r0 + length × cos²(πu/2), where u runs from −1 to
 * 1 across the lobe's width. Positions are relative to the nest, in three.js axes (X east,
 * Z south), on the ground plane. `glow` gets 1 for inner vertices and 0 for outer ones.
 */
export function writeLobe(direction, width, r0, length, positions, glow) {
  for (let i = 0; i <= LOBE_SEGMENTS; i++) {
    const u = (i / LOBE_SEGMENTS) * 2 - 1;
    const a = direction + (u * width) / 2;
    const c = Math.cos((Math.PI / 2) * u);
    const r1 = r0 + length * c * c;
    const v = i * 6;
    positions[v] = r0 * Math.cos(a); positions[v + 1] = 0; positions[v + 2] = -r0 * Math.sin(a);
    positions[v + 3] = r1 * Math.cos(a); positions[v + 4] = 0; positions[v + 5] = -r1 * Math.sin(a);
    glow[i * 2] = 1;
    glow[i * 2 + 1] = 0;
  }
}

/** Triangle indices for the strip writeLobe fills (two triangles per segment). */
function lobeIndex() {
  const idx = [];
  for (let i = 0; i < LOBE_SEGMENTS; i++) {
    const a = i * 2, b = a + 1, c = a + 2, d = a + 3;
    idx.push(a, b, c, b, d, c);
  }
  return idx;
}

const vertexShader = /* glsl */ `
  attribute float glow;
  varying float vGlow;
  void main() {
    vGlow = glow;
    gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0);
  }
`;
// Brightest at the ring, fading outward; the strength makes the whole lobe brighter.
const fragmentShader = /* glsl */ `
  uniform vec3 color;
  uniform float opacity;
  uniform float strength;
  varying float vGlow;
  void main() {
    float a = opacity * (0.5 + 0.5 * strength) * (0.25 + 0.6 * vGlow);
    gl_FragColor = vec4(color, a);
    #include <tonemapping_fragment>
    #include <colorspace_fragment>
  }
`;

export function createLobes() {
  const group = new THREE.Group();
  const index = lobeIndex();
  let opacity = 0;
  const pool = Array.from({ length: MAX_LOBES }, () => {
    const g = new THREE.BufferGeometry();
    g.setAttribute('position', new THREE.BufferAttribute(new Float32Array((LOBE_SEGMENTS + 1) * 6), 3).setUsage(THREE.DynamicDrawUsage));
    g.setAttribute('glow', new THREE.BufferAttribute(new Float32Array((LOBE_SEGMENTS + 1) * 2), 1).setUsage(THREE.DynamicDrawUsage));
    g.setIndex(index);
    const mesh = new THREE.Mesh(g, new THREE.ShaderMaterial({
      uniforms: { color: { value: new THREE.Color(COLOR) }, opacity: { value: 0 }, strength: { value: 0 } },
      vertexShader, fragmentShader,
      // Normal blending: additive amber over the cyan pheromone glow turns white and
      // disappears into the trails.
      transparent: true, depthWrite: false, side: THREE.DoubleSide,
    }));
    mesh.frustumCulled = false;
    mesh.renderOrder = 4;
    mesh.visible = false;
    mesh.userData.active = false;
    // A crisp outline along the petal's outer edge, so the lobe reads at any zoom.
    const edge = new THREE.BufferGeometry();
    edge.setAttribute('position', new THREE.BufferAttribute(new Float32Array((LOBE_SEGMENTS + 1) * 3), 3).setUsage(THREE.DynamicDrawUsage));
    const outline = new THREE.Line(edge, new THREE.LineBasicMaterial({ color: COLOR, transparent: true, opacity: 0, depthWrite: false }));
    outline.frustumCulled = false;
    outline.renderOrder = 4;
    mesh.add(outline);
    mesh.userData.outline = outline;
    group.add(mesh);
    return mesh;
  });

  /** Redraws the lobes from the state message's symbols, on a ring of radius `r0`. */
  function setSymbols(symbols, r0) {
    for (let i = 0; i < MAX_LOBES; i++) {
      const mesh = pool[i];
      const sym = symbols[i];
      mesh.userData.active = !!sym;
      mesh.visible = !!sym && opacity > 0.001;
      if (!sym) continue;
      const g = mesh.geometry;
      writeLobe(sym.direction, sym.width, r0, lobeLength(sym.strength), g.attributes.position.array, g.attributes.glow.array);
      g.attributes.position.needsUpdate = true;
      g.attributes.glow.needsUpdate = true;
      const color = sym.voiceIds?.length ? COLOR : COLOR_NO_TRAILS;
      const u = mesh.material.uniforms;
      u.strength.value = sym.strength;
      u.color.value.set(color);
      // The outline is the outer vertex of each pair.
      const src = g.attributes.position.array;
      const line = mesh.userData.outline;
      const dst = line.geometry.attributes.position.array;
      for (let k = 0; k <= LOBE_SEGMENTS; k++) {
        dst[k * 3] = src[k * 6 + 3]; dst[k * 3 + 1] = 0; dst[k * 3 + 2] = src[k * 6 + 5];
      }
      line.geometry.attributes.position.needsUpdate = true;
      line.material.color.set(color);
    }
  }

  function setOpacity(o) {
    opacity = o;
    for (const mesh of pool) {
      mesh.material.uniforms.opacity.value = o;
      mesh.userData.outline.material.opacity = 0.9 * o;
      mesh.visible = mesh.userData.active && o > 0.001;
    }
  }

  return { group, setSymbols, setOpacity };
}
