'use strict';

/* Counter bills: canteen staff print an invoice for each order and hand it to the customer.
   Loaded after app.js and staff.js, so it can use their helpers ($, api, esc, money, ic, staff, state ...).

   "Printed" is remembered in this browser, so use one computer (the one with the printer) for auto-print. */

const bills = {
  items: [],
  college: '',
  printed: new Set(loadJSON('grabit.bills.printed', [])),
  skipped: new Set(loadJSON('grabit.bills.skipped', [])),   // already there when auto-print was switched on
  auto: loadJSON('grabit.bills.auto', false) === true,
  seen: null,          // orders already noticed, so the alert only shows for new ones
  alerts: [],
  printing: false,
  busy: false,
};

// token numbers restart if the data folder is deleted, so the time is part of the key
const billKey = (o) => o.token + '@' + o.placedAt;
const fmtDate = (ms) => new Date(ms).toLocaleDateString('en-IN', { day: '2-digit', month: 'short', year: 'numeric' });

function saveBillMarks() {
  saveJSON('grabit.bills.printed', Array.from(bills.printed).slice(-600));
  saveJSON('grabit.bills.skipped', Array.from(bills.skipped).slice(-600));
}

// ---------------------------------------------------------------- the invoice itself

function invoiceHTML(o) {
  const paid = o.paymentStatus === 'PAID';
  const row = (label, value, cls) => '<div class="inv-row' + (cls ? ' ' + cls : '') + '"><span>' + label + '</span><span>' + value + '</span></div>';
  return '<article class="invoice">'
    + '<header><h1>' + esc(bills.college) + '</h1><p>GrabIt canteen invoice</p></header>'
    + '<div class="inv-token"><small>Pickup token</small><b>' + esc(o.token) + '</b></div>'
    + row('Customer', esc(o.student))
    + row('Date', fmtDate(o.placedAt) + ', ' + fmtTime(o.placedAt))
    + '<table><thead><tr><th>Item</th><th>Qty</th><th>Rate</th><th>Amount</th></tr></thead><tbody>'
    + o.items.map((i) => '<tr><td>' + esc(i.name) + '</td><td>' + i.qty + '</td><td>' + money(i.price) + '</td><td>' + money(i.subtotal) + '</td></tr>').join('')
    + '</tbody></table>'
    + row('Subtotal', money(o.subtotal))
    + (o.discount > 0 ? row('Promo ' + esc(o.promoCode), '−' + money(o.discount)) : '')
    + row('Total', money(o.total), 'inv-total')
    + '<div class="inv-pay">' + (paid
      ? 'PAID by ' + esc(PAY_LABEL[o.paymentMethod]) + (o.paymentRef ? '<br>Ref ' + esc(o.paymentRef) : '')
      : 'PAY AT COUNTER: ' + money(o.total)) + '</div>'
    + '<footer>Taxes and packing included.<br>Thank you, enjoy your food!</footer>'
    + '</article>';
}

/** Sends one or more invoices to the printer, one per page. */
function printBills(orders) {
  if (!orders.length || bills.printing) return;
  bills.printing = true;
  $('#printArea').innerHTML = orders.map(invoiceHTML).join('');
  document.body.classList.add('printing-bill');
  orders.forEach((o) => bills.printed.add(billKey(o)));
  saveBillMarks();
  const printed = new Set(orders.map(billKey));
  bills.alerts = bills.alerts.filter((o) => !printed.has(billKey(o)));
  renderAlert();
  renderBills();
  setTimeout(() => window.print(), 60);      // let the page lay the invoice out first
}

window.addEventListener('afterprint', () => {
  bills.printing = false;
  document.body.classList.remove('printing-bill');
});

// ---------------------------------------------------------------- watching for new orders

// an order that was already handed over is not waiting for a bill any more
const needsBill = (o) => o.status !== 'COLLECTED' && !bills.printed.has(billKey(o)) && !bills.skipped.has(billKey(o));

async function refreshBills() {
  const data = await api('invoices');
  bills.college = data.college;
  bills.items = data.items;
}

/** Runs every few seconds on any staff screen. */
async function watchOrders() {
  if (!staff.token) {
    bills.seen = null;
    bills.alerts = [];
    renderAlert();
    return;
  }
  if (bills.busy) return;
  bills.busy = true;
  try {
    await refreshBills();
    if (bills.seen) {
      const fresh = bills.items.filter((o) => !bills.seen.has(billKey(o)));
      if (!bills.auto) bills.alerts = bills.alerts.concat(fresh.slice().reverse());
    }
    bills.seen = new Set(bills.items.map(billKey));
    const live = bills.seen;
    bills.alerts = bills.alerts.filter((o) => live.has(billKey(o)));     // drop cancelled orders
    const waiting = bills.items.filter(needsBill);
    const badge = $('#billCount');
    badge.hidden = !waiting.length;
    badge.textContent = waiting.length;
    renderAlert();
    if (bills.auto && waiting.length) printBills(waiting.slice().reverse());   // oldest first
  } catch (e) {
    /* server restarting or signed out: try again next time */
  } finally {
    bills.busy = false;
  }
}

function renderAlert() {
  const box = $('#orderAlert');
  const o = bills.alerts[0];
  box.hidden = !o;
  if (!o) { setHTML(box, ''); return; }
  const more = bills.alerts.length - 1;
  setHTML(box,
    '<div><b>New order ' + esc(o.token) + '</b><span>' + esc(o.student) + ', ' + money(o.total)
    + (more ? ' (and ' + more + ' more)' : '') + '</span></div>'
    + '<button class="btn btn-primary btn-small" data-act="bill" data-token="' + esc(o.token) + '">' + ic('print') + ' Print bill</button>'
    + '<button class="alert-x" data-act="bill-dismiss" aria-label="Dismiss">' + ic('x') + '</button>');
}

// ---------------------------------------------------------------- the Bills screen

function billCard(o) {
  const paid = o.paymentStatus === 'PAID';
  const done = bills.printed.has(billKey(o));
  return '<article class="bill-card' + (needsBill(o) ? ' is-new' : '') + '">'
    + '<div class="bc-top"><span class="bc-token">' + esc(o.token) + '</span><span class="bc-time">' + fmtTime(o.placedAt) + '</span></div>'
    + '<b class="bc-who">' + esc(o.student) + '</b>'
    + '<ul>' + o.items.map((i) => '<li>' + i.qty + ' × ' + esc(i.name) + '</li>').join('') + '</ul>'
    + '<div class="bc-sum"><span class="kt-pay ' + (paid ? 'paid' : 'due') + '">' + (paid ? 'Paid' : 'Pay at counter') + '</span><strong>' + money(o.total) + '</strong></div>'
    + '<button class="btn btn-block ' + (needsBill(o) ? 'btn-primary' : '') + '" data-act="bill" data-token="' + esc(o.token) + '">' + ic('print') + (done ? ' Print again' : ' Print bill') + '</button>'
    + '</article>';
}

function renderBills() {
  if (state.view !== 'bills') return;
  const waiting = bills.items.filter(needsBill).length;
  keepFocus(() => setHTML($('#billsRoot'),
    '<div class="k-head"><div><h2 class="page-title">Bills</h2><p class="muted">'
    + bills.items.length + (bills.items.length === 1 ? ' order' : ' orders') + ' today, ' + waiting + ' waiting for a bill</p></div>'
    + '<div class="switch"><span id="autoPrintLabel">Print new orders automatically</span>'
    + '<button role="switch" aria-checked="' + bills.auto + '" aria-labelledby="autoPrintLabel" data-act="bill-auto" data-key="bill-auto"></button></div></div>'
    + (bills.items.length
      ? '<div class="bill-grid">' + bills.items.map(billCard).join('') + '</div>'
      : '<div class="panel empty"><span class="big-emoji">🧾</span><strong>No orders yet today</strong>New orders show up here by themselves.</div>')));
}

async function loadBills() {
  await refreshBills();
  renderBills();
}

document.addEventListener('click', async (e) => {
  const t = e.target.closest('[data-act^="bill"]');
  if (!t) return;
  try {
    if (t.dataset.act === 'bill') {
      await refreshBills();
      const order = bills.items.find((o) => o.token === t.dataset.token);
      if (!order) { toast('That order has no bill (it may have been cancelled).', true); return; }
      bills.printing = false;                 // a button press always prints
      printBills([order]);
    } else if (t.dataset.act === 'bill-dismiss') {
      bills.alerts = [];
      renderAlert();
    } else if (t.dataset.act === 'bill-auto') {
      bills.auto = !bills.auto;
      saveJSON('grabit.bills.auto', bills.auto);
      if (bills.auto) {
        await refreshBills();
        bills.items.forEach((o) => bills.skipped.add(billKey(o)));   // only orders from now on
        bills.alerts = [];
        saveBillMarks();
        renderAlert();
        toast('New orders will now print by themselves. Keep this tab open.');
      }
      renderBills();
    }
  } catch (err) { toast(err.message, true); }
});

setInterval(watchOrders, 3000);
watchOrders();
