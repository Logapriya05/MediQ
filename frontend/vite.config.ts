import { loadEnv } from 'vite'
import { defineConfig } from 'vitest/config'
import react from '@vitejs/plugin-react'

// In dev, /api is proxied to the Spring Boot backend, so the browser sees one origin.
// Ports come from the repo-root .env, the same file docker compose and the backend read.
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, '..', 'MEDIQ_')
  return {
    test: { environment: 'jsdom', setupFiles: './src/test/setup.ts', restoreMocks: true, unstubAllGlobals: true },
    plugins: [react()],
    server: {
      port: Number(env.MEDIQ_DEV_PORT ?? 5173),
      strictPort: true,
      proxy: { '/api': process.env.VITE_API_PROXY ?? `http://localhost:${env.MEDIQ_SERVER_PORT ?? 8080}` },
    },
  }
})
