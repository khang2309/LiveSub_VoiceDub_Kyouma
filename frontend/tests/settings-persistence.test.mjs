import test from 'node:test';
import assert from 'node:assert/strict';
import LiveDubStudio from '../src/engines/LiveDubStudio.js';

test('settings persistence restores volume, rate, adaptive speed, and custom OCR region', async () => {
  const store = new Map();
  globalThis.localStorage = {
    getItem(key) { return store.has(key) ? store.get(key) : null; },
    setItem(key, value) { store.set(key, String(value)); },
    removeItem(key) { store.delete(key); },
    clear() { store.clear(); }
  };

  // Seed storage
  localStorage.setItem('livesub_volume', '75');
  localStorage.setItem('livesub_playback_rate', '1.35');
  localStorage.setItem('livesub_adaptive_speed', 'false');
  localStorage.setItem('livesub_ocr_zone', 'custom');
  localStorage.setItem('livesub_ocr_custom_region', JSON.stringify({ x: 0.1, y: 0.7, width: 0.8, height: 0.25 }));
  localStorage.setItem('livesub_voice', 'vieneu:Hải Đăng');
  localStorage.setItem('livesub_system_mode', 'whisper');

  // Stub fetch for /api/settings
  const originalFetch = globalThis.fetch;
  const postedData = [];
  globalThis.fetch = async (url, opts) => {
    if (opts && opts.method === 'POST') {
      postedData.push(JSON.parse(opts.body));
      return { ok: true, json: async () => ({}) };
    }
    return {
      ok: true,
      json: async () => ({
        volume: 75,
        rate: 1.35,
        adaptive_speed: false,
        ocr_zone: 'custom',
        ocr_custom_region: { x: 0.1, y: 0.7, width: 0.8, height: 0.25 }
      })
    };
  };

  try {
    let uiState = null;
    const studio = Object.create(LiveDubStudio.prototype);
    Object.assign(studio, {
      onUIStateChange: (state) => { uiState = state; },
      volumeRange: { value: '100' },
      volumeValue: { textContent: '100%' },
      rateRange: { value: '1.0' },
      rateValue: { textContent: '1.00x' },
      chkAdaptiveSpeed: { checked: true },
      ocrZoneSelect: { value: 'bottom' },
      ytOcrZoneSelect: { value: 'bottom' },
      voiceSelect: { value: 'vieneu:Trúc Ly', options: [{ value: 'vieneu:Hải Đăng' }] },
      sourceLangSelect: { value: 'auto', options: [{ text: '' }] },
      subModeRadios: [],
      systemSubModeRadios: [],
      subTransparencyRadios: [],
      updateAppliedSettings: () => {},
      updateMasterDubUI: () => {},
      applyTransparencyUI: () => {},
      updateSubModeUI: () => {},
      updateSourceIntelligenceControls: () => {},
      showToast: () => {},
      currentGainNode: { gain: { value: 1.0 } },
      streamingAudioSources: new Set()
    });

    studio.restorePreferences();

    assert.equal(studio.currentVolume, 75);
    assert.equal(studio.playbackRate, 1.35);
    assert.equal(studio.isAdaptiveSpeedEnabled, false);
    assert.equal(studio.ocrScanZone, 'custom');
    assert.deepEqual(studio.customOcrRegion, { x: 0.1, y: 0.7, width: 0.8, height: 0.25 });
    assert.equal(studio.currentSystemMode, 'whisper');

    // Test volume change
    studio.handleVolumeChange(60);
    assert.equal(studio.currentVolume, 60);
    assert.equal(localStorage.getItem('livesub_volume'), '60');
    assert.equal(studio.currentGainNode.gain.value, 0.6);

    // Test rate change
    studio.handleRateChange(1.25);
    assert.equal(studio.playbackRate, 1.25);
    assert.equal(localStorage.getItem('livesub_playback_rate'), '1.25');

    // Test adaptive speed change
    studio.handleAdaptiveSpeedChange(true);
    assert.equal(studio.isAdaptiveSpeedEnabled, true);
    assert.equal(localStorage.getItem('livesub_adaptive_speed'), 'true');

    // Test custom OCR region change
    studio.setCustomOcrRegion({ x: 0.05, y: 0.65, width: 0.9, height: 0.3 });
    assert.equal(studio.ocrScanZone, 'custom');
    assert.equal(localStorage.getItem('livesub_ocr_zone'), 'custom');
    const saved = JSON.parse(localStorage.getItem('livesub_ocr_custom_region'));
    assert.equal(saved.x, 0.05);
    assert.equal(saved.y, 0.65);

    // Verify backend posts were made
    assert.ok(postedData.some(d => d.volume === 60));
    assert.ok(postedData.some(d => d.rate === 1.25));
    assert.ok(postedData.some(d => d.adaptive_speed === true));
    assert.ok(postedData.some(d => d.ocr_zone === 'custom' && d.ocr_custom_region));
  } finally {
    globalThis.fetch = originalFetch;
  }
});
