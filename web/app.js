'use strict';

/* GrabIt front end: plain JavaScript, talks to the Java back end through /api/...
   Pages (hash routes): #menu  #cart  #checkout  #done  #track  #board  and, after staff sign-in,
   #kitchen  #analytics  #admin  (staff.js holds the staff sign-in, admin and counter-display code) */

// ---------------------------------------------------------------- helpers

const $ = (sel, root = document) => root.querySelector(sel);
const $$ = (sel, root = document) => Array.from(root.querySelectorAll(sel));
const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const money = (n) => '₹' + Math.round(Number(n)).toLocaleString('en-IN');
const fmtTime = (ms) => (ms ? new Date(ms).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' }) : '');
const dayName = (d) => d.charAt(0) + d.slice(1).toLowerCase();
const dayShort = (d) => dayName(d).slice(0, 3);
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
const ic = (name) => '<svg class="ic" aria-hidden="true"><use href="#i-' + name + '"/></svg>';

const DAYS = ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY'];
const VIEWS = ['menu', 'cart', 'checkout', 'done', 'track', 'board', 'bills', 'kitchen', 'analytics', 'admin'];
const STAFF_VIEWS = ['bills', 'kitchen', 'analytics', 'admin'];
const MAX_PER_ITEM = 10;

// Food photography for the existing menu-card art area. The emoji remains as a
// graceful fallback if an external image cannot be loaded.
const DISH_IMAGES = {
  M01: 'https://images.unsplash.com/photo-1546833999-b9f581a1996d?w=900&auto=format&fit=crop&q=85', // Veg thali
  M02: 'https://images.unsplash.com/photo-1512058564366-18510be2db19?w=900&auto=format&fit=crop&q=85', // Rajma chawal
  M03: 'https://images.unsplash.com/photo-1626132647523-66f5bf380027?w=900&auto=format&fit=crop&q=85', // Chole bhature
  M04: 'https://images.unsplash.com/photo-1631452180519-c014fe946bc7?w=900&auto=format&fit=crop&q=85', // Paneer butter masala
  M05: 'https://images.unsplash.com/photo-1589302168068-964664d93dc0?w=900&auto=format&fit=crop&q=85', // Chicken biryani
  M06: 'https://images.unsplash.com/photo-1512058564366-18510be2db19?w=900&auto=format&fit=crop&q=85', // Egg fried rice
  S01: 'https://images.unsplash.com/photo-1601050690597-df0568f70950?w=900&auto=format&fit=crop&q=85', // Samosa
  S02: 'https://images.unsplash.com/photo-1571091718767-18b5b1457add?w=900&auto=format&fit=crop&q=85', // Veg burger
  S03: 'https://images.unsplash.com/photo-1569718212165-3a8278d5f624?w=900&auto=format&fit=crop&q=85', // Masala Maggi
  S04: 'https://images.unsplash.com/photo-1528735602780-2552fd46c7af?w=900&auto=format&fit=crop&q=85', // Veg sandwich
  S05: 'https://images.unsplash.com/photo-1630384060421-cb20d0e0649d?w=900&auto=format&fit=crop&q=85', // French fries
  S06: 'https://images.unsplash.com/photo-1626700051175-6818013e1d4f?w=900&auto=format&fit=crop&q=85', // Paneer roll
  B01: 'https://images.unsplash.com/photo-1571934811356-5cc061b6821f?w=900&auto=format&fit=crop&q=85', // Masala chai
  B02: 'https://images.unsplash.com/photo-1461023058943-07fcbe16d735?w=900&auto=format&fit=crop&q=85', // Cold coffee
  B03: 'https://images.unsplash.com/photo-1632459250869-dff3ea071113?auto=format&fit=crop&w=900&q=85', // Lime soda
  B04: 'https://images.unsplash.com/photo-1572490122747-3968b75cc699?w=900&auto=format&fit=crop&q=85', // Sweet lassi
  D01: 'https://upload.wikimedia.org/wikipedia/commons/5/59/Gulabjamun_dessert.jpg', // Gulab jamun
  D02: 'https://images.unsplash.com/photo-1751308759385-4d4db2d2ce40?auto=format&fit=crop&w=900&q=85', // Ice cream cup
  D03: 'https://images.unsplash.com/photo-1606313564200-e75d5e30476c?w=900&auto=format&fit=crop&q=85', // Chocolate brownie
};
const CATS = {
  Meals: { emoji: '🍛', color: '#ff6f61', text: '#ffffff' },
  Snacks: { emoji: '🥟', color: '#ffb224', text: '#2b2463' },
  Beverages: { emoji: '☕', color: '#22b8a7', text: '#ffffff' },
  Desserts: { emoji: '🍮', color: '#e45fb5', text: '#ffffff' },
};
const catColor = (c) => (CATS[c] ? CATS[c].color : '#64748b');
const catText = (c) => (CATS[c] ? CATS[c].text : '#ffffff');
const PAY_LABEL = { UPI: 'UPI', CARD: 'Card', WALLET: 'Wallet', COUNTER: 'Pay at counter' };
const WALLET_LABEL = { PAYTM: 'Paytm', PHONEPE: 'PhonePe', AMAZONPAY: 'Amazon Pay' };

function loadJSON(key, fallback) {
  try {
    const value = JSON.parse(localStorage.getItem(key));
    return value === null || value === undefined ? fallback : value;
  } catch (e) {
    return fallback;
  }
}
function saveJSON(key, value) {
  try { localStorage.setItem(key, JSON.stringify(value)); } catch (e) { /* private mode: ignore */ }
}
function debounce(fn, ms) {
  let timer;
  return (...args) => { clearTimeout(timer); timer = setTimeout(() => fn(...args), ms); };
}

/** Only touch the DOM when the markup really changed (keeps focus and avoids flicker while polling). */
function setHTML(el, html) {
  if (el._html !== html) {
    el._html = html;
    el.innerHTML = html;
  }
}

function keepFocus(render) {
  const active = document.activeElement;
  const key = active && active.dataset ? active.dataset.key : null;
  render();
  if (key) {
    const again = document.querySelector('[data-key="' + key + '"]');
    if (again && !again.disabled) again.focus();
  }
}

/** The staff session token lives in sessionStorage: it disappears when the browser tab is closed. */
const staff = { token: sessionStorage.getItem('grabit.staff') || '' };

async function api(path, options = {}) {
  const headers = { 'Content-Type': 'application/json' };
  if (staff.token) headers['X-Staff-Token'] = staff.token;
  const res = await fetch('/api/' + path, { ...options, headers: { ...headers, ...(options.headers || {}) } });
  let data = {};
  try { data = await res.json(); } catch (e) { /* empty body */ }
  if (res.status === 401 && staff.token && path !== 'staff/login') staffSignedOut();
  if (!res.ok) throw new Error(data.error || 'Request failed (' + res.status + ')');
  return data;
}

let toastTimer;
function toast(message, isError = false) {
  const el = $('#toast');
  el.textContent = message;
  el.className = 'toast' + (isError ? ' error' : '');
  el.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { el.hidden = true; }, 4200);
}

// ---------------------------------------------------------------- state

const state = {
  view: 'menu',
  day: null,
  today: null,
  orderable: true,
  items: [],
  categories: [],
  catalog: {},          // today's menu by id, used by the cart
  category: 'All',
  q: '',
  cart: loadJSON('grabit.cart', {}),
  promo: null,          // { code, discount } once the server has accepted a code
  offers: [],
  wallet: 'PAYTM',
  name: localStorage.getItem('grabit.name') || '',
  tokens: loadJSON('grabit.tokens', []),
  track: null,
  lastOrder: null,
  lastCount: 0,
  speed: 60,            // real seconds per kitchen minute (the server tells us)
  seenReady: null,
  paying: false,
  vegOnly: false,
  sort: 'default',
  college: 'Campus Canteen',
  history: { name: localStorage.getItem('grabit.name') || '', page: 1 },
};
let menuRequest = 0;

// ---------------------------------------------------------------- routing

function go(name) {
  if (location.hash === '#' + name) showView(name);
  else location.hash = name;
}

window.addEventListener('hashchange', () => {
  const h = location.hash.replace('#', '');
  if (VIEWS.includes(h)) showView(h);       // other hashes (like #menu-list) are plain page anchors
});

function showView(name) {
  if (STAFF_VIEWS.includes(name) && !staff.token) {
    openStaffLogin(name);                       // staff.js: asks for the PIN, then comes back here
    name = 'menu';
    history.replaceState(null, '', '#menu');
  }
  if (name === 'checkout' && !cartLines().length) { name = 'cart'; history.replaceState(null, '', '#cart'); }
  if (name === 'done' && !state.lastOrder) { name = 'menu'; history.replaceState(null, '', '#menu'); }
  state.view = name;
  $$('.view').forEach((v) => v.classList.toggle('is-active', v.id === 'view-' + name));
  $$('.tab').forEach((t) => t.classList.toggle('is-active', t.dataset.view === name));
  $('#cartBtn').classList.toggle('is-active', name === 'cart' || name === 'checkout');
  window.scrollTo({ top: 0 });
  if (name === 'cart') renderCart();
  if (name === 'checkout') enterCheckout();
  if (name === 'done') renderDone();
  if (name === 'track') renderHistory();
  renderCartChrome();
  tick();
}

// ---------------------------------------------------------------- menu

async function loadMenu() {
  const mine = ++menuRequest;
  const params = new URLSearchParams();
  if (state.day) params.set('day', state.day);
  if (state.q) params.set('q', state.q);
  if (state.category !== 'All') params.set('category', state.category);
  const data = await api('menu?' + params.toString());
  if (mine !== menuRequest) return;   // a newer request has already been sent
  state.today = data.today;
  if (!state.day) state.day = data.day;
  state.orderable = data.orderable;
  state.items = data.items;
  state.categories = data.categories;
  renderMenu();
}

async function loadCatalog() {
  const data = await api('menu');
  state.catalog = {};
  data.items.forEach((i) => { state.catalog[i.id] = i; });
  let changed = false;
  for (const [id, qty] of Object.entries(state.cart)) {
    const item = state.catalog[id];
    const max = item ? Math.min(MAX_PER_ITEM, item.stock) : 0;
    if (max <= 0) { delete state.cart[id]; changed = true; }
    else if (qty > max) { state.cart[id] = max; changed = true; }
  }
  if (changed) {
    saveJSON('grabit.cart', state.cart);
    toast('Your cart was updated: some dishes ran out or are not served today.', true);
    renderMenu();
    revalidatePromo();
  }
  renderCartViews();
}

function stepperHTML(id, qty, max, scope, small) {
  return '<div class="stepper' + (small ? ' small' : '') + '" role="group" aria-label="Quantity">'
    + '<button data-act="dec" data-id="' + id + '" data-key="dec-' + id + scope + '" aria-label="Remove one">' + ic('minus') + '</button>'
    + '<output aria-live="polite">' + qty + '</output>'
    + '<button data-act="inc" data-id="' + id + '" data-key="inc-' + id + scope + '" aria-label="Add one"' + (qty >= max ? ' disabled' : '') + '>' + ic('plus') + '</button>'
    + '</div>';
}

function dishHTML(it) {
  const qty = state.cart[it.id] || 0;
  const out = it.stock <= 0;
  const low = state.orderable && !out && it.stock <= 5;
  const vegClass = it.tag === 'Veg' ? 'veg' : it.tag === 'Non-veg' ? 'nonveg' : 'plain';
  const extraTag = vegClass === 'plain' && it.tag ? '<span class="dish-tag">' + esc(it.tag) + '</span>' : '';
  let action = '';
  if (state.orderable) {
    if (out) action = '<span class="out-label">Sold out</span>';
    else if (qty === 0) action = '<button class="add-btn" data-act="add" data-id="' + it.id + '" data-key="add-' + it.id + '">' + ic('plus') + ' Add</button>';
    else action = stepperHTML(it.id, qty, Math.min(MAX_PER_ITEM, it.stock), '');
  }
  const photo = DISH_IMAGES[it.id];
  const art = photo
    ? '<img class="dish-photo" src="' + photo + '" alt="' + esc(it.name) + '" loading="lazy" onerror="this.hidden=true;this.nextElementSibling.hidden=false">'
      + '<span class="dish-fallback" hidden>' + it.emoji + '</span>'
    : '<span class="dish-fallback">' + it.emoji + '</span>';
  return '<article class="dish cat-' + it.category + (out && state.orderable ? ' is-out' : '') + '">' 
    + '<div class="dish-art" aria-hidden="true">' + art
    + '<i class="vegmark ' + vegClass + '" title="' + esc(it.tag || '') + '"></i>'
    + (it.trending ? '<span class="badge hot">' + ic('flame') + ' Trending</span>' : '')
    + (low ? '<span class="badge low">Only ' + it.stock + ' left</span>' : '') + '</div>'
    + '<div class="dish-body">'
    + '<div class="dish-name">' + esc(it.name) + '</div>'
    + '<p class="dish-desc">' + esc(it.description) + '</p>'
    + '<div class="dish-time">' + ic('clock') + ' ~' + it.prepMinutes + ' min ' + extraTag
    + (it.votes ? '<span class="rating" title="' + it.rating + ' stars from ' + it.votes + ' ratings">★ ' + Number(it.rating).toFixed(1) + '<small>(' + it.votes + ')</small></span>' : '') + '</div>'
    + '<div class="dish-foot"><span class="dish-price">' + money(it.price) + '</span><div class="dish-act">' + action + '</div></div>'
    + '</div></article>';
}

/** Veg filter and sorting happen in the browser on the list the server sent. */
function visibleItems() {
  let list = state.vegOnly ? state.items.filter((i) => i.veg) : state.items.slice();
  const by = {
    'price-asc': (a, b) => a.price - b.price,
    'price-desc': (a, b) => b.price - a.price,
    rating: (a, b) => (b.rating - a.rating) || (b.votes - a.votes),
    quick: (a, b) => a.prepMinutes - b.prepMinutes,
  }[state.sort];
  if (by) list = list.sort(by);
  return list;
}

function renderMenu() {
  setHTML($('#days'), DAYS.map((d) =>
    '<button class="day" data-day="' + d + '" aria-pressed="' + (state.day === d) + '">' + dayShort(d)
    + '<span class="now">' + (d === state.today ? 'Today' : '&nbsp;') + '</span></button>').join(''));

  const veg = $('#vegToggle');
  veg.setAttribute('aria-pressed', state.vegOnly);
  setHTML($('#chips'), ['All'].concat(state.categories).map((c) =>
    '<button class="chip" data-cat="' + esc(c) + '" aria-pressed="' + (state.category === c) + '">'
    + (CATS[c] ? CATS[c].emoji + ' ' : '') + esc(c) + '</button>').join(''));

  setHTML($('#menuNote'), state.orderable ? '' :
    '<div class="note"><span>You are looking at <b>' + dayName(state.day) + '’s</b> menu. You can only order from today’s menu.</span>'
    + '<button class="btn btn-small" data-act="today">Show today</button></div>');

  const hot = state.items.filter((i) => i.trending);
  setHTML($('#heroTrend'), hot.length && state.orderable
    ? '<span class="trend-label">' + ic('flame') + ' Trending this week</span>' + hot.map((i) => '<span class="trend-chip">' + i.emoji + ' ' + esc(i.name) + '</span>').join('')
    : '');
  const shown = visibleItems();
  setHTML($('#menuMeta'), '<span>' + shown.length + (shown.length === 1 ? ' dish' : ' dishes') + (state.vegOnly ? ' · vegetarian only' : '') + '</span>');
  let html = '';
  if (!shown.length) {
    html = '<div class="panel empty"><span class="big-emoji">🔍</span><strong>Nothing found</strong>'
      + (state.q ? 'No dish matches “' + esc(state.q) + '” on ' + dayName(state.day) + '.' : 'Nothing is listed for this selection.')
      + ' Try another word, section or day.</div>';
  } else {
    state.categories.forEach((cat) => {
      const list = shown.filter((i) => i.category === cat);
      if (!list.length) return;
      html += '<section class="cat-section cat-' + cat + '"><div class="cat-head"><h3>' + (CATS[cat] ? CATS[cat].emoji + ' ' : '') + esc(cat)
        + '</h3><span class="count">' + list.length + '</span></div><div class="dish-grid">' + list.map(dishHTML).join('') + '</div></section>';
    });
  }
  keepFocus(() => setHTML($('#menuList'), html));
}

// ---------------------------------------------------------------- cart maths

function cartLines() {
  return Object.entries(state.cart)
    .map(([id, qty]) => ({ item: state.catalog[id], qty }))
    .filter((l) => l.item);
}
const cartCount = (lines) => lines.reduce((s, l) => s + l.qty, 0);
const cartSubtotal = (lines) => lines.reduce((s, l) => s + l.qty * l.item.price, 0);
const cartDiscount = () => (state.promo ? state.promo.discount : 0);
const cartTotal = (lines) => Math.max(0, cartSubtotal(lines) - cartDiscount());

function prepEstimate(lines) {
  let longest = 0, qty = 0;
  lines.forEach((l) => { longest = Math.max(longest, l.item.prepMinutes); qty += l.qty; });
  return Math.max(1, longest + Math.floor((qty - 1) / 2));   // same rule as the Java Order class
}

function setQty(id, qty) {
  const item = state.catalog[id];
  if (!item) return;
  qty = Math.max(0, Math.min(qty, MAX_PER_ITEM, item.stock));
  if (qty === 0) delete state.cart[id]; else state.cart[id] = qty;
  saveJSON('grabit.cart', state.cart);
  renderMenu();
  renderCartViews();
  revalidatePromo();
}

/** Redraw everything that shows the cart: header badge, floating bar, cart page, checkout summary. */
function renderCartViews() {
  renderCartChrome();
  if (state.view === 'cart') renderCart();
  if (state.view === 'checkout') renderCheckoutSummary();
}

function renderCartChrome() {
  const lines = cartLines();
  const count = cartCount(lines);
  const badge = $('#cartCount');
  badge.hidden = count === 0;
  badge.textContent = count;
  if (count > state.lastCount) { badge.classList.remove('bump'); void badge.offsetWidth; badge.classList.add('bump'); }
  state.lastCount = count;

  const bar = $('#cartBar');
  bar.hidden = !(count > 0 && state.view === 'menu');
  setHTML(bar, '<span class="l"><span class="pill">' + count + '</span><span>View cart<small>' + lines.length
    + (lines.length === 1 ? ' dish' : ' dishes') + ' in your cart</small></span></span>'
    + '<span class="r">' + money(cartSubtotal(lines)) + ' ' + ic('arrow') + '</span>');
  document.body.classList.toggle('has-bar', !bar.hidden);
}

// ---------------------------------------------------------------- promo codes

async function loadOffers() {
  try { state.offers = (await api('promos')).offers; } catch (e) { state.offers = []; }
}

function promoMessage(text, ok) {
  const el = $('#promoMsg');
  el.textContent = text || '';
  el.className = 'field-msg' + (ok ? ' ok' : '');
}

async function applyPromo(raw) {
  const code = String(raw || '').trim().toUpperCase();
  const lines = cartLines();
  if (!lines.length) return;
  if (!code) { promoMessage('Enter a promo code first.', false); return; }
  try {
    const r = await api('promo?code=' + encodeURIComponent(code) + '&subtotal=' + cartSubtotal(lines));
    state.promo = { code: r.code, discount: r.discount };
    saveJSON('grabit.promo', r.code);
    $('#promoInput').value = '';
    promoMessage(r.code + ' applied. You save ' + money(r.discount) + '.', true);
  } catch (e) {
    promoMessage(e.message, false);
  }
  renderCartViews();
}

function removePromo() {
  state.promo = null;
  try { localStorage.removeItem('grabit.promo'); } catch (e) { /* ignore */ }
  promoMessage('', false);
  renderCartViews();
}

/** The cart changed: ask the server again whether the code still works and what it is worth now. */
const revalidatePromo = debounce(async () => {
  const code = state.promo ? state.promo.code : loadJSON('grabit.promo', '');
  if (!code) return;
  const lines = cartLines();
  if (!lines.length) { state.promo = null; try { localStorage.removeItem('grabit.promo'); } catch (e) { /* ignore */ } renderCartViews(); return; }
  try {
    const r = await api('promo?code=' + encodeURIComponent(code) + '&subtotal=' + cartSubtotal(lines));
    state.promo = { code: r.code, discount: r.discount };
  } catch (e) {
    if (state.promo) toast(e.message + '. The code was removed.', true);
    state.promo = null;
    try { localStorage.removeItem('grabit.promo'); } catch (err) { /* ignore */ }
  }
  renderCartViews();
}, 200);

function renderOffers() {
  const sub = cartSubtotal(cartLines());
  setHTML($('#offerChips'), state.offers.map((o) => {
    const on = state.promo && state.promo.code === o.code;
    const locked = !on && sub < o.minimum;
    return '<button type="button" class="offer' + (on ? ' is-on' : '') + (locked ? ' is-locked' : '') + '" data-act="apply-offer" data-code="' + esc(o.code) + '"'
      + (locked ? ' aria-disabled="true"' : '') + '><b>' + esc(o.code) + '</b><span>' + esc(o.title) + (on ? ' · applied' : '')
      + '</span><small>' + (locked ? 'Add ' + money(o.minimum - sub) + ' more to unlock' : esc(o.rule)) + '</small></button>';
  }).join(''));
}

// ---------------------------------------------------------------- bill + cart page

function billHTML(lines, editable) {
  const sub = cartSubtotal(lines);
  const disc = cartDiscount();
  let html = '<div class="bill">'
    + '<div class="bill-row"><span>Item total (' + cartCount(lines) + ')</span><b>' + money(sub) + '</b></div>';
  if (state.promo && disc > 0) {
    html += '<div class="bill-row save"><span>Promo ' + esc(state.promo.code)
      + (editable ? '<button type="button" class="rm" data-act="remove-promo">Remove</button>' : '') + '</span><b>−' + money(disc) + '</b></div>';
  }
  html += '<div class="bill-row"><span>Taxes &amp; packing</span><b>Included</b></div>'
    + '<div class="bill-total"><span>To pay</span><strong>' + money(sub - disc) + '</strong></div></div>';
  if (disc > 0) html += '<div class="savings" style="margin-bottom:14px">' + ic('tag') + ' You are saving ' + money(disc) + ' on this order</div>';
  html += '<div class="bill-note" style="margin-bottom:16px">' + ic('clock') + ' Ready about ' + prepEstimate(lines) + ' min after your turn comes</div>';
  return html;
}

function cartLineHTML(l) {
  const it = l.item;
  const vegClass = it.tag === 'Veg' ? 'veg' : it.tag === 'Non-veg' ? 'nonveg' : '';
  return '<div class="cart-line cat-' + it.category + '">'
    + '<div class="cl-art" aria-hidden="true">' + it.emoji + '</div>'
    + '<div><div class="cl-name">' + esc(it.name) + (vegClass ? '<span class="mini-tag ' + vegClass + '">' + esc(it.tag) + '</span>' : '') + '</div>'
    + '<div class="cl-unit">' + money(it.price) + ' each</div></div>'
    + '<div class="cl-side">' + stepperHTML(it.id, l.qty, Math.min(MAX_PER_ITEM, it.stock), '-cart', true)
    + '<div style="display:grid;justify-items:end;gap:2px"><span class="cl-sum">' + money(l.qty * it.price) + '</span>'
    + '<button class="cl-remove" data-act="remove" data-id="' + it.id + '">' + ic('trash') + ' Remove</button></div></div>'
    + '</div>';
}

function renderCart() {
  const lines = cartLines();
  $('#cartGrid').classList.toggle('is-empty', !lines.length);
  if (!lines.length) {
    setHTML($('#cartLines'), '<div class="empty"><span class="big-emoji">🛒</span><strong>Your cart is empty</strong>'
      + 'Hungry? Add something tasty from today’s menu.'
      + '<div style="margin-top:18px"><button class="btn btn-primary" data-view="menu">Browse the menu</button></div></div>');
    return;
  }
  keepFocus(() => setHTML($('#cartLines'), lines.map(cartLineHTML).join('')));
  renderOffers();
  setHTML($('#cartBill'), billHTML(lines, true));
}

// ---------------------------------------------------------------- checkout + payment

function selectedMethod() {
  const r = $('input[name="method"]:checked');
  return r ? r.value : 'UPI';
}

function selectMethod(method) {
  $$('.pm').forEach((pm) => {
    const on = pm.dataset.method === method;
    pm.classList.toggle('is-selected', on);
    $('input[name="method"]', pm).checked = on;
  });
  hidePayError();
  updatePayButton();
}

function updatePayButton() {
  const lines = cartLines();
  const total = money(cartTotal(lines));
  const btn = $('#payBtn');
  btn.disabled = state.paying || !lines.length;
  btn.innerHTML = selectedMethod() === 'COUNTER' ? 'Place order · ' + total : ic('lock') + ' Pay ' + total + ' securely';
}

function renderCheckoutSummary() {
  const lines = cartLines();
  if (!lines.length && state.view === 'checkout' && !state.paying) { go('cart'); return; }
  setHTML($('#checkoutItems'), lines.map((l) =>
    '<div class="si"><i>' + l.item.emoji + '</i><span>' + esc(l.item.name) + '<small>Qty ' + l.qty + ' · ' + money(l.item.price) + ' each</small></span><b>' + money(l.qty * l.item.price) + '</b></div>').join(''));
  setHTML($('#checkoutBill'), billHTML(lines, false));
  updatePayButton();
}

function enterCheckout() {
  const nameInput = $('#custName');
  if (!nameInput.value) nameInput.value = state.name;
  clearFieldErrors();
  hidePayError();
  renderCheckoutSummary();
}

function showPayError(message) {
  const el = $('#payError');
  el.innerHTML = ic('alert') + '<span>' + esc(message) + '</span>';
  el.hidden = false;
}
function hidePayError() { $('#payError').hidden = true; }

function fieldError(id, message) {
  const input = document.getElementById(id);
  const msg = $('[data-for="' + id + '"]');
  if (input) input.classList.toggle('is-bad', !!message);
  if (msg) msg.textContent = message || '';
}
function clearFieldErrors() {
  ['custName', 'upiId', 'cardNumber', 'cardName', 'cardExpiry', 'cardCvv'].forEach((id) => fieldError(id, ''));
}

/** Luhn check: the same test the bank's server runs to catch mistyped card numbers. */
function luhnOk(digits) {
  let sum = 0, dbl = false;
  for (let i = digits.length - 1; i >= 0; i--) {
    let n = digits.charCodeAt(i) - 48;
    if (dbl) { n *= 2; if (n > 9) n -= 9; }
    sum += n;
    dbl = !dbl;
  }
  return sum % 10 === 0;
}

function cardBrand(digits) {
  if (/^4/.test(digits)) return { key: 'visa', label: 'VISA' };
  if (/^(5[1-5]|2[2-7])/.test(digits)) return { key: 'master', label: 'MASTERCARD' };
  if (/^(60|65|81|82|508)/.test(digits)) return { key: 'rupay', label: 'RuPay' };
  if (/^3[47]/.test(digits)) return { key: '', label: 'AMEX' };
  return { key: '', label: 'CARD' };
}

function updateCardPreview() {
  const digits = $('#cardNumber').value.replace(/\D/g, '');
  const brand = cardBrand(digits);
  const preview = $('#ccPreview');
  preview.className = 'cc' + (brand.key ? ' ' + brand.key : '');
  $('#ccBrand').textContent = brand.label;
  const padded = (digits + '••••••••••••••••').slice(0, 16).replace(/(.{4})/g, '$1 ').trim();
  $('#ccNum').textContent = padded;
  $('#ccName').textContent = ($('#cardName').value.trim() || 'YOUR NAME').toUpperCase();
  $('#ccExp').textContent = $('#cardExpiry').value || 'MM/YY';
}

function formatCardNumber(input) {
  const digits = input.value.replace(/\D/g, '').slice(0, 19);
  input.value = digits.replace(/(.{4})/g, '$1 ').trim();
}
function formatExpiry(input) {
  const digits = input.value.replace(/\D/g, '').slice(0, 4);
  input.value = digits.length >= 3 ? digits.slice(0, 2) + '/' + digits.slice(2) : digits;
}

/** Checks the form like a real checkout would. Returns the request body parts or null. */
function validatePay() {
  clearFieldErrors();
  hidePayError();
  let ok = true;
  let firstBad = null;
  const bad = (id, message) => { fieldError(id, message); ok = false; if (!firstBad) firstBad = id; };

  const name = $('#custName').value.trim().replace(/\s+/g, ' ');
  if (!/^[A-Za-z][A-Za-z .'-]{1,29}$/.test(name)) bad('custName', 'Enter your name using 2 to 30 letters.');

  const method = selectedMethod();
  const payment = { method };
  if (method === 'UPI') {
    const upi = $('#upiId').value.trim();
    if (!/^[A-Za-z0-9._-]{2,}@[A-Za-z]{2,}$/.test(upi)) bad('upiId', 'Enter a valid UPI ID, for example riya@okbank.');
    payment.upiId = upi;
  } else if (method === 'CARD') {
    const digits = $('#cardNumber').value.replace(/\D/g, '');
    if (digits.length < 13 || !luhnOk(digits)) bad('cardNumber', 'That card number does not look right.');
    const cardName = $('#cardName').value.trim();
    if (cardName.length < 2) bad('cardName', 'Enter the name printed on the card.');
    const exp = $('#cardExpiry').value.trim();
    const m = /^(0[1-9]|1[0-2])\/(\d{2})$/.exec(exp);
    const now = new Date();
    if (!m) bad('cardExpiry', 'Use MM/YY.');
    else if (2000 + Number(m[2]) < now.getFullYear() || (2000 + Number(m[2]) === now.getFullYear() && Number(m[1]) < now.getMonth() + 1)) bad('cardExpiry', 'This card has expired.');
    const cvv = $('#cardCvv').value.trim();
    if (!/^\d{3,4}$/.test(cvv)) bad('cardCvv', '3 or 4 digits.');
    payment.cardNumber = digits;
    payment.cardName = cardName;
    payment.expiry = exp;
    payment.cvv = cvv;
  } else if (method === 'WALLET') {
    payment.wallet = state.wallet;
  }
  if (!ok) {
    const el = document.getElementById(firstBad);
    if (el) el.focus();
    return null;
  }
  return { name, method, payment };
}

function showProcessing(title, text) {
  $('#processingTitle').textContent = title;
  $('#processingText').textContent = text;
  $('#processing').hidden = false;
}
function hideProcessing() { $('#processing').hidden = true; }

function resetPayForm() {
  $('#payForm').reset();
  $$('#wallets .wallet').forEach((b) => b.classList.toggle('is-on', b.dataset.wallet === 'PAYTM'));
  state.wallet = 'PAYTM';
  selectMethod('UPI');
  clearFieldErrors();
  updateCardPreview();
}

async function payNow(e) {
  e.preventDefault();
  if (state.paying) return;
  const lines = cartLines();
  if (!lines.length) { go('cart'); return; }
  const v = validatePay();
  if (!v) return;

  state.paying = true;
  updatePayButton();
  state.name = v.name;
  localStorage.setItem('grabit.name', v.name);
  const body = {
    name: v.name,
    items: lines.map((l) => ({ id: l.item.id, qty: l.qty })),
    promo: state.promo ? state.promo.code : '',
    payment: v.payment,
  };

  let slow = 0;
  if (v.method !== 'COUNTER') {
    const wait = {
      UPI: 'Waiting for your UPI app to confirm…',
      CARD: 'Contacting your bank…',
      WALLET: 'Opening ' + WALLET_LABEL[state.wallet] + '…',
    }[v.method];
    showProcessing('Processing payment', wait);
    setTimeout(() => { $('#processingText').textContent = 'Confirming your payment…'; }, 900);
    slow = 1700;
  }

  const [res] = await Promise.allSettled([
    api('orders', { method: 'POST', body: JSON.stringify(body) }),
    sleep(slow),
  ]);
  hideProcessing();
  state.paying = false;

  if (res.status === 'fulfilled') {
    const order = res.value;
    state.cart = {};
    saveJSON('grabit.cart', state.cart);
    state.promo = null;
    try { localStorage.removeItem('grabit.promo'); } catch (err) { /* ignore */ }
    state.tokens = [order.token].concat(state.tokens.filter((t) => t !== order.token)).slice(0, 8);
    saveJSON('grabit.tokens', state.tokens);
    state.lastOrder = order;
    $('#toast').hidden = true;
    resetPayForm();
    state.view = 'done';          // so a poll in the next few milliseconds does not bounce us back to the cart
    go('done');
    try { await Promise.all([loadCatalog(), loadMenu(), loadBoard()]); } catch (err) { /* next poll retries */ }
  } else {
    showPayError(res.reason.message);
    updatePayButton();
    try { await loadCatalog(); } catch (err) { /* ignore */ }
  }
}

// ---------------------------------------------------------------- order status wording

function demoNote(q) {
  return state.speed < 60 ? ' (about ' + q.etaSeconds + ' s in demo mode)' : '';
}

function queueSummary(o) {
  const q = o.queue || {};
  switch (o.status) {
    case 'PLACED': return { big: '#' + q.position, text: 'in line. Ready in about ' + q.etaMinutes + ' min' + demoNote(q) + '.' };
    case 'PREPARING': return { big: 'Cooking', text: 'Ready in about ' + q.etaMinutes + ' min' + demoNote(q) + '.' };
    case 'READY': return { big: 'Ready', text: 'Show your token at the counter.' };
    case 'COLLECTED': return { big: 'Done', text: 'Collected at ' + fmtTime(o.collectedAt) + '.' };
    default: return { big: 'Cancelled', text: 'The dishes went back on the menu.' };
  }
}

function payLine(o) {
  const paid = o.paymentStatus === 'PAID';
  return paid
    ? 'Paid ' + money(o.total) + ' by ' + PAY_LABEL[o.paymentMethod] + (o.paymentRef ? ' · ' + o.paymentRef : '')
    : 'Pay ' + money(o.total) + ' at the counter';
}

function billRowsHTML(o) {
  let html = '';
  if (o.discount > 0) {
    html += '<div class="lines-extra"><span>Item total</span><span>' + money(o.subtotal) + '</span></div>'
      + '<div class="lines-extra save"><span>Promo ' + esc(o.promoCode) + '</span><span>−' + money(o.discount) + '</span></div>';
  }
  return html;
}

// ---------------------------------------------------------------- order confirmed

function renderDone() {
  const o = state.lastOrder;
  if (!o) return;
  const s = queueSummary(o);
  const paid = o.paymentStatus === 'PAID';
  setHTML($('#doneRoot'),
    '<div class="done-hero"><div class="tick">' + ic('check') + '</div><h2>Order confirmed!</h2>'
    + '<p>Thanks, ' + esc(o.student) + '. ' + (paid ? 'Your payment went through.' : 'You will pay at the counter.') + '</p></div>'
    + '<div class="stub"><div class="stub-top"><span>Your pickup token</span><strong class="stub-token">' + esc(o.token) + '</strong>'
    + '<p>Collect when the counter display shows this number.</p></div>'
    + '<div class="stub-tear"></div>'
    + '<div class="stub-bottom">'
    + '<div class="queue-line"><span class="big">' + esc(s.big) + '</span><span>' + esc(s.text) + '</span></div>'
    + '<ul class="stub-items">' + o.items.map((i) => '<li><span>' + i.qty + ' × ' + esc(i.name) + '</span><span>' + money(i.subtotal) + '</span></li>').join('') + '</ul>'
    + '<div>' + billRowsHTML(o) + '<div class="lines-total"><span>Total</span><span>' + money(o.total) + '</span></div></div>'
    + '<div class="pay-chip ' + (paid ? 'paid' : 'due') + '">' + ic(paid ? 'shield' : 'cash')
    + '<span>' + (paid ? 'Paid by ' + esc(PAY_LABEL[o.paymentMethod]) : 'Pay ' + money(o.total) + ' at the counter')
    + '<small>' + (paid ? 'Receipt ' + esc(o.paymentRef) : 'Cash or UPI when you collect') + '</small></span></div>'
    + '</div></div>'
    + '<div class="done-actions">'
    + '<button class="btn btn-primary" data-act="track-now" data-token="' + esc(o.token) + '">Track this order</button>'
    + '<button class="btn" data-view="menu">Order more</button>'
    + '<a class="btn btn-ghost full" href="/api/orders/' + encodeURIComponent(o.token) + '/receipt" download>' + ic('receipt') + ' Download receipt (.txt)</a>'
    + '<button class="btn btn-ghost full" data-act="print">' + ic('print') + ' Print</button></div>'
    + (o.status === 'PLACED' ? '<p class="muted" style="text-align:center;margin-top:14px;font-size:.9rem">Changed your mind? You can cancel from Track order until a cook starts it.</p>' : ''));
}

// ---------------------------------------------------------------- counter display (hero)

async function loadBoard() {
  const b = await api('board');
  state.speed = b.secondsPerMinute;
  const ready = b.ready.map((o) => o.token);
  const fresh = state.seenReady ? ready.filter((t) => !state.seenReady.has(t)) : [];
  state.seenReady = new Set(ready);
  const leds = ready.slice(0, 6).map((t) => '<span class="led' + (fresh.includes(t) ? ' fresh' : '') + '">' + esc(t) + '</span>').join('')
    + (ready.length > 6 ? '<span class="led-empty">+' + (ready.length - 6) + ' more</span>' : '');
  setHTML($('#counterBoard'),
    '<div class="counter-title"><i></i> Ready at the counter</div>'
    + '<div class="led-row">' + (leds || '<span class="led-empty">Nothing waiting. Your order could be next.</span>') + '</div>'
    + '<div class="counter-foot"><span>In line <b>' + b.inLine + '</b></span><span>Cooking <b>' + b.preparing.length
    + '</b></span><span>New order ready in about <b>' + b.newOrderEtaMinutes + ' min</b></span></div>');
  return b;
}

/** Latest announcements (written by the Java "Announcer" consumer thread) scroll along the top. */
async function loadTicker() {
  const data = await api('announcements?n=8');
  const items = data.items.length ? data.items : [{ type: 'info', message: 'Welcome! Order ahead and skip the queue.' }];
  const html = items.map((a) => '<span class="tk ' + esc(a.type) + '">' + esc(a.message) + '</span>').join('');
  setHTML($('#tickerTrack'), html + html);       // twice, so the scrolling loop has no gap
}

// ---------------------------------------------------------------- quick order (typed text -> cart)

async function quickOrder(text) {
  if (!state.orderable) { toast('You can only order from today’s menu.', true); return; }
  try {
    const r = await api('quick-order', { method: 'POST', body: JSON.stringify({ text }) });
    r.lines.forEach((l) => {
      const item = state.catalog[l.id];
      if (!item || item.stock <= 0) { r.problems.push(l.name + ' is not available right now'); return; }
      setQty(l.id, Math.min(MAX_PER_ITEM, item.stock, (state.cart[l.id] || 0) + l.qty));
    });
    const added = r.lines.length;
    if (added) { $('#quickInput').value = ''; toast('Added ' + r.lines.map((l) => l.qty + ' × ' + l.name).join(', ') + ' to your cart.'); }
    if (r.problems.length) toast((added ? 'Added what I understood. ' : '') + r.problems.join('. ') + '.', true);
  } catch (e) {
    toast(e.message, true);
  }
}

// ---------------------------------------------------------------- track

function renderRecent() {
  setHTML($('#recent'), state.tokens.length
    ? '<label>Your recent orders</label><div class="recent-list">' + state.tokens.map((t) =>
        '<button class="token-chip" data-act="open-token" data-token="' + esc(t) + '">' + esc(t) + '</button>').join('') + '</div>'
    : '<p class="muted">Orders you place on this device will show up here.</p>');
}

/** Stars the student can tap after collecting, or the rating they already gave. */
function feedbackHTML(o) {
  if (o.feedback) {
    return '<p class="muted">Thanks for rating: <span class="stars-line">' + '★'.repeat(o.feedback.rating) + '<span class="off">' + '★'.repeat(5 - o.feedback.rating) + '</span></span>'
      + (o.feedback.comment ? ' “' + esc(o.feedback.comment) + '”' : '') + '</p>';
  }
  return '<p class="muted" style="margin-bottom:8px">How was it? Tap the stars to rate this order.</p>'
    + '<div class="rate" data-token="' + esc(o.token) + '">' + [1, 2, 3, 4, 5].map((n) =>
        '<button class="star" data-act="rate" data-token="' + esc(o.token) + '" data-stars="' + n + '" aria-label="' + n + ' star' + (n > 1 ? 's' : '') + '">★</button>').join('') + '</div>'
    + '<input class="rate-note" id="rateNote" type="text" maxlength="140" placeholder="Add a comment (optional)">';
}

async function rateOrder(token, stars) {
  try {
    const note = $('#rateNote') ? $('#rateNote').value.trim() : '';
    await api('orders/' + encodeURIComponent(token) + '/feedback', { method: 'POST', body: JSON.stringify({ rating: stars, comment: note }) });
    toast('Thanks for your feedback!');
  } catch (e) {
    toast(e.message, true);
  }
  loadTrack();
}

// ---------------------------------------------------------------- order history (paged on the server with skip/limit)

async function renderHistory() {
  const box = $('#history');
  const name = (state.history.name || '').trim();
  $('#historyName').value = state.history.name;
  if (!name) { setHTML(box, '<p class="muted">Type your name to see your past orders.</p>'); return; }
  try {
    const d = await api('history?name=' + encodeURIComponent(name) + '&page=' + state.history.page + '&size=4');
    if (!d.total) { setHTML(box, '<p class="muted">No orders found for “' + esc(name) + '”.</p>'); return; }
    setHTML(box, '<ul class="hist">' + d.items.map((o) =>
      '<li><button data-act="open-token" data-token="' + esc(o.token) + '"><b>' + esc(o.token) + '</b>'
      + '<span>' + o.items.map((i) => i.qty + '× ' + esc(i.name)).join(', ') + '</span>'
      + '<small>' + new Date(o.placedAt).toLocaleDateString([], { day: 'numeric', month: 'short' }) + ' · ' + money(o.total) + ' · ' + esc(o.statusLabel) + '</small></button></li>').join('')
      + '</ul><div class="pager"><button class="btn btn-small" data-act="hist-prev"' + (d.page <= 1 ? ' disabled' : '') + '>' + ic('back') + ' Newer</button>'
      + '<span>' + d.page + ' / ' + d.totalPages + '</span>'
      + '<button class="btn btn-small" data-act="hist-next"' + (!d.hasNext ? ' disabled' : '') + '>Older ' + ic('arrow') + '</button></div>');
  } catch (e) {
    setHTML(box, '<p class="muted">' + esc(e.message) + '</p>');
  }
}

function orderHTML(o) {
  const cancelled = o.status === 'CANCELLED';
  const paid = o.paymentStatus === 'PAID';
  const steps = [['Placed', o.placedAt], ['Preparing', o.startedAt], ['Ready', o.readyAt], ['Collected', o.collectedAt]];
  const stepHTML = steps.map(([label, time], i) => {
    let cls = '';
    if (cancelled) cls = i === 0 ? 'done' : '';
    else if (i < o.step || (i === 3 && o.step === 3)) cls = 'done';
    else if (i === o.step) cls = 'current';
    return '<div class="step ' + cls + '"><span class="dot">' + (cls === 'done' ? '✓' : '') + '</span>' + label
      + '<small>' + (time && (!cancelled || i === 0) ? fmtTime(time) : '') + '</small></div>';
  }).join('');

  const s = queueSummary(o);
  let box = '';
  if (o.status === 'PLACED') {
    const q = o.queue;
    box = '<div class="status-box"><span class="big">' + esc(s.big) + '</span><div><h3>' + (q.ahead === 0 ? 'You are next' : q.ahead + ' order' + (q.ahead === 1 ? '' : 's') + ' ahead of you') + '</h3>'
      + '<p class="muted">Ready in about ' + q.etaMinutes + ' min' + demoNote(q) + '. You can cancel until a cook starts your order.</p></div></div>';
  } else if (o.status === 'PREPARING') {
    const pct = Math.max(6, Math.min(100, (1 - o.queue.etaMinutes / o.prepMinutes) * 100));
    box = '<div class="status-box"><div style="flex:1;min-width:220px"><h3>The kitchen is cooking your order</h3>'
      + '<p class="muted" style="margin-bottom:10px">About ' + o.queue.etaMinutes + ' min left' + demoNote(o.queue) + '.</p>'
      + '<div class="bar" role="progressbar" aria-valuenow="' + Math.round(pct) + '" aria-valuemin="0" aria-valuemax="100"><i style="width:' + pct + '%"></i></div></div></div>';
  } else if (o.status === 'READY') {
    box = '<div class="status-box ready"><span class="big">' + esc(o.token) + '</span><div><h3>Your order is ready</h3><p>Show this token at the counter'
      + (paid ? '.' : ' and pay ' + money(o.total) + '.') + '</p></div></div>';
  } else if (o.status === 'COLLECTED') {
    box = '<div class="status-box"><div style="flex:1"><h3>Collected at ' + fmtTime(o.collectedAt) + '</h3>' + feedbackHTML(o) + '</div></div>';
  } else {
    box = '<div class="status-box cancelled"><div><h3>This order was cancelled</h3><p>The dishes went back on the menu.'
      + (paid ? ' Your ' + money(o.total) + ' would be refunded to ' + esc(PAY_LABEL[o.paymentMethod]) + ' (demo checkout).' : '') + '</p></div></div>';
  }

  return '<article class="order-card">'
    + '<div class="order-head"><span class="order-token">' + esc(o.token) + '</span>'
    + '<div class="order-who"><b>' + esc(o.student) + '</b>Placed at ' + fmtTime(o.placedAt) + '</div></div>'
    + '<div class="order-body"><div class="steps">' + stepHTML + '</div>' + box
    + '<div><ul class="lines">' + o.items.map((i) =>
        '<li><span>' + i.qty + ' × ' + esc(i.name) + '</span><span class="sum">' + money(i.subtotal) + '</span></li>').join('') + '</ul>'
    + billRowsHTML(o)
    + '<div class="lines-total"><span>Total</span><span>' + money(o.total) + '</span></div>'
    + '<div class="pay-chip ' + (paid ? 'paid' : 'due') + '" style="margin-top:14px">' + ic(paid ? 'shield' : 'cash')
    + '<span>' + esc(payLine(o)) + '</span></div></div>'
    + '<div class="order-actions">'
    + (o.status === 'PLACED' ? '<button class="btn btn-danger" data-act="cancel" data-token="' + esc(o.token) + '">Cancel this order</button>' : '')
    + '<a class="btn btn-small" href="/api/orders/' + encodeURIComponent(o.token) + '/receipt" download>' + ic('receipt') + ' Receipt</a></div>'
    + '</div></article>';
}

async function loadTrack() {
  renderRecent();
  const el = $('#trackDetail');
  if (!state.track) {
    setHTML(el, '<div class="panel empty"><span class="big-emoji">🧾</span><strong>No order selected</strong>Enter your token on the left, or pick a recent order.</div>');
    return;
  }
  try {
    const o = await api('orders/' + encodeURIComponent(state.track));
    if (!state.tokens.includes(o.token)) {
      state.tokens = [o.token].concat(state.tokens).slice(0, 8);
      saveJSON('grabit.tokens', state.tokens);
      renderRecent();
    }
    setHTML(el, orderHTML(o));
  } catch (e) {
    setHTML(el, '<div class="panel empty"><span class="big-emoji">🤔</span><strong>Cannot show ' + esc(state.track) + '</strong>' + esc(e.message) + '</div>');
  }
}

function openTrack(token) {
  state.track = token;
  $('#trackInput').value = token;
  go('track');
}

async function cancelOrder(token) {
  if (!window.confirm('Cancel order ' + token + '?')) return;
  try {
    await api('orders/' + encodeURIComponent(token), { method: 'DELETE' });
    toast('Order ' + token + ' cancelled.');
  } catch (e) {
    toast(e.message, true);
  }
  loadTrack();
}

// ---------------------------------------------------------------- kitchen

function kitchenTicket(o, cls, label, note) {
  const paid = o.paymentStatus === 'PAID';
  return '<div class="kt ' + cls + '"><div class="kt-top"><span class="kt-token">' + esc(o.token) + '</span><span class="kt-who">' + esc(o.student) + '</span></div>'
    + '<ul>' + o.items.map((i) => '<li>' + i.qty + ' × ' + esc(i.name) + '</li>').join('') + '</ul>'
    + '<span class="kt-pay ' + (paid ? 'paid' : 'due') + '">' + (paid ? 'Paid · ' + esc(PAY_LABEL[o.paymentMethod]) : 'Collect ' + money(o.total)) + '</span>'
    + '<button class="btn btn-small kt-bill" data-act="bill" data-token="' + esc(o.token) + '">' + ic('print') + ' Print bill</button>'
    + '<div class="kt-foot"><span class="muted">' + note + '</span>'
    + '<button class="btn btn-small' + (cls === 'col-ready' ? ' btn-primary' : '') + '" data-act="advance" data-token="' + esc(o.token) + '">' + label + '</button></div></div>';
}

function kitchenColumn(title, list, cls, label, noteOf, emptyText) {
  return '<div class="k-col"><h3>' + title + '<span>' + list.length + '</span></h3><div class="k-list">'
    + (list.length ? list.map((o) => kitchenTicket(o, cls, label, noteOf(o))).join('') : '<div class="k-empty">' + emptyText + '</div>')
    + '</div></div>';
}

async function loadKitchen() {
  const b = await api('kitchen');
  state.speed = b.secondsPerMinute;
  const cooks = b.cookThreads.map((c) =>
    '<span class="cook"><b>' + esc(c.name) + '</b><i class="' + c.state + '">' + c.state + '</i>'
    + (c.working ? '<span>cooking ' + esc(c.working) + '</span>' : '') + '</span>').join('');

  setHTML($('#kitchenRoot'),
    '<div class="k-head"><h2 class="page-title">Kitchen</h2>'
    + '<div class="switch"><span id="autoLabel">Cooks start orders automatically</span>'
    + '<button role="switch" aria-checked="' + b.autoMode + '" aria-labelledby="autoLabel" data-act="toggle-auto"></button></div></div>'
    + '<div class="cooks">' + cooks + '<span class="cook"><b>Announcer</b><i class="' + b.announcer.state + '">' + b.announcer.state + '</i><span>' + b.announcer.delivered + ' announced</span></span></div>'
    + '<p class="k-help">Each cook is a Java thread. TIMED_WAITING means the cook is busy (sleeping while the food cooks), '
    + 'WAITING means idle until a new order wakes them up.'
    + (b.holdSeconds > 0 ? ' New orders wait ' + b.holdSeconds + ' seconds before a cook starts them, so students can still cancel.' : '')
    + (b.secondsPerMinute < 60 ? ' Demo speed: one minute of cooking takes ' + b.secondsPerMinute + ' seconds.' : '') + '</p>'
    + '<div class="k-cols">'
    + kitchenColumn('In line', b.queue, 'col-queue', 'Start cooking',
        (o) => '#' + o.position + ', about ' + o.prepMinutes + ' min', 'No orders waiting.')
    + kitchenColumn('Cooking', b.preparing, 'col-cook', 'Mark ready',
        (o) => 'about ' + o.remainingMinutes + ' min left', 'Nothing on the stove.')
    + kitchenColumn('Ready for pickup', b.ready, 'col-ready', 'Hand over',
        (o) => 'ready at ' + fmtTime(o.readyAt), 'Nothing waiting at the counter.')
    + '</div>'
    + (b.recentlyCollected.length ? '<p class="k-recent">Recently handed over: <b>' + b.recentlyCollected.map((o) => esc(o.token)).join(', ') + '</b></p>' : ''));
}

async function advance(token) {
  try {
    await api('kitchen/' + encodeURIComponent(token) + '/advance', { method: 'POST', body: '{}' });
  } catch (e) {
    toast(e.message, true);
  }
  loadKitchen();
}

async function toggleAuto(button) {
  const enabled = button.getAttribute('aria-checked') !== 'true';
  try {
    await api('kitchen/auto', { method: 'POST', body: JSON.stringify({ enabled }) });
  } catch (e) {
    toast(e.message, true);
  }
  loadKitchen();
}

// ---------------------------------------------------------------- analytics

function niceCeil(max) {
  const step = Math.pow(10, Math.floor(Math.log10(Math.max(max, 1)))) / 2;
  return Math.max(step * 2, Math.ceil(max / step) * step);
}
const compactMoney = (n) => (n >= 1000 ? '₹' + (n / 1000).toFixed(n % 1000 === 0 ? 0 : 1) + 'k' : '₹' + Math.round(n));

function trendSVG(trend) {
  const W = 560, H = 250, L = 46, R = 8, T = 28, B = 34;
  const top = niceCeil(Math.max(...trend.map((t) => t.revenue)));
  const bw = (W - L - R) / trend.length;
  const plotH = H - T - B;
  let svg = '<svg viewBox="0 0 ' + W + ' ' + H + '" role="img" aria-label="Revenue for the last seven days">'
    + '<defs><linearGradient id="barToday" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#ffe45c"/><stop offset="1" stop-color="#ffd23f"/></linearGradient></defs>';
  for (let g = 0; g <= 4; g++) {
    const y = T + plotH - (plotH * g) / 4;
    svg += '<line x1="' + L + '" x2="' + (W - R) + '" y1="' + y + '" y2="' + y + '" stroke="' + (g === 0 ? '#c3cbe0' : '#edf0f7') + '" stroke-width="' + (g === 0 ? 2 : 1) + '"/>'
      + '<text x="' + (L - 8) + '" y="' + (y + 4) + '" text-anchor="end" font-size="11" fill="#69658a">' + compactMoney((top * g) / 4) + '</text>';
  }
  trend.forEach((t, i) => {
    const h = (t.revenue / top) * plotH;
    const x = L + i * bw + bw * 0.17;
    const w = bw * 0.66;
    const y = T + plotH - h;
    svg += '<g><title>' + t.label + ': ' + money(t.revenue) + ' from ' + t.orders + ' orders</title>'
      + '<rect x="' + x + '" y="' + y + '" width="' + w + '" height="' + Math.max(h, 1) + '" rx="7" fill="' + (t.today ? 'url(#barToday)' : '#7a66e8') + '"/>'
      + '<text x="' + (x + w / 2) + '" y="' + (y - 7) + '" text-anchor="middle" font-size="12" font-weight="700" fill="#2b2463">' + compactMoney(t.revenue) + '</text>'
      + '<text x="' + (x + w / 2) + '" y="' + (H - 12) + '" text-anchor="middle" font-size="12" font-weight="' + (t.today ? 800 : 500) + '" fill="#2b2463">' + (t.today ? 'Today' : t.label) + '</text></g>';
  });
  return svg + '</svg>';
}

function donutHTML(byCategory) {
  const entries = Object.entries(byCategory);
  const total = entries.reduce((s, [, v]) => s + v, 0);
  if (total <= 0) return '<p class="muted">No sales yet today.</p>';
  const R = 56, C = 2 * Math.PI * R;
  let offset = 0;
  let svg = '<svg viewBox="0 0 170 170" role="img" aria-label="Revenue share by section"><g transform="rotate(-90 85 85)">';
  entries.forEach(([cat, v]) => {
    const len = (v / total) * C;
    svg += '<circle cx="85" cy="85" r="' + R + '" fill="none" stroke="' + catColor(cat) + '" stroke-width="26" stroke-dasharray="' + len + ' ' + (C - len) + '" stroke-dashoffset="' + (-offset) + '"/>';
    offset += len;
  });
  svg += '</g><text x="85" y="84" text-anchor="middle" font-size="19" font-weight="800" fill="#2b2463">' + compactMoney(total) + '</text>'
    + '<text x="85" y="102" text-anchor="middle" font-size="11" fill="#69658a">today</text></svg>';
  const legend = '<ul class="legend">' + entries.map(([cat, v]) =>
    '<li><i style="background:' + catColor(cat) + '"></i><b>' + esc(cat) + '</b><span>' + money(v) + ' (' + Math.round((v / total) * 100) + '%)</span></li>').join('') + '</ul>';
  return '<div class="donut-wrap">' + svg + legend + '</div>';
}

function hexToRgb(hex) {
  const n = parseInt(hex.slice(1), 16);
  return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
}

function heatHTML(a) {
  const max = Math.max(1, ...a.heatmap.map((row) => Math.max(...row)));
  let html = '<div class="heat"><div class="heat-grid" style="grid-template-columns:96px repeat(' + a.hours.length + ',1fr)">'
    + '<span></span>' + a.hours.map((h) => '<span class="hh">' + h + '</span>').join('');
  a.categories.forEach((cat, r) => {
    html += '<span class="hr">' + esc(cat) + '</span>';
    a.heatmap[r].forEach((v) => {
      if (v === 0) { html += '<span class="hc"></span>'; return; }
      const alpha = 0.18 + 0.82 * (v / max);
      const [rr, gg, bb] = hexToRgb(catColor(cat));
      html += '<span class="hc" title="' + v + ' ' + esc(cat) + ' items" style="background:rgba(' + rr + ',' + gg + ',' + bb + ',' + alpha.toFixed(2) + ');color:' + (alpha > 0.55 ? catText(cat) : '#2b2463') + '">' + v + '</span>';
    });
  });
  return html + '</div></div>';
}

function analyticsHTML(a) {
  const when = new Date(a.date + 'T00:00:00').toLocaleDateString([], { weekday: 'long', day: 'numeric', month: 'long' });
  const topMax = Math.max(1, ...a.topItems.map((t) => t.qty));
  return '<h2 class="page-title">Sales for ' + esc(when) + '</h2>'
    + '<div class="kpis">'
    + '<div class="kpi"><div class="n">' + money(a.revenue) + '</div><div class="l">Sales so far</div></div>'
    + '<div class="kpi"><div class="n">' + a.orders + '</div><div class="l">Orders</div><div class="s">' + a.cancelled + ' cancelled</div></div>'
    + '<div class="kpi"><div class="n">' + a.itemsSold + '</div><div class="l">Items sold</div></div>'
    + '<div class="kpi"><div class="n">' + money(a.averageOrder) + '</div><div class="l">Average order</div></div>'
    + '<div class="kpi"><div class="n">' + a.averageWaitMinutes.toFixed(1) + ' min</div><div class="l">Average time to ready</div></div>'
    + '<div class="kpi"><div class="n">' + (a.busiestHour || '-') + '</div><div class="l">Busiest hour</div></div>'
    + '<div class="kpi" title="' + esc(a.studentNames.join(', ')) + '"><div class="n">' + a.uniqueStudents + '</div><div class="l">Students served</div></div>'
    + '<div class="kpi"><div class="n">' + (a.ratingCount ? a.ratingAverage.toFixed(1) + ' ★' : '-') + '</div><div class="l">Average rating</div></div>'
    + '</div>'
    + '<div class="a-grid">'
    + '<section class="a-panel"><h3>Last 7 days</h3><p class="sub">Sales per day</p>' + trendSVG(a.trend) + '</section>'
    + '<section class="a-panel"><h3>Best sellers today</h3><p class="sub">Portions sold</p>'
    + (a.topItems.length ? a.topItems.map((t) =>
        '<div class="top-row"><span class="nm" title="' + esc(t.name) + '">' + esc(t.name) + '</span><span class="tr"><i style="width:' + (t.qty / topMax) * 100 + '%"></i></span><span class="q">' + t.qty + '</span></div>').join('')
      : '<p class="muted">No sales yet today.</p>')
    + '</section>'
    + '<section class="a-panel"><h3>Sales by section</h3><p class="sub">Share of today’s sales</p>' + donutHTML(a.revenueByCategory) + '</section>'
    + '<section class="a-panel"><h3>When people order</h3><p class="sub">Items sold per hour, by section</p>' + heatHTML(a) + '</section>'
    + '<section class="a-panel"><h3>Student ratings</h3><p class="sub">' + (a.ratingCount ? a.ratingAverage.toFixed(1) + ' ★ average from ' + a.ratingCount + ' ratings' : 'No ratings yet') + '</p>'
    + (a.topRated.length ? a.topRated.map((t) => '<div class="top-row"><span class="nm" title="' + esc(t.name) + '">' + esc(t.name) + '</span><span class="tr gold"><i style="width:' + (t.average / 5) * 100 + '%"></i></span><span class="q">' + t.average.toFixed(1) + '</span></div>').join('') : '<p class="muted">Dishes appear here after two or more ratings.</p>') + '</section>'
    + '<section class="a-panel"><h3>Regulars this week</h3><p class="sub">Students with the most orders</p>'
    + (a.regulars.length ? a.regulars.map((r, i) => '<div class="top-row"><span class="nm">' + (i + 1) + '. ' + esc(r.name) + '</span><span class="tr"><i style="width:' + (r.orders / a.regulars[0].orders) * 100 + '%"></i></span><span class="q">' + r.orders + '</span></div>').join('') : '<p class="muted">No orders yet.</p>')
    + '<p class="sub" style="margin-top:14px">Payment mix today: ' + Object.entries(a.paymentMix).map(([k, v]) => esc(PAY_LABEL[k] || k) + ' ' + v).join(' · ') + '</p></section>'
    + '</div>';
}

async function loadAnalytics() {
  setHTML($('#analyticsRoot'), analyticsHTML(await api('analytics')));
}

// ---------------------------------------------------------------- polling

let ticking = false;
async function tick() {
  if (ticking) return;
  ticking = true;
  try {
    loadTicker().catch(() => {});
    if (state.view === 'menu') await Promise.all([loadMenu(), loadCatalog(), loadBoard()]);
    else if (state.view === 'board') await loadTv();
    else if (state.view === 'admin') await loadAdmin(false);
    else if (state.view === 'cart' || state.view === 'checkout') { if (!state.paying) await loadCatalog(); }
    else if (state.view === 'track') { await loadTrack(); renderHistory(); }
    else if (state.view === 'kitchen') await loadKitchen();
    else if (state.view === 'bills') await loadBills();
    else if (state.view === 'analytics') await loadAnalytics();
  } catch (e) {
    /* server restarting or offline: try again on the next tick */
  } finally {
    ticking = false;
  }
}

// ---------------------------------------------------------------- events

document.addEventListener('click', (e) => {
  if (e.target.closest('#heroCta')) {
    e.preventDefault();
    $('#menu-list').scrollIntoView({ behavior: 'smooth', block: 'start' });
    return;
  }
  const viewLink = e.target.closest('[data-view]');
  if (viewLink) {
    e.preventDefault();
    go(viewLink.dataset.view);
    return;
  }
  const suffix = e.target.closest('[data-suffix]');
  if (suffix) {
    const input = $('#upiId');
    input.value = (input.value.split('@')[0] || '') + suffix.dataset.suffix;
    input.focus();
    return;
  }
  const wallet = e.target.closest('[data-wallet]');
  if (wallet) {
    state.wallet = wallet.dataset.wallet;
    $$('#wallets .wallet').forEach((b) => b.classList.toggle('is-on', b === wallet));
    return;
  }

  const t = e.target.closest('[data-act],[data-day],[data-cat]');
  if (!t) return;
  if (t.dataset.day) { state.day = t.dataset.day; loadMenu(); return; }
  if (t.dataset.cat) { state.category = t.dataset.cat; loadMenu(); return; }

  const id = t.dataset.id;
  switch (t.dataset.act) {
    case 'add': setQty(id, 1); break;
    case 'inc': setQty(id, (state.cart[id] || 0) + 1); break;
    case 'dec': setQty(id, (state.cart[id] || 0) - 1); break;
    case 'remove': setQty(id, 0); break;
    case 'today': state.day = state.today; loadMenu(); break;
    case 'checkout': go('checkout'); break;
    case 'apply-offer': applyPromo(t.dataset.code); break;
    case 'remove-promo': removePromo(); break;
    case 'open-token': openTrack(t.dataset.token); break;
    case 'track-now': openTrack(t.dataset.token); break;
    case 'cancel': cancelOrder(t.dataset.token); break;
    case 'advance': advance(t.dataset.token); break;
    case 'toggle-auto': toggleAuto(t); break;
    case 'print': window.print(); break;
    case 'rate': rateOrder(t.dataset.token, Number(t.dataset.stars)); break;
    case 'hist-prev': state.history.page = Math.max(1, state.history.page - 1); renderHistory(); break;
    case 'hist-next': state.history.page += 1; renderHistory(); break;
    case 'veg': state.vegOnly = !state.vegOnly; renderMenu(); break;
    default: break;
  }
});

$('#search').addEventListener('input', debounce((e) => {
  state.q = e.target.value.trim();
  loadMenu().catch(() => {});
}, 250));

$('#quickForm').addEventListener('submit', (e) => {
  e.preventDefault();
  const text = $('#quickInput').value.trim();
  if (text) quickOrder(text);
});

$('#sortSelect').addEventListener('change', (e) => { state.sort = e.target.value; renderMenu(); });

$('#historyForm').addEventListener('submit', (e) => {
  e.preventDefault();
  state.history = { name: $('#historyName').value.trim(), page: 1 };
  if (state.history.name) localStorage.setItem('grabit.name', state.history.name);
  renderHistory();
});

$('#trackForm').addEventListener('submit', (e) => {
  e.preventDefault();
  const token = $('#trackInput').value.trim().toUpperCase();
  if (!token) { toast('Type the token from your ticket, for example GB-101.', true); return; }
  state.track = token;
  loadTrack();
});

$('#promoForm').addEventListener('submit', (e) => {
  e.preventDefault();
  applyPromo($('#promoInput').value);
});

$('#payForm').addEventListener('submit', payNow);

$('#payForm').addEventListener('change', (e) => {
  if (e.target.name === 'method') selectMethod(e.target.value);
});

$('#payForm').addEventListener('input', (e) => {
  const id = e.target.id;
  if (id === 'cardNumber') formatCardNumber(e.target);
  if (id === 'cardExpiry') formatExpiry(e.target);
  if (id === 'cardCvv') e.target.value = e.target.value.replace(/\D/g, '').slice(0, 4);
  if (id === 'custName') state.name = e.target.value;
  if (['cardNumber', 'cardName', 'cardExpiry'].includes(id)) updateCardPreview();
  if (e.target.classList.contains('is-bad')) fieldError(id, '');
});

// ---------------------------------------------------------------- start

(async function init() {
  const start = location.hash.replace('#', '');
  state.view = VIEWS.includes(start) && start !== 'done' ? start : 'menu';
  renderCartChrome();
  try {
    const info = await api('info');
    state.college = info.college;
    $('#brandCollege').textContent = info.college;
    document.title = 'GrabIt · ' + info.college;
  } catch (e) { /* the menu call below shows the connection error */ }
  if (staff.token) showStaffTabs(true);
  try {
    await Promise.all([loadMenu(), loadCatalog(), loadBoard(), loadOffers(), loadTicker()]);
    if (loadJSON('grabit.promo', '') && cartLines().length) revalidatePromo();
  } catch (e) {
    toast('Cannot reach the GrabIt server. Is it running?', true);
  }
  showView(state.view);
  setInterval(tick, 3000);
})();
