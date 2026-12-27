import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';

// The desktop app serves the built files, so they go straight into its resources.
export default defineConfig({
  plugins: [react()],
  build: { outDir: '../desktop/src/main/resources/web', emptyOutDir: true, assetsInlineLimit: 0,
    // Pages are never cached, so fixed names are safe and builds do not leave old files behind.
    rolldownOptions: { output: { entryFileNames: 'assets/[name].js', chunkFileNames: 'assets/[name].js', assetFileNames: 'assets/[name].[ext]' } } },
  server: {
    proxy: {
      '/api': {
        target: 'http://127.0.0.1:47821', changeOrigin: true,
        // The app only accepts its own page, so the dev server speaks for it.
        configure: p => p.on('proxyReq', r => r.setHeader('Origin', 'http://127.0.0.1:47821')),
      },
    },
  },
});
