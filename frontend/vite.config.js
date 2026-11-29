import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import path from 'path';
import fs from 'fs';

function copyDirRecursive(src, dest) {
  if (!fs.existsSync(dest)) fs.mkdirSync(dest, { recursive: true });
  for (const item of fs.readdirSync(src)) {
    const s = path.join(src, item);
    const d = path.join(dest, item);
    if (fs.statSync(s).isDirectory()) {
      copyDirRecursive(s, d);
    } else {
      fs.copyFileSync(s, d);
    }
  }
}

export default defineConfig({
  plugins: [
    react(),
    {
      name: 'sync-dist-to-root-public',
      closeBundle() {
        const distDir = path.resolve(__dirname, 'dist');
        const rootPubDir = path.resolve(__dirname, '../public');
        if (fs.existsSync(distDir)) {
          try {
            copyDirRecursive(distDir, rootPubDir);
          } catch (_) {}
        }
      }
    }
  ],
  build: {
    outDir: 'dist',
    emptyOutDir: true
  }
});
