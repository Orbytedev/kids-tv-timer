'use strict';
// Màn Cài đặt và Lịch sử xem.
const { test, expect } = require('@playwright/test');
const { FakeTv, kid, day } = require('./fake-tv');

async function open(page, hash, setUp = () => {}) {
  const tv = new FakeTv();
  setUp(tv);
  await tv.open(page, hash);
  await expect(page.locator(hash + '-view')).toBeVisible();
  return tv;
}

const button = (page, name) => page.getByRole('button', { name, exact: true });

test('a daily limit moves by 15 minutes and keeps the other one', async ({ page }) => {
  const tv = await open(page, '#settings');
  await button(page, 'Thêm Coca · ngày thường').click();
  await expect.poll(() => tv.commands).toEqual([
    { type: 'SET_LIMIT', child: 'CHI', weekdayMin: 75, weekendMin: 90 },
  ]);
});

test('a limit cannot go below zero or above a day', async ({ page }) => {
  await open(page, '#settings', (tv) => {
    tv.state.kids = [kid('CHI', 'Coca', { weekdayMin: 0, weekendMin: 1440 }), kid('EM', 'Sóc')];
  });
  await expect(button(page, 'Bớt Coca · ngày thường')).toBeDisabled();
  await expect(button(page, 'Thêm Coca · cuối tuần')).toBeDisabled();
});

test('turning the bedtime on starts at 21:00', async ({ page }) => {
  const tv = await open(page, '#settings');
  await expect(page.locator('#bedtime-row')).toBeHidden();
  await page.getByRole('switch', { name: /Tự khoá TV khi tới giờ/ }).click();
  await expect.poll(() => tv.commands).toEqual([{ type: 'SET_BEDTIME', on: true, bedtimeMin: 1260 }]);
});

test('the bedtime moves by 15 minutes, stops at noon, and can be turned off', async ({ page }) => {
  const tv = await open(page, '#settings', (t) => { t.state.bedtimeMin = 720; });
  await expect(page.locator('#bedtime')).toHaveText('12:00');
  await expect(button(page, 'Đi ngủ sớm hơn')).toBeDisabled();
  await button(page, 'Đi ngủ muộn hơn').click();
  await expect.poll(() => tv.commands.at(-1)).toEqual({ type: 'SET_BEDTIME', on: true, bedtimeMin: 735 });
  await page.getByRole('switch', { name: /Tự khoá TV khi tới giờ/ }).click();
  await expect.poll(() => tv.commands.at(-1)).toEqual({ type: 'SET_BEDTIME', on: false });
});

test('a night the parents allowed is noted', async ({ page }) => {
  await open(page, '#settings', (tv) => Object.assign(tv.state, { bedtimeMin: 1260, bedtimeSkipped: true }));
  await expect(page.getByText('Tối nay bố mẹ đã mở cho xem.')).toBeVisible();
});

test('asking first can be switched on, and a lost command puts the switch back', async ({ page }) => {
  const tv = await open(page, '#settings');
  const approval = page.getByRole('switch', { name: /Cần bố mẹ duyệt/ });
  tv.handlers['/api/command'] = () => 'drop';
  await approval.click();
  await expect.poll(() => tv.commands).toEqual([{ type: 'SET_APPROVAL_REQUIRED', on: true }]);
  await expect(approval).not.toBeChecked();
});

test('a newer version can be installed from the phone', async ({ page }) => {
  const tv = await open(page, '#settings', (t) => { t.update.latest = '0.1.9'; });
  await expect(page.locator('#update-version')).toHaveText('Đang dùng 0.1.5');
  tv.handlers['/api/update'] = (call) => {
    if (call.method === 'POST') tv.update.phase = 'CONFIRM_ON_TV';
    return { status: call.method === 'POST' ? 202 : 200, data: tv.update };
  };
  await button(page, 'Cập nhật lên 0.1.9').click();
  await expect(page.locator('#update-text')).toContainText('Cầm remote bấm cài đặt trên TV');
  expect(tv.posts('/api/update')).toHaveLength(1);
});

test('the newest version has nothing to install', async ({ page }) => {
  await open(page, '#settings');
  await expect(page.locator('#update-text')).toHaveText('Đang là bản mới nhất.');
  await expect(page.locator('#update-now')).toBeHidden();
});

for (const [error, text] of [
  ['NETWORK', 'TV không tải được bản mới'],
  ['INSTALL', 'TV chưa cài được bản mới'],
  ['LOCKED', 'TV đang khoá'],
]) {
  test(`a failed update says why: ${error}`, async ({ page }) => {
    await open(page, '#settings', (tv) => Object.assign(tv.update, { latest: '0.1.9', error }));
    await expect(page.locator('#update-error')).toContainText(text);
  });
}

async function chooseLogout(page, choice) {
  await button(page, 'Đăng xuất').click();
  await button(page, choice).click();
}

async function changePin(page, oldPin, newPin, again = newPin) {
  await page.getByLabel('PIN cũ').fill(oldPin);
  await page.getByLabel('PIN mới (4 đến 6 số)').fill(newPin);
  await page.getByLabel('Nhập lại PIN mới').fill(again);
  await button(page, 'Đổi PIN và đăng xuất').click();
}

test('signing out asks where from, and cancelling does nothing', async ({ page }) => {
  const tv = await open(page, '#settings');
  await button(page, 'Đăng xuất').click();
  await expect(page.getByText('Đăng xuất khỏi đâu?')).toBeVisible();
  await expect(page.getByText('Dùng khi mất máy hoặc lộ PIN.')).toBeVisible();
  await button(page, 'Huỷ').click();
  await expect(page.getByText('Đăng xuất khỏi đâu?')).toBeHidden();
  expect(tv.posts('/api/logout')).toEqual([]);
  expect(tv.posts('/api/logout-all')).toEqual([]);
});

test('this phone alone can be signed out', async ({ page }) => {
  const tv = await open(page, '#settings');
  await chooseLogout(page, 'Chỉ máy này');
  await expect(page.locator('#login')).toBeVisible();
  expect(tv.posts('/api/logout')).toHaveLength(1);
  expect(tv.posts('/api/logout-all')).toEqual([]);
});

test('an unreachable TV does not count as signed out', async ({ page }) => {
  const tv = await open(page, '#settings');
  tv.handlers['/api/logout'] = () => 'drop';
  await chooseLogout(page, 'Chỉ máy này');
  await expect(page.locator('#logout-error')).toHaveText('Không kết nối được TV');
  await expect(page.locator('#settings-view')).toBeVisible();
});

test('signing out every phone sets a new PIN first', async ({ page }) => {
  const tv = await open(page, '#settings');
  await chooseLogout(page, 'Tất cả các máy');
  expect(tv.posts('/api/logout-all')).toEqual([]);
  await changePin(page, '2468', '1357');
  await expect(page.locator('#login')).toBeVisible();
  await expect(page.getByText('Đã đổi PIN. Nhập PIN mới để vào lại.')).toBeVisible();
  expect(tv.posts('/api/logout-all')).toEqual([{ pin: '2468', newPin: '1357' }]);
});

test('a new PIN that cannot be used is not sent', async ({ page }) => {
  const tv = await open(page, '#settings');
  await chooseLogout(page, 'Tất cả các máy');
  for (const [newPin, again, message] of [
    ['12', '12', 'PIN mới phải có 4 đến 6 số'],
    ['2468', '2468', 'PIN mới phải khác PIN cũ'],
    ['1357', '1375', 'Hai lần nhập PIN mới chưa giống nhau'],
  ]) {
    await changePin(page, '2468', newPin, again);
    await expect(page.locator('#pin-change-error')).toHaveText(message);
  }
  expect(tv.posts('/api/logout-all')).toEqual([]);
});

for (const [name, reply, message] of [
  ['a wrong old PIN', { status: 403 }, 'PIN cũ chưa đúng'],
  ['a lost connection', 'drop', 'Không kết nối được TV'],
]) {
  test(`changing the PIN reports ${name} and stays signed in`, async ({ page }) => {
    const tv = await open(page, '#settings');
    tv.handlers['/api/logout-all'] = () => reply;
    await chooseLogout(page, 'Tất cả các máy');
    await changePin(page, '0000', '1357');
    await expect(page.locator('#pin-change-error')).toHaveText(message);
    await expect(page.locator('#settings-view')).toBeVisible();
    // Trang vẫn hỏi TV định kỳ: lượt hỏi sau không được xoá câu báo hay chữ đang nhập.
    await page.waitForTimeout(2500);
    await expect(page.locator('#pin-change-error')).toHaveText(message);
    await expect(page.getByLabel('PIN mới (4 đến 6 số)')).toHaveValue('1357');
  });
}

test('too many wrong old PINs sign this phone out', async ({ page }) => {
  const tv = await open(page, '#settings');
  tv.handlers['/api/logout-all'] = () => ({ status: 429 });
  await chooseLogout(page, 'Tất cả các máy');
  await changePin(page, '0000', '1357');
  await expect(page.locator('#login .error')).toContainText('Sai PIN cũ 5 lần');
});

test('a missing old PIN is not sent', async ({ page }) => {
  const tv = await open(page, '#settings');
  await chooseLogout(page, 'Tất cả các máy');
  for (const oldPin of ['', '12']) {
    await changePin(page, oldPin, '1357');
    await expect(page.locator('#pin-change-error')).toHaveText('Nhập PIN cũ (4 đến 6 số)');
  }
  expect(tv.posts('/api/logout-all')).toEqual([]);
});

test('a lost answer to the PIN change says the PIN may have changed', async ({ page }) => {
  const tv = await open(page, '#settings');
  tv.handlers['/api/logout-all'] = () => {
    tv.loggedIn = false; // TV đã đổi xong, chỉ câu trả lời là không về tới.
    return 'drop';
  };
  await chooseLogout(page, 'Tất cả các máy');
  await changePin(page, '2468', '1357');
  await expect(page.locator('#login')).toBeVisible();
  await expect(page.getByText('Có thể PIN đã đổi. Thử PIN mới trước.')).toBeVisible();
});

test('a refusal still shows after moving to another view', async ({ page }) => {
  const tv = await open(page, '#settings');
  let answer;
  tv.handlers['/api/logout-all'] = () => new Promise((resolve) => { answer = resolve; });
  await chooseLogout(page, 'Tất cả các máy');
  await changePin(page, '0000', '1357');
  await expect.poll(() => Boolean(answer)).toBe(true);
  await page.evaluate(() => { location.hash = '#today'; });
  await expect(page.locator('#today-view')).toBeVisible();
  answer({ status: 403 });
  await page.evaluate(() => { location.hash = '#settings'; });
  await expect(page.locator('#logout-error')).toHaveText('Chưa đổi được PIN: PIN cũ chưa đúng');
});

test('leaving the settings forgets the typed PINs', async ({ page }) => {
  await open(page, '#settings');
  await chooseLogout(page, 'Tất cả các máy');
  await page.getByLabel('PIN cũ').fill('2468');
  await page.evaluate(() => { location.hash = '#today'; });
  await page.evaluate(() => { location.hash = '#settings'; });
  await expect(button(page, 'Đăng xuất')).toBeVisible();
  await expect(page.locator('#old-pin')).toHaveValue('');
});

test('a phone already signed out is told the others are not', async ({ page }) => {
  const tv = await open(page, '#settings');
  tv.handlers['/api/logout-all'] = () => ({ status: 401 });
  await chooseLogout(page, 'Tất cả các máy');
  await changePin(page, '2468', '1357');
  await expect(page.locator('#login .error')).toContainText('các máy khác thì chưa');
});

// Hôm nay là T5 31/12/2026. Bắt đầu ghi từ 1/11; các ngày không nêu là TV không bật.
function records(tv) {
  const entry = (date, chi, allowed = 60, bonus = 0) => ({
    day: date,
    usedSec: { CHI: chi * 60, EM: 0 },
    allowedSec: { CHI: allowed * 60, EM: 3600 },
    bonusSec: { CHI: bonus * 60, EM: 0 },
  });
  tv.days = [
    entry('2026-11-01', 60),
    entry('2026-12-28', 60),
    entry('2026-12-29', 75, 75, 15),
    entry('2026-12-31', 30),
  ];
  tv.state.history = [day('2026-12-29', 75, 0), day('2026-12-31', 30, 0)];
}

const openWeek = async (page, setUp = records) => {
  const tv = await open(page, '#history', setUp);
  await button(page, 'Tuần').click();
  return tv;
};

test('the week counts a day the TV was off as zero and leaves today out of the average', async ({ page }) => {
  await openWeek(page);
  await expect(page.locator('#period-label')).toHaveText('28/12 – 3/1');
  // Thứ Hai 60, thứ Ba 75, thứ Tư 0; hôm nay 30 chỉ vào tổng.
  await expect(page.locator('#average')).toHaveText('45 phút');
  await expect(page.locator('#total')).toHaveText('2g45');
  await expect(page.locator('#idle-days')).toHaveText('1/3');
  await expect(page.locator('#out-days')).toHaveText('2/3');
  await expect(page.locator('#bonus-days')).toHaveText('1/3');
  await expect(page.locator('#bars button')).toHaveCount(4);
  await expect(page.locator('#bar-detail')).toHaveText('Hôm nay, T5 31/12: xem 30 phút · mức 1g00');

  await page.locator('#bars button').nth(2).click();
  await expect(page.locator('#bar-detail')).toHaveText('Hôm qua, T4 30/12: xem 0 phút · mức —');
});

test('a period is compared with the one before, as far as both are on record', async ({ page }) => {
  await openWeek(page);
  await expect(page.locator('#change')).toHaveText('↑ Tăng 45 phút so với kỳ trước');

  await button(page, 'Tháng').click();
  await button(page, 'Kỳ trước').click();
  await expect(page.locator('#period-label')).toHaveText('Tháng 11/2026');
  await expect(page.locator('#change')).toHaveText('Chưa có kỳ trước để so');
  await expect(page.locator('#average')).toHaveText('2 phút');
  // Không lùi quá ngày bắt đầu ghi.
  await expect(button(page, 'Kỳ trước')).toBeDisabled();
});

test('a year shows one column a month', async ({ page }) => {
  await open(page, '#history', records);
  await button(page, 'Năm').click();
  await expect(page.locator('#chart-title')).toHaveText('Trung bình ngày, theo tháng');
  await expect(page.locator('#bars button')).toHaveCount(2);
  await expect(page.locator('#first-bar')).toHaveText('T11/2026');
});

test('chosen dates can be typed in', async ({ page }) => {
  await open(page, '#history', records);
  await button(page, 'Tuỳ chọn').click();
  await page.locator('#from').fill('2026-12-28');
  await page.locator('#to').fill('2026-12-29');
  await expect(page.locator('#total')).toHaveText('2g15');
  await expect(page.locator('#bars button')).toHaveCount(2);
});

test('dates chosen the wrong way round change places', async ({ page }) => {
  await open(page, '#history', records);
  await button(page, 'Tuỳ chọn').click();
  await page.locator('#to').fill('2026-12-28');
  await page.locator('#from').fill('2026-12-29');
  await expect(page.locator('#from')).toHaveValue('2026-12-28');
  await page.locator('#from').fill('2026-11-01');
  await expect(page.locator('#to')).toHaveValue('2026-12-29');
});

test('opening the page straight on the history raises no error', async ({ page }) => {
  const errors = [];
  page.on('pageerror', (error) => errors.push(error.message));
  await open(page, '#history', records);
  await expect(page.locator('#total')).not.toHaveText('');
  expect(errors).toEqual([]);
});

test('the history can show the other kid', async ({ page }) => {
  await openWeek(page);
  await page.locator('#tabs').getByRole('button', { name: 'Sóc' }).click();
  await expect(page.locator('#total')).toHaveText('0 phút');
});

test('today keeps counting while the history is open', async ({ page }) => {
  const tv = await openWeek(page);
  await expect(page.locator('#total')).toHaveText('2g45');
  tv.state.history = [day('2026-12-29', 75, 0), day('2026-12-31', 40, 0)];
  await expect(page.locator('#total')).toHaveText('2g55');
});

test('the whole history is only asked for when its screen is open', async ({ page }) => {
  const tv = await open(page, '#settings');
  await expect.poll(() => tv.calls.some((call) => call.path === '/api/state')).toBe(true);
  expect(tv.calls.some((call) => call.path === '/api/history')).toBe(false);
});

test('the history can be downloaded as a file', async ({ page }) => {
  await open(page, '#history', records);
  await expect(page.getByRole('link', { name: 'Tải file (CSV)' })).toHaveAttribute('href', 'api/history.csv');
});

test('with a wrong TV clock no day is called today', async ({ page }) => {
  await openWeek(page, (tv) => { records(tv); tv.state.clockBehind = true; });
  await expect(page.locator('#bar-detail')).toContainText('T5 31/12');
  await expect(page.locator('#bar-detail')).not.toContainText('Hôm nay');
});
