import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'
export default defineConfig({ plugins: [react(), tailwindcss()], build: { outDir: 'dist-leave-demo', rollupOptions: { input: 'leave-approval-demo.html' } }, server: { host: 'localhost', port: 5182 } })
