'use strict';
// Màn Hôm nay: xem trạng thái TV và điều khiển.
const { test, expect } = require('@playwright/test');
const { FakeTv, kid } = require('./fake-tv');

async function open(page, state = {}) {
  const tv = new FakeTv();
  Object.assign(tv.state, state);
  await tv.open(page);
  await expect(page.getByRole('heading', { name: 'Giờ xem hôm nay' })).toBeVisible();
  return tv;
}

const button = (page, name) => page.getByRole('button', { name, exact: true });
const toast = (page) => page.locator('#toast-text');

const SESSIONS = [
  ['CHOOSING', [], 'Đang chọn người xem', 'Chọn bé để bắt đầu tính giờ.'],
  ['WAITING_APPROVAL', ['CHI'], 'TV đang chờ duyệt', 'Trả lời yêu cầu ở bên dưới.'],
  ['WATCHING', ['EM'], 'Sóc đang xem', 'Giờ xem đang trừ cho Sóc.'],
  ['TIME_UP', ['CHI'], 'Hết giờ', 'Thêm giờ, hoặc chọn bé còn giờ.'],
  ['LOCKED', [], 'TV đang khoá', 'Mở khoá để xem tiếp.'],
  ['BEDTIME', [], 'Đến giờ đi ngủ, TV đang khoá', 'Mở khoá để xem tiếp, chỉ cho tối nay.'],
  ['PARENT_MODE', [], 'Đang ở chế độ bố mẹ', 'Chế độ bố mẹ: không trừ giờ, vẫn khoá TV được.'],
];

for (const [session, viewers, status, hint] of SESSIONS) {
  test(`${session} is described`, async ({ page }) => {
    await open(page, { session, viewers });
    await expect(page.locator('#status')).toHaveText(status);
    await expect(page.locator('#hint')).toHaveText(hint);
  });
}

test('each kid shows the time left, rounded up, and the time watched', async ({ page }) => {
  await open(page, { kids: [kid('CHI', 'Coca', { remainingSec: 61 }), kid('EM', 'Sóc', { remainingSec: 3900 })] });
  const cards = page.locator('#kids .card');
  await expect(cards.nth(0).locator('.left')).toHaveText('2 phút');
  await expect(cards.nth(0)).toContainText('Đã xem 30 phút / 1g00');
  await expect(cards.nth(1).locator('.left')).toHaveText('1g05');
  await expect(page.locator('#day-kind')).toHaveText('Thứ Năm · mức ngày thường');
});

test('picking a kid on the phone tells the TV', async ({ page }) => {
  const tv = await open(page);
  await page.locator('#viewers').getByRole('button', { name: 'Sóc' }).click();
  await expect.poll(() => tv.commands).toEqual([{ type: 'SWITCH_VIEWER', child: 'EM' }]);
});

test('a TV that cannot switch kids says so', async ({ page }) => {
  const tv = await open(page);
  tv.handlers['/api/command'] = () => ({ status: 409, data: { reason: 'NOT_ALLOWED_NOW' } });
  await page.locator('#viewers').getByRole('button', { name: 'Coca' }).click();
  await expect(page.locator('#command-error')).toContainText('TV chưa đổi được bé');
});

test('added time can be undone', async ({ page }) => {
  const tv = await open(page);
  await button(page, 'Thêm 15 phút cho Coca').click();
  await expect(toast(page)).toHaveText('Đã thêm 15 phút cho Coca');
  await button(page, 'Hoàn tác').click();
  await expect.poll(() => tv.commands).toEqual([
    { type: 'ADJUST_TIME', child: 'CHI', deltaMin: 15 },
    { type: 'ADJUST_TIME', child: 'CHI', deltaMin: -15 },
  ]);
});

test('taking more than is left undoes exactly what was taken', async ({ page }) => {
  const tv = await open(page, { kids: [kid('CHI', 'Coca', { remainingSec: 290 }), kid('EM', 'Sóc')] });
  tv.handlers['/api/command'] = (call) => {
    if (call.body.type === 'ADJUST_TIME') tv.state.kids[0].remainingSec = 0;
    return { data: tv.state };
  };
  await button(page, 'Bớt 15 phút của Coca').click();
  await expect(toast(page)).toHaveText('Đã bớt 5 phút của Coca');
  await expect(button(page, 'Bớt 15 phút của Coca')).toBeDisabled();
  await button(page, 'Hoàn tác').click();
  await expect.poll(() => tv.commands.at(-1)).toEqual({ type: 'RESTORE_TIME', child: 'CHI', seconds: 290 });
});

test('15 minutes counted to the wrong kid can be moved, and moved back', async ({ page }) => {
  const tv = await open(page);
  await button(page, 'Tính nhầm bé?').click();
  await button(page, 'Coca → Sóc').click();
  await expect(toast(page)).toHaveText('Đã chuyển 15 phút');
  await expect(page.locator('#move')).toBeHidden();
  await button(page, 'Hoàn tác').click();
  await expect.poll(() => tv.commands).toEqual([
    { type: 'TRANSFER_USED', from: 'CHI', to: 'EM', minutes: 15 },
    { type: 'TRANSFER_USED', from: 'EM', to: 'CHI', minutes: 15 },
  ]);
});

for (const [reason, text] of [
  ['RECEIVER_NOT_ENOUGH', 'Bé nhận không đủ 15 phút'],
  ['NOT_ENOUGH_USED', 'Bé này chưa xem đủ 15 phút'],
]) {
  test(`a refused transfer says why: ${reason}`, async ({ page }) => {
    const tv = await open(page);
    tv.handlers['/api/command'] = () => ({ status: 409, data: { reason } });
    await button(page, 'Tính nhầm bé?').click();
    await button(page, 'Sóc → Coca').click();
    await expect(page.locator('#transfer-error')).toHaveText(text);
    await expect(page.locator('#toast')).toBeHidden();
  });
}

for (const [name, type] of [['Đồng ý', 'APPROVE'], ['Chưa được', 'DENY']]) {
  test(`a kid asking to watch can be answered: ${type}`, async ({ page }) => {
    const tv = await open(page, { session: 'WAITING_APPROVAL', viewers: ['CHI'] });
    await expect(page.locator('#ask-text')).toHaveText('Coca xin được xem TV');
    await button(page, name).click();
    await expect.poll(() => tv.commands).toEqual([{ type }]);
  });
}

for (const [session, name, type] of [
  ['CHOOSING', 'Khoá TV ngay', 'LOCK_NOW'],
  ['LOCKED', 'Mở khoá TV', 'UNLOCK'],
  ['BEDTIME', 'Mở khoá TV', 'UNLOCK'],
  ['CHOOSING', 'Chế độ bố mẹ', 'ENTER_PARENT_MODE'],
  ['PARENT_MODE', 'Tắt chế độ bố mẹ', 'EXIT_PARENT_MODE'],
]) {
  test(`"${name}" in ${session} sends ${type}`, async ({ page }) => {
    const tv = await open(page, { session });
    await button(page, name).click();
    await expect.poll(() => tv.commands).toEqual([{ type }]);
  });
}

test('a wrong TV clock offers to reset today, and says when the TV cannot yet', async ({ page }) => {
  const tv = await open(page, { clockBehind: true });
  await expect(page.getByText('Giờ trên TV đang sai')).toBeVisible();
  await expect(page.locator('#day-kind')).toHaveText('');
  tv.handlers['/api/command'] = () => ({ status: 409, data: { reason: 'NOT_ALLOWED_NOW' } });
  await button(page, 'Làm mới quỹ hôm nay').click();
  await expect(page.locator('#reset-error')).toContainText('TV chưa lấy được giờ đúng');
  expect(tv.commands).toEqual([{ type: 'RESET_DAY' }]);
});

test('a lost connection is shown, and cleared when the TV is back', async ({ page }) => {
  const tv = await open(page);
  tv.down = true;
  await expect(page.locator('#lost')).toBeVisible();
  tv.down = false;
  await expect(page.locator('#lost')).toBeHidden();
});

test('a command that does not reach the TV is shown', async ({ page }) => {
  const tv = await open(page);
  tv.handlers['/api/command'] = () => 'drop';
  await button(page, 'Khoá TV ngay').click();
  await expect(page.locator('#lost')).toBeVisible();
});

test('old numbers cannot be pressed after the page was in the background', async ({ page }) => {
  const tv = await open(page);
  const hide = (hidden) => page.evaluate((value) => {
    Object.defineProperty(document, 'hidden', { configurable: true, get: () => value });
    document.dispatchEvent(new Event('visibilitychange'));
  }, hidden);
  await hide(true);
  await expect(button(page, 'Khoá TV ngay')).toBeDisabled();

  let answer;
  tv.handlers['/api/state'] = () => new Promise((resolve) => { answer = resolve; });
  await hide(false);
  await expect.poll(() => Boolean(answer)).toBe(true);
  await expect(button(page, 'Khoá TV ngay')).toBeDisabled();
  answer({ data: tv.state });
  await expect(button(page, 'Khoá TV ngay')).toBeEnabled();
});
