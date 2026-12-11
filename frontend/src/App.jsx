import React, { useEffect, useRef, useState } from 'react';
import HeaderBar from './components/HeaderBar.jsx';
import LogPanel from './components/LogPanel.jsx';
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
      ytMode: (normalizedYt && ['has_captions', 'hard_sub', 'audio_only'].includes(normalizedYt)) ? normalizedYt : defaults.ytMode
    };
  } catch (_) {
    return defaults;
  }
}

export default function App() {
  const studioRef = useRef(null);
  const [showLogs, setShowLogs] = useState(false);
  const [logs, setLogs] = useState([]);
  const [ui, setUi] = useState(getInitialSettings);
  const [ocrEditor, setOcrEditor] = useState(() => {
    let savedRegion = null;
    try {
      savedRegion = JSON.parse(localStorage.getItem('livesub_ocr_custom_region') || 'null');
    } catch (_) {}
    return { open: false, preview: '', region: savedRegion || { x: 0.05, y: 0.62, width: 0.9, height: 0.34 } };
  });

  useEffect(() => {
    const append = (level, args) => {
      const line = `[${new Date().toLocaleTimeString()}] [${level}] ${args.map((v) => {
        if (typeof v === 'string') return v;
        try { return JSON.stringify(v); } catch (_) { return String(v); }
      }).join(' ')}`;
      setLogs((prev) => [...prev.slice(-499), line]);
    };
    const original = {};
    ['log', 'info', 'warn', 'error'].forEach((level) => {
      original[level] = console[level];
      console[level] = (...args) => { original[level](...args); append(level, args); };
    });
    const onError = (event) => append('window.error', [event.message, event.filename, event.lineno]);
    const onReject = (event) => append('unhandledrejection', [event.reason]);
    window.addEventListener('error', onError);
    window.addEventListener('unhandledrejection', onReject);
    const studio = new LiveDubStudio({
      onUIStateChange: (nextState) => {
        setUi((prev) => ({ ...prev, ...nextState }));
      }
    });
    studioRef.current = studio;
    window.app = studio;
    return () => {
      ['log', 'info', 'warn', 'error'].forEach((level) => { console[level] = original[level]; });
      window.removeEventListener('error', onError);
      window.removeEventListener('unhandledrejection', onReject);
      studio.destroy();
      if (studioRef.current === studio) {
        studioRef.current = null;
      }
      if (window.app === studio) {
        window.app = null;
      }
    };
  }, []);
  useEffect(() => {
    if (!showLogs) return undefined;
    let stopped = false;
    const poll = async () => {
      try {
        const response = await fetch('/api/pipeline-status');
        const status = await response.json();
        if (!stopped) {
          const ocr = status.ocr || {};
          const tts = status.tts || {};
          setLogs((prev) => [...prev.slice(-499), `[${new Date().toLocaleTimeString()}] [backend] OCR=${ocr.status || 'unknown'} device=${ocr.device || 'unknown'} VI=${ocr.models?.vietnamese?.loaded} TTS=${tts.status || 'unknown'}`]);
        }
      } catch (error) { if (!stopped) setLogs((prev) => [...prev.slice(-499), `[${new Date().toLocaleTimeString()}] [backend.error] ${error}`]); }
    };
    poll();
    const timer = setInterval(poll, 3000);
    return () => { stopped = true; clearInterval(timer); };
  }, [showLogs]);
  const copyLogs = () => navigator.clipboard?.writeText(logs.join('\n'));
  const exportLogs = () => {
    const blob = new Blob([logs.join('\n')], { type: 'text/plain;charset=utf-8' });
    const a = document.createElement('a'); a.href = URL.createObjectURL(blob); a.download = 'livesub-debug.log'; a.click(); URL.revokeObjectURL(a.href);
  };

  const studio = () => studioRef.current;
  const openOcrEditor = async () => {
    const app = studio();
    if (!app) return;
    const preview = await app.captureOcrRegionPreview();
    if (!preview) {
      app.showToast('Hãy bắt đầu chia sẻ màn hình/video trước khi chỉnh vùng OCR.');
      return;
    }
    setOcrEditor({ open: true, preview, region: app.customOcrRegion || ocrEditor.region });
  };

  return (
    <div className="app-container">
      <HeaderBar onTestSpeaker={() => studio()?.testSpeaker()} onOpenLogs={() => setShowLogs(true)} />
      {showLogs && <LogPanel logs={logs} onClose={() => setShowLogs(false)} onClear={() => setLogs([])} onCopy={copyLogs} onExport={exportLogs} />}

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
