import React from 'react';
import { createRoot } from 'react-dom/client';
import App from './App.jsx';

// Transparent fetch proxy for remote connection (Android APK / PWA / LAN)
if (typeof window !== 'undefined' && window.fetch) {
  const originalFetch = window.fetch;
  window.fetch = function (resource, init) {
    let url = typeof resource === 'string' ? resource : (resource && resource.url ? resource.url : '');
    const serverHost = localStorage.getItem('livesub_server_host') || '';
    if (serverHost && typeof url === 'string' && url.startsWith('/api/')) {
      const cleanHost = serverHost.replace(/\/+$/, '');
      const newUrl = `${cleanHost}${url}`;
      if (typeof resource === 'string') {
        return originalFetch.call(this, newUrl, init);
      } else if (resource instanceof Request) {
        return originalFetch.call(this, new Request(newUrl, resource));
      }
    }
    return originalFetch.apply(this, arguments);
  };
}

createRoot(document.getElementById('root')).render(<App />);
