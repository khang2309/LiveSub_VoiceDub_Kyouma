import test from 'node:test';
import assert from 'node:assert/strict';

import ocrScanner from '../src/engines/ocr-scanner.js';

function createScanner(overrides = {}) {
  const events = [];
  const studio = Object.assign({
    isScanningPaused: false,
    isDubbingEnabled: true,
    liveDubbingQueue: [],
    recentOCRHistory: [],
    lastOCRText: '',
    lastCleanText: '',
    detectedOCRLanguage: 'vi',
    sanitizeDubbingText: (text) => text.replace(/^\s*\[[^\]]+\]\s*$/u, '').trim(),
    resolveOCRLanguage: () => 'vi',
    isGarbageOCR: () => false,
    isDuplicateOCR: () => false,
    ocrSimilarity: () => 0,
    addHistory: () => ({ id: 17 }),
    displaySubtitle: (original, translated) => events.push(['display', original, translated]),
    enqueueLiveDubbing: (...args) => events.push(['enqueue', ...args])
  }, ocrScanner, overrides);
  return { studio, events };
}

test('OCR publishes the subtitle before handing the same cue to TTS', () => {
  const { studio, events } = createScanner();

  studio.handleOCRSubtitle({
    original: 'Vâng, Tiêu viện trưởng',
    translated: 'Vâng, Tiêu viện trưởng',
    hadEmptyGap: true,
    timings: { ocr_ms: 72 }
  });

  assert.deepEqual(events.map(([name]) => name), ['display', 'enqueue']);
  assert.equal(events[0][2], 'Vâng, Tiêu viện trưởng');
  assert.equal(events[1][1], 'Vâng, Tiêu viện trưởng');
  assert.equal(events[1][8], 'ocr');
});

test('OCR displays non-speech cues but never sends them to TTS', () => {
  const { studio, events } = createScanner({ sanitizeDubbingText: () => '' });

  studio.handleOCRSubtitle({ original: '[Âm nhạc]', translated: '[Âm nhạc]' });

  assert.deepEqual(events.map(([name]) => name), ['display']);
});

test('YouTube OCR keeps LiveSub output outside the selected scan band', () => {
  const classes = new Set();
  const classList = {
    add: (...names) => names.forEach((name) => classes.add(name)),
    remove: (...names) => names.forEach((name) => classes.delete(name))
  };
  const { studio } = createScanner({
    activeSource: 'weburl',
    isOCRModeActive: true,
    _cropOcrToEmbeddedVideo: true,
    webVideoContainer: { querySelector: () => ({ classList }) }
  });

  studio.ocrScanZone = 'bottom';
  studio.updateOcrFeedbackGuard();
  assert.equal(classes.has('ocr-safe-top'), true);

  studio.ocrScanZone = 'top';
  studio.updateOcrFeedbackGuard();
  assert.equal(classes.has('ocr-safe-bottom'), true);
  assert.equal(classes.has('ocr-safe-top'), false);

  studio.ocrScanZone = 'full';
  studio.updateOcrFeedbackGuard();
  assert.equal(classes.has('ocr-feedback-hidden'), true);
});

test('screen OCR removes LiveSub translated text from a captured frame', () => {
  const { studio } = createScanner({
    isOCRModeActive: true,
    recentRenderedOcrTranslations: [{ text: 'Tôi đã hiểu rồi', time: performance.now() }]
  });

  const combined = studio.removeRenderedSubtitleEcho('I understand now Tôi đã hiểu rồi');
  assert.equal(combined.text, 'I understand now');
  assert.equal(combined.changed, true);

  const echoOnly = studio.removeRenderedSubtitleEcho('Tôi đã hiểu rồi');
  assert.equal(echoOnly.echoOnly, true);
  assert.equal(echoOnly.text, '');
});

test('a genuine repeated subtitle after an empty gap is not suppressed as feedback', () => {
  const { studio } = createScanner({
    isOCRModeActive: true,
    recentRenderedOcrTranslations: [{ text: 'Đừng đi', time: performance.now() }]
  });

  const result = studio.removeRenderedSubtitleEcho('Đừng đi', true);
  assert.equal(result.text, 'Đừng đi');
  assert.equal(result.changed, false);
});

test('very short real dialogue is never filtered before TTS', async () => {
  const { studio, events } = createScanner();
  await studio.handleOCRSubtitle({ original: 'cha', translated: 'cha', hadEmptyGap: true });
  await studio.handleOCRSubtitle({ original: 'ha ha ha', translated: 'ha ha ha', hadEmptyGap: true });
  await studio.handleOCRSubtitle({ original: 'Tịnh', translated: 'Tịnh', hadEmptyGap: true });
  await studio.handleOCRSubtitle({ original: 'ừm', translated: 'ừm', hadEmptyGap: true });
  assert.deepEqual(events.filter(([name]) => name === 'enqueue').map(event => event[1]), ['cha', 'ha ha ha', 'Tịnh', 'ừm']);
});

test('two visual rows from one unfinished sentence become one prosodic cue', async () => {
  const { studio, events } = createScanner();
  await studio.handleOCRSubtitle({
    original: 'Đây là nửa đầu của một câu\nvà đây là phần tiếp theo.',
    translated: 'Đây là nửa đầu của một câu\nvà đây là phần tiếp theo.',
    lines: ['Đây là nửa đầu của một câu', 'và đây là phần tiếp theo.'],
    translated_lines: ['Đây là nửa đầu của một câu', 'và đây là phần tiếp theo.'],
    hadEmptyGap: true
  });
  assert.deepEqual(events.filter(([name]) => name === 'enqueue').map(event => event[1]), ['Đây là nửa đầu của một câu và đây là phần tiếp theo.']);
});

test('two dash-prefixed speakers stay separate and are prefetched in order', async () => {
  const { studio, events } = createScanner();
  await studio.handleOCRSubtitle({
    original: '- Cha!\n- Con đây!',
    translated: '- Cha!\n- Con đây!',
    lines: ['- Cha!', '- Con đây!'],
    translated_lines: ['Cha!', 'Con đây!'],
    hadEmptyGap: true
  });
  assert.deepEqual(events.filter(([name]) => name === 'enqueue').map(event => event[1]), ['Cha!', 'Con đây!']);
});

test('two subtitle rows at different horizontal positions are treated as separate speakers', async () => {
  const { studio, events } = createScanner();
  await studio.handleOCRSubtitle({
    original: 'Anh nghe tôi nói\nTôi đang nghe',
    translated: 'Anh nghe tôi nói\nTôi đang nghe',
    lines: ['Anh nghe tôi nói', 'Tôi đang nghe'],
    translated_lines: ['Anh nghe tôi nói', 'Tôi đang nghe'],
    line_boxes: [{ center_x: 0.24 }, { center_x: 0.76 }],
    hadEmptyGap: true
  });
  assert.deepEqual(events.filter(([name]) => name === 'enqueue').map(event => event[1]), ['Anh nghe tôi nói', 'Tôi đang nghe']);
});

function createQueuedScanner(overrides = {}) {
  const { studio, events } = createScanner(overrides);
  studio.enqueueLiveDubbing = (text, historyId, sourceText, _captured, _finalized, _timings, _duration, source) => {
    studio.liveDubbingQueue.push({ text, fullText: text, sourceText, source, historyId });
  };
  return { studio, events };
}

test('similar dialogue, tone changes, and a returning speaker each keep their turn', async () => {
  const { studio } = createQueuedScanner();
  const lines = ['Tôi muốn đi', 'Tôi muốn ở lại đây', 'Thể', 'Thế', 'Thể'];
  for (const original of lines) await studio.handleOCRSubtitle({ original });
  assert.deepEqual(studio.liveDubbingQueue.map(item => item.text), lines);
});

test('repeat scans do not enqueue twice but a different source cue with the same translation does', async () => {
  const { studio } = createQueuedScanner({ resolveOCRLanguage: () => 'en', detectedOCRLanguage: 'en' });
  for (const original of ['I get it', 'I get it', 'Understood']) {
    await studio.handleOCRSubtitle({ original, translated: 'Tôi hiểu rồi' });
  }
  assert.deepEqual(studio.liveDubbingQueue.map(item => item.sourceText), ['I get it', 'Understood']);
});

test('only a growing word-prefix of the same pending OCR cue can replace its spoken text', async () => {
  const { studio } = createQueuedScanner();
  await studio.handleOCRSubtitle({ original: 'Anh ở đâu' });
  await studio.handleOCRSubtitle({ original: 'Anh ở đâu vậy' });
  assert.equal(studio.liveDubbingQueue.length, 1);
  assert.equal(studio.liveDubbingQueue[0].fullText, 'Anh ở đâu vậy');
  await studio.handleOCRSubtitle({ original: 'Anh ở đâu vậy bác', hadEmptyGap: true });
  studio.liveDubbingQueue.at(-1).source = 'whisper';
  await studio.handleOCRSubtitle({ original: 'Anh ở đâu vậy bác ơi' });
  assert.deepEqual(studio.liveDubbingQueue.map(item => item.text), ['Anh ở đâu vậy', 'Anh ở đâu vậy bác', 'Anh ở đâu vậy bác ơi']);
});

test('repeated two-speaker frames enqueue only newly visible dialogue', async () => {
  const { studio } = createQueuedScanner();
  for (const lines of [['- Cha!', '- Con đây!'], ['- Cha!', '- Con đây!'], ['- Cha!', '- Con về rồi!']]) {
    await studio.handleOCRSubtitle({ original: lines.join('\n'), lines });
  }
  assert.deepEqual(studio.liveDubbingQueue.map(item => item.text), ['Cha!', 'Con đây!', 'Con về rồi!']);
});

test('isolated shared browser tab retains dialogue resembling an earlier LiveSub overlay', () => {
  const { studio } = createScanner({
    activeSource: 'system',
    isOCRModeActive: true,
    ocrVideo: { srcObject: { getVideoTracks: () => [{ getSettings: () => ({ displaySurface: 'browser' }) }] } },
    recentRenderedOcrTranslations: [{ text: 'Cậu ở đâu', time: performance.now() }]
  });
  assert.deepEqual(studio.removeRenderedSubtitleEcho('Cậu ở đâu vậy'), {
    text: 'Cậu ở đâu vậy', changed: false, echoOnly: false
  });
});
