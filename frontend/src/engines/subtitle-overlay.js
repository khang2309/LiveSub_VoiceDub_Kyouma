// LiveSub Component: subtitle-overlay
export default {
  initOverlayChannel() {
    try {
      if (typeof BroadcastChannel !== 'undefined' && !this.overlayChannel) {
        this.overlayChannel = new BroadcastChannel('livesub_overlay_channel');
        this.overlayChannel.onmessage = (event) => {
          const data = event.data;
          if (!data) return;
          if (data.type === 'KEY_COMMAND') {
            const key = (data.key || '').toLowerCase();
            this.handleKeyCommand(key);
          } else if (data.type === 'REQUEST_SYNC') {
            this.broadcastOverlayState();
          } else if (data.type === 'SET_TRANSPARENCY' && data.mode) {
            this.setSubtitleTransparency(data.mode);
          } else if (data.type === 'SET_SUB_MODE' && data.subMode) {
            this.setSubMode(data.subMode);
          } else if (data.type === 'SET_FONT_SIZE' && data.fontSize) {
            this.fontSizePx = Math.max(18, Math.min(54, Number(data.fontSize) || 30));
            document.documentElement.style.setProperty('--sub-font-size', `${this.fontSizePx}px`);
          }
        };
      }
      if (typeof window !== 'undefined' && !this._overlayStorageBound) {
        this._overlayStorageBound = true;
        window.addEventListener('storage', (event) => {
          if (event.key === 'livesub_key_command' && event.newValue) {
            try {
              const cmd = JSON.parse(event.newValue);
              if (cmd && cmd.key) {
                this.handleKeyCommand(cmd.key.toLowerCase());
              }
            } catch (_) {}
          } else if (event.key === 'livesub_sub_transparency' && event.newValue) {
            if (event.newValue !== this.currentTransparency) {
              this.setSubtitleTransparency(event.newValue);
            }
          }
        });
      }
    } catch (e) {
      console.warn('initOverlayChannel error:', e);
    }
  },

  startControlPolling() {
    if (this._controlPollingActive) return;
    this._controlPollingActive = true;
    const poll = async () => {
      try {
        const res = await fetch('/api/control/poll');
        if (res.ok) {
          const data = await res.json();
          if (data && data.key) {
            this.handleKeyCommand(data.key.toLowerCase());
          }
        }
      } catch (_) {}
      setTimeout(poll, 120);
    };
    poll();
  },

  handleKeyCommand(key) {
    const now = Date.now();
    if (this._lastKeyCmd === key && (now - (this._lastKeyCmdTime || 0)) < 250) {
      return; // Khử lặp khi nhận đồng thời từ BroadcastChannel, storage event và polling
    }
    this._lastKeyCmd = key;
    this._lastKeyCmdTime = now;

    if (key === 'p') {
      this.toggleScanningPause();
    } else if (key === 'm') {
      this.toggleDubbingMute();
    } else if (key === 't') {
      const modes = ['transparent', 'glass', 'dark'];
      const nextIdx = (modes.indexOf(this.currentTransparency) + 1) % modes.length;
      this.setSubtitleTransparency(modes[nextIdx]);
    } else if (key === '+' || key === '=') {
      this.adjustFontSize(1);
    } else if (key === '-') {
      this.adjustFontSize(-1);
    }
  },

  broadcastOverlayState() {
    try {
      if (!this.overlayChannel && typeof BroadcastChannel !== 'undefined') {
        this.overlayChannel = new BroadcastChannel('livesub_overlay_channel');
      }
      if (this.overlayChannel) {
        this.overlayChannel.postMessage({
          type: 'SYNC_STATE',
          isDubbingEnabled: this.isDubbingEnabled,
          isScanningPaused: this.isScanningPaused,
          currentSubMode: this.currentSubMode,
          currentTransparency: this.currentTransparency,
          fontSize: this.fontSizePx || 30
        });
      }
    } catch (_) {}
  },

  resolveSubtitleContent(sourceText, viText, subMode) {
    const rawSrc = String(sourceText || '').trim();
    const rawVi = String(viText || '').trim();
    const mode = subMode || this.currentSubMode || 'vi_only';

    if (mode === 'none' || (!rawSrc && !rawVi)) {
      return { showSource: false, showVi: false, sourceText: '', viText: '', isSinglePrimary: false };
    }

    if (mode === 'vi_only') {
      return {
        showSource: false,
        showVi: Boolean(rawVi || rawSrc),
        sourceText: '',
        viText: rawVi || rawSrc,
        isSinglePrimary: true
      };
    }

    if (mode === 'source_only' || mode === 'en_only') {
      const text = rawSrc || rawVi;
      return {
        showSource: Boolean(text),
        showVi: false,
        sourceText: text,
        viText: '',
        isSinglePrimary: true
      };
    }

    if (mode === 'bilingual') {
      if (rawSrc && rawVi) {
        const isIdentical = rawSrc.toLowerCase() === rawVi.toLowerCase();
        if (isIdentical) {
          return {
            showSource: false,
            showVi: true,
            sourceText: '',
            viText: rawVi,
            isSinglePrimary: true
          };
        }
        return {
          showSource: true,
          showVi: true,
          sourceText: rawSrc,
          viText: rawVi,
          isSinglePrimary: false
        };
      }
      return {
        showSource: false,
        showVi: true,
        sourceText: '',
        viText: rawVi || rawSrc,
        isSinglePrimary: true
      };
    }

    return { showSource: false, showVi: Boolean(rawVi), sourceText: '', viText: rawVi, isSinglePrimary: true };
  },

  displaySubtitle(sourceText, viText) {
    this._lastRawSourceText = sourceText || '';
    this._lastRawViText = viText || '';

    if (this.isOCRModeActive && viText && String(viText).trim()) {
      const now = performance.now();
      if (!this.recentRenderedOcrTranslations) this.recentRenderedOcrTranslations = [];
      this.recentRenderedOcrTranslations = this.recentRenderedOcrTranslations
        .filter((item) => now - item.time < 1800);
      const text = String(viText).replace(/\s+/g, ' ').trim();
      if (!this.recentRenderedOcrTranslations.some((item) => item.text === text)) {
        this.recentRenderedOcrTranslations.push({ text, time: now });
      }
    }

    const resolved = this.resolveSubtitleContent(sourceText, viText, this.currentSubMode);

    // 1. Cinema View (CinemaPanel)
    if (this.subSourceDisplay) {
      this.subSourceDisplay.textContent = resolved.sourceText;
      this.subSourceDisplay.style.display = resolved.showSource ? 'block' : 'none';
      this.subSourceDisplay.classList.toggle('primary-sub-line', resolved.isSinglePrimary && resolved.showSource);
      this.subSourceDisplay.toggleAttribute('data-empty', !resolved.showSource);
    }
    if (this.subViDisplay) {
      this.subViDisplay.textContent = resolved.viText;
      this.subViDisplay.style.display = resolved.showVi ? 'block' : 'none';
      this.subViDisplay.toggleAttribute('data-empty', !resolved.showVi);
    }

    // 2. In-Video Embedded Subtitle (Hard Sub mode)
    if (this.invideoSubSource) {
      this.invideoSubSource.textContent = resolved.sourceText;
      this.invideoSubSource.style.display = resolved.showSource ? 'block' : 'none';
      this.invideoSubSource.classList.toggle('primary-sub-line', resolved.isSinglePrimary && resolved.showSource);
      this.invideoSubSource.toggleAttribute('data-empty', !resolved.showSource);
    }
    if (this.invideoSubVi) {
      this.invideoSubVi.textContent = resolved.viText;
      this.invideoSubVi.style.display = resolved.showVi ? 'inline-block' : 'none';
      this.invideoSubVi.toggleAttribute('data-empty', !resolved.showVi);
    }

    // 3. Web Video / YouTube In-Video Subtitle
    if (this.invideoWebSubSource) {
      this.invideoWebSubSource.textContent = resolved.sourceText;
      this.invideoWebSubSource.style.display = resolved.showSource ? 'block' : 'none';
      this.invideoWebSubSource.classList.toggle('primary-sub-line', resolved.isSinglePrimary && resolved.showSource);
      this.invideoWebSubSource.toggleAttribute('data-empty', !resolved.showSource);
    }
    if (this.invideoWebSubVi) {
      this.invideoWebSubVi.textContent = resolved.viText;
      this.invideoWebSubVi.style.display = resolved.showVi ? 'inline-block' : 'none';
      this.invideoWebSubVi.toggleAttribute('data-empty', !resolved.showVi);
    }

    const invideoOverlays = document.querySelectorAll('.invideo-subtitle-overlay');
    invideoOverlays.forEach(overlay => {
      overlay.style.display = (resolved.showSource || resolved.showVi) ? 'block' : 'none';
    });

    // 4. Document Picture-in-Picture window (if active)
    if (this.pipWindow && !this.pipWindow.closed) {
      try {
        const srcEl = this.pipWindow.document.getElementById('pipSource');
        const viEl = this.pipWindow.document.getElementById('pipVi');
        if (srcEl) {
          srcEl.textContent = resolved.sourceText;
          srcEl.style.display = resolved.showSource ? 'block' : 'none';
          srcEl.style.fontSize = resolved.isSinglePrimary ? `${this.fontSizePx || 30}px` : `${Math.round((this.fontSizePx || 30) * 0.65)}px`;
        }
        if (viEl) {
          viEl.textContent = resolved.viText;
          viEl.style.display = resolved.showVi ? 'block' : 'none';
          viEl.style.fontSize = `${this.fontSizePx || 30}px`;
        }
      } catch (_) {}
    }

    // 5. Native Video PiP canvas
    if (this.isNativePipActive) {
      this.renderPipCanvas(resolved.sourceText, resolved.viText, resolved.isSinglePrimary);
    }

    // 6. In-App Floating Bar fallback
    if (typeof document !== 'undefined') {
      const floatingSrc = document.getElementById('inAppPipSource');
      const floatingVi = document.getElementById('inAppPipVi');
      if (floatingSrc) {
        floatingSrc.textContent = resolved.sourceText;
        floatingSrc.style.display = resolved.showSource ? 'block' : 'none';
      }
      if (floatingVi) {
        floatingVi.textContent = resolved.viText;
        floatingVi.style.display = resolved.showVi ? 'block' : 'none';
      }
    }

    // 7. Broadcast to Detached Floating Window (public/overlay.html)
    const payload = {
      type: 'UPDATE_SUBTITLE',
      sourceText: resolved.sourceText,
      viText: resolved.viText,
      showSource: resolved.showSource,
      showVi: resolved.showVi,
      isSinglePrimary: resolved.isSinglePrimary,
      subMode: this.currentSubMode,
      transparency: this.currentTransparency,
      fontSize: this.fontSizePx || 30
    };

    this.broadcastOverlay(payload);
  },

  broadcastOverlay(payload) {
    if (this.floatingWindow && !this.floatingWindow.closed) {
      this.floatingWindow.postMessage(payload, '*');
    }
    try {
      if (!this.overlayChannel) {
        this.overlayChannel = new BroadcastChannel('livesub_overlay_channel');
      }
      this.overlayChannel.postMessage(payload);
    } catch (e) {}
  },

  applyTransparencyUI() {
    const box = this.cinemaBox || document.getElementById('subtitleViewport');
    if (box) {
      box.classList.remove('transparent-mode', 'glass-mode', 'subtitle-bg-transparent', 'subtitle-bg-glass', 'subtitle-bg-dark');
      box.classList.add(`subtitle-bg-${this.currentTransparency}`);
      if (this.currentTransparency === 'transparent') {
        box.classList.add('transparent-mode');
      } else if (this.currentTransparency === 'glass') {
        box.classList.add('glass-mode');
      }
    }
    if (this.btnToggleBoxTransparent) {
      this.btnToggleBoxTransparent.textContent = (this.currentTransparency === 'transparent') ? 'Tắt Trong Suốt' : 'Bật Trong Suốt';
    }

    document.querySelectorAll('.invideo-subtitle-overlay').forEach((overlay) => {
      overlay.classList.remove('subtitle-bg-transparent', 'subtitle-bg-glass', 'subtitle-bg-dark');
      overlay.classList.add(`subtitle-bg-${this.currentTransparency}`);
    });

    const transPayload = {
      type: 'SET_TRANSPARENCY',
      mode: this.currentTransparency
    };

    if (this.floatingWindow && !this.floatingWindow.closed) {
      this.floatingWindow.postMessage(transPayload, '*');
    }

    try {
      if (!this.overlayChannel) {
        this.overlayChannel = new BroadcastChannel('livesub_overlay_channel');
      }
      this.overlayChannel.postMessage(transPayload);
    } catch (e) {}
  },

  setSubtitleTransparency(mode) {
    if (!['transparent', 'glass', 'dark'].includes(mode)) return;
    this.currentTransparency = mode;
    try { localStorage.setItem('livesub_sub_transparency', mode); } catch (_) {}
    fetch('/api/settings', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ transparency: mode })
    }).catch(() => {});
    const targetRadio = document.querySelector(`input[name="subTransparency"][value="${mode}"]`);
    if (targetRadio) targetRadio.checked = true;
    this.applyTransparencyUI();
    this.updateAppliedSettings();
    this.broadcastOverlayState();
    this.notifyUIState?.();
    this.showToast(`Phông nền phụ đề: ${mode === 'transparent' ? 'Trong suốt' : (mode === 'glass' ? 'Kính mờ' : 'Tối màu')}`);
  },

  updateSubModeUI() {
    const srcText = this._lastRawSourceText || this.subSourceDisplay?.textContent || '';
    const viText = this._lastRawViText || this.subViDisplay?.textContent || '';
    if (srcText || viText) {
      this.displaySubtitle(srcText, viText);
    } else {
      const resolved = this.resolveSubtitleContent('', '', this.currentSubMode);
      if (this.subSourceDisplay) this.subSourceDisplay.style.display = 'none';
      if (this.subViDisplay) this.subViDisplay.style.display = 'none';
      if (this.invideoSubSource) this.invideoSubSource.style.display = 'none';
      if (this.invideoSubVi) this.invideoSubVi.style.display = 'none';
      if (this.invideoWebSubSource) this.invideoWebSubSource.style.display = 'none';
      if (this.invideoWebSubVi) this.invideoWebSubVi.style.display = 'none';
      this.broadcastOverlay({
        type: 'UPDATE_SUBTITLE',
        sourceText: '',
        viText: '',
        showSource: false,
        showVi: false,
        isSinglePrimary: false,
        subMode: this.currentSubMode,
        transparency: this.currentTransparency,
        fontSize: this.fontSizePx || 30
      });
    }
    this.broadcastOverlayState();
  },

  adjustFontSize(delta) {
    this.fontSizePx = Math.max(18, Math.min(54, (this.fontSizePx || 30) + delta));
    if (typeof document !== 'undefined') {
      document.documentElement.style.setProperty('--sub-font-size', `${this.fontSizePx}px`);
    }
    this.broadcastOverlay({
      type: 'SET_FONT_SIZE',
      fontSize: this.fontSizePx
    });
    this.showToast?.(`Cỡ chữ phụ đề: ${this.fontSizePx}px`);
  },

  setStatus(type, text) {
    this.statusBadge.className = 'status-badge ' + type;
    this.statusText.textContent = text;
  },

  showToast(msg) {
    if (!this.toastEl) return;
    this.toastEl.textContent = msg;
    this.toastEl.classList.add('show');
    clearTimeout(this.toastTimer);
    this.toastTimer = setTimeout(() => {
      this.toastEl.classList.remove('show');
    }, 2400);
  },

  async startNativeVideoPip() {
    if (!this.pipCanvas) {
      this.pipCanvas = document.createElement('canvas');
      this.pipCanvas.width = 960;
      this.pipCanvas.height = 140;
    }
    if (!this.pipVideo) {
      this.pipVideo = document.createElement('video');
      this.pipVideo.muted = true;
      this.pipVideo.playsInline = true;
      this.pipVideo.autoplay = true;
      this.pipVideo.style.position = 'fixed';
      this.pipVideo.style.opacity = '0';
      this.pipVideo.style.pointerEvents = 'none';
      this.pipVideo.style.zIndex = '-9999';
      document.body.appendChild(this.pipVideo);
      this.pipVideo.addEventListener('leavepictureinpicture', () => {
        this.isNativePipActive = false;
      });
    }

    const currentSource = this.subSourceDisplay ? this.subSourceDisplay.textContent : '';
    const currentVi = this.subViDisplay ? this.subViDisplay.textContent || '' : '';
    const resolved = this.resolveSubtitleContent(currentSource, currentVi, this.currentSubMode);
    this.renderPipCanvas(resolved.sourceText, resolved.viText, resolved.isSinglePrimary);

    if (typeof this.pipCanvas.captureStream === 'function') {
      this.pipVideo.srcObject = this.pipCanvas.captureStream(20);
      await this.pipVideo.play().catch(() => {});
      if (typeof this.pipVideo.requestPictureInPicture === 'function') {
        await this.pipVideo.requestPictureInPicture();
        this.isNativePipActive = true;
        return true;
      }
    }
    throw new Error('Canvas Video PictureInPicture not supported');
  },

  renderPipCanvas(sourceText, viText, isSinglePrimary = false) {
    if (!this.pipCanvas) return;
    const ctx = this.pipCanvas.getContext('2d');
    if (!ctx) return;
    const w = this.pipCanvas.width;
    const h = this.pipCanvas.height;

    ctx.fillStyle = '#0b0d13';
    ctx.fillRect(0, 0, w, h);

    ctx.fillStyle = '#e89486';
    ctx.fillRect(0, 0, w, 3);

    const baseSize = this.fontSizePx || 30;

    if (isSinglePrimary) {
      const text = sourceText || viText;
      if (text) {
        ctx.font = `800 ${baseSize + 2}px "Roboto Condensed", "Instrument Sans", sans-serif`;
        ctx.fillStyle = '#FFE600';
        ctx.textAlign = 'center';
        ctx.shadowColor = 'rgba(0, 0, 0, 0.95)';
        ctx.shadowBlur = 8;
        ctx.fillText(text, w / 2, 80, w - 40);
        ctx.shadowBlur = 0;
      }
      return;
    }

    if (sourceText) {
      ctx.font = `600 ${Math.round(baseSize * 0.65)}px "Instrument Sans", sans-serif`;
      ctx.fillStyle = 'rgba(255, 255, 255, 0.85)';
      ctx.textAlign = 'center';
      ctx.fillText(sourceText, w / 2, 38, w - 40);
    }

    if (viText) {
      ctx.font = `800 ${baseSize}px "Roboto Condensed", "Instrument Sans", sans-serif`;
      ctx.fillStyle = '#FFE600';
      ctx.textAlign = 'center';
      ctx.shadowColor = 'rgba(0, 0, 0, 0.95)';
      ctx.shadowBlur = 8;
      ctx.fillText(viText, w / 2, sourceText ? 96 : 78, w - 40);
      ctx.shadowBlur = 0;
    }
  },

  // Opens ultra-slim Picture-in-Picture window or Always-on-Top overlay

  async openFloatingOverlay() {
    this.ensureAudioUnlocked();
    const currentSource = this.subSourceDisplay ? this.subSourceDisplay.textContent : '';
    const currentVi = this.subViDisplay ? this.subViDisplay.textContent || '' : '';

    // 1. If currently active in Picture-in-Picture, exit
    if (typeof document !== 'undefined' && document.pictureInPictureElement) {
      try {
        await document.exitPictureInPicture();
        this.isNativePipActive = false;
        this.showToast('📌 Đã tắt Phụ Đề PiP');
        return;
      } catch (_) {}
    }
    if (this.pipWindow && !this.pipWindow.closed) {
      this.pipWindow.close();
      this.pipWindow = null;
      this.showToast('📌 Đã tắt Phụ Đề PiP');
      return;
    }

    // 2. Try Document Picture-in-Picture (Chrome 116+ standalone browser)
    if (typeof window !== 'undefined' && 'documentPictureInPicture' in window && typeof window.documentPictureInPicture.requestWindow === 'function') {
      try {
        const pip = await window.documentPictureInPicture.requestWindow({
          width: 820,
          height: 100
        });
        this.pipWindow = pip;

        if (typeof document !== 'undefined') {
          document.querySelectorAll('link[rel="stylesheet"], style').forEach(node => {
            try { pip.document.head.appendChild(node.cloneNode(true)); } catch (_) {}
          });
        }

        const currentSource = this.subSourceDisplay ? this.subSourceDisplay.textContent : '';
        const currentVi = this.subViDisplay ? this.subViDisplay.textContent || '' : '';
        const resolved = this.resolveSubtitleContent(currentSource, currentVi, this.currentSubMode);
        const baseSize = this.fontSizePx || 30;

        pip.document.body.innerHTML = `
          <div id="pipContainer" style="width:100%;height:100%;display:flex;flex-direction:column;justify-content:center;align-items:center;padding:4px 14px;background:rgba(10,12,18,0.92);box-sizing:border-box;user-select:none;font-family:var(--font-subtitle,sans-serif);text-align:center;overflow:hidden;border-radius:10px;">
            <div id="pipSource" style="font-size:${resolved.isSinglePrimary ? baseSize : 14}px;color:${resolved.isSinglePrimary ? '#FFE600' : 'rgba(255,255,255,0.85)'};font-weight:${resolved.isSinglePrimary ? 800 : 600};white-space:normal;word-break:break-word;max-width:98%;margin-bottom:2px;display:${resolved.showSource ? 'block' : 'none'};text-shadow:0 2px 6px rgba(0,0,0,0.95);">${this.escapeHtml(resolved.sourceText)}</div>
            <div id="pipVi" style="font-size:${baseSize}px;color:#FFE600;font-weight:800;white-space:normal;word-break:break-word;overflow-wrap:break-word;line-height:1.25;max-width:98%;display:${resolved.showVi ? 'block' : 'none'};text-shadow:0 2px 6px rgba(0,0,0,0.95);">${this.escapeHtml(resolved.viText)}</div>
          </div>
        `;

        pip.addEventListener('pagehide', () => {
          this.pipWindow = null;
        });

        this.showToast('📌 Đã bật Phụ Đề Ghim Nổi (Always-on-Top trên video toàn màn hình)!');
        return;
      } catch (err) {
        console.warn('Document PiP request error, falling back to Native Desktop PiP:', err);
      }
    }

    // 3. Desktop Native OS PiP Window via Backend Signal (Detached Always-on-Top Window)
    try {
      const res = await fetch('/api/overlay/toggle', { method: 'POST' });
      if (res && res.ok) {
        this.broadcastOverlay({
          type: 'UPDATE_SUBTITLE',
          sourceText: currentSource,
          viText: currentVi,
          subMode: this.currentSubMode
        });
        this.showToast('📌 Đã bật/tắt Cửa Sổ Phụ Đề Nổi (OS Always-on-Top)!');
        return;
      }
    } catch (_) {}

    // 3. Try Native Video Picture-in-Picture (OS Always-on-Top, 100% works in WebView2 & modern browsers)
    try {
      await this.startNativeVideoPip();
      this.showToast('📌 Đã bật Phụ Đề Nổi Always-on-Top (PiP)!');
      return;
    } catch (err) {
      console.warn('Native Video PiP error, falling back to in-app overlay:', err);
    }

    // 4. In-App Floating Overlay bar (Safe fallback, NO browser alert!)
    let overlayBar = document.getElementById('inAppFloatingBar');
    if (!overlayBar) {
      overlayBar = document.createElement('div');
      overlayBar.id = 'inAppFloatingBar';
      overlayBar.className = 'in-app-floating-bar';
      overlayBar.innerHTML = `
        <div class="in-app-pip-content">
          <div id="inAppPipSource" class="in-app-pip-source"></div>
          <div id="inAppPipVi" class="in-app-pip-vi"></div>
        </div>
        <button type="button" class="btn-close-inapp-pip" id="btnCloseInAppPip">✕</button>
      `;
      document.body.appendChild(overlayBar);
      const closeBtn = document.getElementById('btnCloseInAppPip');
      if (closeBtn) {
        closeBtn.addEventListener('click', () => {
          overlayBar.classList.remove('active');
        });
      }
    }

    const isActive = overlayBar.classList.toggle('active');
    if (isActive) {
      const currentSource = this.subSourceDisplay ? this.subSourceDisplay.textContent : '';
      const currentVi = this.subViDisplay ? this.subViDisplay.textContent || '' : '';
      const s = document.getElementById('inAppPipSource');
      const v = document.getElementById('inAppPipVi');
      if (s) s.textContent = currentSource;
      if (v) v.textContent = currentVi;
      this.showToast('📌 Đã ghim thanh Phụ Đề Nổi!');
    } else {
      this.showToast('📌 Đã đóng thanh Phụ Đề Nổi');
    }
  }

  }
