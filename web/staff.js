'use strict';

/* GrabIt staff side: PIN sign-in, the big counter display (#board) and the admin screen (#admin).
   Loaded after app.js, so it can use its helpers ($, api, esc, money, state, toast ...). */

// ---------------------------------------------------------------- staff sign-in

let afterLogin = 'bills';

function showStaffTabs(on) {
  $('#staffBar').hidden = !on;
  $('#staffBtn').classList.toggle('is-on', on);
  $('#staffBtn').lastElementChild.textContent = on ? 'Staff ✓' : 'Staff';
  document.body.classList.toggle('staff-on', on);
}

function openStaffLogin(target) {
  afterLogin = STAFF_VIEWS.includes(target) ? target : 'bills';
  $('#staffPin').value = '';
  $('#staffMsg').textContent = '';
  $('#staffModal').hidden = false;
  setTimeout(() => $('#staffPin').focus(), 30);
}

function closeStaffLogin() { $('#staffModal').hidden = true; }

function staffSignedOut() {
  staff.token = '';
  sessionStorage.removeItem('grabit.staff');
  showStaffTabs(false);
  if (STAFF_VIEWS.includes(state.view)) go('menu');
}

$('#staffForm').addEventListener('submit', async (e) => {
  e.preventDefault();
  try {
    const r = await api('staff/login', { method: 'POST', body: JSON.stringify({ pin: $('#staffPin').value }) });
    staff.token = r.token;
    sessionStorage.setItem('grabit.staff', r.token);
    closeStaffLogin();
    showStaffTabs(true);
    toast('Signed in as staff.');
    go(afterLogin);
  } catch (err) {
    $('#staffMsg').textContent = err.message;
    $('#staffPin').select();
  }
});

document.addEventListener('keydown', (e) => {
  if (e.key === 'Escape') { closeStaffLogin(); closeDishModal(); }
});

// ---------------------------------------------------------------- live counter display (#board)

function tvClock() {
  return new Date().toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
}

async function loadTv() {
  const [b, a] = await Promise.all([api('board'), api('announcements?n=1')]);
  const ready = b.ready.length
    ? b.ready.map((o) => '<div class="tv-token"><b>' + esc(o.token) + '</b><span>' + esc(o.name) + '</span></div>').join('')
    : '<div class="tv-empty">No orders waiting right now.<br><small>Order from the app and your token appears here.</small></div>';
  const cooking = b.preparing.length
    ? b.preparing.map((o) => '<li><b>' + esc(o.token) + '</b><span>' + esc(o.name) + '</span><em>~' + o.remainingMinutes + ' min</em></li>').join('')
    : '<li class="none">Kitchen is clear</li>';
  const next = b.next.length
    ? b.next.map((o) => '<span class="tv-chip">' + esc(o.token) + '</span>').join('')
    : '<span class="none">Nobody waiting</span>';
  setHTML($('#tvRoot'),
    '<div class="tv-top"><div><span class="tv-brand">GrabIt</span><span class="tv-college">' + esc(state.college) + '</span></div>'
    + '<div class="tv-meta"><span class="tv-clock">' + tvClock() + '</span><button class="btn btn-small" data-act="fullscreen">Full screen</button></div></div>'
    + '<div class="tv-grid">'
    + '<section class="tv-ready"><h2><i></i> Ready for pickup</h2><div class="tv-tokens">' + ready + '</div></section>'
    + '<aside class="tv-side"><section><h3>Being cooked</h3><ul class="tv-list">' + cooking + '</ul></section>'
    + '<section><h3>Up next <small>' + b.inLine + ' in line</small></h3><div class="tv-next">' + next + '</div></section>'
    + '<section class="tv-eta"><h3>A new order is ready in about</h3><div><b>' + b.newOrderEtaMinutes + '</b> min</div></section></aside></div>'
    + '<div class="tv-foot">' + (a.items[0] ? esc(a.items[0].message) : 'Welcome!') + '</div>');
}

// ---------------------------------------------------------------- admin

const adm = { tab: 'menu', items: [], editing: null };
const WEEK = [[1, 'Mon'], [2, 'Tue'], [3, 'Wed'], [4, 'Thu'], [5, 'Fri'], [6, 'Sat'], [7, 'Sun']];
const VARIANTS = {
  Meals: [[1, 'Vegetarian'], [0, 'Non-vegetarian']],
  Snacks: [[0, 'Mild'], [1, 'Spicy'], [2, 'Very spicy'], [3, 'Extra hot']],
  Beverages: [[1, 'Served hot'], [0, 'Served cold']],
  Desserts: [[0, 'Sweet']],
};

function admTabs() {
  const tab = (id, label, icon) => '<button class="seg' + (adm.tab === id ? ' is-on' : '') + '" data-act="adm-tab" data-tab="' + id + '">' + ic(icon) + ' ' + label + '</button>';
  return '<div class="seg-row">' + tab('menu', 'Menu', 'menu') + tab('files', 'Import / export', 'download') + tab('db', 'Database', 'db') + '</div>';
}

async function loadAdmin(force) {
  const root = $('#adminRoot');
  if (adm.tab === 'menu') {
    const d = await api('admin/menu');
    adm.items = d.items;
    setHTML(root, '<h2 class="page-title">Menu &amp; data</h2>' + admTabs() + adminMenuHTML());
  } else if (adm.tab === 'files') {
    if (force || !root.dataset.files) {
      root.dataset.files = '1';
      setHTML(root, '<h2 class="page-title">Menu &amp; data</h2>' + admTabs() + adminFilesHTML());
    }
  } else {
    const [s, r, bk, lg] = await Promise.all([api('admin/summary'), api('admin/sql-report'), api('admin/backups'), api('admin/log?n=12')]);
    setHTML(root, '<h2 class="page-title">Menu &amp; data</h2>' + admTabs() + adminDbHTML(s, r, bk, lg));
  }
  if (adm.tab !== 'files') delete root.dataset.files;
}

function adminMenuHTML() {
  const rows = adm.items.map((i) =>
    '<tr><td><span class="id-pill">' + esc(i.id) + '</span></td>'
    + '<td><span class="emo">' + i.emoji + '</span> <b>' + esc(i.name) + '</b><small>' + esc(i.description) + '</small></td>'
    + '<td><span class="cat-dot" style="background:' + catColor(i.category) + '"></span>' + esc(i.category) + '</td>'
    + '<td>' + money(i.price) + '</td>'
    + '<td>' + i.stock + ' <small>of ' + i.dailyStock + '</small></td>'
    + '<td><small>' + esc(i.days) + '</small></td>'
    + '<td class="acts"><button class="btn btn-small" data-act="adm-edit" data-id="' + esc(i.id) + '">' + ic('edit') + ' Edit</button>'
    + '<button class="btn btn-small btn-danger" data-act="adm-delete" data-id="' + esc(i.id) + '" aria-label="Delete ' + esc(i.name) + '">' + ic('trash') + '</button></td></tr>').join('');
  return '<div class="adm-bar"><p class="muted">' + adm.items.length + ' dishes stored in the database. Changes show on the student menu straight away.</p>'
    + '<button class="btn btn-primary" data-act="adm-new">' + ic('plus') + ' Add a dish</button></div>'
    + '<div class="table-wrap"><table class="grid"><thead><tr><th>Id</th><th>Dish</th><th>Section</th><th>Price</th><th>Left today</th><th>Served on</th><th></th></tr></thead><tbody>' + rows + '</tbody></table></div>';
}

function adminFilesHTML() {
  return '<div class="a-grid">'
    + '<section class="a-panel"><h3>Export</h3><p class="sub">Written to the server\'s exports folder with a FileWriter, then sent to you.</p>'
    + '<div class="stack"><button class="btn" data-act="adm-export" data-what="menu.csv">' + ic('download') + ' Menu as CSV</button>'
    + '<button class="btn" data-act="adm-export" data-what="orders.csv">' + ic('download') + ' All orders as CSV</button></div></section>'
    + '<section class="a-panel"><h3>Import menu from CSV</h3><p class="sub">Columns: id, name, category, price, stock, emoji, description, days, variant. Good rows are saved, bad rows are listed with their line number.</p>'
    + '<input type="file" id="csvFile" accept=".csv,text/csv"><textarea id="csvText" rows="6" placeholder="…or paste CSV text here" spellcheck="false"></textarea>'
    + '<button class="btn btn-dark" data-act="adm-import">Import</button><div id="importResult"></div></section></div>';
}

function tableHTML(columns, rows) {
  return '<div class="table-wrap"><table class="grid compact"><thead><tr>' + columns.map((c) => '<th>' + esc(c) + '</th>').join('') + '</tr></thead><tbody>'
    + (rows.length ? rows.map((r) => '<tr>' + r.map((v) => '<td>' + esc(v) + '</td>').join('') + '</tr>').join('') : '<tr><td colspan="' + columns.length + '" class="muted">No rows yet</td></tr>')
    + '</tbody></table></div>';
}

function adminDbHTML(s, r, bk, lg) {
  const counts = Object.entries(s.tables).map(([t, n]) => '<div class="kpi"><div class="n">' + n + '</div><div class="l">' + esc(t) + '</div></div>').join('');
  const reports = r.available
    ? r.reports.map((q) => '<section class="a-panel wide"><h3>' + esc(q.title) + '</h3><pre class="sql">' + esc(q.sql) + '</pre>' + tableHTML(q.columns, q.rows) + '</section>').join('')
    : '<section class="a-panel wide"><h3>SQL reports</h3><p class="muted">' + esc(r.message) + '</p></section>';
  return '<p class="muted">Storage: <b>' + esc(s.storage) + '</b></p><div class="kpis">' + counts + '</div>'
    + '<div class="a-grid">' + reports
    + '<section class="a-panel"><h3>Backups</h3><p class="sub">A consistent snapshot of the database, copied with byte streams.</p>'
    + '<button class="btn btn-dark" data-act="adm-backup">' + ic('db') + ' Back up now</button>'
    + '<ul class="plain">' + bk.items.map((b) => '<li>' + esc(b.name) + ' <small>' + Math.round(b.bytes / 1024) + ' KB</small></li>').join('') + '</ul></section>'
    + '<section class="a-panel"><h3>Event log</h3><p class="sub">Last lines of logs/grabit.log, written by the Announcer thread.</p><pre class="log">' + esc(lg.lines.join('\n') || 'Nothing logged yet.') + '</pre></section>'
    + '</div>';
}

// ---- add / edit dish dialog

function closeDishModal() { $('#dishModal').hidden = true; }

function variantOptions(category, selected) {
  return (VARIANTS[category] || VARIANTS.Meals).map(([v, label]) => '<option value="' + v + '"' + (Number(selected) === v ? ' selected' : '') + '>' + label + '</option>').join('');
}

function openDishModal(item) {
  adm.editing = item;
  const it = item || { id: '', name: '', category: 'Snacks', price: '', dailyStock: 30, stock: '', emoji: '', description: '', variant: 0, dayList: [1, 2, 3, 4, 5, 6, 7] };
  $('#dishModal').innerHTML = '<form class="modal-card wide" id="dishForm" novalidate>'
    + '<h3 id="dishTitle">' + (item ? 'Edit ' + esc(item.name) : 'Add a dish') + '</h3>'
    + '<div class="form-grid">'
    + '<div><label for="fId">Id</label><input id="fId" type="text" maxlength="6" placeholder="S07" value="' + esc(it.id) + '"' + (item ? ' disabled' : '') + '></div>'
    + '<div><label for="fName">Name</label><input id="fName" type="text" maxlength="40" placeholder="Cheese Toast" value="' + esc(it.name) + '"></div>'
    + '<div><label for="fCat">Section</label><select id="fCat">' + state.categories.concat([]).map((c) => '<option' + (c === it.category ? ' selected' : '') + '>' + c + '</option>').join('') + '</select></div>'
    + '<div><label for="fVariant">Type</label><select id="fVariant">' + variantOptions(it.category, it.variant) + '</select></div>'
    + '<div><label for="fPrice">Price (₹)</label><input id="fPrice" type="text" inputmode="decimal" placeholder="35" value="' + esc(it.price) + '"></div>'
    + '<div><label for="fStock">Portions per day</label><input id="fStock" type="text" inputmode="numeric" value="' + esc(it.dailyStock) + '"></div>'
    + (item ? '<div><label for="fLeft">Left today</label><input id="fLeft" type="text" inputmode="numeric" value="' + esc(it.stock) + '"></div>' : '<div></div>')
    + '<div><label for="fEmoji">Emoji</label><input id="fEmoji" type="text" maxlength="8" placeholder="🥪" value="' + esc(it.emoji) + '"></div>'
    + '<div class="span2"><label for="fDesc">Description</label><input id="fDesc" type="text" maxlength="120" placeholder="Grilled with chutney and cheese" value="' + esc(it.description) + '"></div>'
    + '<div class="span2"><label>Served on</label><div class="day-picks">' + WEEK.map(([n, label]) =>
        '<label class="day-pick"><input type="checkbox" value="' + n + '"' + (it.dayList.includes(n) ? ' checked' : '') + '><span>' + label + '</span></label>').join('') + '</div></div>'
    + '</div><div class="field-msg" id="dishMsg" role="alert"></div>'
    + '<div class="modal-actions"><button type="button" class="btn" data-act="adm-close">Cancel</button><button class="btn btn-primary" type="submit">' + (item ? 'Save changes' : 'Add dish') + '</button></div></form>';
  $('#dishModal').hidden = false;
  $('#fCat').addEventListener('change', (e) => { $('#fVariant').innerHTML = variantOptions(e.target.value, -1); });
  $('#dishForm').addEventListener('submit', saveDish);
  setTimeout(() => (item ? $('#fName') : $('#fId')).focus(), 30);
}

async function saveDish(e) {
  e.preventDefault();
  const days = $$('.day-pick input:checked').map((c) => Number(c.value));
  const names = ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY'];
  const body = {
    id: $('#fId').value.trim(), name: $('#fName').value, category: $('#fCat').value, variant: Number($('#fVariant').value),
    price: $('#fPrice').value, stock: $('#fStock').value, emoji: $('#fEmoji').value, description: $('#fDesc').value,
    days: days.map((n) => names[n - 1]),
  };
  try {
    if (adm.editing) {
      body.stockToday = $('#fLeft').value;
      await api('admin/menu/' + encodeURIComponent(adm.editing.id), { method: 'PUT', body: JSON.stringify(body) });
      toast(body.name.trim() + ' updated.');
    } else {
      await api('admin/menu', { method: 'POST', body: JSON.stringify(body) });
      toast(body.name.trim() + ' added to the menu.');
    }
    closeDishModal();
    loadAdmin(true);
  } catch (err) {
    $('#dishMsg').textContent = err.message;
  }
}

async function downloadFile(path, filename) {
  const res = await fetch('/api/' + path, { headers: { 'X-Staff-Token': staff.token } });
  if (!res.ok) throw new Error('Download failed (' + res.status + ')');
  const url = URL.createObjectURL(await res.blob());
  const a = document.createElement('a');
  a.href = url; a.download = filename; document.body.appendChild(a); a.click(); a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 2000);
}

async function importCsv() {
  const file = $('#csvFile').files[0];
  const text = file ? await file.text() : $('#csvText').value;
  if (!text.trim()) { toast('Choose a CSV file or paste some CSV text first.', true); return; }
  try {
    const r = await api('admin/import/menu', { method: 'POST', body: text, headers: { 'Content-Type': 'text/csv' } });
    $('#importResult').innerHTML = '<div class="import-result"><b>' + r.created + ' added, ' + r.updated + ' updated, ' + r.rejected + ' rejected</b>'
      + (r.errors.length ? '<ul>' + r.errors.map((m) => '<li>' + esc(m) + '</li>').join('') + '</ul>' : '') + '</div>';
    if (r.imported) toast('Imported ' + r.imported + ' dishes.');
  } catch (e) { toast(e.message, true); }
}

document.addEventListener('click', async (e) => {
  const t = e.target.closest('[data-act]');
  if (!t) return;
  try {
    switch (t.dataset.act) {
      case 'staff-open': if (staff.token) go('bills'); else openStaffLogin('bills'); break;
      case 'staff-close': closeStaffLogin(); break;
      case 'staff-out':
        await api('staff/logout', { method: 'POST', body: '{}' }).catch(() => {});
        staffSignedOut(); toast('Signed out.'); break;
      case 'fullscreen': (document.fullscreenElement ? document.exitFullscreen() : document.documentElement.requestFullscreen()).catch(() => {}); break;
      case 'adm-tab': adm.tab = t.dataset.tab; loadAdmin(true); break;
      case 'adm-new': openDishModal(null); break;
      case 'adm-close': closeDishModal(); break;
      case 'adm-edit': openDishModal(adm.items.find((i) => i.id === t.dataset.id)); break;
      case 'adm-delete': {
        const item = adm.items.find((i) => i.id === t.dataset.id);
        if (window.confirm('Remove ' + item.name + ' from the menu? Past orders keep their records.')) {
          await api('admin/menu/' + encodeURIComponent(item.id), { method: 'DELETE' });
          toast(item.name + ' removed.'); loadAdmin(true);
        }
        break;
      }
      case 'adm-export': await downloadFile('admin/export/' + t.dataset.what, t.dataset.what); toast('Downloaded ' + t.dataset.what); break;
      case 'adm-import': await importCsv(); break;
      case 'adm-backup': {
        const r = await api('admin/backup', { method: 'POST', body: '{}' });
        toast('Backup saved: ' + r.name + ' (' + Math.round(r.bytes / 1024) + ' KB)'); loadAdmin(true); break;
      }
      default: break;
    }
  } catch (err) { toast(err.message, true); }
});

$('#dishModal').addEventListener('click', (e) => { if (e.target.id === 'dishModal') closeDishModal(); });
$('#staffModal').addEventListener('click', (e) => { if (e.target.id === 'staffModal') closeStaffLogin(); });
