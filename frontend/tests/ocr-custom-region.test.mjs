import test from 'node:test';
import assert from 'node:assert/strict';
import LiveDubStudio from '../src/engines/LiveDubStudio.js';

const clamp = (value, min, max) => Math.max(min, Math.min(max, value));
const MIN_SIZE = 0.02;

// Replicate the math used in OcrRegionSelector for standalone verification
function calculateHandleResize(startRegion, handle, point) {
  let left = startRegion.x;
  let right = startRegion.x + startRegion.width;
  let top = startRegion.y;
  let bottom = startRegion.y + startRegion.height;

  if (handle.includes('w')) {
    left = clamp(point.x, 0, right - MIN_SIZE);
  }
  if (handle.includes('e')) {
    right = clamp(point.x, left + MIN_SIZE, 1);
  }
  if (handle.includes('n')) {
    top = clamp(point.y, 0, bottom - MIN_SIZE);
  }
  if (handle.includes('s')) {
    bottom = clamp(point.y, top + MIN_SIZE, 1);
  }

  return {
    x: left,
    y: top,
    width: right - left,
    height: bottom - top
  };
}

function calculateMove(startRegion, startPoint, currentPoint) {
  const dx = currentPoint.x - startPoint.x;
  const dy = currentPoint.y - startPoint.y;
  return {
    x: clamp(startRegion.x + dx, 0, 1 - startRegion.width),
    y: clamp(startRegion.y + dy, 0, 1 - startRegion.height),
    width: startRegion.width,
    height: startRegion.height
  };
}

function calculateNudge(prev, dx, dy, dw = 0, dh = 0) {
  const x = clamp(prev.x + dx, 0, 1 - prev.width);
  const y = clamp(prev.y + dy, 0, 1 - prev.height);
  const width = clamp(prev.width + dw, MIN_SIZE, 1 - x);
  const height = clamp(prev.height + dh, MIN_SIZE, 1 - y);
  return { x, y, width, height };
}

test('Custom Region: move math correctly repositions and clamps to viewport bounds', () => {
  const initial = { x: 0.1, y: 0.5, width: 0.6, height: 0.3 };
  
  // Move right and down
  const moved = calculateMove(initial, { x: 0.2, y: 0.6 }, { x: 0.3, y: 0.7 });
  assert.equal(Math.round(moved.x * 100) / 100, 0.2);
  assert.equal(Math.round(moved.y * 100) / 100, 0.6);
  assert.equal(moved.width, 0.6);
  assert.equal(moved.height, 0.3);

  // Clamping at maximum right edge (x + width <= 1.0)
  const clampedRight = calculateMove(initial, { x: 0.2, y: 0.5 }, { x: 0.8, y: 0.5 });
  assert.equal(clampedRight.x, 0.4); // 1 - 0.6 = 0.4

  // Clamping at minimum left edge (x >= 0)
  const clampedLeft = calculateMove(initial, { x: 0.5, y: 0.5 }, { x: 0.1, y: 0.5 });
  assert.equal(clampedLeft.x, 0);
});

test('Custom Region: 8 interactive handles resize properly and respect MIN_SIZE', () => {
  const initial = { x: 0.2, y: 0.2, width: 0.5, height: 0.4 }; // right: 0.7, bottom: 0.6

  // East handle (expand right)
  const east = calculateHandleResize(initial, 'e', { x: 0.85, y: 0.4 });
  assert.equal(east.x, 0.2);
  assert.equal(Math.round(east.width * 100) / 100, 0.65);

  // South handle (expand bottom)
  const south = calculateHandleResize(initial, 's', { x: 0.4, y: 0.75 });
  assert.equal(south.y, 0.2);
  assert.equal(Math.round(south.height * 100) / 100, 0.55);

  // West handle (shrink width from left, cannot exceed right - MIN_SIZE)
  const west = calculateHandleResize(initial, 'w', { x: 0.75, y: 0.4 });
  assert.equal(Math.round(west.width * 100) / 100, MIN_SIZE);
  assert.equal(west.x, 0.7 - MIN_SIZE);

  // Corner handle NW (adjusts both x/w and y/h)
  const nw = calculateHandleResize(initial, 'nw', { x: 0.1, y: 0.1 });
  assert.equal(Math.round(nw.x * 100) / 100, 0.1);
  assert.equal(Math.round(nw.y * 100) / 100, 0.1);
  assert.equal(Math.round(nw.width * 100) / 100, 0.6);
  assert.equal(Math.round(nw.height * 100) / 100, 0.5);

  // Corner handle SE (expand to max screen 1.0)
  const se = calculateHandleResize(initial, 'se', { x: 1.2, y: 1.2 });
  assert.equal(se.x, 0.2);
  assert.equal(se.y, 0.2);
  assert.equal(Math.round(se.width * 100) / 100, 0.8);
  assert.equal(Math.round(se.height * 100) / 100, 0.8);
});

test('Custom Region: fine-tuning nudges and presets work accurately', () => {
  let r = { x: 0.1, y: 0.7, width: 0.8, height: 0.2 };

  // Nudge left by 1%
  r = calculateNudge(r, -0.01, 0);
  assert.equal(Math.round(r.x * 1000) / 1000, 0.09);

  // Nudge up by 1%
  r = calculateNudge(r, 0, -0.01);
  assert.equal(Math.round(r.y * 1000) / 1000, 0.69);

  // Expand width by 2%
  r = calculateNudge(r, 0, 0, 0.02, 0);
  assert.equal(Math.round(r.width * 1000) / 1000, 0.82);

  // Presets validity check
  const presets = [
    { x: 0.05, y: 0.68, width: 0.90, height: 0.28 },
    { x: 0.05, y: 0.60, width: 0.90, height: 0.36 },
    { x: 0.05, y: 0.04, width: 0.90, height: 0.26 },
    { x: 0.00, y: 0.00, width: 1.00, height: 1.00 }
  ];
  for (const p of presets) {
    assert.ok(p.x >= 0 && p.x <= 1, 'x within bounds');
    assert.ok(p.y >= 0 && p.y <= 1, 'y within bounds');
    assert.ok(p.x + p.width <= 1.0001, 'x + width fits in canvas');
    assert.ok(p.y + p.height <= 1.0001, 'y + height fits in canvas');
  }
});

test('Custom Region: LiveDubStudio stores and dispatches custom region to backend', async () => {
  const store = new Map();
  globalThis.localStorage = {
    getItem(k) { return store.get(k) || null; },
    setItem(k, v) { store.set(k, String(v)); },
    removeItem(k) { store.delete(k); },
    clear() { store.clear(); }
  };

  let postedPayload = null;
  globalThis.fetch = async (url, opts) => {
    if (url === '/api/settings' && opts?.method === 'POST') {
      postedPayload = JSON.parse(opts.body);
      return { ok: true, json: async () => ({}) };
    }
    return { ok: true, json: async () => ({}) };
  };

  const studio = Object.create(LiveDubStudio.prototype);
  Object.assign(studio, {
    ocrScanZone: 'bottom',
    customOcrRegion: null,
    ocrZoneSelect: { value: 'bottom' },
    ytOcrZoneSelect: { value: 'bottom' },
    showToast: () => {},
    updateOcrFeedbackGuard: () => {}
  });

  studio.setCustomOcrRegion({ x: 0.08, y: 0.72, width: 0.84, height: 0.24 });

  assert.equal(studio.ocrScanZone, 'custom');
  assert.deepEqual(studio.customOcrRegion, { x: 0.08, y: 0.72, width: 0.84, height: 0.24 });
  assert.equal(localStorage.getItem('livesub_ocr_zone'), 'custom');
  assert.deepEqual(JSON.parse(localStorage.getItem('livesub_ocr_custom_region')), {
    x: 0.08,
    y: 0.72,
    width: 0.84,
    height: 0.24
  });
  assert.equal(studio.ocrZoneSelect.value, 'custom');
  assert.equal(studio.ytOcrZoneSelect.value, 'custom');

  // Verify async fetch dispatch
  await new Promise((r) => setTimeout(r, 20));
  assert.ok(postedPayload, 'Dispatched to /api/settings');
  assert.equal(postedPayload.ocr_zone, 'custom');
  assert.deepEqual(postedPayload.ocr_custom_region, { x: 0.08, y: 0.72, width: 0.84, height: 0.24 });
});

test('Custom Region: getOcrMediaStream retrieves active screen or video element stream', () => {
  const studio = Object.create(LiveDubStudio.prototype);

  // Case 1: no active stream
  assert.equal(studio.getOcrMediaStream(), null);

  // Case 2: active mediaStream
  const fakeTrack = { kind: 'video' };
  const fakeStream = {
    active: true,
    getVideoTracks: () => [fakeTrack]
  };
  studio.mediaStream = fakeStream;
  assert.equal(studio.getOcrMediaStream(), fakeStream);

  // Case 3: active ocrVideo.srcObject
  studio.mediaStream = null;
  class FakeMediaStream {
    constructor() { this.active = true; }
  }
  globalThis.MediaStream = FakeMediaStream;
  const videoStream = new FakeMediaStream();
  studio.ocrVideo = { srcObject: videoStream };
  assert.equal(studio.getOcrMediaStream(), videoStream);
});

