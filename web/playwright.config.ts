import { existsSync } from "node:fs";
import { defineConfig, devices } from "@playwright/test";

// Use a browser that is already installed, where there is one.
const installed = "/opt/pw-browsers/chromium";
export default defineConfig({
  testDir: "tests",
  timeout: 45_000,
  expect: { timeout: 15_000 },
  fullyParallel: true,
  workers: process.env.CI ? 2 : 3,
  use: {
    baseURL: "http://localhost:4173/",
    serviceWorkers: "block",
    launchOptions: { args: ["--enable-unsafe-swiftshader"], ...(existsSync(installed) ? { executablePath: installed } : {}) },
  },
  // The tests run on the built site: npm run build first.
  webServer: { command: "npm run preview", url: "http://localhost:4173/", reuseExistingServer: true },
  projects: [
    { name: "computer", use: { viewport: { width: 1280, height: 800 } } },
    { name: "phone", use: { ...devices["Pixel 7"] } },
  ],
});
