import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// https://vite.dev/config/
export default defineConfig({
  plugins: [react()],
  server: { proxy: { '/api': 'http://localhost:8080' } },
  // сборка кладётся прямо в статику Spring Boot: один процесс = один порт
  build: { outDir: '../backend/src/main/resources/static', emptyOutDir: true },
})
