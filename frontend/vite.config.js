import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  server: {
    proxy: {
      '/api/notifications': { target: 'http://127.0.0.1:8081', changeOrigin: true },
      '/api/users/me/spending-limits': { target: 'http://127.0.0.1:8082', changeOrigin: true },
      '/api/local-insights': {
        target: 'http://127.0.0.1:8087',
        changeOrigin: true,
        rewrite: path => path.replace(/^\/api\/local-insights/, '/api/insights'),
      },
      '/api/insights': { target: 'http://127.0.0.1:8082', changeOrigin: true },
      '/payment-api': {
        target: 'http://127.0.0.1:8086',
        changeOrigin: true,
        rewrite: path => path.replace(/^\/payment-api/, ''),
      },
      '/transaction-api': {
        target: 'http://127.0.0.1:8085',
        changeOrigin: true,
        rewrite: path => path.replace(/^\/transaction-api/, ''),
      },
      '/api': { target: 'http://127.0.0.1:8087', changeOrigin: true },
    },
  },
});
