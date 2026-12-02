import { defineConfig } from 'vite';
import { svelte } from '@sveltejs/vite-plugin-svelte';

export default defineConfig({
  plugins: [svelte()],
  base: './',
  server: { port: 5173, strictPort: true },
  // 'es2019' / chrome75: TV boxes often keep an old Android System WebView that cannot read newer syntax.
  build: { target: 'es2019', cssTarget: 'chrome75', sourcemap: false },
});
