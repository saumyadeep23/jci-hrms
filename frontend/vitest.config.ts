import { defineConfig } from 'vitest/config'

// Component tests for the Leave Management GUI. JSX is compiled by esbuild from tsconfig (react-jsx); no app plugin is needed.
export default defineConfig({
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    include: ['src/**/*.test.{ts,tsx}'],
    css: false,
  },
})
