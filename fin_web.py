"""Phone-friendly web page for the ledger, served only to your home network.

Started with:  python3 fin.py serve
Every change goes through the same functions as the command line, so the CSVs,
ids and daily backups stay exactly as they would from the terminal.
"""
import argparse
import contextlib
import getpass
import hashlib
import hmac
import html
import io
import ipaddress
import json
import re
import secrets
import socket
import subprocess
import sys
import time
from datetime import date
from decimal import Decimal
from http import cookies
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.parse import parse_qs

import fin
import fin_sms
import fin_app

SESSION_DAYS = 30
MAX_FAILS = 5          # wrong PINs before the page locks
LOCK_SECONDS = 10 * 60
MAX_BODY = 10_000
MAX_API_BODY = 1_000_000   # batches of SMS from the app

sessions = {}          # token -> {"csrf", "expires", "flash", "form"}
fails = {"count": 0, "locked_until": 0.0}


# ---------- PIN ----------

def _hash(pin, salt):
    return hashlib.pbkdf2_hmac("sha256", pin.encode(), bytes.fromhex(salt), 200_000).hex()


def save_pin(pin):
    cfg = fin.config()
    salt = secrets.token_hex(16)
    cfg["web_pin"] = {"salt": salt, "hash": _hash(pin, salt)}
    fin.CONFIG.write_text(json.dumps(cfg, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")


def check_pin(pin):
    stored = fin.config().get("web_pin")
    return bool(stored) and hmac.compare_digest(_hash(pin, stored["salt"]), stored["hash"])


def pin_attempt(pin):
    """Check a PIN with the shared lockout. Returns an error message, or "" when correct."""
    now = time.time()
    if fails["locked_until"] > now:
        mins = int((fails["locked_until"] - now) // 60) + 1
        return f"Too many wrong PINs. Try again in {mins} min."
    if not check_pin(pin):
        fails["count"] += 1
        if fails["count"] >= MAX_FAILS:
            fails["count"], fails["locked_until"] = 0, now + LOCK_SECONDS
            sys.stderr.write("!! Too many wrong PINs; locked for 10 minutes\n")
        return "Wrong PIN."
    fails["count"] = 0
    return ""


# ---------- SMS app devices ----------

def _tok_hash(tok):
    return hashlib.sha256(tok.encode()).hexdigest()


def add_device(name):
    tok = secrets.token_urlsafe(32)
    cfg = fin.config()
    cfg.setdefault("sms_devices", []).append(
        {"name": name[:40] or "phone", "hash": _tok_hash(tok), "added": date.today().isoformat()})
    fin.CONFIG.write_text(json.dumps(cfg, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    return tok


def server_id():
    """Random id for this ledger. The app checks it before sending anything, so it never
    talks to a different computer that happens to have the same address on another Wi-Fi."""
    cfg = fin.config()
    if not cfg.get("server_id"):
        cfg["server_id"] = secrets.token_hex(8)
        fin.CONFIG.write_text(json.dumps(cfg, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    return cfg["server_id"]


def device_ok(tok):
    h = _tok_hash(tok or "")
    return any(hmac.compare_digest(h, d["hash"]) for d in fin.config().get("sms_devices", []))


def ask_new_pin():
    while True:
        pin = getpass.getpass("Choose a PIN for the phone page (at least 4 digits): ").strip()
        if not (pin.isdigit() and len(pin) >= 4):
            print("Use digits only, at least 4 of them (6 is better).")
            continue
        if getpass.getpass("Type it again: ").strip() != pin:
            print("They didn't match, try again.")
            continue
        save_pin(pin)
        print("PIN saved (only a scrambled hash is stored in config.json).")
        return


# ---------- ledger helpers ----------

def run(func, **kw):
    """Call a fin.py command and return (ok, message) instead of printing/exiting."""
    buf = io.StringIO()
    try:
        with contextlib.redirect_stdout(buf):
            func(argparse.Namespace(**kw))
    except SystemExit as e:
        if e.code not in (None, 0):
            return False, str(e.code)
    return True, buf.getvalue().strip()


def review(data):
    """Save or skip one inbox item from the phone page. Returns (ok, message)."""
    rid = data.get("id", "")
    item = next((r for r in fin_sms.pending() if r["id"] == rid), None)
    if not item:
        return False, "That message was already handled."
    if data.get("action") == "skip":
        fin_sms.resolve(rid, "skipped")
        return True, f"Skipped {fin.fmt(fin.money(item['amount']))} {item['description']}".strip()
    t = data.get("type") if data.get("type") in fin.TYPES else item["type"]
    if not data.get("account"):
        return False, "Pick which account this was."
    if t == "transfer" and not data.get("to"):
        return False, "Pick the account the money went to."
    ok, msg = run(fin.cmd_add, type=t, amount=data.get("amount", ""),
                  category=data.get("category") or None, description=data.get("description") or None,
                  account=data["account"], to=data.get("to") if t == "transfer" else None,
                  date=data.get("date") or None)
    if not ok:
        return False, msg
    m = re.search(r"#(\d+)", msg)
    fin_sms.resolve(rid, "saved", m.group(1) if m else "")
    fin_sms.learn(last4=item["last4"] if data.get("remember") else None, account=data["account"],
                  merchant=item["description"], category=data.get("category", "").strip())
    print(msg, flush=True)
    return True, msg


def review_card(sess, accounts, csrf):
    items = fin_sms.pending()
    if not items:
        return ""
    keep = sess.pop("review_form", None) or {}
    mapped = fin.config().get("sms_accounts", {})

    def opts(selected, blank):
        o = '<option value="">— pick —</option>' if blank else ""
        return o + "".join(f'<option {"selected" if a["name"] == selected else ""}>{e(a["name"])}</option>'
                           for a in accounts)

    out = []
    for r in items[:10]:
        v = dict(r)
        if keep.get("id") == r["id"]:
            v.update({k: keep.get(k, "") for k in ("type", "amount", "account", "category",
                                                   "description", "date")})
            v["to_account"] = keep.get("to", "")
        amt = fin.fmt(fin.money(r["amount"]))
        sign = {"expense": "−", "income": "+"}.get(r["type"], "")
        cls = {"expense": "exp", "income": "inc"}.get(r["type"], "")
        types = "".join(f'<option value="{t}" {"selected" if t == v["type"] else ""}>{t.title()}</option>'
                        for t in fin.TYPES)
        dup = any(w in r["note"] for w in ("duplicate", "recorded", "same reference"))
        note = f'<div class="{"warn" if dup else "hint"}">{e(r["note"])}</div>' if r["note"] else ""
        remember = ""
        if r["last4"] and r["last4"] not in mapped:
            remember = (f'<label class="chk"><input type="checkbox" name="remember" value="1" checked> '
                        f'Remember ••{e(r["last4"])} is this account</label>')
        out.append(f"""<form class="rv" method="post" action="/review" autocomplete="off">
<input type="hidden" name="csrf" value="{csrf}"><input type="hidden" name="id" value="{e(r['id'])}">
<div class="rvh"><b class="{cls}">{sign}{e(amt)}</b><span class="muted">{e(r['date'])} · {e(r['description'] or r['sender'])}</span></div>
{note}
<div class="row"><div><label>Type</label><select name="type" class="rtype">{types}</select></div>
<div><label>Amount</label><input name="amount" inputmode="decimal" value="{e(v['amount'])}"></div></div>
<div class="row"><div><label class="acclbl">Account</label><select name="account">{opts(v['account'], not v['account'])}</select></div>
<div class="tobox"><label>To account</label><select name="to">{opts(v['to_account'], not v['to_account'])}</select></div></div>
<div class="row"><div><label>Category</label><input name="category" list="cats" value="{e(v['category'])}" placeholder="Food, Travel…"></div>
<div><label>Date</label><input name="date" type="date" value="{e(v['date'])}"></div></div>
<label>Note</label><input name="description" value="{e(v['description'])}">
{remember}
<div class="row"><div><button name="action" value="save">Save</button></div>
<div><button name="action" value="skip" class="btn2">Skip</button></div></div>
<details><summary class="muted">Original SMS</summary><p class="muted sms">{e(r['sender'])}: {e(r['body'])}</p></details>
</form>""")
    more = f'<p class="muted">…and {len(items) - 10} more after these.</p>' if len(items) > 10 else ""
    return f'<div class="card" id="review"><h2>To review · {len(items)}</h2>{"".join(out)}{more}</div>'


def categories():
    txs = fin.read(fin.TX, fin.TX_FIELDS)
    names = {t["category"] for t in txs if t["type"] != "transfer"}
    names |= {b["category"] for b in fin.read(fin.BUDGETS, fin.BUD_FIELDS)}
    return sorted(n for n in names if n)


def lan_addresses():
    """This computer's home-network addresses, the main one first. Wi-Fi and a cable or USB
    link can be up at the same time, and the phone may be on either, so list them all."""
    first, others = [], set()
    with contextlib.suppress(OSError):
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("10.255.255.255", 1))   # picks the LAN interface; sends nothing
        first.append(s.getsockname()[0])
        s.close()
    with contextlib.suppress(OSError, subprocess.SubprocessError):   # Linux: every interface
        out = subprocess.run(["ip", "-4", "-o", "addr", "show", "up"],
                             capture_output=True, text=True, timeout=2).stdout
        others.update(re.findall(r"inet (\d+\.\d+\.\d+\.\d+)/", out))

    def home(a):
        ip = ipaddress.ip_address(a)
        return ip.is_private and not ip.is_loopback and not ip.is_link_local

    first = [a for a in first if home(a)]
    return first + sorted(a for a in others if home(a) and a not in first)


# ---------- HTML ----------

e = html.escape

CSS = """
:root{--bg:#f6f7f9;--card:#fff;--text:#1b1f24;--muted:#6a737d;--line:#e3e6ea;
--accent:#1f6feb;--good:#1a7f37;--bad:#cf222e;--goodbg:#dafbe1;--badbg:#ffebe9}
@media (prefers-color-scheme:dark){:root{--bg:#0d1117;--card:#161b22;--text:#e6edf3;
--muted:#8b949e;--line:#30363d;--accent:#4493f8;--good:#3fb950;--bad:#f85149;
--goodbg:#12261e;--badbg:#2d1214}}
*{box-sizing:border-box}
body{margin:0;background:var(--bg);color:var(--text);
font:16px/1.4 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif}
main{max-width:560px;margin:0 auto;padding:16px}
h1{font-size:20px;margin:4px 0 16px}h2{font-size:15px;margin:0 0 10px;color:var(--muted);
text-transform:uppercase;letter-spacing:.04em}
.card{background:var(--card);border:1px solid var(--line);border-radius:12px;padding:16px;margin-bottom:16px}
label{display:block;font-size:13px;color:var(--muted);margin:10px 0 4px}
input,select,button{font:inherit;width:100%;padding:12px 10px;min-height:46px;border-radius:8px;
border:1px solid var(--line);background:var(--bg);color:var(--text)}
input:focus,select:focus{outline:2px solid var(--accent);outline-offset:-1px}
button{background:var(--accent);color:#fff;border:0;font-weight:600;margin-top:16px;cursor:pointer}
.row{display:flex;flex-wrap:wrap;column-gap:10px}.row>div{flex:1 1 135px;min-width:0}
.seg{display:flex;gap:6px}.seg label{flex:1;margin:0}
.seg input{position:absolute;opacity:0;width:0}
.seg span{display:block;text-align:center;padding:10px 4px;border:1px solid var(--line);
border-radius:8px;color:var(--text);font-size:15px}
.seg input:checked+span{background:var(--accent);border-color:var(--accent);color:#fff}
.flash{padding:12px;border-radius:8px;margin-bottom:16px;word-break:break-word}
.ok{background:var(--goodbg);color:var(--good)}.err{background:var(--badbg);color:var(--bad)}
table{width:100%;border-collapse:collapse}td{padding:8px 0;border-top:1px solid var(--line);vertical-align:top}
tr:first-child td{border-top:0}
.num{text-align:right;white-space:nowrap;font-variant-numeric:tabular-nums}
.muted{color:var(--muted);font-size:13px}.inc{color:var(--good)}.exp{color:var(--bad)}
.total td{font-weight:600}
.del{background:none;color:var(--muted);border:0;padding:0 0 0 8px;margin:0;width:auto;font-size:18px}
.top{display:flex;justify-content:space-between;align-items:baseline}
.top a{color:var(--muted);font-size:14px}
.rv{border-top:1px solid var(--line);padding-top:14px;margin-top:14px}
#review h2+.rv{border-top:0;margin-top:0;padding-top:0}
.rvh{display:flex;justify-content:space-between;gap:10px;align-items:baseline}.rvh b{font-size:20px;white-space:nowrap}
.rvh .muted{text-align:right}
.warn{background:var(--badbg);color:var(--bad);border-radius:8px;padding:6px 10px;font-size:13px;margin-top:8px}
.hint{color:var(--muted);font-size:13px;margin-top:6px}
.btn2{background:none;border:1px solid var(--line);color:var(--text)}
.chk{display:flex;gap:8px;align-items:center;color:var(--text);font-size:14px;margin-top:12px}.chk input{width:auto}
details{margin-top:10px}.sms{white-space:pre-wrap;word-break:break-word}
"""

ICON = ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 96 96"><rect width="96" height="96" '
        'rx="20" fill="#1f6feb"/><text x="48" y="66" font-size="52" text-anchor="middle" '
        'fill="#fff" font-family="sans-serif" font-weight="700">₹</text></svg>')

MANIFEST = json.dumps({
    "name": "My Finances", "short_name": "Finances", "start_url": "/", "display": "standalone",
    "background_color": "#0d1117", "theme_color": "#1f6feb",
    "icons": [{"src": "/icon.svg", "sizes": "any", "type": "image/svg+xml"}],
})


def page(body, title="My Finances"):
    return f"""<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="robots" content="noindex"><meta name="theme-color" content="#1f6feb">
<meta name="apple-mobile-web-app-capable" content="yes">
<meta name="apple-mobile-web-app-title" content="Finances">
<link rel="manifest" href="/manifest.webmanifest"><link rel="icon" href="/icon.svg">
<title>{e(title)}</title><style>{CSS}</style></head><body><main>{body}</main></body></html>"""


def login_page(msg=""):
    flash = f'<div class="flash err">{e(msg)}</div>' if msg else ""
    return page(f"""<h1>My Finances</h1>{flash}
<form class="card" method="post" action="/login">
<label for="pin">PIN</label>
<input id="pin" name="pin" type="password" inputmode="numeric" autocomplete="current-password" autofocus required>
<button>Unlock</button></form>""")


def home_page(sess):
    cfg = fin.config()
    accounts = fin.read(fin.ACCOUNTS, fin.ACC_FIELDS)
    txs = fin.read(fin.TX, fin.TX_FIELDS)
    closed = fin.closed_accounts(accounts, txs)          # settled loans: not listed or offered
    accounts = [a for a in accounts if a["name"] not in closed]
    form = sess.pop("form", None) or {}
    flash = sess.pop("flash", None)
    csrf = e(sess["csrf"])

    def val(k, default=""):
        return e(form.get(k, default))

    ttype = form.get("type", "expense")
    seg = "".join(
        f'<label><input type="radio" name="type" value="{t}" {"checked" if t == ttype else ""}>'
        f'<span>{t.title()}</span></label>' for t in fin.TYPES)
    default_acc = form.get("account") or cfg.get("default_account", "Cash")

    def acc_options(selected):
        return "".join(f'<option {"selected" if a["name"] == selected else ""}>{e(a["name"])}</option>'
                       for a in accounts)

    cats = "".join(f'<option value="{e(c)}">' for c in categories())
    others = [a["name"] for a in accounts if a["name"] != default_acc]
    to_default = form.get("to") or (others[0] if others else "")

    review_html = review_card(sess, accounts, csrf)
    flash_html = ""
    if flash:
        ok, msg = flash
        flash_html = f'<div class="flash {"ok" if ok else "err"}">{e(msg)}</div>'

    # balances
    bal = fin.balances(accounts, txs)
    bal_rows = "".join(
        f'<tr><td>{e(a["name"])} <span class="muted">{e(a["type"])}</span></td>'
        f'<td class="num">{e(fin.fmt(bal.get(a["name"], Decimal(0))))}</td></tr>' for a in accounts)
    net = fin.fmt(sum(bal.values(), Decimal(0)))

    # this month
    month = date.today().strftime("%Y-%m")
    inc = sum((fin.money(t["amount"]) for t in txs if t["date"].startswith(month) and t["type"] == "income"), Decimal(0))
    exp = sum((fin.money(t["amount"]) for t in txs if t["date"].startswith(month) and t["type"] == "expense"), Decimal(0))

    # recent
    recent = sorted(txs, key=lambda t: (t["date"], int(t["id"])))[-15:][::-1]
    rec_rows = ""
    for t in recent:
        amt = fin.fmt(fin.money(t["amount"]))
        if t["type"] == "expense":
            amt_html, where = f'<span class="exp">−{e(amt)}</span>', t["account"]
        elif t["type"] == "income":
            amt_html, where = f'<span class="inc">+{e(amt)}</span>', t["account"]
        else:
            amt_html, where = e(amt), f'{t["account"]} → {t["to_account"]}'
        desc = f' · {e(t["description"])}' if t["description"] else ""
        rec_rows += (
            f'<tr><td>{e(t["category"])}{desc}<div class="muted">#{e(t["id"])} · {e(t["date"])} · {e(where)}</div></td>'
            f'<td class="num">{amt_html}</td><td class="num"><form method="post" action="/delete" '
            f'onsubmit="return confirm(\'Delete #{e(t["id"])}?\')"><input type="hidden" name="csrf" value="{csrf}">'
            f'<input type="hidden" name="id" value="{e(t["id"])}"><button class="del" aria-label="Delete #{e(t["id"])}">×</button></form></td></tr>')
    if not rec_rows:
        rec_rows = '<tr><td class="muted">Nothing recorded yet.</td></tr>'

    return page(f"""<div class="top"><h1>My Finances</h1><a href="/logout">Lock</a></div>
{flash_html}
{review_html}
<form class="card" method="post" action="/add" autocomplete="off">
<input type="hidden" name="csrf" value="{csrf}">
<div class="seg">{seg}</div>
<div class="row"><div><label for="amount">Amount</label>
<input id="amount" name="amount" inputmode="decimal" placeholder="0" value="{val('amount')}" required></div>
<div><label for="date">Date</label>
<input id="date" name="date" type="date" value="{val('date', date.today().isoformat())}"></div></div>
<div id="catbox"><label for="category">Category</label>
<input id="category" name="category" list="cats" value="{val('category')}" placeholder="Food, Rent, Salary…">
<datalist id="cats">{cats}</datalist></div>
<label for="description">Note (optional)</label>
<input id="description" name="description" value="{val('description')}">
<div class="row"><div><label for="account" id="acclabel">Account</label>
<select id="account" name="account">{acc_options(default_acc)}</select></div>
<div id="tobox"><label for="to">To account</label>
<select id="to" name="to">{acc_options(to_default)}</select></div></div>
<button>Save</button></form>

<div class="card"><h2>{e(date.today().strftime("%B %Y"))}</h2><table>
<tr><td>Income</td><td class="num inc">{e(fin.fmt(inc))}</td></tr>
<tr><td>Expenses</td><td class="num exp">{e(fin.fmt(exp))}</td></tr>
<tr class="total"><td>Saved</td><td class="num">{e(fin.fmt(inc - exp))}</td></tr></table></div>

<div class="card"><h2>Accounts</h2><table>{bal_rows}
<tr class="total"><td>Net worth</td><td class="num">{e(net)}</td></tr></table></div>

<div class="card"><h2>Recent</h2><table>{rec_rows}</table></div>
<script>
function sync(){{const t=document.querySelector('input[name=type]:checked').value;
document.getElementById('tobox').style.display=t==='transfer'?'':'none';
document.getElementById('catbox').style.display=t==='transfer'?'none':'';
document.getElementById('acclabel').textContent=t==='transfer'?'From account':'Account';}}
document.querySelectorAll('input[name=type]').forEach(r=>r.addEventListener('change',sync));sync();
document.querySelectorAll('form.rv').forEach(f=>{{const s=f.querySelector('.rtype');
const go=()=>{{const tr=s.value==='transfer';f.querySelector('.tobox').style.display=tr?'':'none';
f.querySelector('.acclbl').textContent=tr?'From account':'Account';}};s.addEventListener('change',go);go();}});
</script>""")


# ---------- server ----------

class Handler(BaseHTTPRequestHandler):
    server_version = "fin"
    sys_version = ""
    timeout = 30            # drop connections that go quiet, so one can't stall the server
    last_https_hint = 0.0

    def handle(self):
        # A TLS handshake starts with byte 0x16: the browser tried https:// instead of http://.
        with contextlib.suppress(OSError):
            if self.connection.recv(1, socket.MSG_PEEK) == b"\x16":
                now = time.time()
                if now - Handler.last_https_hint > 60:
                    Handler.last_https_hint = now
                    port = self.server.server_address[1]
                    sys.stderr.write(
                        f"{time.strftime('%H:%M:%S')} {self.client_address[0]} tried https://, which "
                        f"this page doesn't use. On the phone, type the address with http:// "
                        f"(e.g. http://{(lan_addresses() or ['<this computer>'])[0]}:{port}); "
                        f"if the browser warns that it's not secure, choose to continue.\n")
                return
        super().handle()

    def log_message(self, fmt, *args):
        sys.stderr.write(f"{time.strftime('%H:%M:%S')} {self.client_address[0]} {fmt % args}\n")

    # -- plumbing --
    def allowed_client(self):
        ip = ipaddress.ip_address(self.client_address[0])
        if getattr(ip, "ipv4_mapped", None):
            ip = ip.ipv4_mapped
        return ip.is_private or ip.is_loopback

    def send(self, status, body, ctype="text/html; charset=utf-8", headers=()):
        data = body.encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Frame-Options", "DENY")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Referrer-Policy", "no-referrer")
        self.send_header("Content-Security-Policy",
                         "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; "
                         "img-src 'self'; manifest-src 'self'; form-action 'self'; frame-ancestors 'none'")
        for k, v in headers:
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(data)

    def redirect(self, to="/", headers=()):
        self.send_response(303)
        self.send_header("Location", to)
        self.send_header("Content-Length", "0")
        for k, v in headers:
            self.send_header(k, v)
        self.end_headers()

    def session(self):
        jar = cookies.SimpleCookie(self.headers.get("Cookie", ""))
        tok = jar["fin_session"].value if "fin_session" in jar else None
        s = sessions.get(tok)
        if s and s["expires"] > time.time():
            return s
        sessions.pop(tok, None)
        return None

    def form(self):
        n = int(self.headers.get("Content-Length") or 0)
        if n > MAX_BODY:
            return None
        raw = self.rfile.read(n).decode("utf-8", "replace")
        return {k: v[0].strip() for k, v in parse_qs(raw, keep_blank_values=True).items()}

    # -- routes --
    def do_GET(self):
        if not self.allowed_client():
            return self.send(403, "Only available on your home network.", "text/plain")
        path = self.path.split("?", 1)[0]
        if path == "/manifest.webmanifest":
            return self.send(200, MANIFEST, "application/manifest+json")
        if path == "/api/ping":
            return self.send(200, json.dumps({"app": "fin", "ok": True, "server_id": server_id()}),
                             "application/json")
        if path == "/api/state":
            auth = self.headers.get("Authorization", "")
            if not auth.startswith("Bearer ") or not device_ok(auth[7:].strip()):
                return self.send(401, json.dumps({"error": "not paired"}), "application/json")
            return self.send(200, json.dumps(fin_app.app_state(), ensure_ascii=False), "application/json")
        if path == "/icon.svg":
            return self.send(200, ICON, "image/svg+xml")
        if path == "/logout":
            jar = cookies.SimpleCookie(self.headers.get("Cookie", ""))
            if "fin_session" in jar:
                sessions.pop(jar["fin_session"].value, None)
            return self.redirect("/", [("Set-Cookie", "fin_session=; Max-Age=0; Path=/")])
        if path != "/":
            return self.send(404, "Not found", "text/plain")
        s = self.session()
        if not s:
            return self.send(200, login_page())
        return self.send(200, home_page(s))

    def do_POST(self):
        if not self.allowed_client():
            return self.send(403, "Only available on your home network.", "text/plain")
        path = self.path.split("?", 1)[0]
        if path.startswith("/api/"):
            return self.api(path)
        data = self.form()
        if data is None:
            return self.send(413, "Too large", "text/plain")

        if path == "/login":
            err = pin_attempt(data.get("pin", ""))
            if err:
                return self.send(429 if err.startswith("Too many") else 401, login_page(err))
            now = time.time()
            tok = secrets.token_urlsafe(32)
            sessions[tok] = {"csrf": secrets.token_urlsafe(16),
                             "expires": now + SESSION_DAYS * 86400}
            cookie = (f"fin_session={tok}; Path=/; HttpOnly; SameSite=Strict; "
                      f"Max-Age={SESSION_DAYS * 86400}")
            return self.redirect("/", [("Set-Cookie", cookie)])

        s = self.session()
        if not s:
            return self.redirect("/")
        if not hmac.compare_digest(data.get("csrf", ""), s["csrf"]):
            return self.send(403, "Form expired, go back and reload.", "text/plain")

        if path == "/add":
            t = data.get("type", "expense")
            if t not in fin.TYPES:
                t = "expense"
            ok, msg = run(fin.cmd_add, type=t, amount=data.get("amount", ""),
                          category=data.get("category") or None if t != "transfer" else None,
                          description=data.get("description") or None,
                          account=data.get("account") or None,
                          to=data.get("to") or None if t == "transfer" else None,
                          date=data.get("date") or None)
            s["flash"] = (ok, msg)
            if not ok:
                s["form"] = {k: v for k, v in data.items() if k != "csrf"}
            else:
                print(msg, flush=True)
            return self.redirect("/")

        if path == "/delete":
            tid = data.get("id", "")
            if not tid.isdigit():
                s["flash"] = (False, "Bad transaction id")
            else:
                s["flash"] = run(fin.cmd_delete, id=int(tid))
                if s["flash"][0]:
                    print(s["flash"][1], flush=True)
            return self.redirect("/")

        if path == "/review":
            s["flash"] = review(data)
            if not s["flash"][0]:
                s["review_form"] = data
            return self.redirect("/#review")

        return self.send(404, "Not found", "text/plain")

    # -- JSON API for the Kharcha Android app --
    def api(self, path):
        def reply(status, obj):
            return self.send(status, json.dumps(obj), "application/json")
        n = int(self.headers.get("Content-Length") or 0)
        if n > MAX_API_BODY:
            return reply(413, {"error": "too large"})
        try:
            data = json.loads(self.rfile.read(n) or b"{}")
            assert isinstance(data, dict)
        except (ValueError, AssertionError):
            return reply(400, {"error": "bad json"})

        if path == "/api/pair":
            err = pin_attempt(str(data.get("pin", "")))
            if err:
                return reply(401, {"error": err})
            tok = add_device(str(data.get("device", "phone")))
            print(f"Paired Kharcha app: {data.get('device', 'phone')}", flush=True)
            return reply(200, {"token": tok, "server_id": server_id()})

        auth = self.headers.get("Authorization", "")
        if not auth.startswith("Bearer ") or not device_ok(auth[7:].strip()):
            return reply(401, {"error": "not paired"})

        if path == "/api/sms":
            msgs = data.get("messages")
            if not isinstance(msgs, list):
                return reply(400, {"error": "messages missing"})
            msgs = [m for m in msgs if isinstance(m, dict)][:500]
            accepted, added = fin_sms.add_messages(msgs)
            if added:
                print(f"Kharcha: {added} new transaction(s) waiting for review", flush=True)
            return reply(200, {"accepted": accepted, "added": added,
                               "pending": len(fin_sms.pending())})

        if path == "/api/ops":
            ops = data.get("ops")
            if not isinstance(ops, list):
                return reply(400, {"error": "ops missing"})
            return reply(200, {"results": fin_app.apply_ops(ops)})

        return reply(404, {"error": "not found"})


def serve(a):
    if a.set_pin or not fin.config().get("web_pin"):
        if not sys.stdin.isatty():
            sys.exit("Set a PIN first by running this in a terminal: python3 fin.py serve --set-pin")
        ask_new_pin()
        if a.set_pin:
            return
    try:
        httpd = HTTPServer((a.host, a.port), Handler)
    except OSError as err:
        sys.exit(f"Can't start on port {a.port} ({err.strerror}). "
                 f"Is it already running? Or try another: python3 fin.py serve --port 8001")
    print(f"Phone page running (Ctrl+C to stop). Open on your phone, on the same Wi-Fi:")
    for ip in lan_addresses() or ["<this computer's IP>"]:
        print(f"   http://{ip}:{a.port}")
    print("Only devices on your home network can reach it; everyone else is refused.\n", flush=True)
    try:
        httpd.serve_forever()
    except KeyboardInterrupt:
        print("\nStopped.")
