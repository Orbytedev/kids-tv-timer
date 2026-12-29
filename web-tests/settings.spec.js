'use strict';
// Màn Cài đặt và Lịch sử xem.
const { test, expect } = require('@playwright/test');
const { FakeTv, kid } = require('./fake-tv');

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

test('signing out every phone asks first', async ({ page }) => {
  const tv = await open(page, '#settings');
  await button(page, 'Đăng xuất mọi máy').click();
  await button(page, 'Huỷ').click();
  expect(tv.posts('/api/logout-all')).toEqual([]);

  await button(page, 'Đăng xuất mọi máy').click();
  await button(page, 'Đăng xuất').click();
  await expect(page.locator('#login')).toBeVisible();
  expect(tv.posts('/api/logout-all')).toHaveLength(1);
});

test('a phone already signed out is told the others are not', async ({ page }) => {
  const tv = await open(page, '#settings');
  tv.handlers['/api/logout-all'] = () => ({ status: 401 });
  await button(page, 'Đăng xuất mọi máy').click();
  await button(page, 'Đăng xuất').click();
  await expect(page.locator('#login .error')).toContainText('các máy khác thì chưa');
});

test('the history counts a day the TV was off as zero', async ({ page }) => {
  await open(page, '#history');
  await expect(page.locator('#total-label')).toHaveText('Tổng 3 ngày');
  await expect(page.locator('#total')).toHaveText('1g30');
  await expect(page.locator('#average')).toHaveText('30 phút');
  await expect(page.locator('#detail-day')).toHaveText('Hôm nay, T5 31/12');
  await expect(page.locator('#detail-used')).toHaveText('30 phút');
  await expect(page.locator('#detail-rest')).toHaveText('30 phút');

  // Cột kế cuối là hôm qua, ngày TV không bật.
  await page.locator('#days button').nth(5).click();
  await expect(page.locator('#detail-day')).toHaveText('Hôm qua, T4 30/12');
  await expect(page.locator('#detail-used')).toHaveText('0 phút');
  await expect(page.locator('#detail-allowed')).toHaveText('—');
});

test('the history can show the other kid', async ({ page }) => {
  await open(page, '#history');
  await page.locator('#tabs').getByRole('button', { name: 'Sóc' }).click();
  await expect(page.locator('#total')).toHaveText('0 phút');
});

test('with a wrong TV clock no day is called today', async ({ page }) => {
  await open(page, '#history', (tv) => { tv.state.clockBehind = true; });
  await expect(page.locator('#detail-day')).toHaveText('T5 31/12');
});
