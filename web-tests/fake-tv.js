'use strict';
// TV giả nằm trong trình duyệt: phát file thật của trang từ server/src/main/resources/web và trả lời
// /api theo trạng thái mà từng test đặt. Luật tính giờ đã có test ở core, ở đây chỉ kiểm trang.
const fs = require('fs');
const path = require('path');

const WEB = path.join(__dirname, '../server/src/main/resources/web');
const URL = 'http://tv.test/';
const TYPES = {
  '.html': 'text/html; charset=utf-8', '.js': 'text/javascript', '.css': 'text/css',
  '.png': 'image/png', '.woff2': 'font/woff2', '.webmanifest': 'application/manifest+json',
};

function kid(id, name, more) {
  return { id, name, remainingSec: 1800, limitTodayMin: 60, weekdayMin: 60, weekendMin: 90, ...more };
}

// Thứ Năm 2026-12-31 là hôm nay; hai ngày trước đó có một ngày TV không bật.
function day(date, chi, em) {
  return { day: date, usedSec: { CHI: chi * 60, EM: em * 60 }, allowedSec: { CHI: 3600, EM: 3600 } };
}

function freshState() {
  return {
    session: 'CHOOSING',
    viewers: [],
    approvalRequired: false,
    bedtimeMin: null,
    bedtimeSkipped: false,
    clockBehind: false,
    kids: [kid('CHI', 'Coca'), kid('EM', 'Sóc', { remainingSec: 3600 })],
    history: [day('2026-12-29', 60, 0), day('2026-12-31', 30, 0)],
  };
}

class FakeTv {
  state = freshState();
  pinSet = true;
  loggedIn = true;
  version = '0.1.5';
  update = { current: '0.1.5', latest: null, phase: 'IDLE', error: null };
  // TV tắt hoặc ngoài mạng.
  down = false;
  // Mọi lời gọi API, theo thứ tự: { method, path, body }.
  calls = [];
  // handlers['/api/command'] thay câu trả lời mặc định; trả về { status, data } hoặc 'drop' (rớt mạng).
  handlers = {};

  get commands() {
    return this.calls.filter((call) => call.path === '/api/command').map((call) => call.body);
  }

  posts(apiPath) {
    return this.calls.filter((call) => call.method === 'POST' && call.path === apiPath).map((call) => call.body);
  }

  async open(page, hash = '') {
    await page.route(URL + '**', (route) => this.handle(route));
    await page.goto(URL + hash);
  }

  async handle(route) {
    const request = route.request();
    const pathname = new global.URL(request.url()).pathname;
    if (this.down) return route.abort('connectionrefused');
    if (!pathname.startsWith('/api/')) return this.file(route, pathname);
    const call = { method: request.method(), path: pathname, body: request.postDataJSON() };
    this.calls.push(call);
    const reply = await (this.handlers[pathname] ?? ((c) => this.answer(c)))(call);
    if (reply === 'drop') return route.abort('connectionreset');
    return route.fulfill({
      status: reply.status ?? 200,
      headers: { 'X-App-Version': this.version, ...(reply.data ? { 'Content-Type': 'application/json' } : {}) },
      body: reply.data ? JSON.stringify(reply.data) : '',
    });
  }

  answer({ method, path: apiPath }) {
    if (apiPath === '/api/status') return { data: { pinSet: this.pinSet } };
    if (apiPath === '/api/login' || apiPath === '/api/setup') {
      this.loggedIn = true;
      this.pinSet = true;
      return { status: 204 };
    }
    if (!this.loggedIn) return { status: 401 };
    if (apiPath === '/api/totp') return { data: { uri: 'otpauth://totp/x?secret=ABC234', secret: 'ABC234' } };
    if (apiPath === '/api/update') return { status: method === 'POST' ? 202 : 200, data: this.update };
    if (apiPath === '/api/logout-all') {
      this.loggedIn = false;
      return { status: 204 };
    }
    return { data: this.state };
  }

  file(route, pathname) {
    const name = pathname === '/' ? 'index.html' : pathname.slice(1);
    const file = path.join(WEB, name);
    if (!fs.existsSync(file)) return route.fulfill({ status: 404 });
    return route.fulfill({ contentType: TYPES[path.extname(file)], body: fs.readFileSync(file) });
  }
}

module.exports = { FakeTv, kid, day };
