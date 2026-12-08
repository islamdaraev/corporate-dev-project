// Страница банка крови. Один скрипт, без библиотек.
// Пропуск (токен) живёт ТОЛЬКО в переменной token: не в localStorage, не в адресе, не на странице.
// Всё, что пришло от сервера, показывается только через textContent (никакого innerHTML).
let token = null;
let expiresAt = 0;
let timerId = null;
let role = null;        // из ответа GET /api/me, а не из того, что ввёл человек
let unit = null;        // открытый пакет у сотрудника
let page = 0;           // страница таблицы пакетов
let toastTimer = null;
let wantsOrder = false; // нажал "Заказать кровь" до входа: после входа открыть заявку

const PAGE_SIZE = 10;
const STEPS = ['COLLECTED', 'TESTED', 'RELEASED', 'ISSUED'];
const STATUS_RU = {
  COLLECTED: 'собран', TESTED: 'на анализах', RELEASED: 'годен к выдаче', ISSUED: 'выдан', DISCARDED: 'списан'
};
const STATUS_CLASS = { COLLECTED: 'grey', TESTED: 'warn', RELEASED: 'ok', ISSUED: 'blue', DISCARDED: 'bad' };
const REQUEST_RU = { NEW: 'на рассмотрении', APPROVED: 'одобрена', REJECTED: 'отклонена' };
const REQUEST_CLASS = { NEW: 'warn', APPROVED: 'ok', REJECTED: 'bad' };
// ответы сервера по-русски
const SERVER_RU = {
  'fullName must be 2-100 characters': 'ФИО: от 2 до 100 букв',
  'iin must be 12 digits': 'ИИН: ровно 12 цифр',
  'phone must be 10-15 digits': 'Телефон: от 10 до 15 цифр',
  'email is not valid': 'Почта написана неверно',
  'iin is already registered': 'Этот ИИН уже зарегистрирован',
  'email is already registered': 'Эта почта уже зарегистрирована',
  'too many open requests': 'У вас уже 3 заявки на рассмотрении, дождитесь ответа',
  'request is already decided': 'Эту заявку уже решили'
};
const ROLE_RU = { USER: 'пользователь', LAB_TECHNICIAN: 'лаборант', CHIEF_PHYSICIAN: 'главврач' };
const GROUPS = [['', 'любая'], ['O', 'O (I)'], ['A', 'A (II)'], ['B', 'B (III)'], ['AB', 'AB (IV)']];
const RHESUS = [['', 'любой'], ['POSITIVE', 'резус +'], ['NEGATIVE', 'резус −']];
// эритроцитарная масса: группа пациента -> от кого она ему подходит
const FITS = {
  'O−': ['O−'],
  'O+': ['O−', 'O+'],
  'A−': ['O−', 'A−'],
  'A+': ['O−', 'O+', 'A−', 'A+'],
  'B−': ['O−', 'B−'],
  'B+': ['O−', 'O+', 'B−', 'B+'],
  'AB−': ['O−', 'A−', 'B−', 'AB−'],
  'AB+': ['O−', 'O+', 'A−', 'A+', 'B−', 'B+', 'AB−', 'AB+']
};
const dateFormat = new Intl.DateTimeFormat('ru-RU', {
  timeZone: 'Asia/Almaty', day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit'
});

function byId(id) {
  return document.getElementById(id);
}

function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined) node.textContent = text;
  return node;
}

// "A" + POSITIVE -> "A+"
function groupText(item) {
  if (!item.bloodGroup) return '?';
  return item.bloodGroup + (item.rhFactor === 'POSITIVE' ? '+' : item.rhFactor === 'NEGATIVE' ? '−' : '');
}

function badge(status) {
  return el('span', 'badge ' + STATUS_CLASS[status], STATUS_RU[status]);
}

// от ИИН сервер присылает только последние 4 цифры
function hiddenIin(last4) {
  return '••••••••' + last4;
}

function requestBadge(status) {
  return el('span', 'badge ' + REQUEST_CLASS[status], REQUEST_RU[status]);
}

// ---------- запросы и сообщения ----------

// Все обращения к серверу идут здесь: пропуск и X-Correlation-Id добавляются в одном месте
async function call(method, path, body) {
  const cid = 'web-' + Math.random().toString(16).slice(2, 10);
  const headers = { 'X-Correlation-Id': cid };
  if (body) headers['Content-Type'] = 'application/json';
  if (token) headers['Authorization'] = 'Bearer ' + token;

  let result;
  try {
    const response = await fetch(path, {
      method: method,
      headers: headers,
      body: body ? JSON.stringify(body) : undefined
    });
    let data = null;
    try { data = await response.json(); } catch (e) { }   // тело может быть пустым (204)
    result = { status: response.status, data: data, cid: cid, retryAfter: response.headers.get('Retry-After') };
  } catch (e) {
    result = { status: 0, data: { code: 'NETWORK' }, cid: cid };
  }
  // в блок "Для защиты" идут только действия и запросы без пропуска: обычное чтение его не затирает
  if (method !== 'GET' || !token) showProof(method, path, result);
  return result;
}

// блок "Для защиты": что ушло и что ответил сервер
function showProof(method, path, r) {
  const box = byId('proof-body');
  box.replaceChildren();
  const data = r.data || {};
  const rows = [['запрос', method + ' ' + path.split('?')[0]], ['ответ', 'HTTP ' + r.status]];
  if (data.code) rows.push(['code', data.code]);
  if (data.message) rows.push(['message', data.message]);
  rows.push(['correlationId', data.correlationId || r.cid]);

  const list = el('dl', 'fields');
  for (const row of rows) {
    list.appendChild(el('dt', null, row[0]));
    list.appendChild(el('dd', null, row[1]));
  }
  box.appendChild(list);
}

// понятный текст отказа
function explain(r) {
  const data = r.data || {};
  if (r.status === 0) return 'Сервер не отвечает';
  if (r.status === 429) return 'Слишком много попыток, подождите ' + (r.retryAfter || 60) + ' с';
  if (data.code === 'UNAUTHENTICATED') return 'Неверный логин или пароль';
  if (data.code === 'FORBIDDEN') return 'Для вашей роли это закрыто (403)';
  if (data.code === 'USERNAME_TAKEN') return 'Этот логин уже занят';
  return SERVER_RU[data.message] || data.message || 'Ошибка ' + r.status;
}

// сообщение: внутри открытого окна или внизу страницы
function say(text, bad) {
  const dialogs = document.querySelectorAll('dialog[open]');
  const top = dialogs.length ? dialogs[dialogs.length - 1].querySelector('.msg')
    : document.querySelector('main section:not([hidden]) .page-msg');
  const box = top || byId('toast');
  box.textContent = text;
  box.classList.toggle('is-bad', !!bad);
  box.hidden = false;
  if (!top) {
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => { box.hidden = true; }, 5000);
  }
}

function openDialog(id) {
  const dialog = byId(id);
  const msg = dialog.querySelector('.msg');
  if (msg) msg.hidden = true;
  if (!dialog.open) dialog.showModal();
}

function closeDialogs() {
  for (const dialog of document.querySelectorAll('dialog[open]')) dialog.close();
}

// ---------- экраны, вход и выход ----------

// таблица совместимости на главной: выбрали пациента, подсветили подходящие группы
function showFit(patient) {
  for (const button of byId('fit-patient').children) {
    button.setAttribute('aria-pressed', String(button.textContent === patient));
  }
  byId('fit-donor').replaceChildren();
  for (const group in FITS) {
    byId('fit-donor').appendChild(el('span', FITS[patient].includes(group) ? 'group yes' : 'group', group));
  }
  byId('fit-text').textContent = 'Пациенту ' + patient + ' подходит: ' + FITS[patient].join(', ');
}

function showView(name) {
  byId('screen-home').hidden = name !== 'home';
  byId('guest-nav').hidden = name !== 'home';
  for (const node of document.querySelectorAll('.guest-only')) node.hidden = name !== 'home';
  byId('screen-user').hidden = name !== 'user';
  byId('screen-auth').hidden = name !== 'auth';
  byId('screen-order').hidden = name !== 'order';
  byId('back-home').hidden = name !== 'auth';
  for (const msg of document.querySelectorAll('.page-msg')) msg.hidden = true;
  for (const view of ['overview', 'units', 'requests', 'journal', 'people']) {
    byId('view-' + view).hidden = name !== view;
  }
  for (const tab of document.querySelectorAll('[data-view]')) {
    if (tab.dataset.view === name) tab.setAttribute('aria-current', 'page');
    else tab.removeAttribute('aria-current');
  }
  if (name === 'overview') loadOverview();
  if (name === 'units') loadUnits();
  if (name === 'requests') loadRequests();
  if (name === 'journal') loadJournal();
}

function showTab(name) {
  const login = name === 'login';
  byId('login-form').hidden = !login;
  byId('register-form').hidden = login;
  byId('tab-login').setAttribute('aria-pressed', String(login));
  byId('tab-register').setAttribute('aria-pressed', String(!login));
}

function startTimer() {
  clearInterval(timerId);
  const tick = function () {
    const left = Math.floor((expiresAt - Date.now()) / 1000);
    if (left <= 0) {
      expired();
      return;
    }
    const minutes = String(Math.floor(left / 60)).padStart(2, '0');
    const seconds = String(left % 60).padStart(2, '0');
    byId('timer').textContent = minutes + ':' + seconds;
  };
  tick();
  timerId = setInterval(tick, 1000);
}

// Выбросить пропуск и стереть всё, что показывали вошедшему, чтобы следующий этого не увидел
function dropSession() {
  token = null;
  role = null;
  unit = null;
  page = 0;
  clearInterval(timerId);
  closeDialogs();
  for (const id of ['who', 'timer', 'role-current']) byId(id).textContent = '';
  for (const id of ['profile', 'mine-list', 'counters', 'shelf', 'units-body', 'journal-body', 'unit-label',
    'unit-history', 'recipient-found', 'my-requests', 'requests-body']) {
    byId(id).replaceChildren();
  }
  for (const id of ['login-password', 'register-password', 'register-repeat', 'recipient-query', 'role-name',
    'edit-title', 'discard-reason', 'journal-user', 'journal-date']) {
    byId(id).value = '';
  }
  byId('nav').hidden = true;
  byId('session').hidden = true;
  byId('toast').hidden = true;
  for (const id of ['order-group', 'order-rh', 'order-hospital', 'order-comment']) byId(id).value = '';
  byId('register-form').reset();
  history.replaceState(null, '', location.pathname);
  showTab('login');
  showView('home');
}

function logout() {
  dropSession();
}

// адрес #login или #register открывает страницу входа: так работает и кнопка "назад" в браузере
function route() {
  if (token) return;
  const tab = location.hash.slice(1);
  if (tab === 'login' || tab === 'register') {
    showTab(tab);
    showView('auth');
    window.scrollTo(0, 0);
  } else if (!byId('screen-auth').hidden) {
    wantsOrder = false;
    showView('home');
  }
}

// перейти на страницу входа или регистрации. order: человек хотел заказать кровь
function openAuth(tab, text, order) {
  closeDialogs();
  history.pushState(null, '', '#' + tab);
  route();
  wantsOrder = !!order;
  if (text) say(text);
}

// "Заказать кровь": без входа сначала регистрация
function askBlood() {
  if (!token) openAuth('register', 'Чтобы заказать кровь, зарегистрируйтесь. Есть аккаунт? Нажмите «Вход»', true);
  else showView('order');
}

function expired() {
  dropSession();
  openAuth('login', 'Пропуск истёк, войдите заново');
}

// пропуск был, а сервер его не принял: значит он больше не действует
function checkExpired(r) {
  if (r.status === 401 && token) {
    expired();
    return true;
  }
  return false;
}

async function login() {
  const r = await call('POST', '/api/v1/auth/login',
    { username: byId('login-username').value.trim(), password: byId('login-password').value });
  if (r.status !== 200) {
    say(explain(r), true);
    return;
  }
  token = r.data.accessToken;
  expiresAt = Date.now() + r.data.expiresIn * 1000;

  const me = await call('GET', '/api/me');
  if (me.status !== 200) {
    token = null;
    say(explain(me), true);
    return;
  }
  role = me.data.authorities[0].replace('ROLE_', '');
  byId('who').textContent = me.data.username + ' · ' + ROLE_RU[role];
  byId('login-password').value = '';
  const order = wantsOrder;
  wantsOrder = false;
  closeDialogs();
  history.replaceState(null, '', location.pathname);   // убрать #login из адреса
  byId('toast').hidden = true;
  byId('session').hidden = false;
  startTimer();

  if (role === 'USER') {
    showView(order ? 'order' : 'user');
    await loadCabinet();
    return;
  }
  // это только внешний вид: права всё равно проверяет сервер
  for (const node of document.querySelectorAll('.chief-only')) node.hidden = role !== 'CHIEF_PHYSICIAN';
  byId('nav').hidden = false;
  showView(role === 'CHIEF_PHYSICIAN' ? 'overview' : 'units');
  if (order) say('Заявку на кровь подаёт пациент, а не сотрудник', true);
}

async function register() {
  const password = byId('register-password').value;
  if (password !== byId('register-repeat').value) {
    say('Пароли не совпадают', true);
    return;
  }
  const body = {
    username: byId('register-username').value.trim(),
    password: password,
    fullName: byId('register-fullname').value.trim(),
    iin: byId('register-iin').value.trim(),
    phone: byId('register-phone').value.trim(),
    email: byId('register-email').value.trim()
  };
  if (!body.fullName || !body.iin || !body.phone || !body.email) {
    say('Заполните ФИО, ИИН, телефон и почту', true);
    return;
  }
  const r = await call('POST', '/api/v1/auth/register', body);
  if (r.status !== 201) {
    say(explain(r), true);
    return;
  }
  // сразу входим под новым аккаунтом, чтобы не набирать пароль второй раз
  byId('register-form').reset();
  byId('login-username').value = r.data.username;
  byId('login-password').value = password;
  showTab('login');
  await login();
}

// Запрос без пропуска: показывает, что защита закрывает API
async function checkProtection() {
  const saved = token;
  token = null;
  const r = await call('GET', '/api/v1/my/blood-units');
  token = saved;
  say('Запрос без пропуска получил ответ ' + r.status, r.status !== 401);
}

// ---------- этапы и история ----------

// полоска этапов. dates: когда пакет попал в каждый статус (может быть пусто)
function drawRoute(box, status, dates) {
  box.replaceChildren();
  const steps = status === 'DISCARDED' ? ['COLLECTED', 'DISCARDED'] : STEPS;
  const current = steps.indexOf(status);
  steps.forEach(function (step, i) {
    const item = el('li', i < current ? 'done' : i === current ? 'now' : '', STATUS_RU[step]);
    if (dates && dates[step]) item.appendChild(el('span', 'when', dateFormat.format(new Date(dates[step]))));
    box.appendChild(item);
  });
}

function drawHistory(box, rows) {
  box.replaceChildren();
  const list = el('ol', 'history');
  for (const row of rows) {
    const item = el('li');
    item.appendChild(el('span', null, STATUS_RU[row.to] + (row.migrated ? ' (перенесён)' : '')));
    const when = dateFormat.format(new Date(row.changedAt)) + (row.changedBy ? ' · ' + row.changedBy : '');
    item.appendChild(el('span', 'when', when));
    list.appendChild(item);
  }
  box.appendChild(list);
}

// этикетка пакета: крупная группа крови, номер и штрихкод, как на настоящем пакете
function bagLabel(item) {
  const label = el('div', 'bag');
  label.appendChild(el('div', 'bag-group', groupText(item)));
  const info = el('div', 'bag-info');
  info.appendChild(el('div', 'mono', item.businessKey));
  info.appendChild(el('div', 'muted', item.title || ''));
  info.appendChild(badge(item.status));
  const code = el('div', 'barcode');
  code.setAttribute('aria-hidden', 'true');
  info.appendChild(code);
  label.appendChild(info);
  return label;
}

// ---------- пользователь ----------

// кабинет: данные, пакеты и заявки
async function loadCabinet() {
  await loadProfile();
  await loadMine();
  await loadMyRequests();
}

async function loadProfile() {
  const r = await call('GET', '/api/v1/my/profile');
  if (checkExpired(r) || r.status !== 200) return;
  const p = r.data;
  const rows = [['Логин', p.username], ['ФИО', p.fullName || 'не указано'],
    ['ИИН', p.iinLast4 ? hiddenIin(p.iinLast4) : 'не указан'],
    ['Телефон', p.phone || 'не указан'], ['Почта', p.email || 'не указана']];
  const list = el('dl', 'fields');
  for (const row of rows) {
    list.appendChild(el('dt', null, row[0]));
    list.appendChild(el('dd', null, row[1]));
  }
  byId('profile').replaceChildren(list);
}

async function loadMine() {
  const r = await call('GET', '/api/v1/my/blood-units');
  if (checkExpired(r)) return;
  const list = byId('mine-list');
  list.replaceChildren();
  if (r.status !== 200) {
    say(explain(r), true);
    return;
  }
  if (r.data.length === 0) {
    list.appendChild(el('div', 'card empty', 'Вам пока не назначили пакет. Это делает главврач.'));
    return;
  }
  for (const item of r.data) {
    const card = el('div', 'card');
    card.appendChild(bagLabel(item));
    const route = el('ol', 'route');
    card.appendChild(route);
    list.appendChild(card);
    drawRoute(route, item.status);

    const history = await call('GET', '/api/v1/blood-units/' + encodeURIComponent(item.id) + '/history');
    if (history.status === 200) {
      const dates = {};
      for (const row of history.data) dates[row.to] = row.changedAt;
      drawRoute(route, item.status, dates);
    }
  }
}

// ---------- заявки на кровь ----------

async function loadMyRequests() {
  const r = await call('GET', '/api/v1/my/requests');
  if (checkExpired(r) || r.status !== 200) return;
  const list = byId('my-requests');
  list.replaceChildren();
  if (r.data.length === 0) {
    list.appendChild(el('div', 'card empty', 'Заявок пока нет.'));
    return;
  }
  for (const item of r.data) {
    const card = el('div', 'card person');
    const info = el('div');
    info.appendChild(el('strong', null, groupText(item) + ' · ' + item.hospital));
    info.appendChild(el('div', 'muted', dateFormat.format(new Date(item.createdAt))));
    card.appendChild(info);
    card.appendChild(requestBadge(item.status));
    list.appendChild(card);
  }
}

async function sendOrder() {
  const body = {
    bloodGroup: byId('order-group').value,
    rhFactor: byId('order-rh').value,
    hospital: byId('order-hospital').value.trim(),
    comment: byId('order-comment').value.trim()
  };
  if (!body.bloodGroup || !body.rhFactor || !body.hospital) {
    say('Выберите группу и резус и напишите больницу', true);
    return;
  }
  const r = await call('POST', '/api/v1/my/requests', body);
  if (checkExpired(r)) return;
  if (r.status !== 201) {
    say(explain(r), true);
    return;
  }
  byId('order-hospital').value = '';
  byId('order-comment').value = '';
  showView('user');
  say('Заявка отправлена');
  await loadCabinet();
}

// все заявки для сотрудников. Кнопки решения видит только главврач (сервер проверяет это сам)
async function loadRequests() {
  const r = await call('GET', '/api/v1/requests');
  if (checkExpired(r)) return;
  const body = byId('requests-body');
  body.replaceChildren();
  if (r.status !== 200) {
    say(explain(r), true);
    return;
  }
  if (r.data.length === 0) {
    emptyRow(body, 6, 'Заявок пока нет.');
    return;
  }
  for (const item of r.data) {
    const row = el('tr');
    addCell(row, 'Когда', dateFormat.format(new Date(item.createdAt)));
    addCell(row, 'Кто', item.fullName || item.username);
    addCell(row, 'Группа', el('span', 'group-chip', groupText(item)));
    addCell(row, 'Больница', item.comment ? item.hospital + ' (' + item.comment + ')' : item.hospital);
    addCell(row, 'Статус', requestBadge(item.status));
    addCell(row, 'Решение', decision(item));
    body.appendChild(row);
  }
}

function decision(item) {
  const box = el('div', 'buttons flat');
  if (item.status !== 'NEW') {
    box.appendChild(el('span', 'muted', item.decidedBy));
  } else if (role !== 'CHIEF_PHYSICIAN') {
    box.appendChild(el('span', 'muted', 'ждёт главврача'));
  } else {
    for (const choice of [['approve', 'Одобрить', 'primary'], ['reject', 'Отклонить', 'secondary']]) {
      const button = el('button', choice[2], choice[1]);
      button.type = 'button';
      button.addEventListener('click', () => decide(item.id, choice[0]));
      box.appendChild(button);
    }
  }
  return box;
}

async function decide(id, verb) {
  const r = await call('POST', '/api/v1/requests/' + encodeURIComponent(id) + '/' + verb);
  if (checkExpired(r)) return;
  say(r.status === 200 ? 'Готово' : explain(r), r.status !== 200);
  await loadRequests();
}

// ---------- главврач: обзор и журнал ----------

async function loadOverview() {
  const r = await call('GET', '/api/v1/stats');
  if (checkExpired(r)) return;
  const box = byId('counters');
  box.replaceChildren();
  if (r.status !== 200) {
    say(explain(r), true);
    return;
  }
  for (const status of ['COLLECTED', 'TESTED', 'RELEASED', 'ISSUED', 'DISCARDED']) {
    const tile = el('button', 'counter');
    tile.type = 'button';
    tile.appendChild(el('span', 'num', String(r.data[status] || 0)));
    tile.appendChild(badge(status));
    // нажатие открывает таблицу с этим статусом
    tile.addEventListener('click', function () {
      byId('filter-status').value = status;
      page = 0;
      showView('units');
    });
    box.appendChild(tile);
  }
  await loadShelf();
}

async function loadShelf() {
  const r = await call('GET', '/api/v1/stats/stock');
  if (checkExpired(r) || r.status !== 200) return;
  const shelf = byId('shelf');
  shelf.replaceChildren();
  for (const group in FITS) {
    // сервер называет группу A_POSITIVE, на экране это A+
    const key = group.slice(0, -1) + (group.endsWith('+') ? '_POSITIVE' : '_NEGATIVE');
    const count = r.data[key] || 0;
    // level0..level6: насколько "налит" пакет на картинке
    const tile = el('div', 'stock level' + Math.min(count, 6) + (count < 2 ? ' low' : ''));
    tile.appendChild(el('span', 'fill'));
    tile.appendChild(el('span', 'stock-group', group));
    tile.appendChild(el('span', 'num', String(count)));
    shelf.appendChild(tile);
  }
}

function addCell(row, label, content) {
  const cell = el('td');
  cell.setAttribute('data-label', label);   // на телефоне это подпись к значению
  if (typeof content === 'string') cell.textContent = content;
  else cell.appendChild(content);
  row.appendChild(cell);
}

async function loadJournal() {
  const query = new URLSearchParams();
  if (byId('journal-user').value.trim()) query.set('user', byId('journal-user').value.trim());
  if (byId('journal-date').value) query.set('date', byId('journal-date').value);
  const r = await call('GET', '/api/v1/audit?' + query);
  if (checkExpired(r)) return;
  const body = byId('journal-body');
  body.replaceChildren();
  if (r.status !== 200) {
    say(explain(r), true);
    return;
  }
  if (r.data.length === 0) {
    emptyRow(body, 4, 'Записей нет.');
    return;
  }
  for (const entry of r.data) {
    const row = el('tr');
    addCell(row, 'Когда', dateFormat.format(new Date(entry.changedAt)));
    addCell(row, 'Кто', entry.changedBy || 'неизвестно');
    addCell(row, 'Пакет', el('span', 'mono', entry.businessKey));
    const what = entry.from ? STATUS_RU[entry.from] + ' → ' + STATUS_RU[entry.to] : 'пакет заведён';
    addCell(row, 'Что сделано', entry.migrated ? 'перенесён из старой базы' : what);
    body.appendChild(row);
  }
}

// строка "пусто" на всю ширину таблицы
function emptyRow(body, columns, text) {
  const row = el('tr');
  const cell = el('td', 'muted', text);
  cell.colSpan = columns;
  row.appendChild(cell);
  body.appendChild(row);
}

// ---------- сотрудники: таблица пакетов ----------

function filters() {
  return {
    status: byId('filter-status').value,
    bloodGroup: byId('filter-group').value,
    rhFactor: byId('filter-rh').value
  };
}

async function loadUnits() {
  const wanted = filters();
  const query = new URLSearchParams({ page: page, size: PAGE_SIZE });
  for (const key in wanted) {
    if (wanted[key]) query.set(key, wanted[key]);
  }
  const r = await call('GET', '/api/v1/blood-units?' + query);
  if (checkExpired(r)) return;
  const rows = r.status === 200 ? r.data : [];
  if (r.status !== 200) say(explain(r), true);

  drawUnits(rows);
  byId('page-label').textContent = 'страница ' + (page + 1);
  byId('prev-btn').disabled = page === 0;
  byId('next-btn').disabled = rows.length < PAGE_SIZE;
}

function drawUnits(rows) {
  const body = byId('units-body');
  body.replaceChildren();
  if (rows.length === 0) {
    emptyRow(body, 5, 'Пакетов пока нет. Нажмите «Новый пакет».');
    return;
  }
  for (const item of rows) {
    const row = el('tr', 'clickable');
    const open = el('button', 'link mono', item.businessKey);
    open.type = 'button';

    addCell(row, 'Номер', open);
    addCell(row, 'Группа', el('span', 'group-chip', groupText(item)));
    addCell(row, 'Статус', badge(item.status));
    addCell(row, 'Получатель', item.recipient || 'не назначен');
    addCell(row, 'Содержимое', item.title || '');
    row.addEventListener('click', () => openUnit(item));
    body.appendChild(row);
  }
}

// ---------- сотрудники: карточка пакета ----------

function unitPath(suffix) {
  return '/api/v1/blood-units/' + encodeURIComponent(unit.id) + (suffix || '');
}

async function openUnit(item) {
  unit = item;
  byId('recipient-query').value = '';
  byId('recipient-found').replaceChildren();
  byId('edit-title').value = '';
  byId('edit-group').value = '';
  byId('edit-rh').value = '';
  openDialog('unit-dialog');
  drawUnit();
  await reread();
  await loadHistory();
}

function drawUnit() {
  if (!unit) return;
  byId('unit-label').replaceChildren(bagLabel(unit));
  drawRoute(byId('unit-route'), unit.status);
  byId('recipient-line').textContent = unit.recipient ? 'Назначен: ' + unit.recipient : 'Пока не назначен';
  // красным выделен следующий шаг. Остальные кнопки тоже нажимаются: решает сервер (403 или 409)
  const next = { COLLECTED: 'test', TESTED: 'release', RELEASED: 'issue' }[unit.status];
  for (const button of document.querySelectorAll('[data-verb]')) {
    button.className = button.dataset.verb === next ? 'primary' : 'secondary';
  }
}

async function reread() {
  if (!unit) return;
  const r = await call('GET', unitPath());
  if (checkExpired(r) || r.status !== 200) return;
  unit = r.data;
  drawUnit();
}

async function loadHistory() {
  const box = byId('unit-history');
  if (!unit) {
    box.replaceChildren();
    return;
  }
  const r = await call('GET', unitPath('/history'));
  if (checkExpired(r)) return;
  if (r.status === 200) drawHistory(box, r.data);
  else box.replaceChildren();
}

// Общий шаг для действий над открытым пакетом: отправить, сказать результат, перерисовать
async function onUnit(method, suffix, body, doneText) {
  if (!unit) return false;
  const r = await call(method, unitPath(suffix), body);
  if (checkExpired(r)) return false;

  if (r.status === 204) {                      // удалён
    unit = null;
    closeDialogs();
    say(doneText);
    loadUnits();
    return true;
  }
  const ok = r.status === 200;
  if (ok) unit = r.data;
  else await reread();                         // после отказа видно, что в таблице ничего не изменилось
  drawUnit();
  await loadHistory();
  say(ok ? doneText : explain(r), !ok);
  if (ok) loadUnits();
  return ok;
}

function randomNumber() {
  return 'BU-2026-' + String(Math.floor(Math.random() * 900000) + 100000);
}

// взять только заполненные поля формы (id начинаются с new- или edit-)
function description(prefix) {
  const body = {};
  const title = byId(prefix + '-title').value.trim();
  if (title) body.title = title;
  if (byId(prefix + '-group').value) body.bloodGroup = byId(prefix + '-group').value;
  if (byId(prefix + '-rh').value) body.rhFactor = byId(prefix + '-rh').value;
  return body;
}

// ready: сразу отправить на анализы и допустить к выдаче
async function createUnit(ready) {
  const body = description('new');
  body.businessKey = byId('new-number').value.trim();
  const r = await call('POST', '/api/v1/blood-units', body);
  if (checkExpired(r)) return;
  if (r.status !== 201) {
    say(explain(r), true);
    return;
  }
  byId('new-dialog').close();
  await openUnit(r.data);
  if (ready) {
    for (const verb of ['test', 'release']) {
      if (!await onUnit('POST', '/' + verb, null, 'Пакет готов к выдаче')) return;
    }
  } else {
    say('Пакет создан');
    loadUnits();
  }
}

async function discard() {
  const reason = byId('discard-reason').value.trim();
  if (!reason) {
    say('Напишите причину', true);
    return;
  }
  byId('discard-dialog').close();
  await onUnit('POST', '/discard', { reason: reason }, 'Пакет списан');
}

// ---------- получатель (главврач) ----------

async function findRecipient() {
  const query = byId('recipient-query').value.trim();
  const box = byId('recipient-found');
  box.replaceChildren();
  if (!query) return;

  // POST, а не GET: так ИИН не попадает в адрес и в журналы сервера
  const r = await call('POST', '/api/v1/users/search', { query: query });
  if (checkExpired(r)) return;
  if (r.status === 200) showPerson(r.data);
  else if (r.status === 404) box.appendChild(el('p', 'muted', 'Никого не нашли.'));
  else say(explain(r), true);
}

function showPerson(person) {
  const card = el('div', 'person');
  const info = el('div');
  info.appendChild(el('strong', null, person.fullName || person.username));
  const details = ['логин ' + person.username];
  if (person.iinLast4) details.push('ИИН ' + hiddenIin(person.iinLast4));
  if (person.email) details.push(person.email);
  if (person.role !== 'USER') details.push(ROLE_RU[person.role]);
  info.appendChild(el('div', 'muted', details.join(' · ')));
  card.appendChild(info);

  const button = el('button', 'primary', 'Назначить');
  button.type = 'button';
  button.addEventListener('click', async function () {
    if (await onUnit('PUT', '/recipient', { username: person.username }, 'Получатель назначен')) {
      byId('recipient-found').replaceChildren();
      byId('recipient-query').value = '';
    }
  });
  card.appendChild(button);
  byId('recipient-found').replaceChildren(card);
}

// ---------- главврач: роли ----------

async function findUser() {
  const name = byId('role-name').value.trim();
  if (!name) return;
  const r = await call('GET', '/api/v1/users/' + encodeURIComponent(name));
  if (checkExpired(r)) return;
  byId('role-current').textContent = r.status === 200 ? r.data.username + ': ' + ROLE_RU[r.data.role] : '';
  if (r.status !== 200) say(explain(r), true);
}

async function setRole() {
  const name = byId('role-name').value.trim();
  if (!name) return;
  const r = await call('PUT', '/api/v1/users/' + encodeURIComponent(name) + '/role',
    { role: byId('role-value').value });
  if (checkExpired(r)) return;
  byId('role-current').textContent = r.status === 200 ? r.data.username + ': ' + ROLE_RU[r.data.role] : '';
  say(r.status === 200 ? 'Роль изменена' : explain(r), r.status !== 200);
}

// ---------- подключение кнопок ----------

function onClick(id, handler) {
  byId(id).addEventListener('click', handler);
}

function fillSelect(id, options) {
  for (const option of options) {
    const node = el('option', null, option[1]);
    node.value = option[0];
    byId(id).appendChild(node);
  }
}

byId('login-form').addEventListener('submit', function (event) {
  event.preventDefault();
  login();
});
byId('register-form').addEventListener('submit', function (event) {
  event.preventDefault();
  register();
});
onClick('tab-login', () => showTab('login'));
onClick('tab-register', () => showTab('register'));
onClick('logout-btn', logout);
onClick('check-btn', checkProtection);
onClick('mine-refresh', loadCabinet);
onClick('requests-refresh', loadRequests);
onClick('journal-find', loadJournal);
onClick('new-btn', () => {
  byId('new-number').value = randomNumber();
  openDialog('new-dialog');
});
onClick('create-btn', () => createUnit(false));
onClick('create-ready-btn', () => createUnit(true));
onClick('discard-btn', () => {
  byId('discard-reason').value = '';
  openDialog('discard-dialog');
});
onClick('discard-ok', discard);
onClick('delete-btn', () => openDialog('delete-dialog'));
onClick('delete-ok', () => {
  byId('delete-dialog').close();
  onUnit('DELETE', '', null, 'Пакет удалён');
});
onClick('put-btn', () => onUnit('PUT', '', Object.assign({ title: '' }, description('edit')), 'Описание заменено'));
onClick('patch-btn', () => onUnit('PATCH', '', description('edit'), 'Описание изменено'));
onClick('recipient-find-btn', findRecipient);
onClick('role-find-btn', findUser);
onClick('role-set-btn', setRole);
onClick('prev-btn', () => { page--; loadUnits(); });
onClick('next-btn', () => { page++; loadUnits(); });
for (const id of ['filter-status', 'filter-group', 'filter-rh']) {
  byId(id).addEventListener('change', () => { page = 0; loadUnits(); });
}
for (const button of document.querySelectorAll('[data-view]')) {
  button.addEventListener('click', () => showView(button.dataset.view));
}
for (const button of document.querySelectorAll('[data-close]')) {
  button.addEventListener('click', () => button.closest('dialog').close());
}
for (const button of document.querySelectorAll('[data-verb]')) {
  button.addEventListener('click', () => onUnit('POST', '/' + button.dataset.verb, null, 'Статус изменён'));
}

fillSelect('filter-status', [['', 'любой']].concat(Object.entries(STATUS_RU)));
fillSelect('filter-group', GROUPS);
fillSelect('filter-rh', RHESUS);
fillSelect('new-group', GROUPS.map(g => g[0] ? g : ['', 'не указана']));
fillSelect('new-rh', RHESUS.map(g => g[0] ? g : ['', 'не указан']));
fillSelect('edit-group', GROUPS.map(g => g[0] ? g : ['', 'не менять']));
fillSelect('edit-rh', RHESUS.map(g => g[0] ? g : ['', 'не менять']));
for (const button of document.querySelectorAll('[data-login]')) {
  button.addEventListener('click', () => openAuth('login'));
}
for (const button of document.querySelectorAll('[data-order]')) {
  button.addEventListener('click', askBlood);
}
onClick('order-back', () => showView('user'));
onClick('order-send', sendOrder);
fillSelect('order-group', GROUPS.map(g => g[0] ? g : ['', 'выберите']));
fillSelect('order-rh', RHESUS.map(g => g[0] ? g : ['', 'выберите']));
for (const group in FITS) {
  const button = el('button', 'group', group);
  button.type = 'button';
  button.addEventListener('click', () => showFit(group));
  byId('fit-patient').appendChild(button);
}
showFit('A+');
window.addEventListener('popstate', route);
showTab('login');
showView('home');
route();
