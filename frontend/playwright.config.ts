import path from 'node:path'
import { defineConfig, devices } from '@playwright/test'

const EVIDENCE_ROOT = path.resolve(
  import.meta.dirname,
  '../docs/qa/final-pre-deployment-2026-12-05/evidence/frontend/browser',
)

export default defineConfig({
  testDir: './e2e',
  testMatch: '**/*.pw.ts',
  fullyParallel: false,
  workers: 1,
  retries: 0,
  timeout: 90_000,
  expect: { timeout: 15_000 },
  outputDir: path.join(EVIDENCE_ROOT, 'traces'),
  reporter: [
    ['list'],
    ['json', { outputFile: path.join(EVIDENCE_ROOT, 'playwright-report.json') }],
  ],
  use: {
    baseURL: 'http://localhost:5173',
    locale: 'ar-EG',
    timezoneId: 'Africa/Cairo',
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
    video: 'off',
  },
  projects: [
    {
      name: 'chromium',
      use: { ...devices['Desktop Chrome'] },
    },
  ],
})
