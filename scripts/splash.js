// Tạo ảnh khởi động iPhone (splash/*.png) từ màn "Đang tìm TV" trong index.html.
// iOS hiện ảnh này khi mở từ màn hình chính, trong lúc chưa tải xong trang.
// Chạy từ thư mục gốc khi sửa màn đó: node scripts/splash.js (cần gói playwright).
'use strict';
const fs = require('fs');
const path = require('path');
const { chromium } = require('playwright');

const web = path.join(__dirname, '../server/src/main/resources/web');
// [rộng, cao, mật độ điểm ảnh, chiều cao thanh trạng thái]. Trang nằm dưới thanh trạng thái,
// nên ảnh chừa đúng khoảng đó để hình không nhảy khi trang hiện ra.
const DEVICES = [
  [320, 568, 2, 20], [375, 667, 2, 20], [414, 896, 2, 48], [375, 812, 3, 44], [390, 844, 3, 47], [393, 852, 3, 59],
  [402, 874, 3, 62], [414, 736, 3, 20], [414, 896, 3, 44], [420, 912, 3, 68], [428, 926, 3, 47],
  [430, 932, 3, 59], [440, 956, 3, 62],
];

(async () => {
  const browser = await chromium.launch();
  for (const [width, height, ratio, bar] of DEVICES) {
    const page = await browser.newPage({
      viewport: { width, height }, deviceScaleFactor: ratio, reducedMotion: 'reduce',
    });
    await page.route('http://tv/**', (route) => {
      const name = new URL(route.request().url()).pathname.slice(1) || 'index.html';
      const type = { html: 'text/html', css: 'text/css', woff2: 'font/woff2' }[name.split('.').pop()];
      // app.js không có trong danh sách: giữ nguyên màn đang tìm, không chạy gì.
      if (!type) return route.fulfill({ status: 404 });
      return route.fulfill({ body: fs.readFileSync(path.join(web, name)), contentType: type });
    });
    await page.goto('http://tv/');
    await page.addStyleTag({ content: `#finding { margin-top: ${bar}px; min-height: ${height - bar}px; }` });
    await page.evaluate(() => document.fonts.ready);
    await page.screenshot({ path: path.join(web, `splash/${width * ratio}x${height * ratio}.png`) });
    await page.close();
  }
  await browser.close();
})();
