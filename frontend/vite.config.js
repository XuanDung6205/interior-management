import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

function canonicalLocalhost() {
  return {
    name: 'canonical-localhost',
    configureServer(server) {
      server.middlewares.use((request, response, next) => {
        const hostname = request.headers.host?.split(':')[0]?.toLowerCase();
        const acceptsHtml = request.headers.accept?.includes('text/html');
        if (hostname === 'localhost' && acceptsHtml) {
          response.writeHead(302, { Location: `http://127.0.0.1:5173${request.url || '/'}` });
          response.end();
          return;
        }
        next();
      });
    },
  };
}

export default defineConfig({
  plugins: [react(), canonicalLocalhost()],
  server: { proxy: { '/api': 'http://localhost:8080', '/oauth2': 'http://localhost:8080', '/login/oauth2': 'http://localhost:8080' } },
  test: { maxWorkers: 1, testTimeout: 30000, hookTimeout: 30000, include: ['src/**/*.test.{js,jsx}'], environment: 'jsdom', setupFiles: ['./src/test/setup.js'], clearMocks: true },
});
