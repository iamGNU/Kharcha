"""Wealth: investments, FDs, recurring payments (SIPs, premiums, EMIs), insurance and goals.

Every investment is an ordinary account, so money moving into it is a normal transfer.
This module adds small side files keyed by account name, and all the maths:

  data/values.csv     date, account, value         latest market value you entered (MF, stocks, PPF…)
  data/fds.csv        one row per FD/RD account    principal, rate, start, maturity, compounding
  data/recurring.csv  SIPs, premiums, EMIs, bills  amount, from, to/category, how often, last paid
  data/policies.csv   insurance policies           type, insurer, cover, premium, renewal date
  data/goals.csv      goals                        target, date, inflation, return, linked accounts

Nothing here records a payment on its own: a due SIP is only recorded when you mark it paid.
"""
import calendar
import sys
from datetime import date, timedelta
from decimal import Decimal, ROUND_HALF_UP

import fin
from fin import fmt, match_name, money, parse_date, read, resolve_account, table, write

VALUES = fin.DATA / "values.csv"
VAL_FIELDS = ["date", "account", "value"]
FDS = fin.DATA / "fds.csv"
FD_FIELDS = ["account", "principal", "rate", "start", "maturity", "compounding", "payout", "status"]
RECUR = fin.DATA / "recurring.csv"
REC_FIELDS = ["id", "name", "kind", "type", "amount", "account", "to", "category", "every", "day",
              "start", "end", "last_paid", "policy"]
POLICIES = fin.DATA / "policies.csv"
POL_FIELDS = ["id", "name", "type", "insurer", "number", "cover", "premium", "every", "renews",
              "members", "notes"]
GOALS = fin.DATA / "goals.csv"
GOAL_FIELDS = ["id", "name", "kind", "target", "date", "inflation", "return", "accounts", "params", "notes"]

# account type -> asset class
CLASS = {
    "cash": "cash", "bank": "cash", "wallet": "cash", "savings": "cash", "pot": "cash",
    "fd": "debt", "rd": "debt", "ppf": "debt", "epf": "debt", "bonds": "debt",
    "mf": "equity", "stocks": "equity", "investment": "equity", "nps": "equity",
    "gold": "gold", "receivable": "owed", "card": "owe", "loan": "owe",
}
CLASS_LABEL = {"cash": "Cash & bank", "equity": "Equity", "debt": "Debt", "gold": "Gold",
               "owed": "Owed to you", "owe": "You owe"}
INVEST = ("equity", "debt", "gold")
EVERY = {"monthly": 1, "quarterly": 3, "half-yearly": 6, "yearly": 12}
COMPOUND = {"monthly": 12, "quarterly": 4, "half-yearly": 2, "yearly": 1}
POLICY_TYPES = ("health", "term", "life", "vehicle", "home", "travel", "other")
GOAL_KINDS = ("goal", "emergency", "corpus")


def q(v, places="0.01"):
    return Decimal(v).quantize(Decimal(places), rounding=ROUND_HALF_UP)


def today():
    return date.today()


def amount_of(v, what="Amount"):
    if v in (None, ""):
        sys.exit(f"{what} is missing.")
    return money(v)


def pct(s, default):
    """'7.1' -> Decimal('0.071')."""
    s = (s or "").strip().rstrip("%")
    return (money(s) if s else Decimal(default)) / 100


def parse_params(s):
    out = {}
    for part in (s or "").split(";"):
        if "=" in part:
            k, v = part.split("=", 1)
            out[k.strip()] = v.strip()
    return out


def join_params(d):
    return ";".join(f"{k}={v}" for k, v in d.items() if v not in (None, ""))


def next_id(rows):
    return str(max((int(r["id"]) for r in rows if str(r["id"]).isdigit()), default=0) + 1)


def month_end(s):
    """'2027-09' -> 2027-09-30; full dates pass through."""
    s = (s or "").strip()
    if len(s) == 7:
        y, m = int(s[:4]), int(s[5:])
        return date(y, m, calendar.monthrange(y, m)[1]).isoformat()
    return parse_date(s)


def class_of(acc):
    return CLASS.get((acc.get("type") or "").lower(), "cash")


# ============================================================ values

def deltas(t):
    amt = money(t["amount"])
    if t["type"] == "expense":
        return [(t["account"], -amt)]
    if t["type"] == "income":
        return [(t["account"], amt)]
    if t["type"] == "transfer":
        return [(t["account"], -amt), (t["to_account"], amt)]
    return []


def book(accounts, txs, on):
    """Balance of each account at the end of day `on` (ISO string): opening balance + entries."""
    bal = {a["name"]: (money(a["opening_balance"] or 0) if (a["opening_date"] or "") <= on else Decimal(0))
           for a in accounts}
    for t in txs:
        if t["date"] <= on:
            for acc, d in deltas(t):
                bal[acc] = bal.get(acc, Decimal(0)) + d
    return bal


def fd_value(fd, on):
    """What an FD is worth on date `on`, interest included (stops growing at maturity)."""
    p = money(fd["principal"] or 0)
    if fd.get("payout") == "payout":
        return p
    start = date.fromisoformat(fd["start"])
    end = date.fromisoformat(fd["maturity"]) if fd.get("maturity") else on
    d = min(on, end)
    if d <= start:
        return p
    r = pct(fd["rate"], "0")
    years = Decimal((d - start).days) / Decimal(365)
    comp = fd.get("compounding") or "quarterly"
    if comp == "simple":
        v = p * (1 + r * years)
    else:
        n = COMPOUND.get(comp, 4)
        v = p * (1 + r / n) ** (n * years)
    return q(v)


def values(accounts, txs, on=None, vals=None, fds=None):
    """Current worth of each account on `on`: FDs with interest, investments from your last
    entered value plus money moved in since, everything else its balance."""
    on = on or today().isoformat()
    vals = read(VALUES, VAL_FIELDS) if vals is None else vals
    fds = {f["account"]: f for f in read(FDS, FD_FIELDS)} if fds is None else fds
    bal = book(accounts, txs, on)
    out = dict(bal)
    for a in accounts:
        name = a["name"]
        fd = fds.get(name)
        if fd and fd.get("status") != "closed":
            if fd["start"] <= on:
                out[name] = bal[name] + fd_value(fd, date.fromisoformat(on)) - money(fd["principal"] or 0)
            continue
        snaps = [v for v in vals if v["account"] == name and v["date"] <= on]
        if snaps:
            last = max(snaps, key=lambda v: v["date"])
            later = sum((d for t in txs if last["date"] < t["date"] <= on
                         for acc, d in deltas(t) if acc == name), Decimal(0))
            out[name] = money(last["value"]) + later
    return out


def avg_monthly_expense(txs, on=None):
    """Average spend per month over the last 90 days (or since the ledger started)."""
    on = on or today()
    exp = [t for t in txs if t["type"] == "expense"]
    if not txs or not exp:
        return Decimal(0)
    first = min(date.fromisoformat(t["date"]) for t in txs)
    since = max(first, on - timedelta(days=89))
    days = (on - since).days + 1
    total = sum((money(t["amount"]) for t in exp if since <= date.fromisoformat(t["date"]) <= on), Decimal(0))
    return q(total / days * Decimal("30.44"), "1")


# ============================================================ recurring

def add_months(d, m, day):
    y, mo = divmod(d.month - 1 + m, 12)
    y, mo = d.year + y, mo + 1
    return date(y, mo, min(day, calendar.monthrange(y, mo)[1]))


def schedule_after(r, after):
    """First instalment date strictly after `after` (None = the first ever), or None when ended."""
    every = EVERY.get(r["every"], 1)
    day = int(r["day"] or 1)
    start = date.fromisoformat(r["start"])
    end = date.fromisoformat(r["end"]) if r.get("end") else None
    base = date(start.year, start.month, 1)
    for k in range(0, 2400):
        d = add_months(base, k * every, day)
        if d < start or (after and d <= after):
            continue
        return None if end and d > end else d
    return None


def matches(r, t):
    """Is transaction t this recurring payment (same accounts and amount)?"""
    if money(t["amount"]) != money(r["amount"]):
        return False
    if r["type"] == "transfer":
        return t["type"] == "transfer" and t["account"] == r["account"] and t["to_account"] == r["to"]
    return t["type"] == r["type"] and t["account"] == r["account"]


def next_due(r, txs, on=None):
    """Next unpaid instalment. An instalment counts as paid when you marked it paid, or when an
    entry with the same accounts and amount exists within 5 days of it (e.g. from a bank SMS)."""
    on = on or today()
    last = date.fromisoformat(r["last_paid"]) if r.get("last_paid") else None
    used = set()
    for _ in range(600):
        d = schedule_after(r, last)
        if d is None or d > on + timedelta(days=400):
            return d
        hit = next((t for t in txs if t["id"] not in used and matches(r, t)
                    and abs((date.fromisoformat(t["date"]) - d).days) <= 5), None)
        if not hit:
            return d
        used.add(hit["id"])
        last = d
    return None


def monthly_amount(r):
    return money(r["amount"]) / EVERY.get(r["every"], 1)


def active(r, on=None):
    on = on or today()
    return not r.get("end") or date.fromisoformat(r["end"]) >= on


def save_recurring(a):
    """Add (or with a.id, change) a recurring payment."""
    rows = read(RECUR, REC_FIELDS)
    accounts = read(fin.ACCOUNTS, fin.ACC_FIELDS)
    old = next((r for r in rows if r["id"] == str(getattr(a, "id", "") or "")), None)
    name = (getattr(a, "name", "") or "").strip()
    if not name:
        sys.exit("Give it a name, e.g. 'Nifty SIP'.")
    amt = amount_of(getattr(a, "amount", None))
    if amt <= 0:
        sys.exit("Amount must be more than zero.")
    every = getattr(a, "every", None) or "monthly"
    if every not in EVERY:
        sys.exit(f"How often must be one of: {', '.join(EVERY)}")
    acc = resolve_account(getattr(a, "account", None) or fin.config().get("default_account", "Cash"), accounts)
    to = getattr(a, "to", None) or ""
    typ = getattr(a, "type", None) or ("transfer" if to else "expense")
    category = (getattr(a, "category", None) or "").strip()
    if typ == "transfer":
        if not to:
            sys.exit("A SIP or transfer needs the account it goes to.")
        to = resolve_account(to, accounts)
        category = ""
    elif not category:
        sys.exit("Pick a category, e.g. Insurance, Rent, Salary.")
    else:
        to = ""
        existing = {t["category"] for t in read(fin.TX, fin.TX_FIELDS)}
        category = match_name(category, existing, "category") or category.title()
    start = parse_date(getattr(a, "start", None) or (old["start"] if old else None))
    day = int(getattr(a, "day", None) or date.fromisoformat(start).day)
    if not 1 <= day <= 31:
        sys.exit("Day must be 1–31.")
    end = month_end(getattr(a, "end", None)) if getattr(a, "end", None) else ""
    row = {"id": old["id"] if old else next_id(rows), "name": name,
           "kind": getattr(a, "kind", None) or (old["kind"] if old else ("sip" if typ == "transfer" else "bill")),
           "type": typ, "amount": str(amt), "account": acc, "to": to, "category": category,
           "every": every, "day": str(day), "start": start, "end": end,
           "last_paid": old["last_paid"] if old else "", "policy": old["policy"] if old else (getattr(a, "policy", "") or "")}
    if not old:
        # Instalments before today are history: only the ones from today on show up as due.
        d, last = None, None
        while True:
            d = schedule_after(row, last)
            if d is None or d >= today():
                break
            last = d
        row["last_paid"] = last.isoformat() if last else ""
        rows.append(row)
    else:
        rows[rows.index(old)] = row
    write(RECUR, REC_FIELDS, rows)
    nxt = next_due(row, read(fin.TX, fin.TX_FIELDS))
    print(f"{'Saved' if old else 'Added'} #{row['id']} {name}: {fmt(amt)} {every}"
          + (f", next on {nxt.isoformat()}" if nxt else ""))
    return row


def recurring_paid(a):
    """Record the next instalment (as an entry) and move the schedule on."""
    rows = read(RECUR, REC_FIELDS)
    r = next((x for x in rows if x["id"] == str(a.id)), None)
    if not r:
        sys.exit(f"No recurring payment #{a.id}")
    txs = read(fin.TX, fin.TX_FIELDS)
    due = next_due(r, txs)
    if not due:
        sys.exit(f"{r['name']} has no more instalments.")
    skip = getattr(a, "skip", False)
    if not skip:
        when = getattr(a, "date", None) or min(due, today()).isoformat()
        amount = getattr(a, "amount", None) or r["amount"]
        fin.cmd_add(fin_ns(type=r["type"], amount=amount, category=r["category"] or None,
                           description=r["name"], account=r["account"],
                           to=r["to"] or None, date=when))
    r["last_paid"] = due.isoformat()
    if r.get("policy"):
        pols = read(POLICIES, POL_FIELDS)
        for p in pols:
            if p["id"] == r["policy"] and p.get("renews"):
                rd = date.fromisoformat(p["renews"])
                p["renews"] = add_months(rd, EVERY.get(p["every"] or "yearly", 12), rd.day).isoformat()
        write(POLICIES, POL_FIELDS, pols)
    write(RECUR, REC_FIELDS, rows)
    print(f"{'Skipped' if skip else 'Paid'} {r['name']} for {due.isoformat()}")


def remove_row(path, fields, rid, what):
    rows = read(path, fields)
    keep = [r for r in rows if r["id"] != str(rid)]
    if len(keep) == len(rows):
        sys.exit(f"No {what} #{rid}")
    gone = next(r for r in rows if r["id"] == str(rid))
    write(path, fields, keep)
    print(f"Removed {what} #{rid} {gone['name']}")
    return gone


def fin_ns(**kw):
    import argparse
    return argparse.Namespace(**kw)


# ============================================================ FDs

def save_fd(a):
    """Open an FD/RD: creates the account, its details, and (with --from) the transfer into it."""
    accounts = read(fin.ACCOUNTS, fin.ACC_FIELDS)
    fds = read(FDS, FD_FIELDS)
    name = (a.name or "").strip()
    if not name:
        sys.exit("Give the FD a name, e.g. 'SBI FD 2027'.")
    principal = amount_of(a.principal, "Principal")
    if principal <= 0:
        sys.exit("Principal must be more than zero.")
    rate = amount_of(a.rate, "Interest rate")
    start = parse_date(a.start)
    maturity = month_end(a.maturity) if a.maturity else ""
    if maturity and maturity <= start:
        sys.exit("Maturity must be after the start date.")
    comp = getattr(a, "compounding", None) or "quarterly"
    if comp not in COMPOUND and comp != "simple":
        sys.exit("Compounding must be monthly, quarterly, half-yearly, yearly or simple.")
    existing = match_name(name, [x["name"] for x in accounts], "account")
    old = next((f for f in fds if f["account"] == existing), None) if existing else None
    if existing and not old and not getattr(a, "attach", False):
        sys.exit(f"Account {existing!r} already exists. Use another name.")
    src = getattr(a, "source", None)
    if not existing:
        opening = "0" if src else str(principal)
        accounts.append({"name": name, "type": getattr(a, "kind", None) or "fd",
                         "opening_balance": opening, "opening_date": start})
        write(fin.ACCOUNTS, fin.ACC_FIELDS, accounts)
    name = existing or name
    row = {"account": name, "principal": str(principal), "rate": str(rate), "start": start,
           "maturity": maturity, "compounding": comp,
           "payout": getattr(a, "payout", None) or "cumulative", "status": "open"}
    if old:
        fds[fds.index(old)] = row
    else:
        fds.append(row)
    write(FDS, FD_FIELDS, fds)
    if src and not existing:
        fin.cmd_add(fin_ns(type="transfer", amount=str(principal), category=None,
                           description=f"Opened {name}", account=src, to=name, date=start))
    mat = fd_value(row, date.fromisoformat(maturity)) if maturity else None
    print(f"{'Saved' if old else 'Opened'} {name}: {fmt(principal)} at {rate}%"
          + (f", matures {maturity} at {fmt(mat)}" if mat else ""))


def close_fd(a):
    """FD matured or broken: interest goes in as income, then everything moves to `to`."""
    accounts = read(fin.ACCOUNTS, fin.ACC_FIELDS)
    name = resolve_account(a.name, accounts)
    fds = read(FDS, FD_FIELDS)
    fd = next((f for f in fds if f["account"] == name and f["status"] != "closed"), None)
    if not fd:
        sys.exit(f"{name} isn't an open FD.")
    to = resolve_account(a.to, accounts)
    on = parse_date(getattr(a, "date", None))
    txs = read(fin.TX, fin.TX_FIELDS)
    have = book(accounts, txs, on)[name]
    worth = money(a.amount) if getattr(a, "amount", None) else values(accounts, txs, on)[name]
    interest = q(worth - have)
    if interest > 0:
        fin.cmd_add(fin_ns(type="income", amount=str(interest), category="Interest",
                           description=f"{name} interest", account=name, to=None, date=on))
    fin.cmd_add(fin_ns(type="transfer", amount=str(worth), category=None,
                       description=f"{name} closed", account=name, to=to, date=on))
    fd["status"] = "closed"
    write(FDS, FD_FIELDS, fds)
    print(f"Closed {name}: {fmt(worth)} to {to} (interest {fmt(max(interest, Decimal(0)))})")


# ============================================================ values you enter

def save_value(a):
    accounts = read(fin.ACCOUNTS, fin.ACC_FIELDS)
    name = resolve_account(a.account, accounts)
    v = amount_of(a.value, "Value")
    on = parse_date(getattr(a, "date", None))
    rows = [r for r in read(VALUES, VAL_FIELDS) if not (r["account"] == name and r["date"] == on)]
    rows.append({"date": on, "account": name, "value": str(v)})
    rows.sort(key=lambda r: (r["date"], r["account"]))
    write(VALUES, VAL_FIELDS, rows)
    print(f"{name} is worth {fmt(v)} on {on}")


def set_account_type(a):
    accounts = read(fin.ACCOUNTS, fin.ACC_FIELDS)
    name = resolve_account(a.name, accounts)
    t = (a.type or "").lower()
    if t not in CLASS:
        sys.exit(f"Type must be one of: {', '.join(CLASS)}")
    for acc in accounts:
        if acc["name"] == name:
            acc["type"] = t
    write(fin.ACCOUNTS, fin.ACC_FIELDS, accounts)
    print(f"{name} is now a {t} account ({CLASS_LABEL[CLASS[t]]})")


# ============================================================ insurance

def save_policy(a):
    rows = read(POLICIES, POL_FIELDS)
    old = next((r for r in rows if r["id"] == str(getattr(a, "id", "") or "")), None)
    name = (a.name or "").strip()
    if not name:
        sys.exit("Give the policy a name, e.g. 'Family health cover'.")
    typ = (getattr(a, "type", None) or "health").lower()
    if typ not in POLICY_TYPES:
        sys.exit(f"Type must be one of: {', '.join(POLICY_TYPES)}")
    cover = money(a.cover) if getattr(a, "cover", None) else Decimal(0)
    premium = money(a.premium) if getattr(a, "premium", None) else Decimal(0)
    every = getattr(a, "every", None) or "yearly"
    if every not in EVERY:
        sys.exit(f"Premium frequency must be one of: {', '.join(EVERY)}")
    renews = parse_date(a.renews) if getattr(a, "renews", None) else ""
    row = {"id": old["id"] if old else next_id(rows), "name": name, "type": typ,
           "insurer": getattr(a, "insurer", None) or "", "number": getattr(a, "number", None) or "",
           "cover": str(cover), "premium": str(premium), "every": every, "renews": renews,
           "members": getattr(a, "members", None) or "", "notes": getattr(a, "notes", None) or ""}
    if old:
        rows[rows.index(old)] = row
    else:
        rows.append(row)
    write(POLICIES, POL_FIELDS, rows)
    print(f"{'Saved' if old else 'Added'} policy #{row['id']} {name}: cover {fmt(cover)}"
          + (f", premium {fmt(premium)} {every}" if premium else "")
          + (f", renews {renews}" if renews else ""))
    # Premiums show up in "Coming up" through a linked recurring payment.
    pay_from = getattr(a, "account", None)
    if premium > 0 and renews and pay_from:
        recs = read(RECUR, REC_FIELDS)
        linked = next((r for r in recs if r.get("policy") == row["id"]), None)
        save_recurring(fin_ns(id=linked["id"] if linked else None, name=f"{name} premium",
                              amount=str(premium), every=every, account=pay_from, to=None,
                              type="expense", category="Insurance", kind="premium",
                              start=renews, day=None, end=None, policy=row["id"]))


# ============================================================ goals

def save_goal(a):
    rows = read(GOALS, GOAL_FIELDS)
    accounts = read(fin.ACCOUNTS, fin.ACC_FIELDS)
    old = next((r for r in rows if r["id"] == str(getattr(a, "id", "") or "")), None)
    kind = getattr(a, "kind", None) or (old["kind"] if old else "goal")
    if kind not in GOAL_KINDS:
        sys.exit(f"Kind must be one of: {', '.join(GOAL_KINDS)}")
    if kind == "corpus" and not old:
        old = next((r for r in rows if r["kind"] == "corpus"), None)    # only one
    name = (getattr(a, "name", None) or (old["name"] if old else "") or
            ("Financial freedom" if kind == "corpus" else "")).strip()
    if not name:
        sys.exit("Give the goal a name, e.g. 'Scooter'.")
    linked = []
    for n in [x.strip() for x in (getattr(a, "accounts", None) or "").split(";") if x.strip()]:
        linked.append(resolve_account(n, accounts))
    params = parse_params(old["params"]) if old else {}
    if kind == "corpus":
        if getattr(a, "replace", False):        # the app sends the whole form: empty means "work it out"
            for k in ("expense", "target", "life", "post"):
                params.pop(k, None)
        for k in ("age", "retire", "life", "expense", "post"):
            v = getattr(a, k, None)
            if v not in (None, ""):
                params[k] = str(v)
        if getattr(a, "target", None) not in (None, ""):
            t = amount_of(a.target, "Target")
            if t <= 0:
                sys.exit("Target must be more than zero.")
            params["target"] = str(t)
        if not params.get("age") or not params.get("retire"):
            sys.exit("Financial freedom needs your age and the age you want to be free by.")
        if int(params["retire"]) <= int(params["age"]):
            sys.exit("The freedom age must be more than your age.")
        target, when = "", ""
    else:
        target = str(amount_of(a.target, "Target"))
        if money(target) <= 0:
            sys.exit("Target must be more than zero.")
        when = month_end(getattr(a, "date", None) or "")
        if when <= today().isoformat():
            sys.exit("The goal date must be in the future.")
    default_ret = {"goal": "7", "emergency": "6.5", "corpus": "11"}[kind]
    default_infl = {"goal": "6", "emergency": "0", "corpus": "6"}[kind]
    row = {"id": old["id"] if old else next_id(rows), "name": name, "kind": kind,
           "target": target, "date": when,
           "inflation": str(getattr(a, "inflation", None) or (old["inflation"] if old else default_infl)),
           "return": str(getattr(a, "ret", None) or (old["return"] if old else default_ret)),
           "accounts": ";".join(linked) if linked or not old else old["accounts"],
           "params": join_params(params), "notes": getattr(a, "notes", None) or (old["notes"] if old else "")}
    if old:
        rows[rows.index(old)] = row
    else:
        rows.append(row)
    write(GOALS, GOAL_FIELDS, rows)
    print(f"{'Saved' if old else 'Added'} goal #{row['id']} {name}")


def fv_needed(target, have, monthly, ret, months):
    """Projection for one goal: what you'll have, and the monthly amount needed."""
    i = (1 + ret) ** (Decimal(1) / 12) - 1
    growth = (1 + i) ** months if months > 0 else Decimal(1)
    fv_have = have * growth
    fv_sip = monthly * ((growth - 1) / i) if i > 0 else monthly * months
    if months <= 0:
        need = max(Decimal(0), target - have)
    elif fv_have >= target:
        need = Decimal(0)
    else:
        need = (target - fv_have) * i / (growth - 1) if i > 0 else (target - fv_have) / months
    return fv_have + fv_sip, need


def months_between(a, b):
    return (b.year - a.year) * 12 + (b.month - a.month) - (1 if b.day < a.day else 0)


def goal_status(g, vals, recur, taken, txs, invest_accounts):
    on = today()
    kind = g["kind"] or "goal"
    params = parse_params(g["params"])
    infl = pct(g["inflation"], "6")
    ret = pct(g["return"], "7")
    if kind == "corpus":
        linked = [n for n in invest_accounts if n not in taken]
        age, retire = int(params["age"]), int(params["retire"])
        life = int(params.get("life") or 85)
        post = pct(params.get("post"), "7")
        exp = money(params["expense"]) if params.get("expense") else avg_monthly_expense(txs)
        years = retire - age
        months = years * 12
        annual = exp * 12 * (1 + infl) ** years
        m = max(1, life - retire)
        custom = bool(params.get("target"))
        if custom:                                  # your own number, as of the freedom date
            target = money(params["target"])
        elif post != infl:
            target = annual * (1 - ((1 + infl) / (1 + post)) ** m) / (post - infl) * (1 + post)
        else:
            target = annual * m
        when = add_months(on, months, on.day).isoformat()
        extra = {"monthly_expense": str(q(exp, "1")), "expense_at_freedom": str(q(annual / 12, "1")),
                 "age": age, "retire": retire, "life": life, "custom_target": custom,
                 "target_today": str(q(target / (1 + infl) ** years, "1"))}
    else:
        linked = [n for n in g["accounts"].split(";") if n]
        when = g["date"]
        months = months_between(on, date.fromisoformat(when))
        target = money(g["target"]) * (1 + infl) ** (Decimal(max(months, 0)) / 12)
        extra = {"target_today": g["target"]}
    have = sum((vals.get(n, Decimal(0)) for n in linked), Decimal(0))
    monthly = sum((monthly_amount(r) for r in recur
                   if r["type"] == "transfer" and r["to"] in linked and active(r)), Decimal(0))
    projected, need = fv_needed(target, have, monthly, ret, months)
    if have >= target:
        status = "done"
    elif projected >= target * Decimal("0.99"):
        status = "on_track"
    else:
        status = "behind"
    # when you'd get there at today's pace (not for the corpus: its target moves with the date)
    eta = ""
    if kind != "corpus" and status != "done" and (monthly > 0 or have > 0):
        i = (1 + ret) ** (Decimal(1) / 12) - 1
        v = have
        for k in range(1, 601):
            v = v * (1 + i) + monthly
            if v >= money(g["target"]) * (1 + infl) ** (Decimal(k) / 12):
                eta = add_months(on, k, 1).isoformat()[:7]
                break
    return dict(id=g["id"], name=g["name"], kind=kind, date=when, months=months,
                target=str(q(target, "1")), have=str(q(have, "1")), monthly=str(q(monthly, "1")),
                need=str(q(need, "1")), projected=str(q(projected, "1")), status=status,
                progress=float(min(have / target, Decimal(1))) if target > 0 else 0.0,
                eta=eta, accounts=linked, inflation=g["inflation"], ret=g["return"],
                params=params, **extra)


# ============================================================ everything at once

def report(on=None):
    """All the computed numbers the CLI and the app show."""
    on = on or today()
    accounts = read(fin.ACCOUNTS, fin.ACC_FIELDS)
    txs = read(fin.TX, fin.TX_FIELDS)
    vals_rows = read(VALUES, VAL_FIELDS)
    fds_rows = read(FDS, FD_FIELDS)
    fds = {f["account"]: f for f in fds_rows}
    recur = read(RECUR, REC_FIELDS)
    policies = read(POLICIES, POL_FIELDS)
    goals = read(GOALS, GOAL_FIELDS)
    iso = on.isoformat()
    vals = values(accounts, txs, iso, vals_rows, fds)
    bal = book(accounts, txs, iso)

    acc_out = []
    for a in accounts:
        n = a["name"]
        last = max((v for v in vals_rows if v["account"] == n), key=lambda v: v["date"], default=None)
        invested, value = bal[n], vals[n]
        acc_out.append({"name": n, "type": a["type"], "class": class_of(a),
                        "value": str(q(value)), "invested": str(q(invested)),
                        "gain": str(q(value - invested)),
                        "gain_pct": float(q((value - invested) / invested * 100, "0.1")) if invested > 0 else None,
                        "valued_on": last["date"] if last else ""})

    alloc = {}
    for a in accounts:
        c = class_of(a)
        if c in ("cash",) + INVEST:
            alloc[c] = alloc.get(c, Decimal(0)) + max(vals[a["name"]], Decimal(0))

    history = []
    for k in range(11, -1, -1):
        m = add_months(date(on.year, on.month, 1), -k, 1)
        end = min(on, date(m.year, m.month, calendar.monthrange(m.year, m.month)[1]))
        if txs and end.isoformat() < min(t["date"] for t in txs):
            continue
        v = values(accounts, txs, end.isoformat(), vals_rows, fds)
        history.append({"month": m.isoformat()[:7], "value": str(q(sum(v.values(), Decimal(0)), "1"))})

    fd_out = []
    for f in fds_rows:
        if f["status"] == "closed":
            continue
        fd_out.append({**f, "value_now": str(vals.get(f["account"], Decimal(0))),
                       "maturity_value": str(fd_value(f, date.fromisoformat(f["maturity"]))) if f["maturity"] else ""})

    rec_out = []
    due = []
    for r in recur:
        nd = next_due(r, txs, on)
        rec_out.append({**r, "next_due": nd.isoformat() if nd else ""})
        if nd and nd <= on + timedelta(days=30):
            due.append({"kind": "recurring", "id": r["id"], "name": r["name"], "date": nd.isoformat(),
                        "amount": r["amount"], "overdue": nd < on, "type": r["type"],
                        "account": r["account"], "to": r["to"], "category": r["category"],
                        "what": r["kind"]})
    for f in fd_out:
        if f["maturity"] and f["maturity"] <= (on + timedelta(days=30)).isoformat():
            due.append({"kind": "fd", "id": f["account"], "name": f"{f['account']} matures",
                        "date": f["maturity"], "amount": f["maturity_value"], "overdue": f["maturity"] < iso,
                        "what": "fd"})
    linked_policies = {r["policy"] for r in recur if r.get("policy")}
    for p in policies:
        if p["renews"] and p["id"] not in linked_policies and p["renews"] <= (on + timedelta(days=30)).isoformat():
            due.append({"kind": "policy", "id": p["id"], "name": f"{p['name']} renews", "date": p["renews"],
                        "amount": p["premium"], "overdue": p["renews"] < iso, "what": "policy"})
    due.sort(key=lambda d: d["date"])

    invest_accounts = [a["name"] for a in accounts if class_of(a) in INVEST]
    taken = set()
    for g in goals:
        if g["kind"] != "corpus":
            taken |= {n for n in g["accounts"].split(";") if n}
    goal_out = [goal_status(g, vals, recur, taken, txs, invest_accounts) for g in goals]
    goal_out.sort(key=lambda g: (g["kind"] != "corpus", g["date"]))

    cover = {}
    for p in policies:
        cover[p["type"]] = cover.get(p["type"], Decimal(0)) + money(p["cover"] or 0)

    return {
        "net_worth": str(q(sum(vals.values(), Decimal(0)))),
        "accounts": acc_out,
        "allocation": {k: str(q(v, "1")) for k, v in alloc.items()},
        "history": history,
        "fds": fd_out,
        "recurring": rec_out,
        "due": due,
        "policies": policies,
        "cover": {k: str(v) for k, v in cover.items()},
        "goals": goal_out,
        "avg_expense": str(avg_monthly_expense(txs, on)),
        "values": vals_rows,
        "goal_rows": goals,
    }


# ============================================================ CLI

def cmd_wealth(a):
    r = report()
    print(f"Net worth: {fmt(money(r['net_worth']))}\n")
    total = sum((money(v) for v in r["allocation"].values()), Decimal(0))
    if total > 0:
        print("  ".join(f"{CLASS_LABEL[k]} {money(v) / total * 100:.0f}%" for k, v in
                        sorted(r["allocation"].items(), key=lambda x: -money(x[1]))) + "\n")
    closed = fin.closed_accounts(read(fin.ACCOUNTS, fin.ACC_FIELDS), read(fin.TX, fin.TX_FIELDS))
    for cls in ("cash", "equity", "debt", "gold", "owed", "owe"):
        rows = [x for x in r["accounts"] if x["class"] == cls and x["name"] not in closed]
        if not rows:
            continue
        print(CLASS_LABEL[cls])
        out = []
        for x in rows:
            gain = ""
            if cls in INVEST and money(x["invested"]) > 0 and x["value"] != x["invested"]:
                gain = f"{'+' if money(x['gain']) >= 0 else ''}{fmt(money(x['gain']))} ({x['gain_pct']}%)"
            out.append([x["name"], x["type"], fmt(money(x["value"])), gain])
        table(out, ["Account", "Type", "Value", "Gain"], right={2, 3})
        print()
    for f in r["fds"]:
        print(f"FD {f['account']}: {fmt(money(f['principal']))} at {f['rate']}% → "
              f"{fmt(money(f['maturity_value'])) if f['maturity_value'] else '?'} on {f['maturity'] or '?'}")
    if r["policies"]:
        print("\nInsurance")
        table([[p["id"], p["name"], p["type"], fmt(money(p["cover"] or 0)),
                fmt(money(p["premium"] or 0)) + " " + p["every"], p["renews"]] for p in r["policies"]],
              ["#", "Policy", "Type", "Cover", "Premium", "Renews"], right={3})


def cmd_due(a):
    r = report()
    table([[d["date"] + (" (overdue)" if d["overdue"] else ""), d["name"], fmt(money(d["amount"] or 0)),
            f"#{d['id']}" if d["kind"] == "recurring" else d["kind"]] for d in r["due"]],
          ["When", "What", "Amount", "Ref"], right={2})


def cmd_goals(a):
    r = report()
    if not r["goals"]:
        print("No goals yet. Add one: python3 fin.py goal add Scooter --target 120000 --by 2027-10 "
              "--accounts 'Scooter Fund'")
        return
    for g in r["goals"]:
        label = {"done": "Reached", "on_track": "On track", "behind": "Behind"}[g["status"]]
        print(f"#{g['id']} {g['name']}  [{label}]")
        if g["kind"] == "corpus":
            if g["custom_target"]:
                print(f"   Free at {g['retire']}: your target {fmt(money(g['target']))} "
                      f"(worth {fmt(money(g['target_today']))} in today's money)")
            else:
                print(f"   Free at {g['retire']}: need {fmt(money(g['target']))} "
                      f"(expenses {fmt(money(g['monthly_expense']))}/month today, "
                      f"{fmt(money(g['expense_at_freedom']))}/month then)")
        else:
            print(f"   {fmt(money(g['target_today']))} in today's money by {g['date'][:7]} "
                  f"= {fmt(money(g['target']))} then")
        print(f"   Have {fmt(money(g['have']))} ({g['progress'] * 100:.0f}%), putting in "
              f"{fmt(money(g['monthly']))}/month, needs {fmt(money(g['need']))}/month"
              + (f", at this pace: {g['eta']}" if g["eta"] else ""))
        print(f"   Accounts: {', '.join(g['accounts']) or '(none linked)'}\n")


def cmd_recur(a):
    if a.action == "add":
        save_recurring(a)
    elif a.action in ("paid", "skip"):
        a.skip = a.action == "skip"
        recurring_paid(a)
    elif a.action == "remove":
        remove_row(RECUR, REC_FIELDS, a.id, "recurring payment")
    else:
        rows = report()["recurring"]
        table([[r["id"], r["name"], r["kind"], fmt(money(r["amount"])), r["every"],
                f"{r['account']}->{r['to']}" if r["to"] else f"{r['account']} [{r['category']}]",
                r["next_due"]] for r in rows],
              ["#", "Name", "Kind", "Amount", "Every", "From → to", "Next"], right={3})


def cmd_fd(a):
    if a.action == "add":
        save_fd(a)
    elif a.action == "close":
        close_fd(a)
    else:
        for f in report()["fds"]:
            print(f"{f['account']}: {fmt(money(f['principal']))} at {f['rate']}% from {f['start']}, "
                  f"worth {fmt(money(f['value_now']))} now, "
                  f"{fmt(money(f['maturity_value'])) if f['maturity_value'] else '?'} on {f['maturity']}")


def cmd_policy(a):
    if a.action == "add":
        save_policy(a)
    elif a.action == "remove":
        gone = remove_row(POLICIES, POL_FIELDS, a.id, "policy")
        recs = read(RECUR, REC_FIELDS)
        write(RECUR, REC_FIELDS, [r for r in recs if r.get("policy") != gone["id"]])
    else:
        table(
            [[p["id"], p["name"], p["type"], p["insurer"], fmt(money(p["cover"] or 0)),
              fmt(money(p["premium"] or 0)) + " " + p["every"], p["renews"], p["members"]]
             for p in read(POLICIES, POL_FIELDS)],
            ["#", "Policy", "Type", "Insurer", "Cover", "Premium", "Renews", "Covers"], right={4})


def cmd_goal(a):
    if a.action == "add":
        save_goal(a)
    elif a.action == "corpus":
        a.kind = "corpus"
        save_goal(a)
    elif a.action == "remove":
        remove_row(GOALS, GOAL_FIELDS, a.id, "goal")
    else:
        cmd_goals(a)


def register(sub):
    """Adds the wealth commands to fin.py's argument parser."""
    s = sub.add_parser("value", help="record what an investment is worth today (MF, stocks, PPF…)")
    s.add_argument("account")
    s.add_argument("value")
    s.add_argument("--date", "-d")
    s.set_defaults(func=save_value)

    s = sub.add_parser("wealth", help="net worth, investments, FDs and insurance")
    s.set_defaults(func=cmd_wealth)
    s = sub.add_parser("due", help="SIPs, premiums, EMIs and FD maturities coming up in 30 days")
    s.set_defaults(func=cmd_due)
    s = sub.add_parser("goals", help="progress on every goal")
    s.set_defaults(func=cmd_goals)

    s = sub.add_parser("recur", help="SIPs, premiums, EMIs, bills, salary")
    s.add_argument("action", nargs="?", choices=["list", "add", "paid", "skip", "remove"], default="list")
    s.add_argument("name", nargs="?", help="name (add) or id (paid/skip/remove)")
    s.add_argument("amount", nargs="?")
    s.add_argument("--every", choices=list(EVERY), default="monthly")
    s.add_argument("--day", type=int)
    s.add_argument("--from", dest="account")
    s.add_argument("--to", help="account it goes to (SIP, RD, transfer)")
    s.add_argument("--category", help="for bills and premiums")
    s.add_argument("--type", choices=fin.TYPES)
    s.add_argument("--kind", choices=["sip", "rd", "premium", "emi", "bill", "subscription", "income", "other"])
    s.add_argument("--start")
    s.add_argument("--end")
    s.add_argument("--date", help="paid: date it was paid")
    s.set_defaults(func=lambda a: (setattr(a, "id", a.name if a.action in ("paid", "skip", "remove") else None),
                                   cmd_recur(a)))

    s = sub.add_parser("fd", help="fixed deposits")
    s.add_argument("action", nargs="?", choices=["list", "add", "close"], default="list")
    s.add_argument("name", nargs="?")
    s.add_argument("--principal")
    s.add_argument("--rate", help="interest % a year")
    s.add_argument("--start")
    s.add_argument("--maturity")
    s.add_argument("--compounding", default="quarterly")
    s.add_argument("--from", dest="source", help="account the money came from (records the transfer)")
    s.add_argument("--to", help="close: account the money goes to")
    s.add_argument("--amount", help="close: amount actually received")
    s.add_argument("--date")
    s.set_defaults(func=cmd_fd)

    s = sub.add_parser("policy", help="insurance policies")
    s.add_argument("action", nargs="?", choices=["list", "add", "remove"], default="list")
    s.add_argument("name", nargs="?", help="name (add) or id (remove)")
    s.add_argument("--type", choices=POLICY_TYPES, default="health")
    s.add_argument("--insurer")
    s.add_argument("--number")
    s.add_argument("--cover")
    s.add_argument("--premium")
    s.add_argument("--every", choices=list(EVERY), default="yearly")
    s.add_argument("--renews")
    s.add_argument("--from", dest="account", help="account the premium is paid from")
    s.add_argument("--members")
    s.add_argument("--notes")
    s.set_defaults(func=lambda a: (setattr(a, "id", a.name if a.action == "remove" else None), cmd_policy(a)))

    s = sub.add_parser("goal", help="goals and financial freedom")
    s.add_argument("action", nargs="?", choices=["list", "add", "corpus", "remove"], default="list")
    s.add_argument("name", nargs="?", help="name (add) or id (remove)")
    s.add_argument("--target", help="goal: amount in today's money; corpus: the amount you want by then")
    s.add_argument("--by", dest="date", help="YYYY-MM")
    s.add_argument("--accounts", help="linked accounts, separated by ;")
    s.add_argument("--inflation", help="% a year")
    s.add_argument("--return", dest="ret", help="expected % a year")
    s.add_argument("--kind", choices=GOAL_KINDS)
    s.add_argument("--age", type=int)
    s.add_argument("--retire", type=int, help="age you want to be free by")
    s.add_argument("--life", type=int, help="plan until this age (default 85)")
    s.add_argument("--expense", help="monthly expenses today (default: from your ledger)")
    s.add_argument("--post", help="return % after freedom (default 7)")
    s.set_defaults(func=lambda a: (setattr(a, "id", a.name if a.action == "remove" else None), cmd_goal(a)))
