'use strict';
const { defineConfig } = require('@playwright/test');

module.exports = defineConfig({
  testDir: '.',
  forbidOnly: Boolean(process.env.CI),
  reporter: process.env.CI ? [['list'], ['github']] : 'list',
  // Trang được mở trên điện thoại của bố mẹ.
  use: { viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true },
});
