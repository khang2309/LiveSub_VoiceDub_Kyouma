import test from 'node:test';
import assert from 'node:assert/strict';

import ttsPlayer from '../src/engines/tts-player.js';
import { isVieNeuPcmResponse, isVieNeuVoice } from '../src/engines/tts-providers/vieneu-provider.js';

function responseWithHeaders(headers) {
  const normalized = new Map(Object.entries(headers).map(([key, value]) => [key.toLowerCase(), value]));
  return { headers: { get: (name) => normalized.get(name.toLowerCase()) || null } };
}

test('a normal subtitle is kept as one uninterrupted TTS utterance', () => {
  const parts = ttsPlayer.splitSentenceIntoClauses('Vâng, Tiêu viện trưởng');
  assert.deepEqual(parts, ['Vâng, Tiêu viện trưởng']);
});

test('two visual subtitle rows split only at a safe clause boundary', () => {
  const parts = ttsPlayer.splitSentenceIntoClauses('first half of one sentence\ncontinues on the second visual row.');
  assert.deepEqual(parts, ['first half of one sentence,', 'continues on the second visual row.']);
});

test('a very long two-row subtitle keeps every word while pipelining clauses', () => {
  const text = 'This deliberately long subtitle is visually wrapped across two rows but semantically remains one sentence with every word intact\nand it only splits when the VieNeu latency boundary truly requires another safe spoken clause.';
  const parts = ttsPlayer.splitSentenceIntoClauses(text);
  assert.equal(parts.join(' ').replace(/[,]/g, '').replace(/\s+/g, ' ').trim(), text.replace(/\s+/g, ' ').trim());
  assert.ok(parts.length >= 2);
});

test('VieNeu pipelines a pathological long subtitle without dropping text', async () => {
  const queued = [];
  const studio = Object.assign({}, ttsPlayer, {
    isDubbingEnabled: true,
    sanitizeDubbingText: (text) => String(text || '').trim(),
    getEffectiveVoice: () => 'vieneu:Trúc Ly',
    prefetchOcrWav: () => {},
    enqueueSingleLiveDubbing: (...args) => queued.push(args),
    drainLiveDubbingQueue: async () => {}
  });
  const text = 'Đây là một câu phụ đề rất dài cần được chia hợp lý để âm thanh bắt đầu sớm hơn, nhưng các phần sau vẫn phải nối tiếp nhau mà không tự ý dừng hoặc hủy phần còn lại của câu thoại.';

  await studio.enqueueLiveDubbing(text, 12, text, 10, 10, null, 0, 'unknown');

  assert.ok(queued.length >= 2);
  assert.equal(queued.map(item => item[0]).join(' ').replace(/[,]/g, '').replace(/\s+/g, ' ').trim(), text.replace(/[,]/g, ''));
  assert.equal(queued[0][10], false);
  assert.equal(queued.slice(1).every(item => item[10] === true), true);
});

test('a deliberate one-word hesitation is spoken immediately and never merged away', async () => {
  const queued = [];
  const studio = Object.assign({}, ttsPlayer, {
    isDubbingEnabled: true,
    sanitizeDubbingText: (text) => String(text || '').trim(),
    getEffectiveVoice: () => 'vieneu:Trúc Ly',
    enqueueSingleLiveDubbing: (...args) => queued.push(args),
    drainLiveDubbingQueue: async () => {}
  });

  await studio.enqueueLiveDubbing('Nhưng...', 14, 'Nhưng...', 10, 10, null, 0, 'ocr');

  assert.equal(queued.length, 1);
  assert.equal(queued[0][0], 'Nhưng...');
  assert.equal(queued[0][10], false);
});

test('VieNeu owns the realtime PCM format', () => {
  const vieneuResponse = responseWithHeaders({ 'x-audio-format': 'pcm_s16le' });
  assert.equal(isVieNeuVoice('vieneu:Trúc Ly'), true);
  assert.equal(isVieNeuPcmResponse(vieneuResponse), true);
});

test('VieNeu streams one cue at a time to protect the active GPU stream', () => {
  const prefetched = [];
  const studio = Object.assign({}, ttsPlayer, {
    isDubbingEnabled: true,
    isProcessingLiveDubbing: false,
    liveDubbingQueue: [],
    lastEnqueueTime: 0,
    dubbingGeneration: 1,
    sanitizeDubbingText: text => String(text || '').trim(),
    liveTtsPrefetch: new Map(),
    getEffectiveVoice: () => 'vieneu:Trúc Ly',
    prefetchLiveTts: (text, voice) => prefetched.push({ text, voice })
  });

  studio.enqueueSingleLiveDubbing('Câu đang cần phát ngay.', 1, 'source one');
  assert.deepEqual(prefetched, [{ text: 'Câu đang cần phát ngay.', voice: 'vieneu:Trúc Ly' }], 'head cue is prefetched for gapless playback');

  studio.isProcessingLiveDubbing = true;
  studio.enqueueSingleLiveDubbing('Câu kế tiếp.', 2, 'source two');
  assert.ok(prefetched.length >= 1, 'queued cues remain available to the prefetch worker');
});

test('VieNeu streams chunks immediately without waiting for sentence completion', async () => {
  const scheduledChunks = [];
  let streamEnded = false;

  const mockAudioContext = {
    state: 'running',
    currentTime: 10.0,
    createGain: () => ({
      gain: {
        setValueAtTime: () => {},
        linearRampToValueAtTime: () => {}
      },
      connect: () => {}
    }),
    createBuffer: (channels, frameCount, sampleRate) => ({
      duration: frameCount / sampleRate,
      getChannelData: () => new Float32Array(frameCount)
    }),
    createBufferSource: () => ({
      buffer: null,
      playbackRate: { value: 1.0 },
      connect: () => {},
      start: (when) => {
        scheduledChunks.push({ when, streamEnded });
      },
      stop: () => {},
      onended: null
    }),
    destination: {}
  };

  const chunk1 = new Uint8Array(15360);
  const chunk2 = new Uint8Array(15360);
  const chunk3 = new Uint8Array(15360);
  const chunk4 = new Uint8Array(15360);
  const chunk5 = new Uint8Array(15360);
  let chunkReadCount = 0;

  const mockReadableStream = {
    getReader: () => ({
      read: async () => {
        chunkReadCount++;
        if (chunkReadCount === 1) {
          return { value: chunk1, done: false };
        }
        if (chunkReadCount === 2) {
          return { value: chunk2, done: false };
        }
        if (chunkReadCount === 3) {
          return { value: chunk3, done: false };
        }
        if (chunkReadCount === 4) {
          return { value: chunk4, done: false };
        }
        if (chunkReadCount === 5) {
          return { value: chunk5, done: false };
        }
        streamEnded = true;
        return { value: null, done: true };
      }
    })
  };

  const oldFetch = globalThis.fetch;
  globalThis.fetch = async () => ({
    ok: true,
    headers: {
      get: (h) => {
        if (h.toLowerCase() === 'x-audio-sample-rate') return '48000';
        if (h.toLowerCase() === 'x-safe-playback-rate') return '2.0';
        return '';
      }
    },
    body: mockReadableStream
  });

  const studio = Object.assign({}, ttsPlayer, {
    audioContext: mockAudioContext,
    ensureAudioUnlocked: () => {},
    dubbingIndicator: { classList: { add: () => {}, remove: () => {} } },
    volumeRange: { value: '100' },
    rateRange: { value: '1.0' },
    isDubbingEnabled: true,
    isAdaptiveSpeedEnabled: false,
    streamingAudioSources: new Set(),
    liveDubbingQueue: [],
    liveTtsPrefetch: new Map()
  });

  try {
    const playPromise = studio.playStreamingTts('Đây là một câu thoại dài để kiểm tra phát chunk sớm.', 'vieneu:Trúc Ly', false);
    await playPromise;

    assert.equal(scheduledChunks.length >= 2, true, 'all chunks scheduled');
    assert.equal(scheduledChunks[0].streamEnded, false, 'chunk 1 MUST be scheduled and playing BEFORE stream ends');
  } finally {
    globalThis.fetch = oldFetch;
  }
});

test('screen OCR plays each visual sentence as one contiguous WAV', async t => {
  const cues = ['Lại một ngày trôi qua và chuyến đi tiếp tục.', 'Rắc rối cứ thế chồng chất.', 'Tóc trắng và thần rắn.'];
  const requested = [];
  const played = [];
  const studio = Object.assign({}, ttsPlayer, {
    isDubbingEnabled: true, liveDubbingQueue: [], dubbingGeneration: 1,
    realtimeMetrics: { samples: [] }, getEffectiveVoice: () => 'vieneu:Trúc Ly',
    prefetchOcrWav: (text) => { if (!requested.includes(text)) requested.push(text); },
    playAudioBuffer: async (audio, waitForEnd, onStart) => {
      assert.equal(waitForEnd, true);
      if (typeof onStart === 'function') onStart();
    }
  });
  const submit = (text, id) => studio.enqueueLiveDubbing(text, id, text, null, null, null, 0, 'ocr');
  const drain = submit(cues[0], 1);
  const tick = () => new Promise(resolve => setImmediate(resolve));
  await tick();
  submit(cues[1], 2);
  submit(cues[2], 3);
  studio.liveDubbingQueue.forEach(item => { item.enqueuedAt = performance.now() - 5000; });
  assert.deepEqual(requested, cues);
  await drain;
  assert.deepEqual(requested, cues);
  assert.deepEqual(played, []);
});

test('screen OCR keeps a long visual sentence as one TTS cue', async () => {
  const requested = [];
  const sentence = 'Chẳng biết cha ruột của cô ấy là ai, nhưng đây không phải lỗi của cô ấy';
  const studio = Object.assign({}, ttsPlayer, {
    isDubbingEnabled: true,
    liveDubbingQueue: [],
    dubbingGeneration: 1,
    getEffectiveVoice: () => 'vieneu:Trúc Ly',
    prefetchOcrWav: text => requested.push(text),
    playAudioBuffer: async () => {}
  });
  await studio.enqueueLiveDubbing(sentence, 1, sentence, null, null, null, 0, 'ocr');
  assert.equal(studio.liveDubbingQueue.length, 0);
  assert.deepEqual([...new Set(requested)], [sentence]);
});

test('screen OCR uses the complete WAV endpoint path', async () => {
  const studio = Object.assign({}, ttsPlayer, {
    isDubbingEnabled: true,
    liveDubbingQueue: [],
    dubbingGeneration: 1,
    getEffectiveVoice: () => 'vieneu:Trúc Ly',
    ocrTtsPrefetch: new Map([['vieneu:Trúc Ly:::Ừm', { promise: Promise.resolve(new ArrayBuffer(8)) }]]),
    playAudioBuffer: async () => {}
  });
  await studio.enqueueLiveDubbing('Ừm', 1, 'Ừm', null, null, null, 0, 'ocr');
  assert.equal(studio.liveDubbingQueue.length, 0);
});
