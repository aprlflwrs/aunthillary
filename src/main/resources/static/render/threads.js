// Threads: faint lines from each symbol's lobe to the trails that feed it, the "faint threads"
// of the Visualization Plan. They show that a symbol is made of signals: every trail whose food
// lies within the symbol's width (its `voiceIds` in the state message) is threaded to it.
//
// From the lobe's base on the ring, one thread runs to each of a few points spaced along each
// feeding trail. In the stacked view, where the ring floats above the ribbons and the ribbons
// above the ground, each of those points also drops a thread straight down to the ground, where
// the ants that lay the trail walk. Then the three planes are visibly one colony: ants, signals,
// symbol.
//
// writeThreads (the geometry) is pure, tested under Node; createThreads is the three.js part.

import * as THREE from 'three';
import { simToX, simToZ } from './coords.js';

/** How many points along each trail are threaded. */
export const THREADS_PER_TRAIL = 6;
const MAX_SYMBOLS = 16;
const MAX_VOICES = 4;
/** Two segments (ring → trail, trail → ground) of two vertices per threaded point. */
export const MAX_THREAD_VERTICES = MAX_SYMBOLS * MAX_VOICES * THREADS_PER_TRAIL * 4;
/** Below this lift the drop to the ground is too short to see, so it is left out. */
const MIN_DROP = 0.5;

/**
 * Writes the threads as line-segment vertex pairs into `out` (three.js world coordinates) and
 * returns how many vertices it wrote.
 *   symbols, voices  from the state message
 *   ring             { x, y, z, r0 }: the ring's centre in world coordinates and its radius
 *   ribbonLift       how far the ribbons are lifted above the ground (the stacked view)
 *   relief           the View's terrain relief, which scales point heights
 */
export function writeThreads(out, symbols, voices, ring, ribbonLift, relief) {
  const byId = new Map(voices.map((v) => [v.id, v]));
  let n = 0;
  const put = (X, Y, Z) => {
    if (n * 3 + 2 >= out.length) return false;
    out[n * 3] = X; out[n * 3 + 1] = Y; out[n * 3 + 2] = Z;
    n++;
    return true;
  };
  for (const sym of symbols.slice(0, MAX_SYMBOLS)) {
    // The lobe's base: on the ring, at the symbol's direction.
    const bx = ring.x + ring.r0 * Math.cos(sym.direction);
    const bz = ring.z - ring.r0 * Math.sin(sym.direction);
    for (const id of (sym.voiceIds ?? []).slice(0, MAX_VOICES)) {
      const pts = byId.get(id)?.points;
      if (!pts || pts.length < 2) continue;
      for (let k = 1; k <= THREADS_PER_TRAIL; k++) {
        // Evenly along the trail, from just past the hub to the food end.
        const p = pts[Math.round((k / THREADS_PER_TRAIL) * (pts.length - 1))];
        const X = simToX(p[0]), Z = simToZ(p[1]);
        const ground = (p[2] ?? 0) * relief;
        const onRibbon = ground + 0.6 + ribbonLift;
        if (!put(bx, ring.y, bz) || !put(X, onRibbon, Z)) return n - (n % 2);
        if (ribbonLift > MIN_DROP) {
          if (!put(X, onRibbon, Z) || !put(X, ground, Z)) return n - (n % 2);
        }
      }
    }
  }
  return n;
}

export function createThreads() {
  const positions = new Float32Array(MAX_THREAD_VERTICES * 3);
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.BufferAttribute(positions, 3).setUsage(THREE.DynamicDrawUsage));
  geometry.setDrawRange(0, 0);
  const material = new THREE.LineBasicMaterial({ color: 0xffc861, transparent: true, opacity: 0, depthWrite: false });
  const lines = new THREE.LineSegments(geometry, material);
  lines.frustumCulled = false;
  lines.renderOrder = 4;

  return {
    object: lines,
    /** Redraws the threads for this frame; `opacity` is the Symbols level's share. */
    update(state, ring, ribbonLift, relief, opacity) {
      const show = !!state && opacity > 0.001;
      lines.visible = show;
      if (!show) return;
      material.opacity = 0.35 * opacity;
      const n = writeThreads(positions, state.symbols, state.voices, ring, ribbonLift, relief);
      geometry.setDrawRange(0, n);
      geometry.attributes.position.needsUpdate = true;
    },
  };
}
