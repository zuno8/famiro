import preact from '@preact/preset-vite';
import { defineConfig } from 'vitest/config';

export default defineConfig({
  plugins: [preact()],
  build: { target: 'es2022', chunkSizeWarningLimit: 1000 },
  server: { port: 5180 },
  test: { environment: 'happy-dom' },
});
