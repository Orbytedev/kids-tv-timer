'use strict';

const POLL_MS = 2000;
// Tìm TV lâu hơn chừng này mà chưa được thì báo chưa tìm thấy. Vẫn tiếp tục tìm ngầm.
const NOT_FOUND_MS = 8000;
const TIMEOUT_MS = 5000;
// Đăng nhập chờ lâu hơn: báo lỗi sớm thì phải bấm lại, còn gửi lại thì PIN sai có thể bị đếm hai lần.
const LOGIN_TIMEOUT_MS = 15000;
const STEP_MIN = 15;
const MAX_LIMIT_MIN = 1440;
// Giờ đi ngủ tính bằng phút từ 0 giờ; TV nhận từ 12:00, trang chỉnh từng 15 phút tới 23:45.
const BEDTIME = { first: 12 * 60, start: 21 * 60, last: 23 * 60 + 45 };

const KIDS = { CHI: { name: 'Coca' }, EM: { name: 'Sóc' } };
const TOAST_MS = 6000;
const REJECTIONS = {
  RECEIVER_NOT_ENOUGH: 'Bé nhận không đủ 15 phút',
  NOT_ENOUGH_USED: 'Bé này chưa xem đủ 15 phút',
};
const OFFLINE = 'Không kết nối được TV';
const LOGIN_LEAD = 'Nhập PIN một lần, điện thoại này sẽ được nhớ.';

const $ = (id) => document.getElementById(id);

let screen = null;
let state = null;
let busy = false;
// Đúng từ lúc trang bị ẩn tới khi nhận được trạng thái mới: chưa cho bấm trên số cũ.
let stale = false;
let timer = null;
// Tăng mỗi lần trạng thái có thể đã đổi, để câu trả lời cũ tới muộn không đè lên trạng thái mới.
let version = 0;

// Bản của trang này, TV ghi vào HTML. Điện thoại giữ trang lại để mở cho nhanh, nên TV cập nhật
// thì trang phải tự nhận ra mình đã cũ và tải lại.
let pageVersion = document.querySelector('meta[name="app-version"]')?.content || null;
let refreshing = false;

function reloadIfUpdated(response) {
  const served = response.headers.get('X-App-Version');
  if (!served) return;
  if (!pageVersion) pageVersion = served;
  else if (served !== pageVersion) refreshPage(served);
}

async function refreshPage(served) {
  // Mỗi bản chỉ tải lại một lần, phòng khi trình duyệt vẫn đưa ra trang cũ.
  if (refreshing || sessionStorage.getItem('reloadedFor') === served) return;
  refreshing = true;
  try {
    // Thay luôn bản đang giữ, không thì lần mở sau lại gặp trang cũ.
    const response = await fetch(location.pathname, { cache: 'reload' });
    if (!response.ok) throw new Error('page ' + response.status);
  } catch {
    refreshing = false;
    return;
  }
  sessionStorage.setItem('reloadedFor', served);
  location.reload();
}

async function api(path, body, timeout = TIMEOUT_MS) {
  // Không dùng AbortSignal.timeout: điện thoại cũ (trước iOS 16) không có.
  const abort = new AbortController();
  const options = { credentials: 'same-origin', cache: 'no-store', signal: abort.signal };
  if (body) {
    options.method = 'POST';
    options.headers = { 'Content-Type': 'application/json' };
    options.body = JSON.stringify(body);
  }
  const deadline = setTimeout(() => abort.abort(), timeout);
  try {
    const response = await fetch(path, options);
    reloadIfUpdated(response);
    const data = response.headers.get('Content-Type')?.includes('json') ? await response.json() : null;
    return { status: response.status, data };
  } finally {
    clearTimeout(deadline);
  }
}

// Đúng khi đã gửi đổi PIN mà không nhận được câu trả lời: TV có thể đã đổi rồi.
let pinMaybeChanged = false;

function show(name) {
  screen = name;
  if (name === 'login' && pinMaybeChanged) $('login-lead').textContent = 'Có thể PIN đã đổi. Thử PIN mới trước.';
  // Đã vào được màn khác: lần mất TV sau tính giờ lại từ đầu.
  if (name !== 'finding') {
    searchingSince = null;
    clearTimeout(lostTimer);
  }
  for (const id of ['finding', 'login', 'setup', 'totp', 'control']) $(id).hidden = id !== name;
  if (name !== 'control') {
    clearTimeout(timer);
    hideToast();
  }
}

// ---- Vào trang, đăng nhập, cài đặt lần đầu ----

// Màn chờ có ba kiểu: đang tìm, chưa tìm thấy, và TV có trả lời nhưng báo lỗi.
const PROBLEMS = {
  lost: ['Chưa tìm thấy TV', 'Kiểm tra TV đã bật và cùng mạng Wi-Fi.'],
  error: ['TV đang gặp lỗi', 'Đợi một lát rồi tìm lại. Vẫn lỗi thì tắt TV rồi bật lại.'],
};

// Lúc bắt đầu tìm TV; null là không đang tìm.
let searchingSince = null;
let booting = false;
let bootTimer = null;
let lostTimer = null;

function showFinding(problem) {
  $('finding').classList.toggle('failed', Boolean(problem));
  $('searching').hidden = Boolean(problem);
  $('not-found').hidden = !problem;
  if (!problem) return;
  const [title, advice] = PROBLEMS[problem];
  // Gán lại cùng một chữ cũng làm trình đọc màn hình đọc lại, nên chỉ gán khi đổi.
  for (const [tag, text] of [['strong', title], ['p', advice]]) {
    const node = $('not-found').querySelector(tag);
    if (node.textContent !== text) node.textContent = text;
  }
}

// Đổi màn bằng hẹn giờ riêng: một lượt gọi bị treo thì tới lúc nó hết giờ đã quá 8 giây.
function startCount() {
  searchingSince = Date.now();
  clearTimeout(lostTimer);
  lostTimer = setTimeout(() => showFinding('lost'), NOT_FOUND_MS);
}

function startSearching() {
  startCount();
  showFinding(null);
}

// Đánh dấu lỗi do TV trả về, khác với không gọi được tới TV.
function answeredError(what, status) {
  const error = new Error(what + ' ' + status);
  error.answered = true;
  return error;
}

async function boot() {
  if (booting) return;
  booting = true;
  clearTimeout(bootTimer);
  if (searchingSince === null) startSearching();
  try {
    const status = await api('/api/status');
    if (status.status !== 200) throw answeredError('status', status.status);
    if (!status.data.pinSet) return show('setup');
    const current = await api('/api/state');
    if (current.status === 401) return show('login');
    if (current.status !== 200) throw answeredError('state', current.status);
    openControl(current.data);
  } catch (error) {
    if (searchingSince === null) startSearching();
    if (error.answered) {
      // TV còn trả lời: 8 giây "chưa tìm thấy" tính từ lần trả lời cuối này.
      startCount();
      showFinding('error');
    } else {
      showFinding(Date.now() - searchingSince >= NOT_FOUND_MS ? 'lost' : null);
    }
    show('finding');
    bootTimer = setTimeout(boot, POLL_MS);
    return;
  } finally {
    booting = false;
  }
}

// Gán đè nút của đoạn dự phòng trong index.html: từ đây không cần tải lại cả trang.
clearTimeout(appFallback);
$('retry').onclick = () => {
  startSearching();
  boot();
};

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

// Màn đăng nhập không hỏi TV định kỳ, nên lần gửi đầu sau một lúc để yên hay hỏng (TV đóng kết nối rảnh
// sau 45 giây, điện thoại phải nối lại). Hỏi thử một câu vô hại trước để đường tới TV thông rồi mới gửi PIN.
const wake = () => api('/api/status').catch(() => {});
$('pin').addEventListener('focus', wake);

// Vẫn lỗi mạng thì gửi lại một lần.
// Quá giờ thì không gửi lại: TV có thể đã nhận, PIN sai sẽ bị đếm hai lần. Có mã xác thực cũng vậy,
// vì mã chỉ dùng được một lần.
const login = (body) => api('/api/login', body, LOGIN_TIMEOUT_MS).catch((error) => {
  if (error.name === 'AbortError' || body.code) throw error;
  return api('/api/login', body, LOGIN_TIMEOUT_MS);
});

submitForm($('login'), async () => {
  const body = { pin: $('pin').value };
  const code = $('totp-code').value.trim();
  if (!$('totp-field').hidden && code) body.code = code;
  await wake();
  const result = await login(body);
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
  pinMaybeChanged = false;
  $('login-lead').textContent = LOGIN_LEAD;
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

$('totp-open').addEventListener('click', () => openTotp().catch(() => { $('logout-error').textContent = OFFLINE; }));
$('totp-done').addEventListener('click', boot);

// ---- Trang điều khiển ----

function openControl(data) {
  show('control');
  showView();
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
    pinMaybeChanged = false; // còn đăng nhập tức là PIN chưa đổi
    render(result.data);
    if (location.hash === '#settings') checkUpdate();
  } catch {
    if (asked !== version) return;
    showOffline();
  }
  schedulePoll();
}

// Trả về true khi TV đã làm theo lệnh.
async function send(command) {
  if (busy) return false;
  busy = true;
  version++;
  clearTimeout(timer);
  for (const id of ['command-error', 'transfer-error', 'reset-error', 'logout-error']) $(id).textContent = '';
  setDisabled();
  let done = false;
  let offline = false;
  try {
    const result = await api('/api/command', command);
    if (result.status === 401) {
      show('login');
      return false;
    }
    if (result.status === 200) {
      done = true;
      render(result.data);
    } else if (result.status === 409) {
      if (command.type === 'TRANSFER_USED') {
        // Cả khi bấm Hoàn tác, lúc đó ô này đã đóng.
        setMoving(true);
        $('transfer-error').textContent = REJECTIONS[result.data?.reason] ?? '';
        // Trang có thể đang cuộn chỗ khác.
        $('transfer-error').scrollIntoView({ block: 'nearest' });
      }
      // TV từ chối làm mới quỹ khi nó chưa đồng bộ được giờ.
      if (command.type === 'RESET_DAY') $('reset-error').textContent = 'TV chưa lấy được giờ đúng. Chờ một lát rồi bấm lại.';
      if (command.type === 'SWITCH_VIEWER') showCommandError('TV chưa đổi được bé. Kiểm tra TV đã bật chưa.');
    } else {
      throw new Error('command ' + result.status);
    }
  } catch {
    offline = true;
    showOffline();
  } finally {
    busy = false;
    // Ô đánh dấu đã tự đổi khi chạm: trả về đúng trạng thái TV, phòng khi lệnh không tới nơi.
    $('approval').checked = state.approvalRequired;
    $('bedtime-on').checked = state.bedtimeMin != null;
    setDisabled();
  }
  // Mất kết nối thì để câu báo đó đứng tới lần hỏi sau.
  if (offline) schedulePoll(); else await poll();
  return done;
}

// Nằm ngoài ba màn, để đang ở màn nào cũng thấy.
function showOffline() {
  $('lost').hidden = false;
}

let errorTimer = null;

function showCommandError(text) {
  clearTimeout(errorTimer);
  $('command-error').textContent = text;
  errorTimer = setTimeout(() => { $('command-error').textContent = ''; }, TOAST_MS);
}

// ---- Báo đã làm xong, kèm Hoàn tác ----

let toastTimer = null;
let undoCommand = null;

function hideToast() {
  clearTimeout(toastTimer);
  undoCommand = null;
  $('toast').hidden = true;
}

function showToast(text, undo) {
  hideToast();
  undoCommand = undo;
  $('toast-text').textContent = text;
  $('undo').hidden = !undo;
  $('toast').hidden = false;
  toastTimer = setTimeout(hideToast, TOAST_MS);
}

$('undo').addEventListener('click', () => {
  const command = undoCommand;
  hideToast();
  if (command) send(command);
});

const kidState = (id) => state.kids.find((k) => k.id === id);

async function adjust(id, deltaMin) {
  hideToast();
  const before = kidState(id).remainingSec;
  if (!await send({ type: 'ADJUST_TIME', child: id, deltaMin })) return;
  if (deltaMin > 0) {
    showToast(`Đã thêm ${deltaMin} phút cho ${KIDS[id].name}`, { type: 'ADJUST_TIME', child: id, deltaMin: -deltaMin });
    return;
  }
  // Bớt khi còn chưa tới 15 phút thì chỉ bớt được phần còn lại: hoàn tác trả đúng số giây đó.
  const seconds = Math.min(-deltaMin * 60, before - kidState(id).remainingSec);
  showToast(`Đã bớt ${Math.ceil(seconds / 60)} phút của ${KIDS[id].name}`,
    seconds > 0 ? { type: 'RESTORE_TIME', child: id, seconds } : null);
}

async function transfer(from, to) {
  hideToast();
  if (!await send({ type: 'TRANSFER_USED', from, to, minutes: STEP_MIN })) return;
  setMoving(false);
  showToast(`Đã chuyển ${STEP_MIN} phút`, { type: 'TRANSFER_USED', from: to, to: from, minutes: STEP_MIN });
}

function setMoving(moving) {
  $('move').hidden = !moving;
  $('move-toggle').setAttribute('aria-expanded', String(moving));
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
    case 'WATCHING': return viewerNames(viewers) + ' đang xem';
    case 'LOCKED': return 'TV đang khoá';
    case 'BEDTIME': return 'Đến giờ đi ngủ, TV đang khoá';
    case 'PARENT_MODE': return 'Đang ở chế độ bố mẹ';
    case 'TIME_UP': return 'Hết giờ';
    default: return 'Đang chọn người xem';
  }
}

function hintText({ session, viewers }) {
  switch (session) {
    case 'WAITING_APPROVAL': return 'Trả lời yêu cầu ở bên dưới.';
    case 'WATCHING': return `Giờ xem đang trừ cho ${viewerNames(viewers)}.`;
    case 'LOCKED': return 'Mở khoá để xem tiếp.';
    case 'BEDTIME': return 'Mở khoá để xem tiếp, chỉ cho tối nay.';
    case 'PARENT_MODE': return 'Chế độ bố mẹ: không trừ giờ, vẫn khoá TV được.';
    case 'TIME_UP': return 'Thêm giờ, hoặc chọn bé còn giờ.';
    default: return 'Chọn bé để bắt đầu tính giờ.';
  }
}

function durationText(minutes) {
  if (minutes < 60) return `${minutes} phút`;
  return `${Math.floor(minutes / 60)}g${String(minutes % 60).padStart(2, '0')}`;
}

const limitText = (minutes) => `${Math.floor(minutes / 60)}g${String(minutes % 60).padStart(2, '0')}`;

// Số phút đã xem, làm tròn xuống để khớp với số "còn lại" đã làm tròn lên.
const watchedMin = (seconds) => Math.floor(seconds / 60);

const DAY_MS = 24 * 60 * 60 * 1000;
const WEEKDAYS = ['CN', 'T2', 'T3', 'T4', 'T5', 'T6', 'T7'];
const WEEKDAY_NAMES = ['Chủ Nhật', 'Thứ Hai', 'Thứ Ba', 'Thứ Tư', 'Thứ Năm', 'Thứ Sáu', 'Thứ Bảy'];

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

// Nút và thẻ của từng bé chỉ dựng một lần, sau đó chỉ cập nhật chữ, để không mất focus mỗi 2 giây.
const cards = {};
const limitRows = [];

function buildKid(id) {
  const { name } = KIDS[id];
  const kidClass = 'kid-' + id.toLowerCase();

  const pick = button('', name, () => {
    hideToast();
    send({ type: 'SWITCH_VIEWER', child: id });
  });
  $('viewers').append(pick);

  const card = element('div', 'card ' + kidClass);
  const head = element('div', 'kid-head');
  const who = element('div');
  const used = element('span', 'note');
  who.append(element('span', 'name', name), used);
  const remaining = element('div');
  const left = element('span', 'left');
  remaining.append(element('span', 'note', 'còn lại'), left);
  head.append(who, remaining);
  const bar = element('div', 'bar');
  bar.setAttribute('aria-hidden', 'true');
  const fill = element('div');
  bar.append(fill);
  const row = element('div', 'pair');
  const minus = button('outline', `− ${STEP_MIN} phút`, () => adjust(id, -STEP_MIN));
  const plus = button('outline', `+ ${STEP_MIN} phút`, () => adjust(id, STEP_MIN));
  minus.setAttribute('aria-label', `Bớt ${STEP_MIN} phút của ${name}`);
  plus.setAttribute('aria-label', `Thêm ${STEP_MIN} phút cho ${name}`);
  row.append(minus, plus);
  card.append(head, bar, row);
  $('kids').append(card);

  const group = element('div', 'card ' + kidClass);
  group.append(element('div', 'kid-name', name));
  for (const [key, dayName] of [['weekdayMin', 'Ngày thường'], ['weekendMin', 'Cuối tuần']]) {
    const line = element('div', 'limit');
    const value = element('span', 'value');
    const change = (delta) => () => {
      const kid = kidState(id);
      const next = { weekdayMin: kid.weekdayMin, weekendMin: kid.weekendMin };
      next[key] = Math.min(MAX_LIMIT_MIN, Math.max(0, next[key] + delta));
      send({ type: 'SET_LIMIT', child: id, ...next });
    };
    const less = button('outline', '−', change(-STEP_MIN));
    const more = button('outline', '+', change(STEP_MIN));
    less.setAttribute('aria-label', `Bớt ${name} · ${dayName.toLowerCase()}`);
    more.setAttribute('aria-label', `Thêm ${name} · ${dayName.toLowerCase()}`);
    line.append(element('span', 'name', dayName), less, value, more);
    group.append(line);
    limitRows.push({ id, key, value, minus: less, plus: more });
  }
  $('limits').append(group);

  const tab = button(kidClass, name, () => {
    historyKid = id;
    drawHistory();
  });
  $('tabs').append(tab);

  cards[id] = { pick, used, left, fill, minus, tab };
}

// ---- Lịch sử xem ----

let historyKid = Object.keys(KIDS)[0];
// Ngày đang xem chi tiết, null là hôm nay.
let historyDay = null;
let shownHistory = '';
const dayButtons = [];

function buildDays() {
  for (let i = 0; i < 7; i++) {
    const node = button('', undefined, () => {
      // Cột cuối là hôm nay: giữ null để qua nửa đêm vẫn theo hôm nay.
      historyDay = i === 6 ? null : dayButtons[i].time;
      drawHistory();
    });
    const column = element('span', 'column');
    const allowed = element('span', 'allowed');
    const used = element('span', 'used');
    const label = element('span');
    column.append(allowed, used);
    node.append(column, label);
    $('days').append(node);
    dayButtons.push({ node, allowed, used, label, time: 0 });
  }
}

// today là null khi đồng hồ TV đang sai: lúc đó không biết ngày nào là hôm nay.
function dayName(time, today) {
  const date = new Date(time);
  const short = `${WEEKDAYS[date.getUTCDay()]} ${date.getUTCDate()}/${date.getUTCMonth() + 1}`;
  if (time === today) return 'Hôm nay, ' + short;
  if (today !== null && time === today - DAY_MS) return 'Hôm qua, ' + short;
  return short;
}

function drawHistory() {
  const { history, clockBehind } = state;
  const key = JSON.stringify([history, clockBehind, historyKid, historyDay]);
  if (key === shownHistory) return;
  shownHistory = key;

  // Ngày TV không bật không có trong dữ liệu: vẫn hiện, với 0 phút.
  const byDay = new Map(history.map((entry) => [Date.parse(entry.day), entry]));
  const first = Date.parse(history[0].day);
  const last = Date.parse(history[history.length - 1].day);
  const count = (last - first) / DAY_MS + 1;
  const week = dayButtons.map((_, i) => last - (dayButtons.length - 1 - i) * DAY_MS);
  const usedMin = (time, id) => watchedMin(byDay.get(time)?.usedSec[id] ?? 0);
  // Ngày không có số thì để trống chứ không đoán theo mức đang đặt.
  const allowedMin = (time) => {
    const seconds = byDay.get(time)?.allowedSec?.[historyKid];
    return seconds === undefined ? null : Math.floor(seconds / 60);
  };
  // Hai bé chung một thang, để so được với nhau.
  const longest = Math.max(60, ...week.flatMap((time) => Object.keys(KIDS).flatMap((id) => [
    usedMin(time, id), Math.floor((byDay.get(time)?.allowedSec?.[id] ?? 0) / 60),
  ])));

  // Cộng số phút đã làm tròn của từng ngày, để tổng khớp với các cột.
  const total = (id) => week.reduce((sum, time) => sum + usedMin(time, id), 0);
  $('history-total').textContent = `${count} ngày: ` +
    Object.keys(KIDS).map((id) => `${KIDS[id].name} ${durationText(total(id))}`).join(' · ');
  $('total-label').textContent = `Tổng ${count} ngày`;
  $('total').textContent = durationText(total(historyKid));
  $('average').textContent = durationText(Math.round(total(historyKid) / count));

  for (const [id, { tab }] of Object.entries(cards)) tab.setAttribute('aria-pressed', String(id === historyKid));
  $('days').className = 'kid-' + historyKid.toLowerCase();

  const selected = week.includes(historyDay) ? historyDay : last;
  const today = clockBehind ? null : last;
  dayButtons.forEach((day, i) => {
    const time = week[i];
    day.time = time;
    day.used.style.height = (usedMin(time, historyKid) / longest) * 100 + '%';
    day.allowed.hidden = allowedMin(time) === null;
    day.allowed.style.height = ((allowedMin(time) ?? 0) / longest) * 100 + '%';
    day.label.textContent = time === today ? 'Nay' : WEEKDAYS[new Date(time).getUTCDay()];
    day.node.setAttribute('aria-pressed', String(time === selected));
    day.node.setAttribute('aria-label', `${dayName(time, today)}: ${durationText(usedMin(time, historyKid))}`);
  });

  const allowed = allowedMin(selected);
  const used = usedMin(selected, historyKid);
  $('detail-day').textContent = dayName(selected, today);
  $('detail-used').textContent = durationText(used);
  $('detail-allowed').textContent = allowed === null ? '—' : durationText(allowed);
  $('detail-rest').textContent = allowed === null ? '—' : durationText(Math.max(0, allowed - used));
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
// ---- Vẽ trạng thái ----

function render(data) {
  state = data;
  $('lost').hidden = true;
  // Câu trả lời tới lúc trang đang ẩn thì có thể đã cũ khi trang hiện lại.
  if (!document.hidden) stale = false;
  const today = data.history[data.history.length - 1];
  for (const kid of data.kids) {
    if (!cards[kid.id]) buildKid(kid.id);
    const { pick, used, left, fill, minus } = cards[kid.id];
    const watched = today.usedSec[kid.id] ?? 0;
    const allowed = today.allowedSec?.[kid.id] ?? kid.limitTodayMin * 60;
    used.textContent = `Đã xem ${durationText(watchedMin(watched))} / ${durationText(Math.floor(allowed / 60))}`;
    left.textContent = durationText(Math.ceil(kid.remainingSec / 60));
    const full = kid.limitTodayMin * 60;
    const share = full > 0 ? kid.remainingSec / full : Number(kid.remainingSec > 0);
    fill.style.width = Math.min(100, Math.round(share * 100)) + '%';
    minus.dataset.off = kid.remainingSec <= 0;
    pick.setAttribute('aria-pressed', String(data.session !== 'PARENT_MODE' && data.viewers.includes(kid.id)));
  }
  for (const row of limitRows) {
    const minutes = data.kids.find((k) => k.id === row.id)[row.key];
    row.value.textContent = limitText(minutes);
    row.minus.dataset.off = minutes <= 0;
    row.plus.dataset.off = minutes >= MAX_LIMIT_MIN;
  }
  const weekday = new Date(Date.parse(today.day)).getUTCDay();
  $('day-kind').textContent = data.clockBehind
    ? ''
    : `${WEEKDAY_NAMES[weekday]} · mức ${weekday === 0 || weekday === 6 ? 'cuối tuần' : 'ngày thường'}`;
  drawHistory();
  $('status').textContent = statusText(data);
  $('hint').textContent = hintText(data);
  $('clock').hidden = !data.clockBehind;
  $('ask').hidden = data.session !== 'WAITING_APPROVAL';
  $('ask-text').textContent = `${viewerNames(data.viewers)} xin được xem TV`;
  const locked = isLocked(data);
  $('lock').textContent = locked ? 'Mở khoá TV' : 'Khoá TV ngay';
  $('lock').classList.toggle('unlock', locked);
  const parent = data.session === 'PARENT_MODE';
  $('parent').textContent = parent ? 'Tắt chế độ bố mẹ' : 'Chế độ bố mẹ';
  $('parent').setAttribute('aria-pressed', String(parent));
  renderBedtime(data);
  $('approval').checked = data.approvalRequired;
  setDisabled();
}

// ---- Cập nhật app trên TV ----

const UPDATE_TEXT = {
  CHECKING: 'Đang kiểm tra bản mới…',
  DOWNLOADING: 'TV đang tải bản mới…',
  CONFIRM_ON_TV: 'Cầm remote bấm cài đặt trên TV. Cài xong TV tự về màn chọn bé.',
};
const UPDATE_ERRORS = {
  NETWORK: 'TV không tải được bản mới. Kiểm tra mạng của TV rồi thử lại.',
  INSTALL: 'TV chưa cài được bản mới. Bấm cập nhật để thử lại.',
  LOCKED: 'TV đang khoá. Mở khoá rồi bấm cập nhật lại.',
};

function renderUpdate({ current, latest, phase, error }) {
  $('update').hidden = false;
  $('update-version').textContent = `Đang dùng ${current}`;
  $('update-text').textContent = UPDATE_TEXT[phase] ?? (latest || error ? '' : 'Đang là bản mới nhất.');
  $('update-error').textContent = UPDATE_ERRORS[error] ?? '';
  const update = $('update-now');
  update.hidden = !latest || phase === 'DOWNLOADING';
  update.textContent = `Cập nhật lên ${latest}`;
  update.dataset.off = phase === 'CHECKING';
  setDisabled();
}

// TV tự giới hạn số lần hỏi GitHub, nên hỏi theo nhịp của trang là được.
async function checkUpdate() {
  try {
    const result = await api('/api/update');
    if (result.status === 200) renderUpdate(result.data);
  } catch {
    // Mất kết nối đã có câu báo chung.
  }
}

$('update-now').addEventListener('click', async () => {
  $('update-now').disabled = true;
  try {
    const result = await api('/api/update', {});
    if (result.status === 401) return show('login');
    if (result.status !== 202) throw new Error('update ' + result.status);
    renderUpdate(result.data);
  } catch {
    $('update-error').textContent = OFFLINE;
    setDisabled();
  }
});

// ---- Chuyển màn ----

function showView() {
  const name = ['settings', 'history'].includes(location.hash.slice(1)) ? location.hash.slice(1) : 'today';
  for (const view of ['today', 'settings', 'history']) $(view + '-view').hidden = view !== name;
  hideToast();
  setMoving(false);
  showLogout();
  if (name === 'settings') checkUpdate();
  window.scrollTo(0, 0);
}

window.addEventListener('hashchange', () => {
  if (screen === 'control') showView();
});

// Phần đăng xuất có ba bước: nút, hộp chọn đăng xuất khỏi đâu, và đặt PIN mới khi chọn tất cả các máy.
function showLogout(step = 'logout') {
  for (const id of ['logout', 'logout-choice', 'pin-change']) $(id).hidden = id !== step;
  $('pin-change').reset();
  $('pin-change-error').textContent = '';
}

$('logout').addEventListener('click', () => {
  $('logout-error').textContent = '';
  showLogout('logout-choice');
});
$('logout-cancel').addEventListener('click', () => showLogout());
$('pin-change-cancel').addEventListener('click', () => showLogout());
$('logout-all').addEventListener('click', () => showLogout('pin-change'));

// Gửi lệnh đăng xuất, trong lúc đó khoá nút và thôi hỏi trạng thái. Trả về null khi không gọi được TV.
async function askToLogOut(path, body, timeout) {
  if (busy) return null;
  busy = true;
  version++; // bỏ câu trả lời trạng thái đang trên đường về
  clearTimeout(timer);
  setDisabled();
  try {
    return await api(path, body, timeout);
  } catch {
    return null;
  } finally {
    busy = false;
    setDisabled();
    schedulePoll();
  }
}

function signedOut(message = '', lead = LOGIN_LEAD) {
  showLogout();
  show('login');
  $('login-lead').textContent = lead;
  $('login').querySelector('.error').textContent = message;
  window.scrollTo(0, 0);
}

$('logout-one').addEventListener('click', async () => {
  showLogout();
  const result = await askToLogOut('/api/logout', {});
  // 401: máy này đã bị đăng xuất từ trước, kết quả cũng vậy.
  if (result?.status === 204 || result?.status === 401) return signedOut();
  $('logout-error').textContent = OFFLINE;
});

$('pin-change').addEventListener('submit', async (event) => {
  event.preventDefault();
  const pin = $('old-pin').value;
  const newPin = $('changed-pin').value;
  // Đã chuyển màn thì ô nhập đóng rồi: báo ở chỗ còn thấy được.
  const say = (text) => {
    if (text && $('pin-change').hidden) $('logout-error').textContent = 'Chưa đổi được PIN: ' + text;
    else $('pin-change-error').textContent = text;
  };
  say('');
  if (!/^\d{4,6}$/.test(pin)) return say('Nhập PIN cũ (4 đến 6 số)');
  if (!/^\d{4,6}$/.test(newPin)) return say('PIN mới phải có 4 đến 6 số');
  if (newPin === pin) return say('PIN mới phải khác PIN cũ');
  if (newPin !== $('changed-pin-again').value) return say('Hai lần nhập PIN mới chưa giống nhau');
  // TV băm PIN hai lần nên chờ lâu như đăng nhập.
  const result = await askToLogOut('/api/logout-all', { pin, newPin }, LOGIN_TIMEOUT_MS);
  if (result?.status === 204) return signedOut('', 'Đã đổi PIN. Nhập PIN mới để vào lại.');
  if (result?.status === 401) {
    return signedOut('Máy này đã bị đăng xuất, các máy khác thì chưa. Đăng nhập lại rồi bấm "Đăng xuất".');
  }
  if (result?.status === 403) return say('PIN cũ chưa đúng');
  if (result?.status === 429) return signedOut('Sai PIN cũ 5 lần nên máy này đã bị đăng xuất. Đăng nhập lại rồi thử.');
  if (!result) pinMaybeChanged = true;
  say(OFFLINE);
});

$('approve').addEventListener('click', () => send({ type: 'APPROVE' }));
$('deny').addEventListener('click', () => send({ type: 'DENY' }));
$('reset').addEventListener('click', () => send({ type: 'RESET_DAY' }));
$('lock').addEventListener('click', () => send({ type: isLocked(state) ? 'UNLOCK' : 'LOCK_NOW' }));
$('parent').addEventListener('click', () =>
  send({ type: state.session === 'PARENT_MODE' ? 'EXIT_PARENT_MODE' : 'ENTER_PARENT_MODE' }));
$('chi-em').addEventListener('click', () => transfer('CHI', 'EM'));
$('em-chi').addEventListener('click', () => transfer('EM', 'CHI'));
$('move-toggle').addEventListener('click', () => setMoving($('move').hidden));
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
  if (!document.hidden) {
    // Lúc trang bị ẩn không tính là thời gian tìm TV. screen null là lượt tìm đầu chưa xong.
    if (screen !== null && screen !== 'finding') return poll();
    startSearching();
    return boot();
  }
  clearTimeout(timer);
  version++; // bỏ câu trả lời đang trên đường về
  stale = true;
  setDisabled();
});

buildDays();
boot();
