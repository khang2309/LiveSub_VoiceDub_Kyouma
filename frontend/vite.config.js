import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import path from 'path';
import fs from 'fs';

export default defineConfig({
  plugins: [
    react(),
    {
      name: 'sync-to-public',
      closeBundle() {
        const distDir = path.resolve(__dirname, 'dist');
        const pubDir = path.resolve(__dirname, '../public');
        if (fs.existsSync(distDir) && fs.existsSync(pubDir)) {
          const distAssets = path.join(distDir, 'assets');
          const pubAssets = path.join(pubDir, 'assets');
          if (fs.existsSync(distAssets)) {
            if (!fs.existsSync(pubAssets)) fs.mkdirSync(pubAssets, { recursive: true });
            for (const file of fs.readdirSync(distAssets)) {
              fs.copyFileSync(path.join(distAssets, file), path.join(pubAssets, file));
            }
          }
          if (fs.existsSync(path.join(distDir, 'index.html'))) {
            fs.copyFileSync(path.join(distDir, 'index.html'), path.join(pubDir, 'index.html'));
          }
        }
      }
    }
  ],
  publicDir: path.resolve(__dirname, '../public'),
  build: {
    outDir: 'dist',
    emptyOutDir: true,
    assetsDir: 'assets',
    rollupOptions: {
      input: path.resolve(__dirname, 'index.html')
    }
  }
});
