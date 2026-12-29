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
