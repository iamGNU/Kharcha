"""Turn bank SMS into draft ledger entries that wait in data/inbox.csv for review.

Nothing here saves to the ledger by itself: the phone page shows each draft, and
only when you tap Save does it go through fin.cmd_add like any other entry.
"""
import hashlib
import json
import re
from datetime import date, datetime

import fin

INBOX = fin.DATA / "inbox.csv"
INBOX_FIELDS = ["id", "msg_id", "received", "sender", "body", "status", "type", "amount",
                "account", "to_account", "category", "description", "date", "last4", "ref",
                "note", "txn_id", "fingerprint"]

# ---------- patterns ----------

AMOUNT = re.compile(r"(?:rs\.?|inr|₹)\s*:?\s*([0-9][0-9,]*(?:\.\d{1,2})?)", re.I)
# e.g. SBI: "debited by 450.0" with no currency sign
AMOUNT_BARE = re.compile(r"\b(?:debited|credited)\s+(?:by|with|for)\s+([0-9][0-9,]*(?:\.\d{1,2})?)\b", re.I)
DEBIT_WORDS = re.compile(
    r"\b(debited|spent|paid|sent|withdrawn|withdrawal|purchase[sd]?|txn of|transaction of|"
    r"used for|deducted|transferred)\b", re.I)
CREDIT_WORDS = re.compile(r"\b(credited|received|deposited|refund(?:ed)?|reversed|cashback)\b", re.I)
SKIP = re.compile(
    r"\b(otp|one[ -]time password|verification code|will be debited|to be debited|will be credited|"
    r"is due|due date|due on|minimum amount|min\.? amt|statement|bill (?:is )?generated|"
    r"declined|failed|unsuccessful|not processed|collect request|requested money|has requested|"
    r"mandate|autopay (?:set|registered)|pre-?approved|offer|congratulations|apply now|eligible)\b", re.I)
LAST4 = re.compile(
    r"(?:a/?c|acct|account|card|ac)\s*(?:no\.?|number)?\s*(?:ending\s*(?:with|in)?)?\s*[:\-]?\s*"
    r"[x*#.\s]*(\d{3,6})\b", re.I)
LAST4_LOOSE = re.compile(r"[x*]{2,}(\d{3,6})\b", re.I)
REF = re.compile(r"(?:upi\s*ref(?:\.|erence)?|ref(?:erence)?|utr|rrn|txn\s*id|imps\s*ref)"
                 r"\s*(?:no\.?|number|#)?\s*[:\-]?\s*([0-9a-z]{6,})|\bupi[:/]\s*(\d{9,})", re.I)
ATM = re.compile(r"\batm\b|cash withdrawal", re.I)
CARD_HINT = re.compile(r"\bcredit card\b|\bcard\b", re.I)
CC_PAYMENT = re.compile(r"credit card", re.I)
STOP = (r"(?=\s+on\b|\s+ref(?:no)?\b|\s+upi\b|\s+avl\b|\s+avbl\b|\s+bal\b|\s+via\b|\s+using\b|\s+at\b|\s+from\b|"
        r"\s+for\b|\s+if\b|\s+not\b|\s+info\b|\s+dt\b|\s+date\b|\s+credited\b|\s+debited\b|"
        r"[,;(]|\.(?!\d)|$)")
COUNTER_DEBIT = [
    re.compile(r";\s*([A-Za-z0-9][A-Za-z0-9 &\-]{1,40}?)\s+credited\b", re.I),
    re.compile(r"\bat\s+(.{2,40}?)" + STOP, re.I),
    re.compile(r"\bto\s+(?:vpa\s+|a/c\s+\S+\s+)?(.{2,40}?)" + STOP, re.I),
    re.compile(r"\btrf to\s+(.{2,40}?)" + STOP, re.I),
    re.compile(r"\binfo[:\s]+(.{2,40}?)" + STOP, re.I),
]
COUNTER_CREDIT = [
    re.compile(r"\bfor\s+(?:neft|imps|rtgs)\s*(?:cr)?[-/ ]+(.{2,40}?)" + STOP, re.I),
    re.compile(r"\b(?:by|from)\s+(?:vpa\s+)?(?!a/?c\b|ac\b|acct\b|account\b|upi\b|neft\b|imps\b|rtgs\b)(.{2,40}?)" + STOP, re.I),
    re.compile(r"\binfo[:\s]+(.{2,40}?)" + STOP, re.I),
]
DATES = [
    (re.compile(r"\b(\d{1,2})[-/](\d{1,2})[-/](\d{4})\b"), "dmy4"),
    (re.compile(r"\b(\d{4})[-/](\d{1,2})[-/](\d{1,2})\b"), "ymd"),
    (re.compile(r"\b(\d{1,2})[-/](\d{1,2})[-/](\d{2})\b"), "dmy2"),
    (re.compile(r"\b(\d{1,2})[- ]?([a-z]{3})[a-z]*[- ,]?(\d{2,4})\b", re.I), "dmony"),
]
MONTHS = {m: i for i, m in enumerate(
    ["jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec"], 1)}

BANKS = {"HDFCBK": "HDFC", "HDFCBN": "HDFC", "SBIINB": "SBI", "SBIUPI": "SBI", "SBICRD": "SBI Card",
         "ICICIB": "ICICI", "ICICIT": "ICICI", "AXISBK": "Axis", "KOTAKB": "Kotak", "KOTAK": "Kotak",
         "PNBSMS": "PNB", "BOIIND": "Bank of India", "CANBNK": "Canara", "UNIONB": "Union Bank",
         "IDFCFB": "IDFC First", "YESBNK": "Yes Bank", "INDUSB": "IndusInd", "FEDBNK": "Federal",
         "AUBANK": "AU Bank", "PAYTMB": "Paytm", "AMEXIN": "Amex", "ONECRD": "OneCard"}

# Category hints. Only used when that category already exists in your ledger.
KEYWORDS = {
    "Food": ["swiggy", "zomato", "dominos", "domino", "mcdonald", "kfc", "pizza", "cafe", "restaurant",
             "starbucks", "burger", "eatsure", "blinkit", "zepto", "instamart", "bigbasket"],
    "Travel": ["uber", "ola", "rapido", "irctc", "redbus", "makemytrip", "goibibo", "metro", "fastag",
               "petrol", "fuel", "indianoil", "iocl", "hpcl", "bpcl", "indigo", "air india", "yatra"],
    "Clothing": ["myntra", "ajio", "zara", "h&m", "uniqlo", "max fashion", "westside"],
    "Salary": ["salary", "sal cr", "payroll"],
    "Cashback": ["cashback"],
}


# ---------- parsing ----------

def bank_from_sender(sender):
    code = re.sub(r"^[A-Z]{2}-", "", (sender or "").upper()).split("-")[0]
    for k, v in BANKS.items():
        if k in code:
            return v
    return ""


def find_amount(body):
    for m in AMOUNT.finditer(body):
        before = body[max(0, m.start() - 18):m.start()].lower()
        if any(w in before for w in ("bal", "limit", "avl", "avbl", "available")):
            continue
        return fin.money(m.group(1))
    return None


def find_date(body, received):
    for rx, kind in DATES:
        m = rx.search(body)
        if not m:
            continue
        try:
            a, b, c = m.groups()
            if kind == "dmy4":
                d = date(int(c), int(b), int(a))
            elif kind == "ymd":
                d = date(int(a), int(b), int(c))
            elif kind == "dmy2":
                d = date(2000 + int(c), int(b), int(a))
            else:
                mon = MONTHS.get(b[:3].lower())
                if not mon:
                    continue
                y = int(c) if len(c) == 4 else 2000 + int(c)
                d = date(y, mon, int(a))
        except ValueError:
            continue
        # Trust it only if it's close to when the SMS arrived.
        if abs((d - received.date()).days) <= 10:
            return d
    return received.date()


def clean_counterparty(s):
    s = re.sub(r"\s+", " ", s).strip(" .:-*")
    s = re.sub(r"^(vpa|upi|mr\.?|ms\.?|m/s\.?)\s+", "", s, flags=re.I)
    if "/" in s:                       # UPI/434577778888/RAVI KUMAR
        s = s.rstrip("/").split("/")[-1]
    if "@" in s:                       # UPI id: keep the readable part
        s = s.split("@")[0]
    s = re.sub(r"[._]+", " ", s).strip()
    if re.fullmatch(r"[\dXx*]+", s) or len(s) < 2:
        return ""
    return s.title() if s.isupper() or s.islower() else s


def counterparty(body, kind):
    pats = COUNTER_CREDIT if kind == "income" else COUNTER_DEBIT
    for rx in pats:
        for m in rx.finditer(body):
            c = clean_counterparty(m.group(1))
            if c and not re.search(r"\b(your|a/?c|account|card|bank|rs|inr)\b", c, re.I):
                return c
    return ""


def parse(sender, body, received):
    """Return a draft dict, or None when the SMS isn't a completed transaction."""
    text = re.sub(r"\s+", " ", body or "").strip()
    if not text or SKIP.search(text):
        return None
    amount = find_amount(text)
    if amount is None and AMOUNT_BARE.search(text):
        amount = fin.money(AMOUNT_BARE.search(text).group(1))
    if not amount or amount <= 0:
        return None
    deb, cred = DEBIT_WORDS.search(text), CREDIT_WORDS.search(text)
    if not deb and not cred:
        return None
    kind = "expense" if deb and (not cred or deb.start() < cred.start()) else "income"

    m = LAST4.search(text) or LAST4_LOOSE.search(text)
    last4 = m.group(1)[-4:] if m else ""
    rm = REF.search(text)
    ref = (rm.group(1) or rm.group(2)) if rm else ""
    bank = bank_from_sender(sender)
    on_card = bool(CARD_HINT.search(text)) and "debit card" not in text.lower()
    cc_payment = bool(CC_PAYMENT.search(text)) and re.search(r"\bpayment\b", text, re.I)

    draft = {"type": kind, "amount": str(amount), "last4": last4, "ref": ref,
             "date": find_date(text, received).isoformat(), "to_account": "", "note": ""}
    if kind == "expense" and ATM.search(text):
        draft["type"] = "transfer"
        draft["description"] = "ATM withdrawal"
        draft["atm"] = True
    elif cc_payment:
        draft["type"] = "transfer"
        draft["description"] = "Credit card bill payment"
    else:
        cp = counterparty(text, kind)
        draft["description"] = cp or (f"{bank} {kind}" if bank else "")
    draft["card"] = on_card
    draft["bank"] = bank
    return draft


# ---------- guessing account and category ----------

def guess_accounts(draft, accounts, cfg):
    by_type = lambda t: [a["name"] for a in accounts if a["type"] == t]
    mapped = cfg.get("sms_accounts", {}).get(draft["last4"]) if draft["last4"] else None
    cards, banks = by_type("card"), by_type("bank")
    notes = []
    if draft.get("atm"):
        cash = by_type("cash")
        frm = mapped if mapped in banks else (banks[0] if len(banks) == 1 else "")
        return frm, (cash[0] if len(cash) == 1 else ""), notes
    if draft["type"] == "transfer":
        card = mapped if mapped in cards else (cards[0] if len(cards) == 1 else "")
        frm = mapped if mapped in banks else (banks[0] if len(banks) == 1 else "")
        return frm, card, notes
    if mapped:
        return mapped, "", notes
    pool = cards if draft["card"] else banks
    if len(pool) == 1:
        if draft["last4"]:
            notes.append(f"guessed from ••{draft['last4']}")
        return pool[0], "", notes
    return "", "", ["pick the account"]


def guess_category(draft, existing, cfg):
    if draft["type"] == "transfer":
        return "Transfer"
    learned = cfg.get("sms_merchants", {})
    key = draft["description"].lower()
    if key and key in learned:
        return learned[key]
    lower = {c.lower(): c for c in existing}
    hay = (draft["description"] + " " + draft.get("_body", "")).lower()
    for cat, words in KEYWORDS.items():
        if cat.lower() in lower and any(w in hay for w in words):
            return lower[cat.lower()]
    return ""


# ---------- inbox ----------

def read_inbox():
    return fin.read(INBOX, INBOX_FIELDS)


def fingerprint(sender, body):
    norm = re.sub(r"\s+", " ", (body or "")).strip().lower()
    return hashlib.sha256(f"{(sender or '').upper()}|{norm}".encode()).hexdigest()[:20]


def add_messages(messages):
    """messages: [{id, sender, body, received (epoch ms)}]. Returns ids accepted (stored or ignored)."""
    inbox = read_inbox()
    seen_ids = {r["msg_id"] for r in inbox}
    seen_fp = {r["fingerprint"] for r in inbox}
    accounts = fin.read(fin.ACCOUNTS, fin.ACC_FIELDS)
    txs = fin.read(fin.TX, fin.TX_FIELDS)
    existing = {t["category"] for t in txs} | {b["category"] for b in fin.read(fin.BUDGETS, fin.BUD_FIELDS)}
    cfg = fin.config()
    next_id = max((int(r["id"]) for r in inbox), default=0) + 1
    accepted, added = [], 0
    for msg in messages:
        mid = str(msg.get("id", ""))[:64]
        sender = str(msg.get("sender", ""))[:40]
        body = str(msg.get("body", ""))[:2000]
        try:
            received = datetime.fromtimestamp(int(msg.get("received", 0)) / 1000)
        except (ValueError, OverflowError, OSError):
            received = datetime.now()
        accepted.append(mid)
        fp = fingerprint(sender, body)
        if mid in seen_ids or fp in seen_fp:
            continue
        seen_ids.add(mid)
        seen_fp.add(fp)
        draft = parse(sender, body, received)
        if not draft:
            continue                      # not a transaction: nothing stored
        draft["_body"] = body
        acc, to_acc, notes = guess_accounts(draft, accounts, cfg)
        row = {"id": next_id, "msg_id": mid, "received": received.strftime("%Y-%m-%d %H:%M"),
               "sender": sender, "body": body, "status": "pending", "type": draft["type"],
               "amount": draft["amount"], "account": acc, "to_account": to_acc,
               "category": guess_category(draft, existing, cfg), "description": draft["description"],
               "date": draft["date"], "last4": draft["last4"], "ref": draft["ref"],
               "note": "; ".join(notes), "txn_id": "", "fingerprint": fp}
        row["note"] = "; ".join(filter(None, [row["note"], duplicate_hint(row, inbox, txs)]))
        inbox.append(row)
        next_id += 1
        added += 1
    if added:
        fin.write(INBOX, INBOX_FIELDS, inbox)
    return accepted, added


def duplicate_hint(row, inbox, txs):
    """Flag likely double counting, e.g. a card bill payment seen from both bank and card."""
    try:
        d0 = date.fromisoformat(row["date"])
    except ValueError:
        return ""
    amt = fin.money(row["amount"])
    def near(ds):
        try:
            return abs((date.fromisoformat(ds) - d0).days) <= 3
        except ValueError:
            return False
    if row["ref"]:
        for r in inbox:
            if r["ref"] == row["ref"] and r["status"] != "skipped":
                return f"same reference as inbox item {r['id']}"
    for r in inbox:
        if r["status"] != "skipped" and fin.money(r["amount"]) == amt and near(r["date"]) \
                and (r["type"] == row["type"] or "transfer" in (r["type"], row["type"])):
            return f"maybe duplicate of inbox item {r['id']}"
    for t in txs:
        if fin.money(t["amount"]) == amt and near(t["date"]):
            return f"maybe already recorded as #{t['id']}"
    return ""


def pending():
    return [r for r in read_inbox() if r["status"] == "pending"]


def resolve(item_id, status, txn_id=""):
    inbox = read_inbox()
    for r in inbox:
        if r["id"] == str(item_id):
            r["status"], r["txn_id"] = status, str(txn_id)
    fin.write(INBOX, INBOX_FIELDS, inbox)


def learn(last4=None, account=None, merchant=None, category=None):
    """Remember card/account digits and merchant categories in config.json."""
    cfg = fin.config()
    changed = False
    if last4 and account:
        cfg.setdefault("sms_accounts", {})
        if cfg["sms_accounts"].get(last4) != account:
            cfg["sms_accounts"][last4], changed = account, True
    if merchant and category and category != "Transfer":
        cfg.setdefault("sms_merchants", {})
        if cfg["sms_merchants"].get(merchant.lower()) != category:
            cfg["sms_merchants"][merchant.lower()], changed = category, True
    if changed:
        fin.CONFIG.write_text(json.dumps(cfg, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")


def cmd_inbox(a):
    rows = pending()
    fin.table([[r["id"], r["date"], r["type"], fin.fmt(fin.money(r["amount"])), r["account"],
                r["category"], r["description"], r["note"]] for r in rows],
              ["#", "Date", "Type", "Amount", "Account", "Category", "Description", "Note"], right={0, 3})
    if rows:
        print(f"\n{len(rows)} waiting. Review them on the phone page (python3 fin.py serve).")
