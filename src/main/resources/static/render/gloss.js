// The gloss: a text label beside each symbol's lobe, reading it as "food: north-east".
//
// Nothing in the colony says what a symbol means. A symbol is only a peak in the heading
// distribution. "Food to the north-east" is the observer's reading of it, the way the Anteater
// reads Aunt Hillary. So the gloss is labelled as a reading, not shown as the colony's own words.
// A symbol with no trail behind it any more gets a question mark: the colony still believes in
// food in that direction, and the observer can see the belief may be wrong.
//
// The labels are HTML elements laid over the canvas, placed each frame by projecting each lobe's
// tip through the camera. They fade with the Symbols level. glossText and compassName are pure,
// tested under Node; createGloss is the DOM part.

import * as THREE from 'three';

// Sixteen points, because the heading distribution has sixteen bins (every 22.5°, the first
// centred on east) and a symbol's direction usually sits on a bin's centre. With only eight
// names, every other bin would fall exactly between two of them.
const COMPASS = [
  'east', 'east-north-east', 'north-east', 'north-north-east',
  'north', 'north-north-west', 'north-west', 'west-north-west',
  'west', 'west-south-west', 'south-west', 'south-south-west',
  'south', 'south-south-east', 'south-east', 'east-south-east',
];

/** The nearest of the sixteen compass points to a heading (radians, 0 east, counter-clockwise). */
export function compassName(direction) {
  const k = Math.round(direction / (Math.PI / 8));
  return COMPASS[((k % 16) + 16) % 16];
}

/** The gloss for one symbol from the state message. */
export function glossText(symbol) {
  const where = compassName(symbol.direction);
  return symbol.voiceIds?.length ? `food: ${where}` : `food: ${where}? (no trail now)`;
}

export function createGloss(container = document.body) {
  const root = document.createElement('div');
  root.id = 'gloss';
  // A note on what the labels are, shown whenever any label is.
  const caption = document.createElement('div');
  caption.className = 'gloss-caption';
  caption.textContent = "Labels are the observer's reading of the symbols, not the colony's.";
  root.appendChild(caption);
  container.appendChild(root);

  const labels = [];
  const v = new THREE.Vector3();
  let enabled = true;

  function label(i) {
    while (labels.length <= i) {
      const el = document.createElement('div');
      el.className = 'gloss-label';
      root.appendChild(el);
      labels.push(el);
    }
    return labels[i];
  }

  /**
   * Places the labels for this frame. `anchors` is [{ symbol, position }] with world positions
   * (from markers.glossAnchors), `opacity` the Symbols level's weight.
   */
  function update(anchors, camera, opacity, width, height) {
    const show = enabled && opacity > 0.01;
    root.style.display = show && anchors.length ? '' : 'none';
    if (!show) return;
    root.style.opacity = String(opacity);
    anchors.forEach(({ symbol, position }, i) => {
      const el = label(i);
      v.copy(position).project(camera);
      const onScreen = v.z < 1 && Math.abs(v.x) <= 1.1 && Math.abs(v.y) <= 1.1;
      el.style.display = onScreen ? '' : 'none';
      if (!onScreen) return;
      const text = glossText(symbol);
      if (el.textContent !== text) el.textContent = text;
      el.classList.toggle('no-trail', !symbol.voiceIds?.length);
      el.style.transform = `translate(${((v.x + 1) / 2) * width}px, ${((1 - v.y) / 2) * height}px) translate(-50%, -50%)`;
    });
    for (let i = anchors.length; i < labels.length; i++) labels[i].style.display = 'none';
  }

  return {
    update,
    setEnabled(on) { enabled = !!on; },
  };
}
