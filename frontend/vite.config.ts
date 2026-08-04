import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// 5174, not 5173 — so this POC can run alongside the real BloomSocial dashboard.
// The port also has to match app.frontend-url on the backend, which is where the OAuth
// callback redirects the browser back to.
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5174,
    strictPort: true,
  },
});
