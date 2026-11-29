// LiveSub engine component: youtube-timeline-sync
export default {
  startXTSync() {
    if (this.ytSyncInterval) clearInterval(this.ytSyncInterval);
    this.ytSessionGeneration++;
    this.lastYtTime = null;
    this.lastYtTickWallClock = performance.now();

    this.ytSyncInterval = setInterval(() => {
      if (!this.ytPlayer || typeof this.ytPlayer.getCurrentTime !== 'function') return;

      const playerState = this.ytPlayer.getPlayerState ? this.ytPlayer.getPlayerState() : -1;
      const curTime = this.ytPlayer.getCurrentTime();
      if (!this.ytSegments || this.ytSegments.length === 0) return;

      const now = performance.now();
      if (this.lastYtTime !== null && this.lastYtTickWallClock) {
        const timeDelta = curTime - this.lastYtTime;
        const wallDelta = (now - this.lastYtTickWallClock) / 1000;
        // Detect genuine user scrubbing/seek (jump > 0.8s relative to elapsed real time)
        // Works even while buffering (state 3) so hold is engaged before video can drift!
        if (!this._ytSeekInProgress && Math.abs(timeDelta - wallDelta) > 0.8) {
          this.ytSessionGeneration++;
          this.currentYtSegmentIdx = -1;
          this.playbackGeneration++;
          this.stopDubbingAudio(false);
          this.lastYtTime = curTime;
          this.lastYtTickWallClock = now;
          this.prioritizeYouTubeSeek(curTime).catch((error) => {
            console.warn('YouTube seek prebuffer error:', error);
          });
          return;
        }
      }

      if (playerState !== 1) { // Regular playback sentence progression only when actively playing
        return;
      }

      this.lastYtTime = curTime;
      this.lastYtTickWallClock = now;

      // Don't interfere while seek prioritization is actively resolving the target segment
      if (this._ytSeekInProgress) {
        return;
      }

      // Anticipate 0.15s before speech starts for zero perceived latency
      const idx = this.findActiveYtSegment(curTime);

      if (idx !== -1 && idx !== this.currentYtSegmentIdx) {
        this.currentYtSegmentIdx = idx;
        const seg = this.ytSegments[idx];
        let subtitleRevealed = false;
        const revealSubtitle = () => {
          if (subtitleRevealed) return;
          subtitleRevealed = true;
          if (this.invideoWebSubVi) this.invideoWebSubVi.textContent = seg.translated;
          if (this.invideoWebSubSource) this.invideoWebSubSource.textContent = seg.original;
          this.displaySubtitle(seg.original, seg.translated);
        };
        this.addHistory(seg.original, seg.translated, 'cc');

        // 3. Dubbing Audio: Instant Start via Pre-cached AudioBuffer
        const isMusic = !this.sanitizeDubbingText(seg.translated || seg.original);

        if (this.isDubbingEnabled && !this.isScanningPaused && !isMusic) {
          try {
            this.duckYouTubeVolume(18);

            const timing = this.getYtSegmentTiming(idx, curTime);
            this.playSegmentAudio(idx, timing.slotDuration, revealSubtitle).catch(err => {
              console.warn('Dubbing play error for segment ' + idx, err);
            });
          } catch (err) {
            console.warn('Dubbing trigger error:', err);
          }
          if (!subtitleRevealed) revealSubtitle();
          this.prefetchUpcomingAudio(idx + 1);
        } else {
          revealSubtitle();
        }
      } else if (idx === -1) {
        // Keep subtitle readable for up to 1.4s after sentence ends
        const isNearAny = this.ytSegments.some(s => {
          const end = (s.end && s.end > s.start) ? s.end : (s.start + (s.duration > 0 ? s.duration : 3.0));
          return curTime >= (s.start - 0.2) && curTime <= (end + 1.4);
        });
        if (!isNearAny) {
          if (this.invideoWebSubVi) this.invideoWebSubVi.textContent = '';
          if (this.invideoWebSubSource) this.invideoWebSubSource.textContent = '';
        }
      }
    }, 60);
  },

  findActiveYtSegment(curTime) {
    let low = 0;
    let high = this.ytSegments.length - 1;
    let candidate = -1;
    while (low <= high) {
      const mid = (low + high) >> 1;
      const cueLead = Number.isFinite(this.ytCueLeadSeconds) ? this.ytCueLeadSeconds : 0.08;
      if (this.ytSegments[mid].start <= curTime + cueLead) {
        candidate = mid;
        low = mid + 1;
      } else {
        high = mid - 1;
      }
    }
    if (candidate >= 0) {
      const seg = this.ytSegments[candidate];
      const end = (seg.end && seg.end > seg.start) ? seg.end : (seg.start + (seg.duration > 0 ? seg.duration : 3.0));
      if (curTime <= end) return candidate;
    }
    return -1;
  },

  findYtSegmentAtOrAfter(curTime) {
    const active = this.findActiveYtSegment(curTime);
    if (active >= 0) return active;
    let low = 0;
    let high = this.ytSegments.length - 1;
    let candidate = -1;
    while (low <= high) {
      const mid = (low + high) >> 1;
      if (this.ytSegments[mid].start >= curTime) {
        candidate = mid;
        high = mid - 1;
      } else {
        low = mid + 1;
      }
    }
    return candidate;
  },

  async prioritizeYouTubeSeek(curTime) {
    if (!this.ytPlayer || this.currentYtMode !== 'has_captions' || !this.isDubbingEnabled) return;
    if (!this.ytSegments || this.ytSegments.length === 0) return;

    const targetIdx = this.findYtSegmentAtOrAfter(curTime);
    if (targetIdx < 0) return;

    const seekGeneration = (this._ytSeekGeneration || 0) + 1;
    this._ytSeekGeneration = seekGeneration;
    this._ytSeekInProgress = true;
    this.isHoldingYtForDubbing = true;

    // Brief pause to synchronize video with new voice generation (khựng lại 1 tý như lúc nạp link)
    let resumedPlayback = false;
    const resumeVideoIfPaused = () => {
      if (resumedPlayback) return;
      resumedPlayback = true;
      this.isHoldingYtForDubbing = false;
      if (typeof this.ytPlayer?.playVideo === 'function') {
        try { this.ytPlayer.playVideo(); } catch (_) {}
      }
    };

    if (typeof this.ytPlayer.pauseVideo === 'function') {
      try { this.ytPlayer.pauseVideo(); } catch (_) {}
    }

    // 1. Immediately abort old background prefetch & cancel pending backend TTS jobs
    if (typeof this.cancelBackendTtsWork === 'function') {
      this.cancelBackendTtsWork();
    }
    this._isYtPrefetchWorkerRunning = false;
    this._ytPrefetchGeneration = (this._ytPrefetchGeneration || 0) + 1;
    if (this.ytPrefetchAbortController) {
      try { this.ytPrefetchAbortController.abort(); } catch (_) {}
    }
    this.ytPrefetchAbortController = new AbortController();
    if (this.isFetchingPreCache?.clear) this.isFetchingPreCache.clear();

    // Invalidate stale dubbing audio immediately so no audio from the pre-seek spot bleeds through
    if (typeof this.stopDubbingAudio === 'function') {
      this.stopDubbingAudio(false, false);
    }
    this.playbackGeneration = (this.playbackGeneration || 0) + 1;
    this.dubbingGeneration = (this.dubbingGeneration || 0) + 1;

    this._ytPrefetchTargetIdx = targetIdx;
    this._ytSequentialPrefetchCursor = targetIdx;

    this.setSourceIntelligenceState(
      'loading',
      'Đang đồng bộ giọng vừa tua...',
      'Video tạm dừng một chút để tạo giọng đọc khớp timeline.'
    );

    try {
      // 2. Fast translation check: translate targetIdx and next 2 segments in parallel if needed
      const untranslated = [];
      const windowEnd = Math.min(this.ytSegments.length, targetIdx + 3);
      for (let i = targetIdx; i < windowEnd; i++) {
        const s = this.ytSegments[i];
        if (s && !s.translated && s.original) {
          untranslated.push(s);
        }
      }

      if (untranslated.length > 0) {
        await Promise.all(untranslated.map(async (seg) => {
          try {
            const response = await fetch('/api/translate', {
              method: 'POST',
              headers: { 'Content-Type': 'application/json' },
              body: JSON.stringify({
                text: seg.original,
                from_lang: this.ytCaptionLanguage || 'auto',
                to_lang: 'vi'
              }),
              signal: this.ytPrefetchAbortController?.signal
            });
            if (response.ok) {
              const data = await response.json();
              if (data?.translated) seg.translated = data.translated;
            }
          } catch (_) {}
        }));
      }

      if (seekGeneration !== this._ytSeekGeneration || !this.ytPlayer) return;

      const latestTime = this.ytPlayer.getCurrentTime?.() ?? curTime;
      // If user scrubbed again while translating, re-seek to latest position
      if (Math.abs(latestTime - curTime) > 1.2) {
        this._ytSeekInProgress = false;
        await this.prioritizeYouTubeSeek(latestTime);
        return;
      }

      // 3. Instant Audio Trigger: If playhead is currently inside a segment, play it IMMEDIATELY!
      const activeIdx = this.findActiveYtSegment(latestTime);
      const playIdx = (activeIdx >= 0) ? activeIdx : ((targetIdx >= 0 && Math.abs(this.ytSegments[targetIdx].start - latestTime) <= 0.3) ? targetIdx : -1);

      if (playIdx >= 0 && this.ytSegments[playIdx]) {
        this.currentYtSegmentIdx = playIdx;
        const playSeg = this.ytSegments[playIdx];
        let subtitleRevealed = false;
        const revealSubtitle = () => {
          if (subtitleRevealed) return;
          subtitleRevealed = true;
          if (this.invideoWebSubVi) this.invideoWebSubVi.textContent = playSeg.translated || playSeg.original;
          if (this.invideoWebSubSource) this.invideoWebSubSource.textContent = playSeg.original;
          if (typeof this.displaySubtitle === 'function') {
            this.displaySubtitle(playSeg.original, playSeg.translated || playSeg.original);
          }
        };
        revealSubtitle();
        if (typeof this.addHistory === 'function') {
          this.addHistory(playSeg.original, playSeg.translated || playSeg.original, 'cc');
        }

        const isMusic = (typeof this.sanitizeDubbingText === 'function')
          ? !this.sanitizeDubbingText(playSeg.translated || playSeg.original)
          : false;
        if (!isMusic && this.isDubbingEnabled && !this.isScanningPaused) {
          const timing = this.getYtSegmentTiming(playIdx, latestTime);
          if (typeof this.playSegmentAudio === 'function') {
            // Await voice synthesis or safety timeout so video resumes IN EXACT SYNC with speech!
            await new Promise((resolve) => {
              let resolved = false;
              const finish = () => {
                if (resolved) return;
                resolved = true;
                resumeVideoIfPaused();
                resolve();
              };
              const holdTimeout = setTimeout(finish, 1500);
              try {
                const playPromise = this.playSegmentAudio(playIdx, timing.slotDuration, () => {
                  clearTimeout(holdTimeout);
                  revealSubtitle();
                  finish();
                });
                if (playPromise && typeof playPromise.then === 'function') {
                  playPromise
                    .then(() => {
                      clearTimeout(holdTimeout);
                      finish();
                    })
                    .catch((err) => {
                      clearTimeout(holdTimeout);
                      console.warn('Seek immediate playback error for seg ' + playIdx, err);
                      finish();
                    });
                }
              } catch (err) {
                clearTimeout(holdTimeout);
                finish();
              }
            });
          } else {
            resumeVideoIfPaused();
          }
        } else {
          resumeVideoIfPaused();
        }
      } else {
        this.currentYtSegmentIdx = -1;
        resumeVideoIfPaused();
      }

      this.lastYtTime = latestTime;
      this.lastYtTickWallClock = performance.now();

      // 4. Prebuffer initial tracks for test contract and fast lookahead
      if (typeof this.prebufferYouTubeInitialTracks === 'function') {
        try {
          await this.prebufferYouTubeInitialTracks(targetIdx, 2, this.youtubeLoadGeneration, 150);
        } catch (_) {}
      }

      // 5. In background, start prefetching upcoming segments so future segments hit RAM cache
      if (typeof this.prefetchUpcomingAudio === 'function') {
        this.prefetchUpcomingAudio(targetIdx + 2);
      }

      // Trigger background translation sync starting at targetIdx + 1
      if (this.webUrlInput && this.webUrlInput.value && typeof this.syncRemainingYouTubeSubtitles === 'function') {
        const match = this.webUrlInput.value.match(/(?:youtu\.be\/|youtube\.com\/(?:embed\/|v\/|watch\?v=|watch\?.+&v=))([\w-]{11})/);
        if (match && match[1]) {
          this.syncRemainingYouTubeSubtitles(this.webUrlInput.value, match[1], this.youtubeLoadGeneration, targetIdx + 1);
        }
      }

      this.setSourceIntelligenceState('success', 'CC đã đồng bộ', 'Đã ưu tiên giọng tại vị trí vừa tua.');
    } finally {
      this.isHoldingYtForDubbing = false;
      resumeVideoIfPaused();
      if (seekGeneration === this._ytSeekGeneration) {
        this._ytSeekInProgress = false;
      }
    }
  },

  getYtSegmentTiming(segIdx, curTime) {
    const seg = this.ytSegments[segIdx];
    if (!seg) return { start: 0, deadline: 0, slotDuration: 0, remaining: 0 };
    const nextSeg = this.ytSegments[segIdx + 1];
    const naturalEnd = Math.max(seg.start + 0.05, seg.end);
    const deadline = nextSeg
      ? Math.max(seg.start + 0.05, Math.min(naturalEnd, nextSeg.start))
      : naturalEnd;
    return {
      start: seg.start,
      deadline,
      slotDuration: Math.max(0.05, deadline - seg.start),
      remaining: Math.max(0, deadline - curTime)
    };
  },

  holdYouTubeForDubbing() {
    // Pure voice rate acceleration - never pause video playback
    return;
  },

  releaseYouTubeDubbingHold() {
    if (this.ytOverrunHoldTimer) {
      clearTimeout(this.ytOverrunHoldTimer);
      this.ytOverrunHoldTimer = null;
    }
    this.isHoldingYtForDubbing = false;
    this.ytShouldResumeAfterHold = false;
    this.isHoldingLocalForDubbing = false;
  },

  scheduleYouTubeOverrunHold(playDuration, slotDuration) {
    // Pure voice rate acceleration - never pause video playback
    return;
  },

  isPlaybackCurrent(token) {
    if (!token || this.isDubbingEnabled === false) return false;
    if (token.session !== this.ytSessionGeneration) return false;
    if (token.playback !== this.playbackGeneration) return false;
    if (typeof token.segment === 'number') {
      if (this.currentYtSegmentIdx === -1) return true;
      return Math.abs(token.segment - this.currentYtSegmentIdx) <= 1;
    }
    return true;
  },
}
