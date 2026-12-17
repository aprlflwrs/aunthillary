// Highlight on sound: when a voice plays a note, the point on its trail that the note was read
// from pulses on screen in the voice's colour. Every sound is tied to a place in the colony.
//
// The pulses are drawn from the sound engine's note log, the same records the piano roll draws
// and the instruments play (audio/conductor.js), so what pulses is exactly what is heard. Each
// record carries the point it came from (x, y, height). A pulse has two parts:
//   - a filled dot that shows for as long as the note sounds;
//   - a ring that starts at the dot and spreads and fades over PULSE_SECONDS, so a short note
//     still leaves a visible mark.
// Timing uses the time being *heard* (the audio clock minus the output latency, as for the
// piano roll), so a pulse lands with its note, not ahead of it.
//
// Muted voices make no sound, so they make no pulses either. With the noise control on, the
// notes come from random paths, and the pulses honestly show those paths' points instead.
//
// The choice of which notes pulse and how each looks is in two pure functions (activePulses and
// pulseShape), tested under Node; createPulses is the three.js part.

import * as THREE from 'three';
import { slotColor } from '../ui/slotColors.js';
import { simToX, simToZ } from './coords.js';

/** How long a pulse's ring takes to spread and fade, in seconds. */
export const PULSE_SECONDS = 0.6;
/** The most pulses drawn at once. Four voices at 8th notes leave far fewer alive. */
export const MAX_PULSES = 32;
/** Ring radius at the start and end of its spread, and the dot's radius, in world units. */
const RING_START = 3;
const RING_END = 14;
const DOT_RADIUS = 4;
/** Just above the ribbons (which sit 0.6 above the ground), so the pulse is drawn over them. */
const LIFT = 0.9;

/**
 * The notes that should show a pulse at heard time `now`, newest first, at most `max`. A note
 * pulses from its start until its ring has faded or the note has ended, whichever is later.
 * `notes` is in booking order (rising start time), so going backwards gives the newest first.
 */
export function activePulses(notes, now, max = MAX_PULSES, life = PULSE_SECONDS) {
  const out = [];
  for (let i = notes.length - 1; i >= 0 && out.length < max; i--) {
    const n = notes[i];
    // The log only holds the piano roll's few seconds of notes, so checking all of them is cheap.
    if (n.time > now || n.muted) continue; // booked but not heard yet, or silent
    if (now - n.time < Math.max(life, n.duration)) out.push(n);
  }
  return out;
}

/**
 * How a pulse looks `age` seconds after its note started: the ring's radius and opacity, and
 * the dot's opacity (0 once the note has ended). Louder notes make brighter pulses.
 */
export function pulseShape(age, duration, velocity = 0.7, life = PULSE_SECONDS) {
  const t = Math.min(1, Math.max(0, age / life));
  const loud = 0.5 + 0.5 * Math.min(1, Math.max(0, velocity));
  const ease = 1 - (1 - t) * (1 - t); // fast at first, then settling: reads as a ripple
  return {
    ringRadius: RING_START + (RING_END - RING_START) * ease,
    ringAlpha: loud * (1 - t) * (1 - t),
    dotAlpha: age < duration ? loud : 0,
  };
}

export function createPulses() {
  const group = new THREE.Group();
  // One unit ring and one unit disc, shared; each pulse scales its own meshes. Both lie flat
  // on the ground (three.js builds them in the XY plane, so they are turned to face up).
  const ringGeometry = new THREE.RingGeometry(0.75, 1, 32).rotateX(-Math.PI / 2);
  const dotGeometry = new THREE.CircleGeometry(1, 20).rotateX(-Math.PI / 2);
  const material = () => new THREE.MeshBasicMaterial({
    // Normal blending, not additive: additive washes the pulse out to white over the bright
    // ribbon, and the colour is what says which voice played.
    transparent: true, depthWrite: false, side: THREE.DoubleSide,
  });
  const pool = Array.from({ length: MAX_PULSES }, () => {
    const ring = new THREE.Mesh(ringGeometry, material());
    const dot = new THREE.Mesh(dotGeometry, material());
    for (const m of [ring, dot]) { m.renderOrder = 5; m.visible = false; m.frustumCulled = false; group.add(m); }
    dot.scale.setScalar(DOT_RADIUS);
    return { ring, dot };
  });

  let source = null; // { notes, now } from the sound engine
  let enabled = true;

  /** Redraws the pulses for this frame. `opacity` is the level's share, `relief` the View's. */
  function update(opacity, relief) {
    const live = enabled && source && opacity > 0.001 ? activePulses(source.notes, source.now()) : [];
    const now = live.length ? source.now() : 0;
    for (let i = 0; i < MAX_PULSES; i++) {
      const { ring, dot } = pool[i];
      const n = live[i];
      if (!n) { ring.visible = false; dot.visible = false; continue; }
      const shape = pulseShape(now - n.time, n.duration, n.velocity);
      const X = simToX(n.x), Y = (n.height ?? 0) * relief + LIFT, Z = simToZ(n.y);
      const color = slotColor(n.slot);
      ring.position.set(X, Y, Z);
      ring.scale.setScalar(shape.ringRadius);
      ring.material.color.set(color);
      ring.material.opacity = opacity * shape.ringAlpha;
      ring.visible = ring.material.opacity > 0.003;
      dot.position.set(X, Y, Z);
      dot.material.color.set(color);
      dot.material.opacity = opacity * shape.dotAlpha;
      dot.visible = dot.material.opacity > 0.003;
    }
  }

  return {
    group,
    update,
    /** Where the notes come from: `notes` is the engine's note log, `now()` the heard time. */
    setSource(s) { source = s; },
    setEnabled(on) { enabled = !!on; },
  };
}
