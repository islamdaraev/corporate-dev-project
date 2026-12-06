// Страница банка крови. Один скрипт, без библиотек.
// Пропуск (токен) живёт ТОЛЬКО в переменной token: не в localStorage, не в адресе, не на странице.
// Всё, что пришло от сервера, показывается только через textContent (никакого innerHTML).
let token = null;
let expiresAt = 0;
let timerId = null;
let role = null;        // из ответа GET /api/me, а не из того, что ввёл человек
let unit = null;        // открытый пакет у сотрудника
let lastUnitId = null;  // id не секрет: после смены пользователя сотрудник открывает тот же пакет

const STEPS = ['COLLECTED', 'TESTED', 'RELEASED', 'ISSUED'];
const STATUS_RU = {
  COLLECTED: 'собран', TESTED: 'на анализах', RELEASED: 'годен к выдаче', ISSUED: 'выдан', DISCARDED: 'списан'
};
const ROLE_RU = { USER: 'пользователь', LAB_TECHNICIAN: 'лаборант', CHIEF_PHYSICIAN: 'главврач' };
const GROUPS = [['', 'группа: —'], ['O', 'O (I)'], ['A', 'A (II)'], ['B', 'B (III)'], ['AB', 'AB (IV)']];
const RHESUS = [['', 'резус: —'], ['POSITIVE', 'резус +'], ['NEGATIVE', 'резус −']];
const dateFormat = new Intl.DateTimeFormat('ru-RU', {
  timeZone: 'Asia/Almaty', day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit'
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

// ---------- запросы ----------

// Все обращения к серверу идут здесь: пропуск и X-Correlation-Id добавляются в одном месте
async function call(method, path, body) {
  const cid = 'web-' + Math.random().toString(16).slice(2, 10);
  const headers = { 'X-Correlation-Id': cid };
  if (body) headers['Content-Type'] = 'application/json';
  if (token) headers['Authorization'] = 'Bearer ' + token;

  try {
    const response = await fetch(path, {
      method: method,
      headers: headers,
      body: body ? JSON.stringify(body) : undefined
    });
    let data = null;
    try { data = await response.json(); } catch (e) { }   // тело может быть пустым (204)
    return { status: response.status, data: data, cid: cid, retryAfter: response.headers.get('Retry-After') };
  } catch (e) {
    return { status: 0, data: { code: 'NETWORK', message: 'сервер не отвечает', correlationId: cid }, cid: cid };
  }
}

function unitPath(suffix) {
  return '/api/v1/blood-units/' + encodeURIComponent(unit.id) + (suffix || '');
}

// ---------- ответ сервера ----------

function badgeClass(status) {
  if (status >= 200 && status < 300) return 'ok';
  if (status === 401 || status === 409 || status === 429) return 'warn';
  return 'bad';
}

function renderResult(box, r, note) {
  box.replaceChildren();
  box.hidden = false;
  box.appendChild(el('h2', null, 'Ответ сервера'));

  const line = el('div', 'line');
  line.appendChild(el('span', 'badge ' + badgeClass(r.status), r.status === 0 ? 'Нет связи' : 'HTTP ' + r.status));
  if (r.status === 429 && r.retryAfter) note = 'Повторить можно через ' + r.retryAfter + ' с';
  if (note) line.appendChild(el('span', 'note', note));
  box.appendChild(line);

  const data = r.data || {};
  const rows = [];
  if (data.code) rows.push(['code', data.code]);
  if (data.message) rows.push(['message', data.message]);
  if (typeof data.status === 'string') rows.push(['status', data.status]);
  if (data.businessKey) rows.push(['businessKey', data.businessKey]);
  rows.push([data.correlationId ? 'correlationId' : 'X-Correlation-Id', data.correlationId || r.cid]);

  const list = el('dl', 'fields');
  for (const row of rows) {
    const item = el('div', 'field');
    item.appendChild(el('dt', null, row[0]));
    item.appendChild(el('dd', null, row[1]));
    list.appendChild(item);
  }
  box.appendChild(list);
}

function renderMessage(box, text) {
  box.replaceChildren();
  box.hidden = false;
  box.appendChild(el('h2', null, 'Ответ сервера'));
  box.appendChild(el('p', 'empty', text));
}

function renderHistory(box, rows) {
  box.replaceChildren();
  const list = el('ol', 'timeline');
  for (const row of rows) {
    const item = el('li');
    item.appendChild(el('span', null, row.to + ' · ' + STATUS_RU[row.to] + (row.migrated ? ' (перенесён)' : '')));
    const when = dateFormat.format(new Date(row.changedAt)) + (row.changedBy ? ' · ' + row.changedBy : '');
    item.appendChild(el('span', 'when', when));
    list.appendChild(item);
  }
  box.appendChild(list);
}

// ---------- экраны, вход и выход ----------

function showScreen(name) {
  byId('screen-auth').hidden = name !== 'auth';
  byId('screen-user').hidden = name !== 'user';
  byId('screen-staff').hidden = name !== 'staff';
  byId('session').hidden = name === 'auth';
}

function showTab(name) {
  const login = name === 'login';
  byId('login-form').hidden = !login;
  byId('register-form').hidden = login;
  byId('tab-login').classList.toggle('active', login);
  byId('tab-register').classList.toggle('active', !login);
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
    byId('timer').textContent = 'пропуск ещё ' + minutes + ':' + seconds;
  };
  tick();
  timerId = setInterval(tick, 1000);
}

// Выбросить пропуск и стереть всё, что показывали вошедшему, чтобы следующий этого не увидел
function dropSession() {
  token = null;
  role = null;
  unit = null;
  clearInterval(timerId);
  for (const id of ['who', 'timer', 'role-current']) byId(id).textContent = '';
  for (const id of ['mine-list', 'mine-history', 'staff-history', 'staff-result', 'user-result']) {
    byId(id).replaceChildren();
  }
  for (const id of ['login-password', 'register-password', 'register-repeat', 'recipient-name', 'role-name',
    'edit-title', 'open-id']) {
    byId(id).value = '';
  }
  byId('user-result').hidden = true;
  drawUnit();
  showTab('login');
  showScreen('auth');
}

function logout() {
  dropSession();
  byId('banner').hidden = true;
  byId('auth-result').hidden = true;
}

function expired() {
  dropSession();
  byId('auth-result').hidden = true;
  const banner = byId('banner');
  banner.textContent = 'Пропуск истёк, войдите заново';
  banner.hidden = false;
}

// пропуск был, а сервер его не принял: значит он больше не действует
function checkExpired(r) {
  if (r.status === 401 && token) {
    expired();
    return true;
  }
  return false;
}

async function login(username, password) {
  const r = await call('POST', '/api/v1/auth/login', { username: username, password: password });
  if (r.status !== 200) {
    renderResult(byId('auth-result'), r, 'Пропуска нет');
    return;
  }
  token = r.data.accessToken;
  expiresAt = Date.now() + r.data.expiresIn * 1000;

  const me = await call('GET', '/api/me');
  if (me.status !== 200) {
    token = null;
    renderResult(byId('auth-result'), me, 'Не удалось узнать роль');
    return;
  }
  role = me.data.authorities[0].replace('ROLE_', '');
  byId('who').textContent = me.data.username + ' · ' + role + ' (' + ROLE_RU[role] + ')';
  byId('login-password').value = '';
  byId('banner').hidden = true;
  byId('auth-result').hidden = true;
  startTimer();

  if (role === 'USER') {
    showScreen('user');
    await loadMine();
    return;
  }
  for (const node of document.querySelectorAll('.chief-only')) node.hidden = role !== 'CHIEF_PHYSICIAN';
  renderMessage(byId('staff-result'), 'Пока нет запросов');
  drawUnit();
  showScreen('staff');
  if (lastUnitId) await openUnit(lastUnitId, false);
}

async function register() {
  const username = byId('register-username').value.trim();
  const password = byId('register-password').value;
  if (password !== byId('register-repeat').value) {
    renderMessage(byId('auth-result'), 'Пароли не совпадают, запрос не отправлен');
    return;
  }
  const r = await call('POST', '/api/v1/auth/register', { username: username, password: password });
  if (r.status !== 201) {
    renderResult(byId('auth-result'), r, 'Аккаунт не создан');
    return;
  }
  byId('register-password').value = '';
  byId('register-repeat').value = '';
  byId('login-username').value = r.data.username;
  showTab('login');
  renderResult(byId('auth-result'), r, 'Аккаунт создан, теперь войдите');
}

// Запрос без пропуска: показывает, что защита закрывает API
async function checkProtection() {
  const r = await call('GET', '/api/v1/my/blood-units');
  renderResult(byId('auth-result'), r, 'Запрос ушёл без пропуска');
}

// ---------- пользователь: мои пакеты ----------

async function loadMine() {
  const r = await call('GET', '/api/v1/my/blood-units');
  if (checkExpired(r)) return;
  const list = byId('mine-list');
  list.replaceChildren();
  byId('mine-history').replaceChildren();
  byId('mine-history-title').textContent = 'История';
  if (r.status !== 200) {
    renderResult(byId('user-result'), r, '');
    return;
  }
  if (r.data.length === 0) {
    list.appendChild(el('p', 'empty', 'Пока вам не назначили ни одного пакета. Назначает главврач.'));
    return;
  }
  for (const item of r.data) {
    const button = el('button', 'unit-item');
    button.type = 'button';
    const row = el('span', 'row');
    row.appendChild(el('span', 'mono', item.businessKey));
    row.appendChild(el('span', 'badge ' + (item.status === 'ISSUED' ? 'ok' : 'step current'),
      item.status + ' · ' + STATUS_RU[item.status]));
    button.appendChild(row);
    const group = item.bloodGroup ? 'группа ' + item.bloodGroup : 'группа не указана';
    const rh = item.rhFactor ? (item.rhFactor === 'POSITIVE' ? ', резус +' : ', резус −') : '';
    button.appendChild(el('span', 'sub', group + rh));
    button.addEventListener('click', function () {
      for (const other of list.querySelectorAll('.unit-item')) other.classList.remove('active');
      button.classList.add('active');
      loadMyHistory(item);
    });
    list.appendChild(button);
  }
  list.querySelector('.unit-item').click();
}

async function loadMyHistory(item) {
  const r = await call('GET', '/api/v1/blood-units/' + encodeURIComponent(item.id) + '/history');
  if (checkExpired(r)) return;
  byId('mine-history-title').textContent = 'История ' + item.businessKey;
  if (r.status === 200) renderHistory(byId('mine-history'), r.data);
  else renderResult(byId('user-result'), r, '');
}

// ---------- сотрудник: пакет ----------

function drawUnit() {
  const chain = byId('chain');
  chain.replaceChildren();
  const steps = unit && unit.status === 'DISCARDED' ? STEPS.concat('DISCARDED') : STEPS;
  for (const step of steps) {
    chain.appendChild(el('span', unit && step === unit.status ? 'step current' : 'step', step));
  }
  byId('unit-line').textContent = unit
    ? unit.businessKey + ' · ' + unit.title
      + (unit.bloodGroup ? ' · группа ' + unit.bloodGroup : '')
      + (unit.rhFactor ? (unit.rhFactor === 'POSITIVE' ? ' · резус +' : ' · резус −') : '')
    : 'Пакет не открыт: создайте новый или откройте по id';
  byId('id-row').hidden = !unit;
  byId('unit-id').textContent = unit ? unit.id : '';
  byId('recipient-line').textContent = unit ? 'Получатель: ' + (unit.recipient || 'не назначен') : '';
  drawLock();
}

// Замок на кнопке выдачи открыт, только когда выдача пройдёт: главврач, статус RELEASED и есть получатель.
// Это подсказка, а не защита: кнопка нажимается всегда, а решает сервер (403 или 409).
function drawLock() {
  const canIssue = role === 'CHIEF_PHYSICIAN' && !!unit && unit.status === 'RELEASED' && !!unit.recipient;
  byId('lock-shackle').setAttribute('d', canIssue
    ? 'M8 11V6a4 4 0 0 1 7.8-1.2'      // дужка поднята и разомкнута
    : 'M8 11V8a4 4 0 0 1 8 0v3');      // дужка закрыта
}

function setUnit(data) {
  unit = data;
  lastUnitId = data.id;
  drawUnit();
}

async function loadStaffHistory() {
  if (!unit) {
    byId('staff-history').replaceChildren();
    return;
  }
  const r = await call('GET', unitPath('/history'));
  if (checkExpired(r)) return;
  if (r.status === 200) renderHistory(byId('staff-history'), r.data);
  else byId('staff-history').replaceChildren();
}

async function openUnit(id, showAnswer) {
  const r = await call('GET', '/api/v1/blood-units/' + encodeURIComponent(id));
  if (checkExpired(r)) return;
  if (r.status === 200) setUnit(r.data);
  else if (!showAnswer) lastUnitId = null;
  if (showAnswer) renderResult(byId('staff-result'), r, r.status === 200 ? 'Пакет открыт' : '');
  await loadStaffHistory();
}

async function reread() {
  if (!unit) return;
  const r = await call('GET', unitPath());
  if (r.status === 200) setUnit(r.data);
}

// Общий шаг для действий над открытым пакетом: отправить, показать ответ, перечитать пакет и историю
async function onUnit(method, suffix, body, successNote) {
  if (!unit) {
    renderMessage(byId('staff-result'), 'Сначала создайте или откройте пакет');
    return null;
  }
  const r = await call(method, unitPath(suffix), body);
  if (checkExpired(r)) return null;
  let note = '';
  if (r.status === 200) {
    setUnit(r.data);
    note = successNote(r.data);
  } else if (r.status === 204) {
    unit = null;      // удалён: показывать и перечитывать больше нечего
    lastUnitId = null;
    drawUnit();
    note = 'Пакет удалён';
  } else {
    await reread();   // после отказа видно, что в таблице ничего не изменилось
    note = 'Статус в таблице: ' + unit.status;
  }
  renderResult(byId('staff-result'), r, note);
  await loadStaffHistory();
  return r;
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

async function createUnit() {
  const body = description('new');
  body.businessKey = byId('new-number').value.trim();
  const r = await call('POST', '/api/v1/blood-units', body);
  if (checkExpired(r)) return false;
  if (r.status === 201) {
    setUnit(r.data);
    byId('new-number').value = randomNumber();
  }
  renderResult(byId('staff-result'), r, r.status === 201 ? 'Пакет создан' : '');
  if (r.status === 201) await loadStaffHistory();
  return r.status === 201;
}

// Три запроса подряд: создать, на анализы, допустить. Стоп на первой ошибке
async function createReady() {
  if (!await createUnit()) return;
  for (const verb of ['test', 'release']) {
    const r = await onUnit('POST', '/' + verb, null, data => 'Новый статус: ' + data.status);
    if (!r || r.status !== 200) return;
  }
}

async function deleteUnit() {
  const button = byId('delete-btn');
  // первое нажатие только спрашивает, второе удаляет
  if (unit && button.dataset.sure !== unit.id) {
    button.dataset.sure = unit.id;
    button.textContent = 'Точно удалить ' + unit.businessKey + '?';
    setTimeout(resetDelete, 5000);
    return;
  }
  resetDelete();
  await onUnit('DELETE', '', null, () => '');
}

function resetDelete() {
  byId('delete-btn').dataset.sure = '';
  byId('delete-btn').textContent = 'Удалить пакет';
}

async function assignRecipient() {
  const name = byId('recipient-name').value.trim();
  await onUnit('PUT', '/recipient', { username: name }, data => 'Получатель: ' + data.recipient);
}

async function copyId() {
  if (!unit) return;
  try {
    await navigator.clipboard.writeText(unit.id);
    renderMessage(byId('staff-result'), 'id скопирован');
  } catch (e) {
    renderMessage(byId('staff-result'), 'Браузер не дал скопировать, выделите id вручную');
  }
}

// ---------- главврач: роли ----------

async function findUser() {
  const name = byId('role-name').value.trim();
  if (!name) return;
  const r = await call('GET', '/api/v1/users/' + encodeURIComponent(name));
  if (checkExpired(r)) return;
  byId('role-current').textContent = r.status === 200 ? r.data.username + ': роль ' + r.data.role : '';
  if (r.status !== 200) renderResult(byId('staff-result'), r, '');
}

async function setRole() {
  const name = byId('role-name').value.trim();
  if (!name) return;
  const r = await call('PUT', '/api/v1/users/' + encodeURIComponent(name) + '/role',
    { role: byId('role-value').value });
  if (checkExpired(r)) return;
  byId('role-current').textContent = r.status === 200 ? r.data.username + ': роль ' + r.data.role : '';
  renderResult(byId('staff-result'), r, r.status === 200 ? 'Роль изменена' : '');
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
  login(byId('login-username').value.trim(), byId('login-password').value);
});
byId('register-form').addEventListener('submit', function (event) {
  event.preventDefault();
  register();
});
onClick('tab-login', () => showTab('login'));
onClick('tab-register', () => showTab('register'));
onClick('logout-btn', logout);
onClick('check-btn', checkProtection);
onClick('mine-refresh', loadMine);
onClick('create-btn', createUnit);
onClick('create-ready-btn', createReady);
onClick('open-btn', () => openUnit(byId('open-id').value.trim() || 'empty', true));
onClick('copy-btn', copyId);
onClick('assign-btn', assignRecipient);
onClick('put-btn', () => onUnit('PUT', '', Object.assign({ title: '' }, description('edit')), () => 'Описание заменено'));
onClick('patch-btn', () => onUnit('PATCH', '', description('edit'), () => 'Описание изменено'));
onClick('delete-btn', deleteUnit);
onClick('role-find-btn', findUser);
onClick('role-set-btn', setRole);
for (const button of document.querySelectorAll('[data-verb]')) {
  button.addEventListener('click', function () {
    onUnit('POST', '/' + button.dataset.verb, null, data => 'Новый статус: ' + data.status);
  });
}

fillSelect('new-group', GROUPS);
fillSelect('edit-group', GROUPS);
fillSelect('new-rh', RHESUS);
fillSelect('edit-rh', RHESUS);
byId('new-number').value = randomNumber();
drawUnit();
showTab('login');
showScreen('auth');
