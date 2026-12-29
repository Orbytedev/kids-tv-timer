'use strict';
// Vào trang: tìm TV, đăng nhập, cài đặt lần đầu.
const { test, expect } = require('@playwright/test');
const { FakeTv } = require('./fake-tv');

const title = (page) => page.getByRole('heading', { name: 'Giờ xem hôm nay' });
const loginError = (page) => page.locator('#login .error');

async function atLogin(page, tv) {
  tv.loggedIn = false;
  await tv.open(page);
  await expect(page.locator('#login')).toBeVisible();
}

async function enterPin(page, pin = '2468') {
  await page.getByLabel('PIN', { exact: true }).fill(pin);
  await page.getByRole('button', { name: 'Vào', exact: true }).click();
}

test('a remembered phone goes straight to today', async ({ page }) => {
  const tv = new FakeTv();
  await tv.open(page);
  await expect(title(page)).toBeVisible();
});

test('the right PIN opens the page', async ({ page }) => {
  const tv = new FakeTv();
  await atLogin(page, tv);
  await enterPin(page);
  await expect(title(page)).toBeVisible();
  expect(tv.posts('/api/login')).toEqual([{ pin: '2468' }]);
});

test('a wrong PIN says so and stays', async ({ page }) => {
  const tv = new FakeTv();
  tv.handlers['/api/login'] = () => ({ status: 401 });
  await atLogin(page, tv);
  await enterPin(page, '0000');
  await expect(loginError(page)).toHaveText('PIN chưa đúng');
});

test('a locked PIN shows the authenticator field, which signs in', async ({ page }) => {
  const tv = new FakeTv();
  tv.handlers['/api/login'] = (call) => {
    if (!call.body.code) return { status: 429, data: { retryAfterSec: 90 } };
    tv.loggedIn = true;
    return { status: 204 };
  };
  await atLogin(page, tv);
  await enterPin(page);
  await expect(loginError(page)).toHaveText('Thử lại sau 2 phút, hoặc nhập thêm mã xác thực');
  await page.getByLabel('Mã 6 số trong ứng dụng xác thực').fill('654321');
  await page.getByRole('button', { name: 'Vào', exact: true }).click();
  await expect(title(page)).toBeVisible();
  expect(tv.posts('/api/login').at(-1)).toEqual({ pin: '2468', code: '654321' });
});

test('a locked authenticator login drops the code so the PIN can be tried alone', async ({ page }) => {
  const tv = new FakeTv();
  tv.handlers['/api/login'] = () => ({ status: 429, data: { retryAfterSec: 300 } });
  await atLogin(page, tv);
  await page.getByRole('button', { name: /Vào bằng mã xác thực/ }).click();
  await page.locator('#totp-code').fill('111111');
  await enterPin(page);
  await expect(loginError(page)).toContainText('Đăng nhập bằng mã đang bị khoá. Thử lại sau 5 phút');
  await expect(page.locator('#totp-code')).toHaveValue('');
});

test('tapping the PIN field wakes the connection to the TV before the PIN is sent', async ({ page }) => {
  const tv = new FakeTv();
  await atLogin(page, tv);
  const asked = () => tv.calls.filter((call) => call.path === '/api/status').length;
  const before = asked();
  await page.getByLabel('PIN', { exact: true }).focus();
  await expect.poll(asked).toBe(before + 1);
  expect(tv.posts('/api/login')).toEqual([]);
});

test('a login lost on the network is sent once more', async ({ page }) => {
  const tv = new FakeTv();
  let tries = 0;
  tv.handlers['/api/login'] = () => {
    if (++tries === 1) return 'drop';
    tv.loggedIn = true;
    return { status: 204 };
  };
  await atLogin(page, tv);
  await enterPin(page);
  await expect(title(page)).toBeVisible();
  expect(tries).toBe(2);
});

test('a login with a one-time code is not sent twice', async ({ page }) => {
  const tv = new FakeTv();
  tv.handlers['/api/login'] = () => 'drop';
  await atLogin(page, tv);
  await page.getByRole('button', { name: /Vào bằng mã xác thực/ }).click();
  await page.locator('#totp-code').fill('654321');
  await enterPin(page);
  await expect(loginError(page)).toHaveText('Không kết nối được TV');
  expect(tv.posts('/api/login')).toHaveLength(1);
});

test('a login the TV does not answer in time is not sent twice', async ({ page }) => {
  const tv = new FakeTv();
  tv.handlers['/api/login'] = () => new Promise(() => {});
  await page.clock.install();
  await atLogin(page, tv);
  await enterPin(page);
  await expect.poll(() => tv.posts('/api/login').length).toBe(1);
  await page.clock.fastForward(16_000);
  await expect(loginError(page)).toHaveText('Không kết nối được TV');
  expect(tv.posts('/api/login')).toHaveLength(1);
});

test('the first setup checks the PIN, then offers the authenticator', async ({ page }) => {
  const tv = new FakeTv();
  tv.pinSet = false;
  tv.loggedIn = false;
  await tv.open(page);
  await page.getByLabel('Mã trên TV').fill('123456');
  await page.getByLabel(/Tạo PIN/).fill('12');
  await page.getByRole('button', { name: 'Tạo PIN' }).click();
  await expect(page.locator('#setup .error')).toHaveText('PIN phải có 4 đến 6 số');
  expect(tv.posts('/api/setup')).toEqual([]);

  await page.getByLabel(/Tạo PIN/).fill('2468');
  await page.getByRole('button', { name: 'Tạo PIN' }).click();
  await expect(page.getByRole('heading', { name: 'Mã cho TV' })).toBeVisible();
  await expect(page.locator('#totp-secret')).toHaveText('ABC234');
  await page.getByRole('button', { name: 'Xong' }).click();
  await expect(title(page)).toBeVisible();
  expect(tv.posts('/api/setup')).toEqual([{ code: '123456', pin: '2468' }]);
});

test('a wrong setup code says so', async ({ page }) => {
  const tv = new FakeTv();
  tv.pinSet = false;
  tv.handlers['/api/setup'] = () => ({ status: 401 });
  await tv.open(page);
  await page.getByLabel('Mã trên TV').fill('000000');
  await page.getByLabel(/Tạo PIN/).fill('2468');
  await page.getByRole('button', { name: 'Tạo PIN' }).click();
  await expect(page.locator('#setup .error')).toHaveText('Mã trên TV chưa đúng');
});

test('setup goes to the login when the other parent made a PIN first', async ({ page }) => {
  const tv = new FakeTv();
  tv.pinSet = false;
  tv.loggedIn = false;
  tv.handlers['/api/setup'] = () => {
    tv.pinSet = true;
    return { status: 401 };
  };
  await tv.open(page);
  await page.getByLabel('Mã trên TV').fill('123456');
  await page.getByLabel(/Tạo PIN/).fill('2468');
  await page.getByRole('button', { name: 'Tạo PIN' }).click();
  await expect(page.locator('#login')).toBeVisible();
});

test('a TV that is off is reported after 8 seconds, then found again by itself', async ({ page }) => {
  const tv = new FakeTv();
  await page.clock.install();
  tv.handlers['/api/status'] = () => 'drop';
  await tv.open(page);
  await expect(page.getByText('Đang tìm TV ...')).toBeVisible();
  await page.clock.runFor(9_000);
  await expect(page.getByText('Chưa tìm thấy TV')).toBeVisible();

  delete tv.handlers['/api/status'];
  await page.clock.runFor(3_000);
  await expect(title(page)).toBeVisible();
});

test('a TV that answers with an error says so, and can be asked again', async ({ page }) => {
  const tv = new FakeTv();
  tv.handlers['/api/status'] = () => ({ status: 500 });
  await tv.open(page);
  await expect(page.getByText('TV đang gặp lỗi')).toBeVisible();
  delete tv.handlers['/api/status'];
  await page.getByRole('button', { name: 'Tìm lại' }).click();
  await expect(title(page)).toBeVisible();
});

test('the page works without asking for its script or stylesheet', async ({ page }) => {
  const tv = new FakeTv();
  await tv.open(page);
  await expect(title(page)).toBeVisible();
  expect(tv.files).toContain('/');
  expect(tv.files.filter((file) => /\.(js|css)$/.test(file))).toEqual([]);
});

test('a phone signed out elsewhere goes back to the login', async ({ page }) => {
  const tv = new FakeTv();
  await tv.open(page);
  await expect(title(page)).toBeVisible();
  tv.loggedIn = false;
  await expect(page.locator('#login')).toBeVisible();
});

const loads = (page) => {
  const seen = { count: 0 };
  page.on('load', () => { seen.count++; });
  return seen;
};

test('the page reloads itself once after the TV app is updated', async ({ page }) => {
  const tv = new FakeTv();
  const seen = loads(page);
  await tv.open(page);
  await expect(title(page)).toBeVisible();
  tv.version = 'newer';
  await expect.poll(() => seen.count).toBe(2);
  await expect(title(page)).toBeVisible();
  await expect(page.locator('meta[name="app-version"]')).toHaveAttribute('content', 'newer');
});

test('a phone that keeps showing the old page does not reload forever', async ({ page }) => {
  const tv = new FakeTv();
  const seen = loads(page);
  await page.clock.install();
  await tv.open(page);
  await expect(title(page)).toBeVisible();
  // TV nói bản mới, nhưng trang lấy về vẫn là trang cũ.
  const served = tv.version;
  const file = tv.file.bind(tv);
  tv.file = (route, pathname) => {
    const current = tv.version;
    tv.version = served;
    const done = file(route, pathname);
    tv.version = current;
    return done;
  };
  tv.version = 'newer';
  await page.clock.runFor(3_000);
  await expect.poll(() => seen.count).toBe(2);
  const asked = tv.calls.length;
  await page.clock.runFor(10_000);
  await expect.poll(() => tv.calls.length).toBeGreaterThan(asked);
  expect(seen.count).toBe(2);
});

test('the old page stays when the new one cannot be fetched', async ({ page }) => {
  const tv = new FakeTv();
  const seen = loads(page);
  await tv.open(page);
  await expect(title(page)).toBeVisible();
  const file = tv.file.bind(tv);
  let failed = 0;
  tv.file = (route, pathname) => {
    if (pathname !== '/') return file(route, pathname);
    failed++;
    return route.abort('connectionrefused');
  };
  tv.version = 'newer';
  await expect.poll(() => failed).toBeGreaterThan(1);
  expect(seen.count).toBe(1);
  await expect(title(page)).toBeVisible();
});
