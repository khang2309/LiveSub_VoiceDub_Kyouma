import React, { useEffect, useRef, useState } from 'react';
import HeaderBar from './components/HeaderBar.jsx';
import SourceTabs from './components/SourceTabs.jsx';
import QuickControlBar from './components/QuickControlBar.jsx';
import SystemCapturePanel from './components/SystemCapturePanel.jsx';
import YouTubePanel from './components/YouTubePanel.jsx';
import CinemaPanel from './components/CinemaPanel.jsx';
import HistoryPanel from './components/HistoryPanel.jsx';
import LegacyHiddenBridge from './components/LegacyHiddenBridge.jsx';
import OcrRegionSelector from './components/OcrRegionSelector.jsx';
import LiveDubStudio from './engines/LiveDubStudio.js';

function getInitialSettings() {
  const defaults = {
    activeSource: 'system',
    sourceLang: 'auto',
    sourceLangLabel: 'Ngôn Ngữ Gốc:',
    voice: 'vieneu:Trúc Ly',
    subMode: 'vi_only',
    transparency: 'transparent',
    rate: 1.0,
    adaptiveSpeed: true,
    volume: 100,
    systemMode: 'ocr',
    ocrZone: 'bottom',
    ytMode: 'has_captions'
  };
  if (typeof window === 'undefined' || !window.localStorage) return defaults;
  try {
    const savedAdaptive = localStorage.getItem('livesub_adaptive_speed');
    const savedVoice = localStorage.getItem('livesub_voice');
    const savedLang = localStorage.getItem('livesub_sourcelang');
    const savedSubMode = localStorage.getItem('livesub_sub_mode');
    const savedTransparency = localStorage.getItem('livesub_sub_transparency');
    const savedZone = localStorage.getItem('livesub_ocr_zone');
    const savedRate = localStorage.getItem('livesub_playback_rate');
    const savedVol = localStorage.getItem('livesub_volume');
    const savedSystemMode = localStorage.getItem('livesub_system_mode') || localStorage.getItem('livesub_system_capture_mode');
    const savedYtMode = localStorage.getItem('livesub_yt_mode') || localStorage.getItem('livesub_caption_mode');
    const savedSource = localStorage.getItem('livesub_active_source');

    const normalizedSys = savedSystemMode === 'audio_only' ? 'whisper' : (savedSystemMode === 'hard_sub' ? 'ocr' : savedSystemMode);
    const normalizedYt = savedYtMode === 'auto' ? 'has_captions' : savedYtMode;
    let savedCustomRegion = null;
    try {
      savedCustomRegion = JSON.parse(localStorage.getItem('livesub_ocr_custom_region') || 'null');
    } catch (_) {}

    return {
      activeSource: (savedSource && ['system', 'weburl', 'mic'].includes(savedSource)) ? savedSource : defaults.activeSource,
      sourceLang: savedLang || defaults.sourceLang,
      sourceLangLabel: savedLang && savedLang.startsWith('vi') ? 'Phát Hiện Vietsub:' : 'Ngôn Ngữ Gốc:',
      voice: savedVoice || defaults.voice,
      subMode: (savedSubMode && ['bilingual', 'vi_only', 'source_only', 'en_only', 'none'].includes(savedSubMode)) ? savedSubMode : defaults.subMode,
      transparency: (savedTransparency && ['transparent', 'glass', 'dark'].includes(savedTransparency)) ? savedTransparency : defaults.transparency,
      rate: savedRate ? (parseFloat(savedRate) || defaults.rate) : defaults.rate,
      adaptiveSpeed: savedAdaptive !== null ? (savedAdaptive !== 'false') : defaults.adaptiveSpeed,
      volume: savedVol !== null ? (parseInt(savedVol, 10) || defaults.volume) : defaults.volume,
      systemMode: (normalizedSys && ['ocr', 'whisper', 'auto'].includes(normalizedSys)) ? normalizedSys : defaults.systemMode,
      ocrZone: savedZone || defaults.ocrZone,
      customOcrRegion: savedCustomRegion,
      ytMode: (normalizedYt && ['has_captions', 'hard_sub', 'audio_only'].includes(normalizedYt)) ? normalizedYt : defaults.ytMode
    };
  } catch (_) {
    return defaults;
  }
}

export default function App() {
  const studioRef = useRef(null);
  const [ui, setUi] = useState(getInitialSettings);
  const [ocrEditor, setOcrEditor] = useState(() => {
    let savedRegion = null;
    try {
      savedRegion = JSON.parse(localStorage.getItem('livesub_ocr_custom_region') || 'null');
    } catch (_) {}
    return { open: false, preview: '', region: savedRegion || { x: 0.05, y: 0.62, width: 0.9, height: 0.34 } };
  });

  // Query guaranteed persistent on-disk settings from backend on startup
  useEffect(() => {
    fetch('/api/settings', { cache: 'no-store' })
      .then((res) => (res.ok ? res.json() : null))
      .then((settings) => {
        if (settings && settings.ocr_custom_region && typeof settings.ocr_custom_region === 'object') {
          setOcrEditor((prev) => ({ ...prev, region: settings.ocr_custom_region }));
          setUi((prev) => ({ ...prev, customOcrRegion: settings.ocr_custom_region }));
          try {
            localStorage.setItem('livesub_ocr_custom_region', JSON.stringify(settings.ocr_custom_region));
          } catch (_) {}
        }
      })
      .catch(() => {});
  }, []);

  useEffect(() => {
    const studio = new LiveDubStudio({
      onUIStateChange: (nextState) => {
        setUi((prev) => ({ ...prev, ...nextState }));
        if (nextState.customOcrRegion) {
          setOcrEditor((prev) => ({ ...prev, region: nextState.customOcrRegion }));
        }
        const activeStream = studioRef.current?.getOcrMediaStream?.() || studioRef.current?.mediaStream || null;
        setOcrEditor((prev) => (prev.open ? { ...prev, stream: activeStream } : prev));
      }
    });
    studioRef.current = studio;
    window.app = studio;
    return () => {
      studio.destroy();
      if (studioRef.current === studio) {
        studioRef.current = null;
      }
      if (window.app === studio) {
        window.app = null;
      }
    };
  }, []);

  const studio = () => studioRef.current;
  const openOcrEditor = async () => {
    const app = studio();
    if (!app) return;
    const stream = app.getOcrMediaStream?.() || app.mediaStream || null;
    let preview = '';
    if (!stream) {
      preview = await app.captureOcrRegionPreview();
    }
    const activeRegion = app.customOcrRegion || ui.customOcrRegion || ocrEditor.region || (() => {
      try { return JSON.parse(localStorage.getItem('livesub_ocr_custom_region') || 'null'); } catch (_) { return null; }
    })() || { x: 0.05, y: 0.62, width: 0.9, height: 0.34 };

    setOcrEditor({
      open: true,
      preview: preview || '',
      stream,
      region: activeRegion
    });
  };

  const handleRequestLiveCapture = async () => {
    const app = studio();
    if (!app) return;
    try {
      if (ui.activeSource === 'weburl') {
        if (typeof app.startYouTubeLiveCapture === 'function') {
          await app.startYouTubeLiveCapture();
        } else {
          await app.toggleSystemAudio();
        }
      } else {
        await app.toggleSystemAudio();
      }
      const stream = app.getOcrMediaStream?.() || app.mediaStream || null;
      if (stream) {
        setOcrEditor((prev) => ({ ...prev, stream }));
      }
    } catch (err) {
      console.warn('Live capture start error:', err);
    }
  };

  return (
    <div className="app-container">
      <HeaderBar onTestSpeaker={() => studio()?.testSpeaker()} />

      <main className="main-content">
        <div className="unified-source-workspace">
          <SourceTabs
            activeSource={ui.activeSource}
            onSwitchSource={(src) => studio()?.switchSourceTab(src)}
          />

          <QuickControlBar
            sourceLangLabel={ui.sourceLangLabel}
            sourceLang={ui.sourceLang}
            onSourceLangChange={(val) => {
              setUi((prev) => ({ ...prev, sourceLang: val }));
              studio()?.handleSourceLangChange(val);
            }}
            voice={ui.voice}
            onVoiceChange={(val) => {
              setUi((prev) => ({ ...prev, voice: val }));
              setTimeout(() => studio()?.handleVoiceChange(), 0);
            }}
            subMode={ui.subMode}
            onSubModeChange={(mode) => {
              setUi((prev) => ({ ...prev, subMode: mode }));
              studio()?.setSubMode(mode);
            }}
            transparency={ui.transparency}
            onTransparencyChange={(mode) => {
              setUi((prev) => ({ ...prev, transparency: mode }));
              studio()?.setSubtitleTransparency(mode);
            }}
            rate={ui.rate}
            onRateChange={(val) => {
              setUi((prev) => ({ ...prev, rate: val }));
              studio()?.handleRateChange(val);
            }}
            adaptiveSpeed={ui.adaptiveSpeed}
            onAdaptiveSpeedChange={(checked) => {
              setUi((prev) => ({ ...prev, adaptiveSpeed: checked }));
              studio()?.handleAdaptiveSpeedChange(checked);
            }}
            volume={ui.volume}
            onVolumeChange={(val) => {
              setUi((prev) => ({ ...prev, volume: val }));
              studio()?.handleVolumeChange(val);
            }}
            onPanicKill={() => studio()?.toggleDubbingMute()}
            onPauseScan={() => studio()?.toggleScanningPause()}
          />
        </div>

        <div className="main-content-streamlined">
          <div className="video-workspace-column">
            <SystemCapturePanel
              visible={ui.activeSource === 'system'}
              systemMode={ui.systemMode}
              ocrZone={ui.ocrZone}
              onToggleSystemAudio={() => studio()?.toggleSystemAudio()}
              onSetSystemMode={(mode) => studio()?.setSystemMode(mode)}
              onOcrZoneChange={(val) => {
                setUi((prev) => ({ ...prev, ocrZone: val }));
                studio()?.handleOcrZoneChange(val, false);
              }}
              onEditOcrRegion={openOcrEditor}
            />

            <YouTubePanel
              visible={ui.activeSource === 'weburl'}
              ytMode={ui.ytMode}
              ocrZone={ui.ocrZone}
              onLoadWebVideo={() => studio()?.loadWebVideo()}
              onSetYtMode={(mode) => studio()?.setYouTubeMode(mode)}
              onYtOcrZoneChange={(val) => {
                setUi((prev) => ({ ...prev, ocrZone: val }));
                studio()?.handleOcrZoneChange(val, true);
              }}
              onEditOcrRegion={openOcrEditor}
              onStartYtLiveCapture={() => studio()?.startYouTubeLiveCapture()}
              onToggleFullscreen={() => studio()?.toggleWebVideoFullscreen()}
              onCloseVideo={() => studio()?.closeWebVideo()}
            />
          </div>

          <div className="subtitles-workspace-column">
            <CinemaPanel
              onOpenPiP={() => studio()?.openFloatingOverlay()}
              onFontMinus={() => studio()?.adjustFontSize(-2)}
              onFontPlus={() => studio()?.adjustFontSize(2)}
              onSendTestText={() => studio()?.handleTestText()}
              onTestVoiceSample={() => studio()?.auditionSelectedVoice()}
            />

            <HistoryPanel
              onExportSRT={() => studio()?.exportSRT()}
              onExportTXT={() => studio()?.exportTXT()}
              onClearHistory={() => studio()?.clearHistory()}
            />
          </div>
        </div>
      </main>

      <LegacyHiddenBridge />
      <OcrRegionSelector
        open={ocrEditor.open}
        preview={ocrEditor.preview}
        stream={ocrEditor.stream}
        onRequestLiveCapture={handleRequestLiveCapture}
        initialRegion={ocrEditor.region}
        onClose={() => setOcrEditor((prev) => ({ ...prev, open: false }))}
        onApply={(region) => {
          studio()?.setCustomOcrRegion(region);
          setUi((prev) => ({ ...prev, ocrZone: 'custom' }));
          setOcrEditor((prev) => ({ ...prev, open: false, region }));
        }}
      />
    </div>
  );
}
