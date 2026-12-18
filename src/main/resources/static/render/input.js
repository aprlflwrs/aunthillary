// Mouse input on the 3D view: scroll zooms towards the cursor, dragging pans, and a click
// (a press and release without moving more than DRAG_THRESHOLD pixels) places food at the
// world point under the cursor.
//
// While a terrain brush is chosen (`brush()` returns { tool, radius }), the left button paints
// instead: pressing dabs the brush under the cursor, and dragging dabs again each time the
// cursor has moved a share of the brush's radius (shouldDab), so a stroke is an even line of
// overlapping dabs however fast the mouse moves. Raise and lower also dab every AIRBRUSH_MS
// while the button is held still, so holding builds a hill or digs a valley, like an
// airbrush; a rock or a cleared patch is the same however long it is held, so those don't
// repeat. The right button still pans, and the wheel
// still zooms. `onHover` gets the ground point under the cursor (or null), for the brush outline.
//
// Zoom and pan change the camera state through cameraRig.js. A click is turned into a world
// point by casting a ray from the active camera through the cursor and intersecting it with
// the ground plane (Y = 0). In the top-down view the ray is vertical, so this is exact. In the
// tilted view it ignores the terrain's height: the food lands about height × tan(tilt angle)
// further north than the hill under the cursor (several world units on a tall mound at full
// tilt). Intersecting the 100,000-instance ant mesh (raycaster.intersectObjects(scene)) is
// deliberately avoided.

import * as THREE from 'three';
import { zoomAt, panBy } from './cameraRig.js';
import { xToSim, zToSim, WORLD_SIZE } from './coords.js';

const DRAG_THRESHOLD = 4; // pixels

/** Dabs are spaced this share of the brush's radius apart along a stroke. */
export const DAB_SPACING = 0.4;
/** How often raise and lower dab while the button is held, in milliseconds. */
export const AIRBRUSH_MS = 120;

/** Whether a stroke that last dabbed at `last` ({ x, y } or null) should dab again at (x, y). */
export function shouldDab(last, x, y, radius) {
  return !last || Math.hypot(x - last.x, y - last.y) >= DAB_SPACING * radius;
}

export function attachInput(canvas, {
  camState, aspect, camera, onPlaceFood,
  brush = () => null, onEditTerrain = () => {}, onHover = () => {},
}) {
  let enabled = true;
  let press = null; // { id, x, y, lastX, lastY, dragging } while a button is down

  const raycaster = new THREE.Raycaster();
  const ndc = new THREE.Vector2();
  const ground = new THREE.Plane(new THREE.Vector3(0, 1, 0), 0);
  const hit = new THREE.Vector3();

  const toNdcX = (clientX, rect) => ((clientX - rect.left) / rect.width) * 2 - 1;
  const toNdcY = (clientY, rect) => -(((clientY - rect.top) / rect.height) * 2 - 1);

  canvas.addEventListener('wheel', (event) => {
    if (!enabled) return;
    event.preventDefault();
    const rect = canvas.getBoundingClientRect();
    // deltaMode 1 is lines (Firefox with a mouse wheel), 0 is pixels (trackpads, Chrome).
    const delta = event.deltaY * (event.deltaMode === 1 ? 16 : 1);
    const factor = Math.exp(delta * 0.0015);
    zoomAt(camState, aspect(), toNdcX(event.clientX, rect), toNdcY(event.clientY, rect), factor);
  }, { passive: false });

  canvas.addEventListener('pointerdown', (event) => {
    if (!enabled || press) return;
    press = { id: event.pointerId, x: event.clientX, y: event.clientY, lastX: event.clientX, lastY: event.clientY, dragging: false, button: event.button };
    canvas.setPointerCapture(event.pointerId);
    const b = brush();
    if (b && event.button === 0) {
      press.painting = true;
      press.lastDab = null;
      press.lastPoint = groundPoint(event);
      paint(event, b);
      if (b.tool === 'raise' || b.tool === 'lower') {
        press.airbrush = setInterval(() => {
          const now = brush();
          if (now && press?.lastPoint) onEditTerrain(now.tool, press.lastPoint.x, press.lastPoint.y, now.radius);
        }, AIRBRUSH_MS);
      }
    }
  });

  canvas.addEventListener('pointermove', (event) => {
    if (enabled && brush()) onHover(groundPoint(event));
    if (!press || event.pointerId !== press.id) return;
    if (press.painting) {
      const b = brush();
      press.lastPoint = groundPoint(event);
      if (b) paint(event, b);
      return;
    }
    if (!press.dragging && Math.hypot(event.clientX - press.x, event.clientY - press.y) > DRAG_THRESHOLD) {
      press.dragging = true;
      canvas.style.cursor = 'grabbing';
    }
    if (press.dragging) {
      const rect = canvas.getBoundingClientRect();
      panBy(camState, aspect(),
        toNdcX(press.lastX, rect), toNdcY(press.lastY, rect),
        toNdcX(event.clientX, rect), toNdcY(event.clientY, rect));
      press.lastX = event.clientX;
      press.lastY = event.clientY;
    }
  });

  function release(event, cancelled) {
    if (!press || event.pointerId !== press.id) return;
    const wasClick = !press.dragging && press.button === 0 && !cancelled && !press.painting;
    clearInterval(press.airbrush);
    press = null;
    canvas.style.cursor = brush() ? 'cell' : '';
    if (wasClick) placeFoodAt(event);
  }
  canvas.addEventListener('pointerup', (event) => release(event, false));
  canvas.addEventListener('pointercancel', (event) => release(event, true));
  canvas.addEventListener('contextmenu', (event) => event.preventDefault()); // right-drag pans
  canvas.addEventListener('pointerleave', () => onHover(null));

  /** The simulation point on the ground under the cursor, or null if it is off the map. */
  function groundPoint(event) {
    const rect = canvas.getBoundingClientRect();
    ndc.set(toNdcX(event.clientX, rect), toNdcY(event.clientY, rect));
    raycaster.setFromCamera(ndc, camera());
    if (!raycaster.ray.intersectPlane(ground, hit)) return null;
    const x = xToSim(hit.x);
    const y = zToSim(hit.z);
    if (x < 0 || x > WORLD_SIZE || y < 0 || y > WORLD_SIZE) return null; // off the map
    return { x, y };
  }

  function placeFoodAt(event) {
    const p = groundPoint(event);
    if (p) onPlaceFood(p.x, p.y);
  }

  function paint(event, b) {
    const p = groundPoint(event);
    if (!p || !shouldDab(press.lastDab, p.x, p.y, b.radius)) return;
    press.lastDab = p;
    onEditTerrain(b.tool, p.x, p.y, b.radius);
  }

  return {
    setEnabled(e) { enabled = e; if (!e) { clearInterval(press?.airbrush); press = null; } },
  };
}
