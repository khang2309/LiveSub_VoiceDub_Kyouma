import test from 'node:test';
import assert from 'node:assert/strict';
import subtitleOverlay from '../src/engines/subtitle-overlay.js';

test('Subtitle Resolver: en_only and source_only modes strictly hide Vietnamese and show source as primary', () => {
  const engine = {
    ...subtitleOverlay,
    currentSubMode: 'en_only',
    currentTransparency: 'transparent',
    fontSizePx: 30
  };

  const resEn = engine.resolveSubtitleContent('Look out Luffy!', 'Coi chừng Luffy!', 'en_only');
  assert.equal(resEn.showSource, true, 'English source line should be shown');
  assert.equal(resEn.showVi, false, 'Vietnamese line should NEVER be shown in en_only mode');
  assert.equal(resEn.sourceText, 'Look out Luffy!');
  assert.equal(resEn.viText, '');
  assert.equal(resEn.isSinglePrimary, true, 'Should be flagged as single primary for large font styling');

  const resSrc = engine.resolveSubtitleContent('Kamehameha!', 'Sóng xung kích!', 'source_only');
  assert.equal(resSrc.showSource, true);
  assert.equal(resSrc.showVi, false);
  assert.equal(resSrc.sourceText, 'Kamehameha!');
  assert.equal(resSrc.isSinglePrimary, true);
});

test('Subtitle Resolver: bilingual mode shows both lines even with substring or overlapping words', () => {
  const engine = {
    ...subtitleOverlay,
    currentSubMode: 'bilingual'
  };

  // 'Luffy' and common tokens frequently overlapped in old word containment checks
  const res = engine.resolveSubtitleContent('Luffy is here', 'Luffy đã đến rồi', 'bilingual');
  assert.equal(res.showSource, true, 'Original line must be shown in bilingual');
  assert.equal(res.showVi, true, 'Vietnamese line must be shown in bilingual');
  assert.equal(res.sourceText, 'Luffy is here');
  assert.equal(res.viText, 'Luffy đã đến rồi');
  assert.equal(res.isSinglePrimary, false);
});

test('Subtitle Resolver: vi_only hides source and renders Vietnamese as primary', () => {
  const engine = {
    ...subtitleOverlay,
    currentSubMode: 'vi_only'
  };

  const res = engine.resolveSubtitleContent('Hello world', 'Xin chào thế giới', 'vi_only');
  assert.equal(res.showSource, false, 'Source line must be hidden in vi_only');
  assert.equal(res.showVi, true, 'Vietnamese line must be shown in vi_only');
  assert.equal(res.viText, 'Xin chào thế giới');
  assert.equal(res.isSinglePrimary, true);
});

test('Transparency and Font Size synchronization', () => {
  const messages = [];
  const engine = {
    ...subtitleOverlay,
    currentTransparency: 'transparent',
    fontSizePx: 30,
    broadcastOverlay: (payload) => {
      messages.push(payload);
    },
    showToast: () => {}
  };

  engine.adjustFontSize(2);
  assert.equal(engine.fontSizePx, 32);
  assert.ok(messages.some(m => m.type === 'SET_FONT_SIZE' && m.fontSize === 32));

  engine.adjustFontSize(-4);
  assert.equal(engine.fontSizePx, 28);
  assert.ok(messages.some(m => m.type === 'SET_FONT_SIZE' && m.fontSize === 28));
});
