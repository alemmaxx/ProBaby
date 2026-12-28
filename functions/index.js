// ProBaby: one-time Pro payment. Every function starts with pb_ so it never clashes with the other apps in this project.
// No accounts: a paid order IS the Pro code, usable on 3 phones.
const { onRequest } = require('firebase-functions/v2/https');
const { defineSecret } = require('firebase-functions/params');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore, FieldValue, FieldPath } = require('firebase-admin/firestore');
const { getAuth } = require('firebase-admin/auth');
const { randomInt, createHash } = require('node:crypto');

initializeApp();
const db = getFirestore('probaby');
const KEY = defineSecret('TOYYIBPAY_SECRET_KEY'); // the project's existing secret, shared with the other apps
const REGION = 'asia-southeast1';
const TOYYIB = process.env.TOYYIB_URL || 'https://toyyibpay.com';
const CATEGORY = 'wiwi8nve';
const PRICE = 12;        // RM, once
const PHONES = 3;
const FN = `https://${REGION}-${process.env.GCLOUD_PROJECT || 'kukusanmy'}.cloudfunctions.net`;
const OPT = { region: REGION, maxInstances: 5, memory: '256MiB' };

const ABC = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
const newCode = () => 'PB-' + [0, 1, 2].map(() => Array.from({ length: 4 }, () => ABC[randomInt(ABC.length)]).join('')).join('-');
const okCode = (c) => /^PB(-[A-Z2-9]{4}){3}$/.test(c);
const okPromo = (c) => /^[A-Z0-9]{5,20}$/.test(c);
const okDev = (d) => /^[A-Za-z0-9_-]{8,40}$/.test(d);
const out = (res, code, body) => res.status(code).json(body);

// when this phone agreed to the terms, and to which version; kept with the purchase
function agreed(b) {
  const v = Number(b?.tv), at = Number(b?.ta), now = Date.now();
  if (!Number.isInteger(v) || v < 1 || v > 999) return null;
  return { v, at: Number.isInteger(at) && at > 1766000000000 && at < now + 86400e3 ? at : now, got: now };   // a phone with a wrong clock: our own time
}

// how many times one internet address did this today
async function uses(req, what) {
  const day = new Date().toISOString().slice(0, 10);
  const who = createHash('sha256').update(`${what}|${day}|${req.ip}`).digest('hex').slice(0, 32);
  return db.runTransaction(async (t) => { const r = db.doc(`limits/${who}`), v = ((await t.get(r)).data()?.n || 0) + 1; t.set(r, { n: v, day }); return v; });
}

// Promo codes live only in the database: promos/<CODE> { max: how many phones (10 if left out), active: false = off }.
async function promo(req, code, dev, yes) {
  if (await uses(req, 'promo') > 20) return 'many';   // no guessing
  return db.runTransaction(async (t) => {
    const r = db.doc(`promos/${code}`), p = (await t.get(r)).data();
    if (!p || p.active === false) return 'none';
    const phones = p.phones || [];
    if (phones.includes(dev)) { if (yes) t.update(r, new FieldPath('agreed', dev), yes); return 'paid'; }
    if (phones.length >= (Number.isFinite(Number(p.max)) && p.max !== undefined ? Number(p.max) : 10)) return 'full';
    t.update(r, 'phones', [...phones, dev], ...(yes ? [new FieldPath('agreed', dev), yes] : [])); return 'paid';
  });
}

// ToyyibPay answers 200 for failures too, as JSON or plain text
async function createBill(body) {
  const text = await (await fetch(`${TOYYIB}/index.php/api/createBill`, { method: 'POST', body })).text();
  let bill = null; try { bill = JSON.parse(text)?.[0]?.BillCode; } catch { /* not JSON */ }
  if (bill && /^[A-Za-z0-9]+$/.test(bill)) return bill;
  console.error('createBill failed:', text.slice(0, 300)); return null;
}

exports.pb_buy = onRequest({ ...OPT, secrets: [KEY] }, async (req, res) => {
  try {
    if (req.method !== 'POST') return out(res, 405, { error: 'method' });
    const email = String(req.body?.email || '').trim().toLowerCase(), dev = String(req.body?.dev || '');
    if (email.length > 100 || !/^[^\s@<>"']+@[^\s@<>"']+\.[a-z]{2,}$/.test(email)) return out(res, 400, { error: 'email' });
    if (!okDev(dev)) return out(res, 400, { error: 'dev' });
    if (await uses(req, 'buy') > 15) return out(res, 429, { error: 'many' });

    const code = newCode();
    const body = new URLSearchParams({
      userSecretKey: KEY.value(), categoryCode: CATEGORY, billName: 'ProBaby Pro', billDescription: 'ProBaby Pro sekali bayar untuk 3 telefon',
      billPriceSetting: '1', billPayorInfo: '1', billAmount: String(PRICE * 100),
      billReturnUrl: `${FN}/pb_done`, billCallbackUrl: `${FN}/pb_callback`, billExternalReferenceNo: code,
      billTo: email.split('@')[0].replace(/[^a-z0-9 ]/g, ' ').trim().slice(0, 60) || 'Pelanggan', billEmail: email, billPhone: '0123456789',
      billContentEmail: `Terima kasih. Kod Pro anda: ${code}. Simpan kod ini. Boleh guna di ${PHONES} telefon.`,
      billPaymentChannel: '0', billExpiryDays: '3',
      enableDuitNowQR: '1', chargeDuitNowQR: '0'   // online banking and DuitNow QR; the seller bears the fee
    });
    let bill = await createBill(body);
    if (!bill) { body.delete('enableDuitNowQR'); body.delete('chargeDuitNowQR'); bill = await createBill(body); }   // QR refused: online banking alone still works
    if (!bill) return out(res, 502, { error: 'bill' });
    const yes = agreed(req.body);
    await db.doc(`orders/${code}`).set({ email, dev, ...(yes ? { agreed: { [dev]: yes } } : {}), amount: PRICE, billCode: bill, status: 'pending', phones: [], createdAt: FieldValue.serverTimestamp() });
    return out(res, 200, { code, url: `${TOYYIB}/${bill}` });
  } catch (e) { console.error(e); return out(res, 500, { error: 'server' }); }
});

// Always asks ToyyibPay itself; a callback or return address alone proves nothing.
async function settle(code) {
  const ref = db.doc(`orders/${code}`), s = await ref.get();
  if (!s.exists) return 'none';
  const o = s.data(); if (o.status === 'paid') return 'paid';
  let tx = [];
  try { tx = JSON.parse(await (await fetch(`${TOYYIB}/index.php/api/getBillTransactions`, { method: 'POST', body: new URLSearchParams({ billCode: o.billCode }) })).text()); } catch { return 'pending'; }
  const paid = Array.isArray(tx) && tx.find((x) => String(x.billpaymentStatus) === '1');
  if (!paid) return 'pending';
  await ref.update({ status: 'paid', paidAt: FieldValue.serverTimestamp(), refNo: String(paid.billpaymentInvoiceNo || '') });
  return 'paid';
}

exports.pb_check = onRequest(OPT, async (req, res) => {
  try {
    if (req.method !== 'POST') return out(res, 405, { error: 'method' });
    const code = String(req.body?.code || '').trim().toUpperCase(), dev = String(req.body?.dev || '');
    const yes = agreed(req.body);
    if (okPromo(code) && okDev(dev)) return out(res, 200, { status: await promo(req, code, dev, yes) });
    if (!okCode(code) || !okDev(dev)) return out(res, 200, { status: 'none' });
    let status = await settle(code);
    if (status === 'paid') status = await db.runTransaction(async (t) => {
      const r = db.doc(`orders/${code}`), p = (await t.get(r)).data().phones || [];
      if (p.includes(dev)) { if (yes) t.update(r, new FieldPath('agreed', dev), yes); return 'paid'; }
      if (p.length >= PHONES) return 'full';
      t.update(r, 'phones', [...p, dev], ...(yes ? [new FieldPath('agreed', dev), yes] : [])); return 'paid';
    });
    return out(res, 200, { status });
  } catch (e) { console.error(e); return out(res, 500, { error: 'server' }); }
});

exports.pb_callback = onRequest(OPT, async (req, res) => {
  try { const c = String(req.body?.order_id || req.query?.order_id || ''); res.status(200).send(okCode(c) ? await settle(c) : 'none'); }
  catch (e) { console.error(e); res.status(500).send('ERR'); }
});

// Sales page of the owner. The login project is shared with other apps where anyone can register an address with a password,
// so the address on the account proves nothing by itself: the address that Google gives for the Google account signed in with decides.
const OWNER = 'kukusanlegacy@gmail.com';
// Gmail ignores dots and capitals: the same mailbox can be spelled several ways
const gmail = (e) => { const [a, d] = String(e || '').toLowerCase().split('@'); return d === 'gmail.com' ? a.replace(/\./g, '') + '@gmail.com' : `${a}@${d}`; };
const WEB_KEY = 'AIzaSyDIncQ3Nt6v6_WbMCs42t81DZVg6f35Hwc'; // public web key of the project, also in its web pages
async function googleMail(t, idToken) {
  if (t.firebase?.sign_in_provider !== 'google.com') return null;
  let list;
  try { list = (await getAuth().getUser(t.uid)).providerData; }
  catch (e) {
    console.warn('getUser:', e.code || e.message);
    const r = await fetch(`https://identitytoolkit.googleapis.com/v1/accounts:lookup?key=${WEB_KEY}`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ idToken }) });
    list = (await r.json()).users?.[0]?.providerUserInfo;
  }
  const g = (list || []).filter((p) => p.providerId === 'google.com');
  return g.length === 1 ? gmail(g[0].email) : null;
}
exports.pb_owner = onRequest({ ...OPT, cors: ['https://procentralizeapp.web.app'] }, async (req, res) => {
  try {
    res.set('Cache-Control', 'no-store');
    if (req.method !== 'POST') return out(res, 405, { error: 'method' });
    const token = String(req.get('authorization') || '').replace(/^Bearer /, '');
    let who = null; try { who = await getAuth().verifyIdToken(token); } catch (e) { console.warn('owner login not verified:', e.code || e.message); return out(res, 401, { error: 'login' }); }
    if ((await googleMail(who, token)) !== OWNER) { console.warn('not the owner:', who.firebase?.sign_in_provider, 'email', !!who.email, 'verified', who.email_verified); return out(res, 403, { error: 'owner' }); }
    // bills still open (they live 3 days): ask once more whether they were paid
    const since = new Date(Date.now() - 4 * 86400e3);
    const recent = await db.collection('orders').where('createdAt', '>=', since).orderBy('createdAt', 'desc').limit(50).get();
    await Promise.all(recent.docs.filter((d) => d.data().status === 'pending').slice(0, 15).map((d) => settle(d.id).catch(() => null)));
    const [paid, total, list, promos] = await Promise.all([
      db.collection('orders').where('status', '==', 'paid').select('amount').get(), db.collection('orders').count().get(),
      db.collection('orders').orderBy('createdAt', 'desc').limit(500).get(), db.collection('promos').select('phones').get()]);
    const at = (x) => x?.toMillis?.() || 0;
    return out(res, 200, {
      paid: paid.size, rm: paid.docs.reduce((n, d) => n + (Number(d.data().amount) || 0), 0), total: total.data().count,
      promo: promos.docs.reduce((n, d) => n + (d.data().phones || []).length, 0), max: PHONES,
      orders: list.docs.map((d) => { const o = d.data(); return { code: d.id, email: o.email, amount: o.amount, status: o.status, at: at(o.createdAt), paidAt: at(o.paidAt), phones: (o.phones || []).length, agreedAt: o.agreed?.[o.dev]?.at || 0, terms: o.agreed?.[o.dev]?.v || 0 }; }) });
  } catch (e) { console.error(e); return out(res, 500, { error: 'server' }); }
});

exports.pb_done = onRequest(OPT, async (req, res) => {
  let paid = false; const c = String(req.query?.order_id || '');
  try { paid = okCode(c) && (await settle(c)) === 'paid'; } catch (e) { console.error(e); }
  res.set('Cache-Control', 'no-store').status(200).send(`<!DOCTYPE html><html lang="ms"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>ProBaby Pro</title>
<style>body{margin:0;min-height:100vh;display:grid;place-items:center;background:#131A2B;color:#FFF3E4;font:18px system-ui,sans-serif;text-align:center;padding:24px;box-sizing:border-box}h1{font-size:28px;margin:0 0 8px}p{color:#AAB4CF}b{display:block;font-size:22px;letter-spacing:1px;margin:16px 0;color:#FFC38A}a{display:block;background:#FFC38A;color:#131A2B;padding:16px 28px;border-radius:18px;text-decoration:none;font-weight:600;margin-top:20px}</style>
<div>${paid ? `<h1>Bayaran berjaya</h1><p>Simpan Kod Pro anda</p><b>${c}</b>` : '<h1>Belum dibayar</h1><p>Baru bayar? Tunggu sekejap di app.</p>'}<a href="probaby://pro">Buka ProBaby</a></div></html>`);
});
