import React from 'react';

export default function LogPanel({ logs, onClose, onClear, onCopy, onExport }) {
  return (
    <div className="log-panel-backdrop" role="presentation" onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <section className="log-panel" role="dialog" aria-modal="true" aria-label="Log hệ thống">
        <div className="log-panel-header">
          <div>
            <h2>🧾 Log hệ thống</h2>
            <p>Frontend, capture, OCR, TTS và trạng thái backend</p>
          </div>
          <button className="btn btn-secondary btn-sm" onClick={onClose}>Đóng</button>
        </div>
        <pre className="log-panel-content">{logs.length ? logs.join('\n') : 'Chưa có log.'}</pre>
        <div className="log-panel-actions">
          <button className="btn btn-secondary btn-sm" onClick={onClear}>Xóa</button>
          <button className="btn btn-secondary btn-sm" onClick={onCopy}>Sao chép</button>
          <button className="btn btn-secondary btn-sm" onClick={onExport}>Xuất .log</button>
        </div>
      </section>
    </div>
  );
}
