const $ = selector => document.querySelector(selector);
const $$ = selector => [...document.querySelectorAll(selector)];
const state = { user: null, duration: 30, boardDuration: 30, historyDuration: 30, challenge: null, challengeRequest: 0, deadline: 0, timer: null, done: false, started: false, startPromise: null, authMode: 'login' };

async function api(path, data) {
  const options = data ? { method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded' }, body: new URLSearchParams(data) } : {};
  const response = await fetch(path, options);
  const result = await response.json();
  if (!response.ok) throw new Error(result.error || 'Something went wrong');
  return result;
}

function escapeHtml(value) { return String(value).replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c])); }
function accountView() {
  $('#account').innerHTML = state.user
    ? `<button class="account-button" id="logoutButton">${escapeHtml(state.user)} · sign out</button>`
    : '<button class="account-button" id="loginButton">sign in</button>';
  $('#loginButton')?.addEventListener('click', () => openAuth('login'));
  $('#logoutButton')?.addEventListener('click', async () => { await api('/api/logout', {}); state.user = null; accountView(); await newTest(); if (!$('#historyView').classList.contains('hidden')) showView('test'); });
}

async function newTest() {
  const request = ++state.challengeRequest;
  clearInterval(state.timer);
  state.done = false;
  state.started = false;
  state.startPromise = null;
  $('#resultCard').classList.add('hidden');
  $('#typingInput').value = '';
  $('#typingInput').disabled = true;
  state.challenge = null;
  $('#prompt').classList.remove('finished');
  $('#prompt').textContent = 'Loading your words…';
  $('#testHint').textContent = 'click the text and start typing';
  try {
    const challenge = await api(`/api/challenge?duration=${state.duration}`);
    if (request !== state.challengeRequest) return;
    state.challenge = challenge;
    $('#typingInput').disabled = false;
    renderPrompt();
    updateStats();
    $('#typingInput').focus();
  } catch (error) { if (request === state.challengeRequest) $('#prompt').textContent = error.message; }
}

function renderPrompt() {
  if (!state.challenge) return;
  const typed = $('#typingInput').value;
  const prompt = $('#prompt');
  const text = state.challenge.text;
  const fragment = document.createDocumentFragment();
  for (let i = 0; i < text.length; i++) {
    const span = document.createElement('span');
    span.textContent = text[i];
    if (i < typed.length) span.className = typed[i] === text[i] ? 'correct' : 'incorrect';
    else if (i === typed.length && !state.done) span.className = 'cursor';
    fragment.append(span);
  }
  prompt.replaceChildren(fragment);
  const cursor = prompt.querySelector('.cursor');
  if (cursor) prompt.scrollTop = Math.max(0, cursor.offsetTop - prompt.offsetTop - 65);
}

function updateStats() {
  if (!state.challenge) return;
  const typed = $('#typingInput').value;
  let correct = 0;
  for (let i = 0; i < typed.length; i++) if (typed[i] === state.challenge.text[i]) correct++;
  const elapsed = state.started ? Math.max(1, state.duration * 1000 - Math.max(0, state.deadline - Date.now())) : 1;
  $('#timeStat').textContent = state.started ? Math.max(0, Math.ceil((state.deadline - Date.now()) / 1000)) : state.duration;
  $('#wpmStat').textContent = Math.round(correct / 5 / (elapsed / 60000));
  $('#accuracyStat').textContent = (typed.length ? Math.round(correct / typed.length * 100) : 100) + '%';
}

async function finishTest() {
  if (state.done || !state.challenge) return;
  const request = state.challengeRequest;
  const challenge = state.challenge;
  state.done = true;
  clearInterval(state.timer);
  $('#typingInput').disabled = true;
  $('#prompt').classList.add('finished');
  renderPrompt();
  $('#testHint').textContent = 'test complete';
  try {
    if (state.startPromise) await state.startPromise;
    if (request !== state.challengeRequest) return;
    const result = await api('/api/results', { token: challenge.token, typed: $('#typingInput').value });
    if (request !== state.challengeRequest) return;
    $('#wpmStat').textContent = Math.round(result.wpm);
    $('#accuracyStat').textContent = result.accuracy + '%';
    $('#resultCard').innerHTML = `<div><strong>${result.wpm} wpm</strong><br><span>${result.accuracy}% accuracy · ${result.correct}/${result.total} correct characters · ${result.saved ? 'saved to your profile' : 'sign in to save results'}</span></div><button id="againButton">try again ↗</button>`;
    $('#resultCard').classList.remove('hidden');
    $('#againButton').addEventListener('click', newTest);
  } catch (error) { if (request === state.challengeRequest) $('#testHint').textContent = error.message; }
}

function showView(view) {
  $$('.view').forEach(el => el.classList.toggle('hidden', el.id !== view + 'View'));
  $$('.nav').forEach(el => el.classList.toggle('active', el.dataset.view === view));
  if (view === 'leaderboard') loadLeaderboard();
  if (view === 'history') loadHistory();
}

async function loadLeaderboard() {
  const list = $('#leaderboardList');
  list.innerHTML = '<div class="empty">Loading leaderboard…</div>';
  try {
    const rows = await api(`/api/leaderboard?duration=${state.boardDuration}`);
    list.innerHTML = rows.length ? rows.map((row, i) => `<div class="row"><span class="rank">#${i + 1}</span><span class="row-name">${escapeHtml(row.username)}</span><span class="row-number">${row.wpm}<small> wpm</small></span><span class="row-number">${row.accuracy}<small> %</small></span></div>`).join('') : '<div class="empty">No scores yet. Be the first on the board.</div>';
  } catch (error) { list.innerHTML = `<div class="empty">${escapeHtml(error.message)}</div>`; }
}

async function loadHistory() {
  const list = $('#historyList');
  const bestList = $('#bestList');
  if (!state.user) { bestList.replaceChildren(); list.innerHTML = '<div class="empty">Sign in to see your past tests.<br><button id="historyLogin">Sign in</button></div>'; $('#historyLogin').addEventListener('click', () => openAuth('login')); return; }
  const selectedDuration = state.historyDuration;
  const selectedUser = state.user;
  list.innerHTML = '<div class="empty">Loading history…</div>';
  bestList.innerHTML = '<div class="empty">Loading personal bests…</div>';
  try {
    const [rows, bests] = await Promise.all([api(`/api/history?duration=${selectedDuration}`), api('/api/bests')]);
    if (selectedDuration !== state.historyDuration || selectedUser !== state.user) return;
    list.innerHTML = rows.length ? rows.map(row => `<div class="row"><span class="rank">⌁</span><span><span class="row-name">${row.duration}s test</span><br><span class="row-sub">${new Date(row.createdAt).toLocaleDateString()}</span></span><span class="row-number">${row.wpm}<small> wpm</small></span><span class="row-number">${row.accuracy}<small> %</small></span></div>`).join('') : '<div class="empty">No tests saved yet. Take your first one!</div>';
    bestList.innerHTML = [15, 30, 60].map(duration => {
      const best = bests.find(row => row.duration === duration);
      return `<div class="best"><span>${duration}s</span><strong>${best ? best.wpm : '—'}<small>${best ? ' wpm' : ''}</small></strong><small>${best ? best.accuracy + '% accuracy' : 'no result yet'}</small></div>`;
    }).join('');
  } catch (error) { if (selectedDuration === state.historyDuration && selectedUser === state.user) { list.innerHTML = `<div class="empty">${escapeHtml(error.message)}</div>`; bestList.replaceChildren(); } }
}

function openAuth(mode) {
  state.authMode = mode;
  $('#authTitle').textContent = mode === 'register' ? 'Join hacktype.' : 'Welcome back.';
  $('#authSubtitle').textContent = mode === 'register' ? 'Create an account to track your progress.' : 'Sign in to save your progress.';
  $('#authSubmit').textContent = mode === 'register' ? 'create account' : 'sign in';
  $('#switchText').textContent = mode === 'register' ? 'Already have an account?' : 'New here?';
  $('#switchAuth').textContent = mode === 'register' ? 'Sign in' : 'Create an account';
  $('#authError').textContent = '';
  $('#authForm').reset();
  $('#authDialog').showModal();
}

$('#prompt').addEventListener('click', () => $('#typingInput').focus());
$('#prompt').addEventListener('keydown', () => $('#typingInput').focus());
$('#typingInput').addEventListener('input', () => {
  if (state.done || !state.challenge) return;
  if (!state.started && $('#typingInput').value.length) {
    state.started = true;
    state.deadline = Date.now() + state.duration * 1000;
    state.startPromise = api('/api/start', { token: state.challenge.token });
    state.startPromise.catch(() => {});
    state.timer = setInterval(() => { updateStats(); if (Date.now() >= state.deadline) finishTest(); }, 100);
    $('#testHint').textContent = 'keep your rhythm';
  }
  renderPrompt(); updateStats();
  if ($('#typingInput').value.length === state.challenge.text.length) finishTest();
});
$('#typingInput').addEventListener('paste', event => event.preventDefault());
$('#restartButton').addEventListener('click', newTest);
document.addEventListener('keydown', event => { if (event.key === 'Enter' && event.getModifierState('Meta') && event.getModifierState('Alt')) newTest(); });
$$('.mode').forEach(button => button.addEventListener('click', () => { state.duration = Number(button.dataset.duration); $$('.mode').forEach(el => el.classList.toggle('active', el === button)); newTest(); }));
$$('.board-mode').forEach(button => button.addEventListener('click', () => { state.boardDuration = Number(button.dataset.duration); $$('.board-mode').forEach(el => el.classList.toggle('active', el === button)); loadLeaderboard(); }));
$$('.history-mode').forEach(button => button.addEventListener('click', () => { state.historyDuration = Number(button.dataset.duration); $$('.history-mode').forEach(el => el.classList.toggle('active', el === button)); loadHistory(); }));
$$('.nav').forEach(button => button.addEventListener('click', () => showView(button.dataset.view)));
$('#closeDialog').addEventListener('click', () => $('#authDialog').close());
$('#switchAuth').addEventListener('click', () => { $('#authDialog').close(); openAuth(state.authMode === 'login' ? 'register' : 'login'); });
$('#authForm').addEventListener('submit', async event => {
  event.preventDefault();
  $('#authError').textContent = '';
  const data = Object.fromEntries(new FormData(event.currentTarget));
  try {
    const result = await api('/api/' + state.authMode, data);
    state.user = result.user;
    $('#authDialog').close();
    accountView();
    await newTest();
    showView('test');
  } catch (error) { $('#authError').textContent = error.message; }
});

api('/api/me').then(result => { state.user = result.user; accountView(); }).catch(() => {});
newTest();
