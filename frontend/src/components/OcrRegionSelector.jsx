import React, { useEffect, useRef, useState, useCallback } from 'react';

const clamp = (value, min, max) => Math.max(min, Math.min(max, value));
const MIN_SIZE = 0.02; // minimum 2% width/height

const PRESETS = [
  { label: '📌 Đáy video (Mặc định)', region: { x: 0.05, y: 0.68, width: 0.90, height: 0.28 } },
  { label: '📌 1/3 Dưới', region: { x: 0.05, y: 0.60, width: 0.90, height: 0.36 } },
  { label: '📌 Đỉnh video', region: { x: 0.05, y: 0.04, width: 0.90, height: 0.26 } },
  { label: '📌 Toàn khung', region: { x: 0.00, y: 0.00, width: 1.00, height: 1.00 } }
];

export default function OcrRegionSelector({
  open,
  preview,
  stream,
  onRequestLiveCapture,
  initialRegion,
  onApply,
  onClose
}) {
  const surfaceRef = useRef(null);
  const stageRef = useRef(null);
  const videoRef = useRef(null);
  const activeDragRef = useRef(null);

  const [region, setRegion] = useState(initialRegion || { x: 0.05, y: 0.62, width: 0.90, height: 0.34 });
  const [mode, setMode] = useState('adjust'); // 'adjust' | 'snip'
  const [isDragging, setIsDragging] = useState(false);
  const [mousePos, setMousePos] = useState({ x: 0.5, y: 0.5, visible: false });
  const [aspectRatio, setAspectRatio] = useState(16 / 9);
  const [stageDim, setStageDim] = useState({ width: 0, height: 0 });
  const [hasStream, setHasStream] = useState(Boolean(stream));

  // Whenever opened, ALWAYS restore the previously saved region and start in adjust mode
  useEffect(() => {
    if (open) {
      const active = initialRegion || { x: 0.05, y: 0.62, width: 0.90, height: 0.34 };
      setRegion(active);
      setMode('adjust');
      setIsDragging(false);
      setMousePos({ x: 0.5, y: 0.5, visible: false });
      activeDragRef.current = null;
    }
  }, [open, initialRegion]);

  // Hook up active MediaStream to live video element
  useEffect(() => {
    if (!open) return;
    const activeStream = stream;
    setHasStream(Boolean(activeStream));
    if (videoRef.current) {
      if (activeStream) {
        videoRef.current.srcObject = activeStream;
        videoRef.current.play().catch((err) => {
          console.warn('Live video autoplay waiting for user interaction:', err);
        });
      } else {
        videoRef.current.srcObject = null;
      }
    }
  }, [open, stream]);

  // Listen to video metadata to dynamically adapt aspect ratio to the exact video dimensions
  useEffect(() => {
    const video = videoRef.current;
    if (!video) return undefined;
    const updateRatio = () => {
      const vw = video.videoWidth;
      const vh = video.videoHeight;
      if (vw > 0 && vh > 0) {
        setAspectRatio(vw / vh);
      }
    };
    video.addEventListener('loadedmetadata', updateRatio);
    video.addEventListener('resize', updateRatio);
    return () => {
      video.removeEventListener('loadedmetadata', updateRatio);
      video.removeEventListener('resize', updateRatio);
    };
  }, [open, stream]);

  // Compute stage dimensions to fit 100% inside surfaceRef while maintaining the exact video aspect ratio
  const updateStageDim = useCallback(() => {
    const surface = surfaceRef.current;
    if (!surface) return;
    const cw = surface.clientWidth - 24; // 12px padding
    const ch = surface.clientHeight - 24;
    if (cw <= 0 || ch <= 0) return;
    const r = (aspectRatio && aspectRatio > 0) ? aspectRatio : (16 / 9);
    let w, h;
    if (cw / ch > r) {
      h = Math.floor(ch);
      w = Math.floor(h * r);
    } else {
      w = Math.floor(cw);
      h = Math.floor(w / r);
    }
    setStageDim({ width: w, height: h });
  }, [aspectRatio]);

  useEffect(() => {
    if (!open) return undefined;
    updateStageDim();
    const surface = surfaceRef.current;
    if (!surface || typeof ResizeObserver === 'undefined') return undefined;
    const observer = new ResizeObserver(() => updateStageDim());
    observer.observe(surface);
    return () => observer.disconnect();
  }, [open, updateStageDim]);

  const pointFromEvent = useCallback((event) => {
    const target = stageRef.current || surfaceRef.current;
    const rect = target?.getBoundingClientRect();
    if (!rect || rect.width <= 0 || rect.height <= 0) return null;
    return {
      x: clamp((event.clientX - rect.left) / rect.width, 0, 1),
      y: clamp((event.clientY - rect.top) / rect.height, 0, 1)
    };
  }, []);

  // Keyboard navigation & Shortcuts
  useEffect(() => {
    if (!open) return undefined;
    const onKey = (event) => {
      if (event.key === 'Escape') {
        onClose();
        return;
      }
      if (event.key === 'Enter') {
        onApply(region);
        return;
      }

      const step = event.shiftKey ? 0.02 : 0.005;
      if (event.key === 'ArrowLeft') {
        event.preventDefault();
        setRegion((r) => ({ ...r, x: clamp(r.x - step, 0, 1 - r.width) }));
      } else if (event.key === 'ArrowRight') {
        event.preventDefault();
        setRegion((r) => ({ ...r, x: clamp(r.x + step, 0, 1 - r.width) }));
      } else if (event.key === 'ArrowUp') {
        event.preventDefault();
        setRegion((r) => ({ ...r, y: clamp(r.y - step, 0, 1 - r.height) }));
      } else if (event.key === 'ArrowDown') {
        event.preventDefault();
        setRegion((r) => ({ ...r, y: clamp(r.y + step, 0, 1 - r.height) }));
      } else if (event.key === '+' || event.key === '=') {
        event.preventDefault();
        setRegion((r) => ({
          ...r,
          width: clamp(r.width + step, MIN_SIZE, 1 - r.x),
          height: clamp(r.height + step, MIN_SIZE, 1 - r.y)
        }));
      } else if (event.key === '-' || event.key === '_') {
        event.preventDefault();
        setRegion((r) => ({
          ...r,
          width: clamp(r.width - step, MIN_SIZE, 1 - r.x),
          height: clamp(r.height - step, MIN_SIZE, 1 - r.y)
        }));
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [open, onApply, onClose, region]);

  // Pointer event handlers for Window drag tracking & Laser crosshair
  useEffect(() => {
    if (!open) return undefined;

    const handlePointerMove = (event) => {
      const point = pointFromEvent(event);
      if (point) {
        setMousePos({ x: point.x, y: point.y, visible: true });
      }

      const drag = activeDragRef.current;
      if (!drag || !point) return;

      if (drag.type === 'snip') {
        const start = drag.startPoint;
        const x = Math.min(start.x, point.x);
        const y = Math.min(start.y, point.y);
        const width = clamp(Math.abs(point.x - start.x), MIN_SIZE, 1 - x);
        const height = clamp(Math.abs(point.y - start.y), MIN_SIZE, 1 - y);
        setRegion({ x, y, width, height });
      } else if (drag.type === 'move') {
        const dx = point.x - drag.startPoint.x;
        const dy = point.y - drag.startPoint.y;
        const start = drag.startRegion;
        const newX = clamp(start.x + dx, 0, 1 - start.width);
        const newY = clamp(start.y + dy, 0, 1 - start.height);
        setRegion({ x: newX, y: newY, width: start.width, height: start.height });
      } else if (drag.type === 'handle') {
        const h = drag.handle;
        const start = drag.startRegion;
        let left = start.x;
        let right = start.x + start.width;
        let top = start.y;
        let bottom = start.y + start.height;

        if (h.includes('w')) {
          left = clamp(point.x, 0, right - MIN_SIZE);
        }
        if (h.includes('e')) {
          right = clamp(point.x, left + MIN_SIZE, 1);
        }
        if (h.includes('n')) {
          top = clamp(point.y, 0, bottom - MIN_SIZE);
        }
        if (h.includes('s')) {
          bottom = clamp(point.y, top + MIN_SIZE, 1);
        }

        setRegion({
          x: left,
          y: top,
          width: right - left,
          height: bottom - top
        });
      }
    };

    const handlePointerUp = () => {
      if (activeDragRef.current) {
        activeDragRef.current = null;
        setIsDragging(false);
        setMode('adjust');
      }
    };

    window.addEventListener('pointermove', handlePointerMove);
    window.addEventListener('pointerup', handlePointerUp);
    window.addEventListener('pointercancel', handlePointerUp);

    return () => {
      window.removeEventListener('pointermove', handlePointerMove);
      window.removeEventListener('pointerup', handlePointerUp);
      window.removeEventListener('pointercancel', handlePointerUp);
    };
  }, [open, pointFromEvent]);

  if (!open) return null;

  // Snip drag starting on stage (clicking outside selection box)
  const handleSurfacePointerDown = (event) => {
    const point = pointFromEvent(event);
    if (!point) return;
    activeDragRef.current = {
      type: 'snip',
      startPoint: point,
      startRegion: null
    };
    setIsDragging(true);
    setMode('snip');
    setRegion({ x: point.x, y: point.y, width: MIN_SIZE, height: MIN_SIZE });
  };

  // Drag on selection box body (move)
  const handleBoxPointerDown = (event) => {
    if (mode === 'snip') {
      handleSurfacePointerDown(event);
      return;
    }
    event.stopPropagation();
    const point = pointFromEvent(event);
    if (!point) return;
    activeDragRef.current = {
      type: 'move',
      startPoint: point,
      startRegion: { ...region }
    };
    setIsDragging(true);
  };

  // Drag on an L-bracket corner or edge handle
  const handleResizePointerDown = (handleKey, event) => {
    event.stopPropagation();
    const point = pointFromEvent(event);
    if (!point) return;
    activeDragRef.current = {
      type: 'handle',
      handle: handleKey,
      startPoint: point,
      startRegion: { ...region }
    };
    setIsDragging(true);
  };

  // Fine-tuning helpers
  const nudge = (dx, dy, dw = 0, dh = 0) => {
    setRegion((prev) => {
      let x = clamp(prev.x + dx, 0, 1 - prev.width);
      let y = clamp(prev.y + dy, 0, 1 - prev.height);
      let width = clamp(prev.width + dw, MIN_SIZE, 1 - x);
      let height = clamp(prev.height + dh, MIN_SIZE, 1 - y);
      return { x, y, width, height };
    });
  };

  return (
    <div className="ocr-region-modal" role="dialog" aria-modal="true" aria-label="Chọn & Cân Chỉnh Vùng Quét Phụ Đề OCR (Snipping Tool)">
      {/* Scoped CSS ensuring Snipping Tool & Live Video visuals render reliably */}
      <style>{`
        .ocr-region-modal {
          position: fixed !important;
          inset: 0 !important;
          z-index: 999999 !important;
          background: rgba(0, 0, 0, 0.85) !important;
          backdrop-filter: blur(10px) !important;
          display: flex !important;
          align-items: center !important;
          justify-content: center !important;
          padding: 16px !important;
          font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif !important;
        }
        .ocr-region-card {
          width: 95vw !important;
          max-width: 1220px !important;
          height: 90vh !important;
          background: #111318 !important;
          border: 1px solid rgba(255, 255, 255, 0.15) !important;
          border-radius: 12px !important;
          display: flex !important;
          flex-direction: column !important;
          overflow: hidden !important;
          box-shadow: 0 20px 50px rgba(0, 0, 0, 0.9) !important;
        }
        .ocr-region-heading {
          padding: 14px 20px !important;
          background: #161922 !important;
          border-bottom: 1px solid rgba(255, 255, 255, 0.1) !important;
          display: flex !important;
          align-items: center !important;
          justify-content: space-between !important;
        }
        .ocr-region-heading strong {
          display: block !important;
          font-size: 15px !important;
          color: #f8fafc !important;
        }
        .ocr-region-heading span {
          font-size: 12px !important;
          color: #94a3b8 !important;
        }
        .ocr-region-surface {
          position: relative !important;
          flex: 1 !important;
          min-height: 280px !important;
          background-color: #07090e !important;
          display: flex !important;
          align-items: center !important;
          justify-content: center !important;
          overflow: hidden !important;
          user-select: none !important;
          touch-action: none !important;
          padding: 12px !important;
        }
        .ocr-video-stage {
          position: relative !important;
          background-color: #030406 !important;
          overflow: hidden !important;
          box-shadow: 0 0 28px rgba(0, 0, 0, 0.95) !important;
          border-radius: 4px !important;
          cursor: crosshair !important;
        }
        .snip-live-video {
          position: absolute !important;
          inset: 0 !important;
          width: 100% !important;
          height: 100% !important;
          object-fit: fill !important;
          pointer-events: none !important;
          z-index: 10 !important;
        }
        .snip-live-video.is-hidden {
          display: none !important;
        }
        .snip-preview-image {
          position: absolute !important;
          inset: 0 !important;
          width: 100% !important;
          height: 100% !important;
          object-fit: fill !important;
          pointer-events: none !important;
          z-index: 10 !important;
        }
        .snip-live-badge {
          position: absolute !important;
          top: 12px !important;
          right: 12px !important;
          z-index: 40 !important;
          background: rgba(10, 14, 20, 0.85) !important;
          border: 1px solid rgba(239, 68, 68, 0.6) !important;
          border-radius: 20px !important;
          padding: 4px 10px !important;
          display: flex !important;
          align-items: center !important;
          gap: 6px !important;
          font-size: 11px !important;
          font-weight: 700 !important;
          color: #fca5a5 !important;
          letter-spacing: 0.5px !important;
          pointer-events: none !important;
          backdrop-filter: blur(4px) !important;
        }
        .snip-live-dot {
          width: 8px !important;
          height: 8px !important;
          border-radius: 50% !important;
          background: #ef4444 !important;
          box-shadow: 0 0 8px #ef4444 !important;
          animation: snip-pulse 1.5s infinite !important;
        }
        @keyframes snip-pulse {
          0%, 100% { opacity: 1; transform: scale(1); }
          50% { opacity: 0.4; transform: scale(0.85); }
        }
        .snip-no-stream-prompt {
          position: absolute !important;
          inset: 0 !important;
          z-index: 38 !important;
          display: flex !important;
          flex-direction: column !important;
          align-items: center !important;
          justify-content: center !important;
          padding: 24px !important;
          text-align: center !important;
          background: rgba(10, 14, 20, 0.90) !important;
          backdrop-filter: blur(8px) !important;
          color: #f1f5f9 !important;
          pointer-events: auto !important;
        }
        .snip-prompt-icon {
          font-size: 44px !important;
          margin-bottom: 8px !important;
        }
        .snip-prompt-title {
          font-size: 18px !important;
          font-weight: 700 !important;
          color: #ffffff !important;
          margin: 0 0 8px 0 !important;
        }
        .snip-prompt-desc {
          max-width: 540px !important;
          font-size: 13px !important;
          line-height: 1.5 !important;
          color: #94a3b8 !important;
          margin: 0 0 16px 0 !important;
        }
        .snip-btn-connect {
          background: linear-gradient(135deg, #3b82f6, #06b6d4) !important;
          color: #ffffff !important;
          border: none !important;
          border-radius: 8px !important;
          padding: 11px 22px !important;
          font-size: 14px !important;
          font-weight: 700 !important;
          cursor: pointer !important;
          box-shadow: 0 4px 14px rgba(59, 130, 246, 0.45) !important;
          transition: transform 0.15s ease, box-shadow 0.15s ease !important;
        }
        .snip-btn-connect:hover {
          transform: translateY(-1px) !important;
          box-shadow: 0 6px 20px rgba(59, 130, 246, 0.65) !important;
        }
        .snip-prompt-tip {
          max-width: 560px !important;
          margin-top: 16px !important;
          font-size: 12px !important;
          color: #cbd5e1 !important;
          background: rgba(30, 41, 59, 0.75) !important;
          border: 1px solid rgba(255, 255, 255, 0.1) !important;
          border-radius: 6px !important;
          padding: 8px 12px !important;
          text-align: left !important;
        }

        /* Windows 11 Snipping Tool Style Cutout Box */
        .ocr-region-selection.snipping-tool-box {
          position: absolute !important;
          box-sizing: border-box !important;
          border: 2px dashed rgba(255, 255, 255, 0.95) !important;
          background: transparent !important;
          box-shadow: 0 0 0 9999px rgba(0, 0, 0, 0.70) !important;
          cursor: move !important;
          z-index: 20 !important;
          touch-action: none !important;
        }
        .ocr-region-selection.snipping-tool-box:hover {
          border-color: #ffffff !important;
          box-shadow: 0 0 0 9999px rgba(0, 0, 0, 0.70), 0 0 12px rgba(255, 255, 255, 0.3) !important;
        }
        .ocr-region-selection.snipping-tool-box.is-dragging {
          border-color: #00e5ff !important;
          box-shadow: 0 0 0 9999px rgba(0, 0, 0, 0.75), 0 0 18px rgba(0, 229, 255, 0.5) !important;
          cursor: grabbing !important;
        }

        /* 4 Thick White L-Bracket Corners */
        .snip-bracket {
          position: absolute !important;
          width: 26px !important;
          height: 26px !important;
          box-sizing: border-box !important;
          z-index: 35 !important;
          filter: drop-shadow(0 0 4px rgba(0, 0, 0, 0.95)) !important;
          pointer-events: auto !important;
          transition: transform 0.12s ease !important;
        }
        .snip-bracket:hover {
          transform: scale(1.18) !important;
        }
        .snip-bracket-nw {
          top: -4px !important;
          left: -4px !important;
          border-top: 5px solid #ffffff !important;
          border-left: 5px solid #ffffff !important;
          border-top-left-radius: 4px !important;
          cursor: nwse-resize !important;
        }
        .snip-bracket-ne {
          top: -4px !important;
          right: -4px !important;
          border-top: 5px solid #ffffff !important;
          border-right: 5px solid #ffffff !important;
          border-top-right-radius: 4px !important;
          cursor: nesw-resize !important;
        }
        .snip-bracket-sw {
          bottom: -4px !important;
          left: -4px !important;
          border-bottom: 5px solid #ffffff !important;
          border-left: 5px solid #ffffff !important;
          border-bottom-left-radius: 4px !important;
          cursor: nesw-resize !important;
        }
        .snip-bracket-se {
          bottom: -4px !important;
          right: -4px !important;
          border-bottom: 5px solid #ffffff !important;
          border-right: 5px solid #ffffff !important;
          border-bottom-right-radius: 4px !important;
          cursor: nwse-resize !important;
        }

        /* 4 Edge Handles */
        .snip-edge-handle {
          position: absolute !important;
          background: #ffffff !important;
          box-sizing: border-box !important;
          z-index: 30 !important;
          box-shadow: 0 0 5px rgba(0, 0, 0, 0.85) !important;
          pointer-events: auto !important;
          transition: transform 0.12s ease, background 0.12s ease !important;
        }
        .snip-edge-handle:hover {
          background: #00e5ff !important;
          transform: scale(1.2) !important;
        }
        .snip-edge-handle.edge-n {
          top: -4px !important;
          left: calc(50% - 16px) !important;
          width: 32px !important;
          height: 6px !important;
          border-radius: 3px !important;
          cursor: ns-resize !important;
        }
        .snip-edge-handle.edge-s {
          bottom: -4px !important;
          left: calc(50% - 16px) !important;
          width: 32px !important;
          height: 6px !important;
          border-radius: 3px !important;
          cursor: ns-resize !important;
        }
        .snip-edge-handle.edge-w {
          left: -4px !important;
          top: calc(50% - 16px) !important;
          width: 6px !important;
          height: 32px !important;
          border-radius: 3px !important;
          cursor: ew-resize !important;
        }
        .snip-edge-handle.edge-e {
          right: -4px !important;
          top: calc(50% - 16px) !important;
          width: 6px !important;
          height: 32px !important;
          border-radius: 3px !important;
          cursor: ew-resize !important;
        }

        /* Real-time dimension badge */
        .ocr-region-badge {
          position: absolute !important;
          top: 8px !important;
          left: 8px !important;
          background: rgba(10, 14, 20, 0.88) !important;
          border: 1px solid rgba(255, 255, 255, 0.25) !important;
          border-radius: 4px !important;
          padding: 2px 7px !important;
          font-size: 11px !important;
          font-family: monospace !important;
          color: #e2e8f0 !important;
          pointer-events: none !important;
          display: flex !important;
          gap: 6px !important;
          z-index: 25 !important;
        }
        .badge-dim {
          color: #00e5ff !important;
          font-weight: bold !important;
        }
        .badge-coords {
          color: #94a3b8 !important;
        }

        /* Laser Crosshair Guide Lines */
        .snip-laser-guide-v {
          position: absolute !important;
          top: 0 !important;
          bottom: 0 !important;
          width: 1px !important;
          background: rgba(0, 229, 255, 0.45) !important;
          pointer-events: none !important;
          z-index: 15 !important;
        }
        .snip-laser-guide-h {
          position: absolute !important;
          left: 0 !important;
          right: 0 !important;
          height: 1px !important;
          background: rgba(0, 229, 255, 0.45) !important;
          pointer-events: none !important;
          z-index: 15 !important;
        }
        .snip-laser-coords {
          position: absolute !important;
          transform: translate(12px, 12px) !important;
          background: rgba(10, 14, 20, 0.85) !important;
          border: 1px solid rgba(0, 229, 255, 0.4) !important;
          border-radius: 4px !important;
          padding: 2px 6px !important;
          font-size: 10px !important;
          font-family: monospace !important;
          color: #00e5ff !important;
          pointer-events: none !important;
          z-index: 16 !important;
        }

        /* Fine-tuning bar & controls */
        .ocr-region-fine-tuning-bar {
          background: #141720 !important;
          border-top: 1px solid rgba(255, 255, 255, 0.08) !important;
          padding: 10px 16px !important;
          display: flex !important;
          flex-wrap: wrap !important;
          gap: 16px !important;
          align-items: center !important;
          justify-content: space-between !important;
        }
        .fine-tuning-section {
          display: flex !important;
          align-items: center !important;
          gap: 8px !important;
        }
        .fine-tuning-label {
          font-size: 12px !important;
          font-weight: 600 !important;
          color: #cbd5e1 !important;
        }
        .fine-tuning-group {
          display: flex !important;
          gap: 4px !important;
        }
        .btn-nudge, .btn-preset {
          background: #1e2430 !important;
          border: 1px solid rgba(255, 255, 255, 0.12) !important;
          color: #e2e8f0 !important;
          border-radius: 4px !important;
          padding: 4px 8px !important;
          font-size: 11px !important;
          cursor: pointer !important;
          transition: background 0.1s ease !important;
        }
        .btn-nudge:hover, .btn-preset:hover {
          background: #2b3345 !important;
          border-color: rgba(255, 255, 255, 0.25) !important;
        }
        .ocr-region-actions {
          background: #111318 !important;
          border-top: 1px solid rgba(255, 255, 255, 0.12) !important;
          padding: 12px 20px !important;
          display: flex !important;
          align-items: center !important;
          justify-content: space-between !important;
          gap: 12px !important;
        }
        .ocr-region-actions span {
          font-size: 11px !important;
          color: #94a3b8 !important;
          flex: 1 !important;
          text-align: center !important;
        }
      `}</style>

      <div className="ocr-region-card">
        {/* Header */}
        <div className="ocr-region-heading">
          <div>
            <strong>Vùng Quét Phụ Đề Tùy Chỉnh (Snipping Tool)</strong>
            <span>Kéo 4 thước góc vuông L hoặc các cạnh để căn chỉnh khung, hoặc nhấp và kéo ra ngoài để quét vùng mới.</span>
          </div>
          <div className="ocr-region-mode-toggles">
            <button type="button" className="btn btn-secondary" onClick={onClose} title="Đóng cửa sổ">
              ✕ Đóng
            </button>
          </div>
        </div>

        {/* Outer Surface Container */}
        <div
          ref={surfaceRef}
          className="ocr-region-surface"
          onPointerEnter={() => setMousePos((p) => ({ ...p, visible: true }))}
          onPointerLeave={() => setMousePos((p) => ({ ...p, visible: false }))}
        >
          {/* Video Stage matched dynamically to movie/video aspect ratio */}
          <div
            ref={stageRef}
            className={`ocr-video-stage mode-${mode} ${isDragging ? 'is-dragging-active' : ''}`}
            style={{
              width: stageDim.width > 0 ? `${stageDim.width}px` : '100%',
              height: stageDim.height > 0 ? `${stageDim.height}px` : '100%'
            }}
            onPointerDown={handleSurfacePointerDown}
          >
            {/* 1. Live Video Feed Element (Streams directly from screen/window capture) */}
            <video
              ref={videoRef}
              className={`snip-live-video ${hasStream ? 'is-active' : 'is-hidden'}`}
              autoPlay
              muted
              playsInline
            />

            {/* 2. Static preview image fallback (if stream not active but preview snapshot exists) */}
            {!hasStream && preview && (
              <img
                src={preview}
                className="snip-preview-image"
                alt="OCR Preview"
                onLoad={(e) => {
                  if (e.target.naturalWidth > 0 && e.target.naturalHeight > 0) {
                    setAspectRatio(e.target.naturalWidth / e.target.naturalHeight);
                  }
                }}
              />
            )}

            {/* 3. Live Stream Indicator Badge */}
            {hasStream && (
              <div className="snip-live-badge">
                <span className="snip-live-dot" />
                <span>TRỰC TIẾP (LIVE VIDEO)</span>
              </div>
            )}

            {/* 4. When no stream and no preview: 1-Click Connect Prompt */}
            {!hasStream && !preview && (
              <div className="snip-no-stream-prompt" onPointerDown={(e) => e.stopPropagation()}>
                <div className="snip-prompt-icon">🎬</div>
                <h3 className="snip-prompt-title">Chưa kết nối màn hình / cửa sổ video</h3>
                <p className="snip-prompt-desc">
                  Để căn chỉnh khung phụ đề trực tiếp trên phim hoặc anime đang phát, hãy bấm nút bên dưới để chọn cửa sổ hoặc màn hình phát video.
                </p>
                {onRequestLiveCapture && (
                  <button
                    type="button"
                    className="btn btn-hero-action snip-btn-connect"
                    onClick={onRequestLiveCapture}
                  >
                    🎥 Kết Nối Màn Hình / Cửa Sổ Video Ngay
                  </button>
                )}
                <div className="snip-prompt-tip">
                  💡 <em>Mẹo xem phim không bị che:</em> Khi bảng chia sẻ hiện ra, chọn tab <strong>&quot;Cửa sổ&quot; (Window)</strong> rồi chọn cửa sổ trình duyệt hoặc app phim (VLC, Chrome, Edge...) để có thể mở app khác đè lên mà không ảnh hưởng khả năng đọc chữ!
                </div>
              </div>
            )}

            {/* 5. Laser Crosshair Guide Lines */}
            {mousePos.visible && (
              <>
                <div className="snip-laser-guide-v" style={{ left: `${mousePos.x * 100}%` }} />
                <div className="snip-laser-guide-h" style={{ top: `${mousePos.y * 100}%` }} />
                <div
                  className="snip-laser-coords"
                  style={{
                    left: `${mousePos.x * 100}%`,
                    top: `${mousePos.y * 100}%`
                  }}
                >
                  {(mousePos.x * 100).toFixed(1)}%, {(mousePos.y * 100).toFixed(1)}%
                </div>
              </>
            )}

            {/* 6. Windows 11 Snipping Tool Style Cutout Box */}
            <div
              className={`ocr-region-selection snipping-tool-box ${isDragging ? 'is-dragging' : ''}`}
              style={{
                left: `${region.x * 100}%`,
                top: `${region.y * 100}%`,
                width: `${region.width * 100}%`,
                height: `${region.height * 100}%`
              }}
              onPointerDown={handleBoxPointerDown}
            >
              {/* Real-time dimension badge */}
              <div className="ocr-region-badge">
                <span className="badge-dim">{(region.width * 100).toFixed(1)}% × {(region.height * 100).toFixed(1)}%</span>
                <span className="badge-coords">(X: {(region.x * 100).toFixed(1)}%, Y: {(region.y * 100).toFixed(1)}%)</span>
              </div>

              {/* 4 Thick White L-Bracket Corners (Windows 11 Snipping Tool) */}
              <div
                className="snip-bracket snip-bracket-nw"
                onPointerDown={(e) => handleResizePointerDown('nw', e)}
                title="Kéo góc trên-trái"
              />
              <div
                className="snip-bracket snip-bracket-ne"
                onPointerDown={(e) => handleResizePointerDown('ne', e)}
                title="Kéo góc trên-phải"
              />
              <div
                className="snip-bracket snip-bracket-sw"
                onPointerDown={(e) => handleResizePointerDown('sw', e)}
                title="Kéo góc dưới-trái"
              />
              <div
                className="snip-bracket snip-bracket-se"
                onPointerDown={(e) => handleResizePointerDown('se', e)}
                title="Kéo góc dưới-phải"
              />

              {/* 4 Edge Handles */}
              <div
                className="snip-edge-handle edge-n"
                onPointerDown={(e) => handleResizePointerDown('n', e)}
                title="Kéo cạnh trên"
              />
              <div
                className="snip-edge-handle edge-s"
                onPointerDown={(e) => handleResizePointerDown('s', e)}
                title="Kéo cạnh dưới"
              />
              <div
                className="snip-edge-handle edge-w"
                onPointerDown={(e) => handleResizePointerDown('w', e)}
                title="Kéo cạnh trái"
              />
              <div
                className="snip-edge-handle edge-e"
                onPointerDown={(e) => handleResizePointerDown('e', e)}
                title="Kéo cạnh phải"
              />
            </div>
          </div>
        </div>

        {/* Fine-Tuning & Micro-Adjustment Bar */}
        <div className="ocr-region-fine-tuning-bar">
          <div className="fine-tuning-section">
            <span className="fine-tuning-label">🎯 Vị trí:</span>
            <div className="fine-tuning-group">
              <button type="button" className="btn-nudge" onClick={() => nudge(-0.01, 0)} title="Dịch sang trái 1%">◀ Trái</button>
              <button type="button" className="btn-nudge" onClick={() => nudge(0, -0.01)} title="Dịch lên trên 1%">▲ Lên</button>
              <button type="button" className="btn-nudge" onClick={() => nudge(0, 0.01)} title="Dịch xuống dưới 1%">▼ Xuống</button>
              <button type="button" className="btn-nudge" onClick={() => nudge(0.01, 0)} title="Dịch sang phải 1%">▶ Phải</button>
            </div>
          </div>

          <div className="fine-tuning-section">
            <span className="fine-tuning-label">📐 Kích thước:</span>
            <div className="fine-tuning-group">
              <button type="button" className="btn-nudge" onClick={() => nudge(0, 0, -0.02, 0)} title="Thu hẹp ngang">- Rộng</button>
              <button type="button" className="btn-nudge" onClick={() => nudge(0, 0, 0.02, 0)} title="Mở rộng ngang">+ Rộng</button>
              <button type="button" className="btn-nudge" onClick={() => nudge(0, 0, 0, -0.02)} title="Giảm chiều cao">- Cao</button>
              <button type="button" className="btn-nudge" onClick={() => nudge(0, 0, 0, 0.02)} title="Tăng chiều cao">+ Cao</button>
            </div>
          </div>

          <div className="fine-tuning-section">
            <span className="fine-tuning-label">⚡ Mẫu chuẩn:</span>
            <div className="fine-tuning-group presets-group">
              {PRESETS.map((preset) => (
                <button
                  key={preset.label}
                  type="button"
                  className="btn-preset"
                  onClick={() => {
                    setRegion(preset.region);
                    setMode('adjust');
                  }}
                >
                  {preset.label}
                </button>
              ))}
            </div>
          </div>
        </div>

        {/* Action Controls & Footer */}
        <div className="ocr-region-actions">
          <button
            type="button"
            className="btn btn-secondary"
            onClick={() => {
              setRegion(initialRegion || { x: 0.05, y: 0.62, width: 0.90, height: 0.34 });
              setMode('adjust');
            }}
            title="Khôi phục vùng ban đầu"
          >
            ↺ Đặt lại
          </button>
          <span>Mẹo: Kéo 4 thước góc vuông L để căn chỉnh. Dùng phím mũi tên ← ↑ → ↓ để nhích vi mô, Enter để áp dụng.</span>
          <button
            type="button"
            className="btn btn-primary"
            onClick={() => onApply(region)}
            title="Lưu vĩnh viễn và áp dụng vùng quét phụ đề này"
          >
            ✔ Áp dụng vùng quét
          </button>
        </div>
      </div>
    </div>
  );
}
