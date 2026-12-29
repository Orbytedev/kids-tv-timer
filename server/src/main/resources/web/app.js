'use strict';

const POLL_MS = 2000;
const TIMEOUT_MS = 5000;
const STEP_MIN = 15;
const MAX_LIMIT_MIN = 1440;
// Giờ đi ngủ tính bằng phút từ 0 giờ; TV nhận từ 12:00, trang chỉnh từng 15 phút tới 23:45.
const BEDTIME = { first: 12 * 60, start: 21 * 60, last: 23 * 60 + 45 };

const KIDS = { CHI: { name: 'Coca', label: 'Coca (6 tuổi)' }, EM: { name: 'Sóc', label: 'Sóc (2 tuổi)' } };
const REJECTIONS = {
  RECEIVER_NOT_ENOUGH: 'Bé nhận không đủ 15 phút',
  NOT_ENOUGH_USED: 'Bé này chưa xem đủ 15 phút',
};
const OFFLINE = 'Không kết nối được TV';

const $ = (id) => document.getElementById(id);

let screen = null;
let state = null;
let busy = false;
// Đúng từ lúc trang bị ẩn tới khi nhận được trạng thái mới: chưa cho bấm trên số cũ.
let stale = false;
let timer = null;
// Tăng mỗi lần trạng thái có thể đã đổi, để câu trả lời cũ tới muộn không đè lên trạng thái mới.
let version = 0;

async function api(path, body) {
  // Không dùng AbortSignal.timeout: điện thoại cũ (trước iOS 16) không có.
  const abort = new AbortController();
  const options = { credentials: 'same-origin', cache: 'no-store', signal: abort.signal };
  if (body) {
    options.method = 'POST';
    options.headers = { 'Content-Type': 'application/json' };
    options.body = JSON.stringify(body);
  }
  const deadline = setTimeout(() => abort.abort(), TIMEOUT_MS);
  try {
    const response = await fetch(path, options);
    const data = response.headers.get('Content-Type')?.includes('json') ? await response.json() : null;
    return { status: response.status, data };
  } finally {
    clearTimeout(deadline);
  }
}

function show(name) {
  screen = name;
  for (const id of ['offline', 'login', 'setup', 'totp', 'control']) $(id).hidden = id !== name;
  if (name !== 'control') clearTimeout(timer);
}

// ---- Vào trang, đăng nhập, cài đặt lần đầu ----

async function boot() {
  try {
    const status = await api('/api/status');
    if (status.status !== 200) throw new Error('status ' + status.status);
    if (!status.data.pinSet) return show('setup');
    const current = await api('/api/state');
    if (current.status === 401) return show('login');
    if (current.status !== 200) throw new Error('state ' + current.status);
    openControl(current.data);
  } catch {
    show('offline');
    setTimeout(boot, POLL_MS);
  }
}

function submitForm(form, send) {
  form.addEventListener('submit', async (event) => {
    event.preventDefault();
    const error = form.querySelector('.error');
    const button = form.querySelector('button.primary');
    error.textContent = '';
    button.disabled = true;
    try {
      error.textContent = await send() ?? '';
    } catch {
      error.textContent = OFFLINE;
    }
    button.disabled = false;
  });
}

const retryText = (data) => `Thử lại sau ${Math.max(1, Math.ceil((data?.retryAfterSec ?? 60) / 60))} phút`;

// Ô mã xác thực chỉ hiện khi cần: khi PIN bị khoá, hoặc bố mẹ tự mở.
function showTotpField() {
  $('totp-field').hidden = false;
  $('use-totp').hidden = true;
}

$('use-totp').addEventListener('click', showTotpField);

submitForm($('login'), async () => {
  const body = { pin: $('pin').value };
  const code = $('totp-code').value.trim();
  if (!$('totp-field').hidden && code) body.code = code;
  const result = await api('/api/login', body);
  if (result.status === 429) {
    showTotpField();
    if (!body.code) return retryText(result.data) + ', hoặc nhập thêm mã xác thực';
    // Lượt khoá của mã tách riêng với PIN: bỏ mã đi thì lần bấm sau thử chỉ bằng PIN.
    $('totp-code').value = '';
    return `Đăng nhập bằng mã đang bị khoá. ${retryText(result.data)}, hoặc để trống mã và thử chỉ bằng PIN.`;
  }
  if (result.status !== 204) return body.code ? 'PIN hoặc mã chưa đúng. Mỗi mã chỉ dùng được một lần.' : 'PIN chưa đúng';
  $('pin').value = '';
  $('totp-code').value = '';
  await boot();
});

submitForm($('setup'), async () => {
  const pin = $('new-pin').value;
  if (!/^\d{4,6}$/.test(pin)) return 'PIN phải có 4 đến 6 số';
  const result = await api('/api/setup', { code: $('code').value, pin });
  if (result.status === 429) return retryText(result.data);
  if (result.status !== 204) {
    // TV cũng từ chối khi đã có PIN (bố mẹ kia vừa tạo): khi đó chuyển sang đăng nhập.
    const status = await api('/api/status');
    if (status.data?.pinSet) return boot();
    return 'Mã trên TV chưa đúng';
  }
  await openTotp();
});

async function openTotp() {
  const result = await api('/api/totp');
  if (result.status === 401) return show('login');
  if (result.status !== 200) throw new Error('totp ' + result.status);
  $('totp-uri').href = result.data.uri;
  $('totp-secret').textContent = result.data.secret;
  show('totp');
  window.scrollTo(0, 0);
}

$('totp-open').addEventListener('click', () => openTotp().catch(() => { $('status').textContent = OFFLINE; }));
$('totp-done').addEventListener('click', boot);

// ---- Trang điều khiển ----

function openControl(data) {
  show('control');
  render(data);
  schedulePoll();
}

function schedulePoll() {
  clearTimeout(timer);
  if (screen === 'control' && !document.hidden) timer = setTimeout(poll, POLL_MS);
}

async function poll() {
  clearTimeout(timer);
  if (screen !== 'control' || document.hidden) return;
  if (busy) return schedulePoll();
  const asked = ++version;
  try {
    const result = await api('/api/state');
    if (asked !== version) return; // đã có yêu cầu mới hơn, nó sẽ hẹn lần sau
    if (result.status === 401) return show('login');
    if (result.status !== 200) throw new Error('state ' + result.status);
    render(result.data);
  } catch {
    if (asked !== version) return;
    $('status').textContent = OFFLINE;
  }
  schedulePoll();
}

async function send(command) {
  if (busy) return;
  busy = true;
  version++;
  clearTimeout(timer);
  $('transfer-error').textContent = '';
  $('reset-error').textContent = '';
  $('logout-error').textContent = '';
  setDisabled();
  let offline = false;
  try {
    const result = await api('/api/command', command);
    if (result.status === 401) return show('login');
    if (result.status === 200) {
      render(result.data);
    } else if (result.status === 409) {
      if (command.type === 'TRANSFER_USED') $('transfer-error').textContent = REJECTIONS[result.data?.reason] ?? '';
      // TV từ chối làm mới quỹ khi nó chưa đồng bộ được giờ.
      if (command.type === 'RESET_DAY') $('reset-error').textContent = 'TV chưa lấy được giờ đúng. Chờ một lát rồi bấm lại.';
    } else {
      throw new Error('command ' + result.status);
    }
  } catch {
    offline = true;
    $('status').textContent = OFFLINE;
  } finally {
    busy = false;
    // Ô đánh dấu đã tự đổi khi chạm: trả về đúng trạng thái TV, phòng khi lệnh không tới nơi.
    $('approval').checked = state.approvalRequired;
    $('bedtime-on').checked = state.bedtimeMin != null;
    setDisabled();
  }
  // Mất kết nối thì để câu báo đó đứng tới lần hỏi sau.
  if (offline) schedulePoll(); else await poll();
}

function setDisabled() {
  for (const control of $('control').querySelectorAll('button:not(#totp-open), input')) {
    control.disabled = busy || stale || control.dataset.off === 'true';
  }
}

const viewerNames = (viewers) => viewers.map((id) => KIDS[id].name).join(' và ');

function statusText({ session, viewers }) {
  switch (session) {
    case 'WAITING_APPROVAL': return 'TV đang chờ duyệt';
    case 'WATCHING': return 'Đang tính giờ cho ' + viewerNames(viewers);
    case 'LOCKED': return 'TV đang khoá';
    case 'BEDTIME': return 'Đến giờ đi ngủ, TV đang khoá';
    case 'PARENT_MODE': return 'Chế độ bố mẹ, không tính giờ';
    case 'TIME_UP': return 'Hết giờ';
    default: return 'Đang chọn người xem';
  }
}

function leftText(seconds) {
  const minutes = Math.ceil(seconds / 60);
  if (minutes < 60) return `Còn ${minutes} phút`;
  const rest = minutes % 60;
  return `Còn ${Math.floor(minutes / 60)} giờ` + (rest ? ` ${rest} phút` : '');
}

const limitText = (minutes) => `${Math.floor(minutes / 60)}g${String(minutes % 60).padStart(2, '0')}`;

// Số phút đã xem, làm tròn xuống để khớp với số "Còn ... phút" đã làm tròn lên.
function watchedText(seconds) {
  const minutes = Math.floor(seconds / 60);
  if (minutes < 60) return `${minutes} phút`;
  return `${Math.floor(minutes / 60)}g${String(minutes % 60).padStart(2, '0')}`;
}

const DAY_MS = 24 * 60 * 60 * 1000;
const WEEKDAYS = ['CN', 'T2', 'T3', 'T4', 'T5', 'T6', 'T7'];

// today là null khi đồng hồ TV đang sai: lúc đó không biết ngày nào là hôm nay.
function dayName(time, today) {
  if (time === today) return 'Hôm nay';
  if (today !== null && time === today - DAY_MS) return 'Hôm qua';
  const date = new Date(time);
  return `${WEEKDAYS[date.getUTCDay()]} ${date.getUTCDate()}/${date.getUTCMonth() + 1}`;
}

function element(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined) node.textContent = text;
  return node;
}

function button(className, text, onClick) {
  const node = element('button', className, text);
  node.type = 'button';
  node.addEventListener('click', onClick);
  return node;
}

// Thẻ của từng bé và các dòng mức ngày chỉ dựng một lần, sau đó chỉ cập nhật chữ, để không mất focus mỗi 2 giây.
const cards = {};
const limitRows = [];

function buildKid(id) {
  const card = element('div', 'card kid-' + id.toLowerCase());
  const head = element('div', 'kid-head');
  const left = element('span', 'left');
  head.append(element('span', 'name', KIDS[id].label), left);
  const bar = element('div', 'bar');
  bar.setAttribute('aria-hidden', 'true');
  const fill = element('div');
  bar.append(fill);
  const row = element('div', 'row');
  const adjust = (deltaMin) => () => send({ type: 'ADJUST_TIME', child: id, deltaMin });
  row.append(
    button('outline', `− ${STEP_MIN} phút`, adjust(-STEP_MIN)),
    button('solid', `+ ${STEP_MIN} phút`, adjust(STEP_MIN)),
  );
  card.append(head, bar, row);
  $('kids').append(card);

  for (const [key, dayName] of [['weekdayMin', 'ngày thường'], ['weekendMin', 'cuối tuần']]) {
    const name = `${KIDS[id].name} · ${dayName}`;
    const line = element('div', 'limit');
    const value = element('span', 'value');
    const change = (delta) => () => {
      const kid = state.kids.find((k) => k.id === id);
      const next = { weekdayMin: kid.weekdayMin, weekendMin: kid.weekendMin };
      next[key] = Math.min(MAX_LIMIT_MIN, Math.max(0, next[key] + delta));
      send({ type: 'SET_LIMIT', child: id, ...next });
    };
    const minus = button('outline', '−', change(-STEP_MIN));
    const plus = button('outline', '+', change(STEP_MIN));
    minus.setAttribute('aria-label', 'Bớt ' + name);
    plus.setAttribute('aria-label', 'Thêm ' + name);
    line.append(element('span', 'name', name), minus, value, plus);
    $('limits').append(line);
    limitRows.push({ id, key, value, minus, plus });
  }
  cards[id] = { left, fill };
}

let shownHistory = '';

function renderHistory(history, clockBehind) {
  const key = JSON.stringify([history, clockBehind]);
  if (key === shownHistory) return;
  shownHistory = key;
  // Ngày TV không bật không có trong dữ liệu: vẫn hiện, với 0 phút.
  const used = new Map(history.map((entry) => [Date.parse(entry.day), entry.usedSec]));
  const today = Date.parse(history[history.length - 1].day);
  const days = [];
  for (let time = today; time >= Date.parse(history[0].day); time -= DAY_MS) days.push(time);
  const ids = Object.keys(KIDS);
  const seconds = (time, id) => used.get(time)?.[id] ?? 0;
  // Mọi thanh chung một thang, để so được ngày này với ngày kia và bé này với bé kia.
  const longest = Math.max(60 * 60, ...history.flatMap((entry) => ids.map((id) => entry.usedSec[id])));

  $('history').replaceChildren(...days.map((time) => {
    const item = element('li');
    item.append(element('span', 'day', dayName(time, clockBehind ? null : today)));
    for (const id of ids) {
      const line = element('div', 'watched kid-' + id.toLowerCase());
      const track = element('span', 'track');
      track.setAttribute('aria-hidden', 'true');
      const fill = element('span');
      fill.style.width = (seconds(time, id) / longest) * 100 + '%';
      track.append(fill);
      line.append(element('span', 'name', KIDS[id].name), track, element('span', 'value', watchedText(seconds(time, id))));
      item.append(line);
    }
    return item;
  }));
  // Cộng số phút đã làm tròn của từng ngày, để tổng khớp với các dòng.
  const total = (id) => days.reduce((sum, time) => sum + Math.floor(seconds(time, id) / 60) * 60, 0);
  const totals = ids.map((id) => `${KIDS[id].name} ${watchedText(total(id))}`);
  $('history-total').textContent = `Tổng ${days.length} ngày: ${totals.join(' · ')}`;
}

const isLocked = ({ session }) => session === 'LOCKED' || session === 'BEDTIME';

function renderBedtime({ bedtimeMin, bedtimeSkipped }) {
  const on = bedtimeMin != null;
  $('bedtime-on').checked = on;
  $('bedtime-row').hidden = !on;
  $('bedtime-note').hidden = !bedtimeSkipped;
  if (!on) return;
  $('bedtime').textContent = `${Math.floor(bedtimeMin / 60)}:${String(bedtimeMin % 60).padStart(2, '0')}`;
  $('bedtime-earlier').dataset.off = bedtimeMin <= BEDTIME.first;
  $('bedtime-later').dataset.off = bedtimeMin >= BEDTIME.last;
}

function render(data) {
  state = data;
  // Câu trả lời tới lúc trang đang ẩn thì có thể đã cũ khi trang hiện lại.
  if (!document.hidden) stale = false;
  for (const kid of data.kids) {
    if (!cards[kid.id]) buildKid(kid.id);
    const { left, fill } = cards[kid.id];
    left.textContent = leftText(kid.remainingSec);
    const full = kid.limitTodayMin * 60;
    const share = full > 0 ? kid.remainingSec / full : Number(kid.remainingSec > 0);
    fill.style.width = Math.min(100, Math.round(share * 100)) + '%';
  }
  for (const row of limitRows) {
    const minutes = data.kids.find((k) => k.id === row.id)[row.key];
    row.value.textContent = limitText(minutes);
    row.minus.dataset.off = minutes <= 0;
    row.plus.dataset.off = minutes >= MAX_LIMIT_MIN;
  }
  renderHistory(data.history, data.clockBehind);
  $('status').textContent = statusText(data);
  $('clock').hidden = !data.clockBehind;
  $('ask').hidden = data.session !== 'WAITING_APPROVAL';
  $('ask-text').textContent = `${viewerNames(data.viewers)} xin được xem TV`;
  $('lock').textContent = isLocked(data) ? 'Mở khoá TV' : 'Khoá ngay';
  renderBedtime(data);
  $('parent').textContent = data.session === 'PARENT_MODE' ? 'Thoát bố mẹ' : 'Chế độ bố mẹ';
  $('approval').checked = data.approvalRequired;
  setDisabled();
}

$('logout-all').addEventListener('click', async () => {
  if (!window.confirm('Đăng xuất mọi điện thoại, kể cả máy này? Lần sau phải nhập lại PIN.')) return;
  $('logout-error').textContent = '';
  try {
    const result = await api('/api/logout-all', {});
    if (result.status !== 204 && result.status !== 401) throw new Error('logout ' + result.status);
    version++; // bỏ câu trả lời trạng thái đang trên đường về
    show('login');
    // 401: máy này đã bị đăng xuất từ trước, nên chưa đăng xuất được máy nào khác.
    $('login').querySelector('.error').textContent = result.status === 401
      ? 'Máy này đã bị đăng xuất, các máy khác thì chưa. Đăng nhập lại rồi bấm "Đăng xuất mọi máy".'
      : '';
  } catch {
    $('logout-error').textContent = OFFLINE;
  }
});
$('approve').addEventListener('click', () => send({ type: 'APPROVE' }));
$('deny').addEventListener('click', () => send({ type: 'DENY' }));
$('reset').addEventListener('click', () => send({ type: 'RESET_DAY' }));
$('lock').addEventListener('click', () => send({ type: isLocked(state) ? 'UNLOCK' : 'LOCK_NOW' }));
$('parent').addEventListener('click', () =>
  send({ type: state.session === 'PARENT_MODE' ? 'EXIT_PARENT_MODE' : 'ENTER_PARENT_MODE' }));
$('chi-em').addEventListener('click', () => send({ type: 'TRANSFER_USED', from: 'CHI', to: 'EM', minutes: STEP_MIN }));
$('em-chi').addEventListener('click', () => send({ type: 'TRANSFER_USED', from: 'EM', to: 'CHI', minutes: STEP_MIN }));
$('approval').addEventListener('change', (event) => {
  const on = event.target.checked;
  if (busy) event.target.checked = !on;
  else send({ type: 'SET_APPROVAL_REQUIRED', on });
});

const setBedtime = (bedtimeMin) => send({ type: 'SET_BEDTIME', on: true, bedtimeMin });
const moveBedtime = (delta) => () =>
  setBedtime(Math.min(BEDTIME.last, Math.max(BEDTIME.first, state.bedtimeMin + delta)));
$('bedtime-earlier').addEventListener('click', moveBedtime(-STEP_MIN));
$('bedtime-later').addEventListener('click', moveBedtime(STEP_MIN));
$('bedtime-on').addEventListener('change', (event) => {
  const on = event.target.checked;
  if (busy) event.target.checked = !on;
  else if (on) setBedtime(BEDTIME.start);
  else send({ type: 'SET_BEDTIME', on: false });
});

document.addEventListener('visibilitychange', () => {
  if (!document.hidden) return poll();
  clearTimeout(timer);
  version++; // bỏ câu trả lời đang trên đường về
  stale = true;
  setDisabled();
});

boot();
