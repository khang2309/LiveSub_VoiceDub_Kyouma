import React, { useEffect, useRef, useState, useCallback } from 'react';

const clamp = (value, min, max) => Math.max(min, Math.min(max, value));
const MIN_SIZE = 0.02; // minimum 2% width/height

const PRESETS = [
  { label: '📌 Đáy video (Mặc định)', region: { x: 0.05, y: 0.68, width: 0.90, height: 0.28 } },
  { label: '📌 1/3 Dưới', region: { x: 0.05, y: 0.60, width: 0.90, height: 0.36 } },
  { label: '📌 Đỉnh video', region: { x: 0.05, y: 0.04, width: 0.90, height: 0.26 } },
  { label: '📌 Toàn khung', region: { x: 0.00, y: 0.00, width: 1.00, height: 1.00 } }
];

export default function OcrRegionSelector({ open, preview, initialRegion, onApply, onClose }) {
  const surfaceRef = useRef(null);
  const activeDragRef = useRef(null);
  const [region, setRegion] = useState(initialRegion || { x: 0.05, y: 0.62, width: 0.90, height: 0.34 });
  const [mode, setMode] = useState('adjust'); // 'adjust' (show previously adjusted box with brackets) | 'snip' (drag new box)
  const [isDragging, setIsDragging] = useState(false);
  const [mousePos, setMousePos] = useState({ x: 0.5, y: 0.5, visible: false });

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

  const pointFromEvent = useCallback((event) => {
    const rect = surfaceRef.current?.getBoundingClientRect();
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

  // Snip drag starting on surface (clicking outside selection box)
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
      // In explicit snip mode, dragging anywhere draws a new box
      handleSurfacePointerDown(event);
      return;
    }
    // In adjust mode, dragging box body moves it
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

  // Determine whether floating toolbar should flip to the top (if box is close to bottom edge)
  const isNearBottom = region.y + region.height > 0.82;

  return (
    <div className="ocr-region-modal" role="dialog" aria-modal="true" aria-label="Chọn & Cân Chỉnh Vùng Quét Phụ Đề OCR (Snipping Tool)">
      {/* Embedded scoped styles to guarantee Snipping Tool visuals are 100% immune to WebView2 file caching */}
      <style>{`
        .ocr-region-modal {
          position: fixed !important;
          inset: 0 !important;
          z-index: 999999 !important;
          background: rgba(0, 0, 0, 0.82) !important;
          backdrop-filter: blur(8px) !important;
          display: flex !important;
          align-items: center !important;
          justify-content: center !important;
          padding: 16px !important;
          font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif !important;
        }
        .ocr-region-card {
          width: 95vw !important;
          max-width: 1200px !important;
          height: 90vh !important;
          background: #111318 !important;
          border: 1px solid rgba(255, 255, 255, 0.15) !important;
          border-radius: 12px !important;
          display: flex !important;
          flex-direction: column !important;
          overflow: hidden !important;
          box-shadow: 0 16px 48px rgba(0, 0, 0, 0.8) !important;
        }
        .ocr-region-surface {
          position: relative !important;
          flex: 1 !important;
          min-height: 280px !important;
          background-color: #050608 !important;
          background-size: contain !important;
          background-repeat: no-repeat !important;
          background-position: center !important;
          overflow: hidden !important;
          user-select: none !important;
          touch-action: none !important;
          cursor: crosshair !important;
        }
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

        /* 4 Thick White L-Bracket Corners (Windows 11 Snipping Tool) */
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

        /* Floating Pill Toolbar (Windows 11 Snipping Tool Style) */
        .snip-floating-toolbar {
          position: absolute !important;
          left: 50% !important;
          transform: translateX(-50%) !important;
          display: flex !important;
          align-items: center !important;
          gap: 6px !important;
          background: rgba(30, 30, 32, 0.96) !important;
          backdrop-filter: blur(16px) !important;
          border: 1px solid rgba(255, 255, 255, 0.22) !important;
          border-radius: 8px !important;
          padding: 5px 8px !important;
          box-shadow: 0 8px 28px rgba(0, 0, 0, 0.75), 0 2px 6px rgba(0, 0, 0, 0.5) !important;
          z-index: 50 !important;
          white-space: nowrap !important;
          pointer-events: auto !important;
          user-select: none !important;
        }
        .snip-floating-toolbar.pos-bottom {
          bottom: -54px !important;
        }
        .snip-floating-toolbar.pos-top {
          top: -54px !important;
        }
        .snip-pill-btn-capture {
          background: #0078d4 !important;
          color: #ffffff !important;
          font-weight: 600 !important;
          font-size: 13px !important;
          border: none !important;
          border-radius: 5px !important;
          padding: 6px 14px !important;
          cursor: pointer !important;
          display: inline-flex !important;
          align-items: center !important;
          gap: 4px !important;
          transition: background 0.15s ease, transform 0.1s ease !important;
        }
        .snip-pill-btn-capture:hover {
          background: #1084d8 !important;
          transform: translateY(-1px) !important;
        }
        .snip-pill-divider {
          width: 1px !important;
          height: 18px !important;
          background: rgba(255, 255, 255, 0.2) !important;
          margin: 0 2px !important;
        }
        .snip-pill-btn-tool {
          background: transparent !important;
          color: #e2e8f0 !important;
          font-size: 12px !important;
          font-weight: 500 !important;
          border: 1px solid rgba(255, 255, 255, 0.12) !important;
          border-radius: 4px !important;
          padding: 5px 9px !important;
          cursor: pointer !important;
          display: inline-flex !important;
          align-items: center !important;
          gap: 4px !important;
          transition: all 0.12s ease !important;
        }
        .snip-pill-btn-tool:hover {
          background: rgba(255, 255, 255, 0.14) !important;
          color: #ffffff !important;
          border-color: rgba(255, 255, 255, 0.3) !important;
        }
        .snip-pill-btn-close {
          color: #f87171 !important;
        }
        .snip-pill-btn-close:hover {
          background: rgba(239, 68, 68, 0.2) !important;
          color: #ffffff !important;
        }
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
      `}</style>

      <div className="ocr-region-card">
        {/* Header */}
        <div className="ocr-region-heading">
          <div>
            <strong>Vùng Quét Phụ Đề Tùy Chỉnh (Snipping Tool)</strong>
            <span>Kéo 4 thước góc vuông hoặc các cạnh để căn chỉnh khung cũ, hoặc nhấp ra ngoài để quét vùng mới.</span>
          </div>
          <div className="ocr-region-mode-toggles">
            <button
              type="button"
              className={`btn ${mode === 'snip' ? 'btn-primary' : 'btn-secondary'}`}
              onClick={() => setMode('snip')}
              title="Kéo chuột để quét một vùng mới từ đầu"
            >
              ✂️ Kéo vùng mới
            </button>
            <button
              type="button"
              className={`btn ${mode === 'adjust' ? 'btn-primary' : 'btn-secondary'}`}
              onClick={() => setMode('adjust')}
              title="Cân chỉnh vùng hiện tại"
            >
              ✋ Cân chỉnh khung
            </button>
            <button type="button" className="btn btn-secondary" onClick={onClose} title="Đóng cửa sổ">
              ✕ Đóng
            </button>
          </div>
        </div>

        {/* Snipping Tool Surface Canvas */}
        <div
          ref={surfaceRef}
          className={`ocr-region-surface mode-${mode} ${isDragging ? 'is-dragging-active' : ''}`}
          style={{ backgroundImage: preview ? `url(${preview})` : 'none' }}
          onPointerDown={handleSurfacePointerDown}
          onPointerEnter={() => setMousePos((p) => ({ ...p, visible: true }))}
          onPointerLeave={() => setMousePos((p) => ({ ...p, visible: false }))}
        >
          {/* Laser Crosshair Guide Lines (Snipping Tool Style) */}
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

          {/* Windows 11 Snipping Tool Style Cutout Box */}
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

            {/* 4 Thick White L-Bracket Corners (Exactly like Windows 11 Snipping Tool) */}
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

            {/* 4 Edge Handles (White Grips) */}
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

            {/* Floating Pill Toolbar Anchored directly to the Box (Windows Snipping Tool Style) */}
            <div
              className={`snip-floating-toolbar ${isNearBottom ? 'pos-top' : 'pos-bottom'}`}
              onPointerDown={(e) => e.stopPropagation()}
            >
              <button
                type="button"
                className="snip-pill-btn-capture"
                onClick={() => onApply(region)}
                title="Lưu và áp dụng vùng quét phụ đề này"
              >
                Capture ▾
              </button>
              <div className="snip-pill-divider" />
              <button
                type="button"
                className="snip-pill-btn-tool"
                onClick={() => setMode('snip')}
                title="Kéo chuột để khoanh vùng mới"
              >
                ✂️ Quét lại
              </button>
              <button
                type="button"
                className="snip-pill-btn-tool"
                onClick={() => setRegion(initialRegion || { x: 0.05, y: 0.62, width: 0.90, height: 0.34 })}
                title="Khôi phục vùng ban đầu"
              >
                ↺ Đặt lại
              </button>
              <button
                type="button"
                className="snip-pill-btn-tool snip-pill-btn-close"
                onClick={onClose}
                title="Hủy và đóng"
              >
                ✕
              </button>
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
