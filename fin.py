#!/usr/bin/env python3
"""Offline personal finance tracker. All data lives in ./data as CSV files.

Usage examples:
  python3 fin.py add expense 250 Food "Lunch" --account Cash
  python3 fin.py add income 50000 Salary "December salary" --account Bank
  python3 fin.py add transfer 2000 --account Bank --to Cash
  python3 fin.py account add Bank --type bank --opening 15000
  python3 fin.py accounts
  python3 fin.py list --month 2026-12
  python3 fin.py summary --month 2026-12
  python3 fin.py budget set Food 8000
  python3 fin.py budget
  python3 fin.py delete 12
  python3 fin.py serve            # phone page on your home Wi-Fi

Wealth (see fin_wealth.py):
  python3 fin.py wealth                         # net worth, investments, FDs, insurance
  python3 fin.py value Zerodha 12500            # what an investment is worth today
  python3 fin.py account type Zerodha mf        # mf, stocks, fd, ppf, epf, nps, gold, loan…
  python3 fin.py recur add "Nifty SIP" 1000 --day 10 --from Bank --to Zerodha
  python3 fin.py due                            # SIPs, premiums, maturities in the next 30 days
  python3 fin.py recur paid 1                   # record instalment #1 as paid
  python3 fin.py fd add "SBI FD" --principal 50000 --rate 7.1 --start 2026-12-01 --maturity 2027-12 --from Bank
  python3 fin.py policy add "Health cover" --type health --cover 500000 --premium 12000 --renews 2027-03-01 --from Bank
  python3 fin.py goal add Scooter --target 120000 --by 2027-10 --accounts "Scooter Fund"
  python3 fin.py goal corpus --age 25 --retire 50
  python3 fin.py goals
"""
import argparse
import csv
import json
import shutil
import sys
from collections import defaultdict
from datetime import date
from decimal import Decimal, InvalidOperation
from pathlib import Path

ROOT = Path(__file__).resolve().parent
DATA = ROOT / "data"
BACKUPS = ROOT / "backups"
TX = DATA / "transactions.csv"
ACCOUNTS = DATA / "accounts.csv"
BUDGETS = DATA / "budgets.csv"
CONFIG = ROOT / "config.json"

TX_FIELDS = ["id", "date", "type", "amount", "account", "category", "description", "to_account"]
ACC_FIELDS = ["name", "type", "opening_balance", "opening_date"]
BUD_FIELDS = ["category", "monthly_limit"]
TYPES = ("expense", "income", "transfer")


# ---------- storage ----------

def config():
    if CONFIG.exists():
        return json.loads(CONFIG.read_text())
    return {"currency": "", "default_account": "Cash"}


def read(path, fields):
    if not path.exists():
        write(path, fields, [])
    with path.open(newline="", encoding="utf-8") as f:
        return list(csv.DictReader(f))


def write(path, fields, rows):
    path.parent.mkdir(parents=True, exist_ok=True)
    if path.exists():
        # One backup per file per day, taken before the first change that day.
        BACKUPS.mkdir(exist_ok=True)
        backup = BACKUPS / f"{path.stem}-{date.today().isoformat()}.csv"
        if not backup.exists():
            shutil.copy2(path, backup)
    tmp = path.with_suffix(".tmp")
    with tmp.open("w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=fields)
        w.writeheader()
        w.writerows(rows)
    tmp.replace(path)


# ---------- helpers ----------

def money(value):
    try:
        d = Decimal(str(value).replace(",", "").strip())
    except InvalidOperation:
        sys.exit(f"Not a valid amount: {value!r}")
    return d


def indian_grouping(d):
    """12345678.5 -> 1,23,45,678.50 (lakh/crore style)."""
    sign = "-" if d < 0 else ""
    whole, frac = f"{abs(d):.2f}".split(".")
    if len(whole) > 3:
        head, tail = whole[:-3], whole[-3:]
        parts = []
        while len(head) > 2:
            parts.insert(0, head[-2:])
            head = head[:-2]
        if head:
            parts.insert(0, head)
        whole = ",".join(parts + [tail])
    return f"{sign}{whole}.{frac}"


def fmt(d):
    cfg = config()
    cur = cfg.get("currency", "")
    s = indian_grouping(d) if cfg.get("number_grouping") == "indian" else f"{d:,.2f}"
    if s.startswith("-"):
        return f"-{cur}{s[1:]}"
    return f"{cur}{s}"


def parse_date(s):
    if not s:
        return date.today().isoformat()
    try:
        return date.fromisoformat(s).isoformat()
    except ValueError:
        sys.exit(f"Date must be YYYY-MM-DD, got {s!r}")


def match_name(name, existing, kind):
    """Case-insensitive match against existing names so 'food' == 'Food'."""
    for e in existing:
        if e.lower() == name.lower():
            return e
    return None


def resolve_account(name, accounts):
    found = match_name(name, [a["name"] for a in accounts], "account")
    if not found:
        names = ", ".join(a["name"] for a in accounts)
        sys.exit(f"Unknown account {name!r}. Existing: {names}\n"
                 f"Create it with: python3 fin.py account add {name!r} --type bank --opening 0")
    return found


def balances(accounts, txs):
    bal = {a["name"]: money(a["opening_balance"] or 0) for a in accounts}
    for t in txs:
        amt = money(t["amount"])
        if t["type"] == "expense":
            bal[t["account"]] = bal.get(t["account"], Decimal(0)) - amt
        elif t["type"] == "income":
            bal[t["account"]] = bal.get(t["account"], Decimal(0)) + amt
        elif t["type"] == "transfer":
            bal[t["account"]] = bal.get(t["account"], Decimal(0)) - amt
            bal[t["to_account"]] = bal.get(t["to_account"], Decimal(0)) + amt
    return bal


def table(rows, headers, right=()):
    if not rows:
        print("(nothing to show)")
        return
    widths = [max(len(str(h)), *(len(str(r[i])) for r in rows)) for i, h in enumerate(headers)]
    def line(vals):
        return "  ".join(str(v).rjust(w) if i in right else str(v).ljust(w)
                         for i, (v, w) in enumerate(zip(vals, widths)))
    print(line(headers))
    print("  ".join("-" * w for w in widths))
    for r in rows:
        print(line(r))


# ---------- commands ----------

def cmd_add(a):
    accounts = read(ACCOUNTS, ACC_FIELDS)
    txs = read(TX, TX_FIELDS)
    amt = money(a.amount)
    if amt <= 0:
        sys.exit("Amount must be positive; the type (expense/income) sets the direction.")
    account = resolve_account(a.account or config().get("default_account", "Cash"), accounts)
    to_acc = ""
    category = a.category or ""
    if a.type == "transfer":
        if not a.to:
            sys.exit("A transfer needs --to ACCOUNT")
        to_acc = resolve_account(a.to, accounts)
        category = category or "Transfer"
    elif not category:
        sys.exit(f"An {a.type} needs a category, e.g. Food, Rent, Salary")
    else:
        existing = {t["category"] for t in txs} | {b["category"] for b in read(BUDGETS, BUD_FIELDS)}
        category = match_name(category, existing, "category") or category.strip().title()
    next_id = max((int(t["id"]) for t in txs), default=0) + 1
    row = {"id": next_id, "date": parse_date(a.date), "type": a.type, "amount": str(amt),
           "account": account, "category": category, "description": a.description or "",
           "to_account": to_acc}
    txs.append(row)
    write(TX, TX_FIELDS, txs)
    arrow = f"{account} -> {to_acc}" if to_acc else account
    print(f"Saved #{next_id}: {row['date']} {a.type} {fmt(amt)} [{category}] {arrow} {row['description']}")


def cmd_delete(a):
    txs = read(TX, TX_FIELDS)
    keep = [t for t in txs if t["id"] != str(a.id)]
    if len(keep) == len(txs):
        sys.exit(f"No transaction with id {a.id}")
    gone = next(t for t in txs if t["id"] == str(a.id))
    write(TX, TX_FIELDS, keep)
    print(f"Deleted #{a.id}: {gone['date']} {gone['type']} {fmt(money(gone['amount']))} "
          f"[{gone['category']}] {gone['description']}")


def filtered(a):
    txs = read(TX, TX_FIELDS)
    if getattr(a, "month", None):
        txs = [t for t in txs if t["date"].startswith(a.month)]
    if getattr(a, "category", None):
        txs = [t for t in txs if t["category"].lower() == a.category.lower()]
    if getattr(a, "account", None):
        n = a.account.lower()
        txs = [t for t in txs if t["account"].lower() == n or t["to_account"].lower() == n]
    if getattr(a, "search", None):
        s = a.search.lower()
        txs = [t for t in txs if s in t["description"].lower()]
    return sorted(txs, key=lambda t: (t["date"], int(t["id"])))


def cmd_list(a):
    txs = filtered(a)
    if a.limit:
        txs = txs[-a.limit:]
    rows = []
    for t in txs:
        sign = "-" if t["type"] == "expense" else "+" if t["type"] == "income" else " "
        acct = f"{t['account']}->{t['to_account']}" if t["type"] == "transfer" else t["account"]
        rows.append([t["id"], t["date"], t["type"], f"{sign}{fmt(money(t['amount']))}",
                     t["category"], acct, t["description"]])
    table(rows, ["#", "Date", "Type", "Amount", "Category", "Account", "Description"], right={0, 3})


def cmd_summary(a):
    month = a.month or date.today().strftime("%Y-%m")
    a.month = month
    txs = filtered(a)
    inc, exp = defaultdict(Decimal), defaultdict(Decimal)
    for t in txs:
        if t["type"] == "income":
            inc[t["category"]] += money(t["amount"])
        elif t["type"] == "expense":
            exp[t["category"]] += money(t["amount"])
    budgets = {b["category"]: money(b["monthly_limit"]) for b in read(BUDGETS, BUD_FIELDS)}
    ti, te = sum(inc.values(), Decimal(0)), sum(exp.values(), Decimal(0))

    print(f"=== {month} ===\n")
    print("Income")
    table([[c, fmt(v)] for c, v in sorted(inc.items(), key=lambda x: -x[1])],
          ["Category", "Amount"], right={1})
    print("\nExpenses")
    cats = sorted(set(exp) | set(budgets), key=lambda c: -exp.get(c, 0))
    rows = []
    for c in cats:
        spent = exp.get(c, Decimal(0))
        lim = budgets.get(c)
        if lim:
            left = lim - spent
            status = f"{fmt(left)} left" if left >= 0 else f"OVER by {fmt(-left)}"
            rows.append([c, fmt(spent), fmt(lim), status])
        else:
            rows.append([c, fmt(spent), "", ""])
    table(rows, ["Category", "Spent", "Budget", "Status"], right={1, 2})
    print(f"\nTotal income:   {fmt(ti)}")
    print(f"Total expenses: {fmt(te)}")
    print(f"Net saved:      {fmt(ti - te)}")
    if ti > 0:
        print(f"Savings rate:   {(ti - te) / ti * 100:.1f}%")


CLOSABLE = ("receivable", "loan")


def closed_accounts(accounts, txs):
    """Money lent out, or a loan, that's settled: back to zero after some entries. These count as
    closed: left out of account lists and choices, but their entries stay, and using the name
    again (e.g. lending to the same person) brings the account back."""
    bal = balances(accounts, txs)
    used = {t["account"] for t in txs} | {t["to_account"] for t in txs}
    return {a["name"] for a in accounts if (a["type"] or "").lower() in CLOSABLE
            and a["name"] in used and bal.get(a["name"], Decimal(0)) == 0}


def cmd_accounts(a):
    accounts = read(ACCOUNTS, ACC_FIELDS)
    txs = read(TX, TX_FIELDS)
    bal = balances(accounts, txs)
    closed = closed_accounts(accounts, txs)
    homes = pot_homes(accounts, txs)
    rows = [[acc["name"], acc["type"] + (f" in {homes[acc['name']]}" if acc["name"] in homes else ""),
             fmt(bal.get(acc["name"], Decimal(0)))]
            for acc in accounts if acc["name"] not in closed]
    table(rows, ["Account", "Type", "Balance"], right={2})
    print(f"\nNet worth: {fmt(sum(bal.values(), Decimal(0)))}")
    if closed:
        print(f"Settled and closed: {', '.join(sorted(closed))}")
    for home in sorted(set(homes.values())):
        pots = [n for n, h in homes.items() if h == home and bal.get(n, Decimal(0)) != 0]
        if pots:
            inside = sum((bal[n] for n in pots), Decimal(0))
            print(f"{home} holds {fmt(bal.get(home, Decimal(0)) + inside)} in all: {fmt(bal.get(home, Decimal(0)))} free, "
                  f"{fmt(inside)} set aside ({', '.join(pots)})")


def pot_homes(accounts, txs):
    """A pot is money set aside that never leaves its bank account. Its home is the account most of
    its money came from, so the bank app's balance is the home's balance plus its pots'."""
    pots = {acc["name"] for acc in accounts if (acc["type"] or "").lower() == "pot"}
    flow = defaultdict(Decimal)
    for t in txs:
        if t["type"] != "transfer":
            continue
        if t["to_account"] in pots and t["account"] not in pots:
            flow[(t["to_account"], t["account"])] += money(t["amount"])
        elif t["account"] in pots and t["to_account"] not in pots:
            flow[(t["account"], t["to_account"])] -= money(t["amount"])
    homes = {}
    for (pot, src), v in sorted(flow.items(), key=lambda kv: -kv[1]):
        if v > 0 and pot not in homes:
            homes[pot] = src
    return homes


def cmd_account_add(a):
    accounts = read(ACCOUNTS, ACC_FIELDS)
    same = match_name(a.name, [x["name"] for x in accounts], "account")
    if same:
        if same in closed_accounts(accounts, read(TX, TX_FIELDS)):
            sys.exit(f"{same} already exists. It's settled, so it's closed. Use it again by name "
                     f"(e.g. add transfer 500 --account Cash --to {same!r}) and it reopens.")
        sys.exit(f"Account {a.name!r} already exists")
    accounts.append({"name": a.name, "type": a.type, "opening_balance": str(money(a.opening)),
                     "opening_date": parse_date(a.date)})
    write(ACCOUNTS, ACC_FIELDS, accounts)
    print(f"Added account {a.name} ({a.type}) with opening balance {fmt(money(a.opening))}")


def cmd_account_set(a):
    accounts = read(ACCOUNTS, ACC_FIELDS)
    name = resolve_account(a.name, accounts)
    for acc in accounts:
        if acc["name"] == name:
            old = acc["opening_balance"]
            acc["opening_balance"] = str(money(a.opening))
    write(ACCOUNTS, ACC_FIELDS, accounts)
    print(f"{name}: opening balance {fmt(money(old))} -> {fmt(money(a.opening))}")


def cmd_account_remove(a):
    """Remove an account nothing uses: no entries, values, FDs, SIPs, goals or plan settings name it."""
    accounts = read(ACCOUNTS, ACC_FIELDS)
    name = resolve_account(a.name, accounts)
    used = []
    for path in sorted(DATA.glob("*.csv")):
        if path.name in (ACCOUNTS.name, "app_ops.csv"):
            continue
        with path.open(newline="", encoding="utf-8") as f:
            if any(name in (p.strip() for p in cell.split(";")) for row in csv.reader(f) for cell in row):
                used.append(path.stem)
    if used:
        sys.exit(f"{name} is still used in {', '.join(used)}. Only an account nothing uses can be removed: "
                 f"delete or move those first.")
    acc = next(x for x in accounts if x["name"] == name)
    if money(acc["opening_balance"] or 0) != 0:
        sys.exit(f"{name} has an opening balance of {fmt(money(acc['opening_balance']))}: set it to 0 first.")
    write(ACCOUNTS, ACC_FIELDS, [x for x in accounts if x["name"] != name])
    print(f"Removed account {name}")


def cmd_budget(a):
    budgets = read(BUDGETS, BUD_FIELDS)
    if a.action == "set":
        if not a.category or a.amount is None:
            sys.exit("Usage: fin.py budget set CATEGORY AMOUNT")
        existing = {t["category"] for t in read(TX, TX_FIELDS)} | {b["category"] for b in budgets}
        cat = match_name(a.category, existing, "category") or a.category.strip().title()
        budgets = [b for b in budgets if b["category"] != cat]
        budgets.append({"category": cat, "monthly_limit": str(money(a.amount))})
        write(BUDGETS, BUD_FIELDS, sorted(budgets, key=lambda b: b["category"]))
        print(f"Budget for {cat}: {fmt(money(a.amount))} per month")
    elif a.action == "remove":
        new = [b for b in budgets if b["category"].lower() != (a.category or "").lower()]
        write(BUDGETS, BUD_FIELDS, new)
        print(f"Removed budget for {a.category}")
    else:
        table([[b["category"], fmt(money(b["monthly_limit"]))] for b in budgets],
              ["Category", "Monthly limit"], right={1})


def main():
    p = argparse.ArgumentParser(description="Offline finance tracker (data in ./data)")
    sub = p.add_subparsers(dest="cmd", required=True)

    s = sub.add_parser("add", help="record an expense, income or transfer")
    s.add_argument("type", choices=TYPES)
    s.add_argument("amount")
    s.add_argument("category", nargs="?")
    s.add_argument("description", nargs="?")
    s.add_argument("--account", "-a")
    s.add_argument("--to", help="destination account for transfers")
    s.add_argument("--date", "-d", help="YYYY-MM-DD (default: today)")
    s.set_defaults(func=cmd_add)

    s = sub.add_parser("delete", help="delete a transaction by id")
    s.add_argument("id", type=int)
    s.set_defaults(func=cmd_delete)

    s = sub.add_parser("list", help="list transactions")
    s.add_argument("--month", "-m", help="YYYY-MM")
    s.add_argument("--category", "-c")
    s.add_argument("--account", "-a")
    s.add_argument("--search", "-s", help="text in description")
    s.add_argument("--limit", "-n", type=int)
    s.set_defaults(func=cmd_list)

    s = sub.add_parser("summary", help="monthly income/expense summary with budgets")
    s.add_argument("--month", "-m", help="YYYY-MM (default: this month)")
    s.set_defaults(func=cmd_summary)

    s = sub.add_parser("accounts", help="account balances and net worth")
    s.set_defaults(func=cmd_accounts)

    s = sub.add_parser("account", help="manage accounts")
    s2 = s.add_subparsers(dest="action", required=True)
    s3 = s2.add_parser("add")
    s3.add_argument("name")
    s3.add_argument("--type", default="bank", help="bank, cash, wallet, card, loan, receivable, savings, pot (set aside inside a bank account), fd, rd, mf, stocks, ppf, epf, nps, gold")
    s3.add_argument("--opening", default="0", help="opening balance (negative for debt)")
    s3.add_argument("--date", help="opening balance date YYYY-MM-DD")
    s3.set_defaults(func=cmd_account_add)
    s3 = s2.add_parser("type", help="change an account's type, e.g. mf, fd, ppf, loan")
    s3.add_argument("name")
    s3.add_argument("type")
    s3.set_defaults(func=lambda a: __import__("fin_wealth").set_account_type(a))
    s3 = s2.add_parser("set", help="change an account's opening balance")
    s3.add_argument("name")
    s3.add_argument("--opening", required=True)
    s3.set_defaults(func=cmd_account_set)
    s3 = s2.add_parser("remove", help="remove an account that has no entries")
    s3.add_argument("name")
    s3.set_defaults(func=cmd_account_remove)

    s = sub.add_parser("budget", help="show or set monthly budgets")
    s.add_argument("action", nargs="?", choices=["show", "set", "remove"], default="show")
    s.add_argument("category", nargs="?")
    s.add_argument("amount", nargs="?")
    s.set_defaults(func=cmd_budget)

    s = sub.add_parser("inbox", help="bank SMS from the phone app waiting for review")
    s.set_defaults(func=cmd_inbox)

    s = sub.add_parser("serve", help="phone page on your home Wi-Fi (PIN protected)")
    s.add_argument("--port", type=int, default=8000)
    s.add_argument("--host", default="0.0.0.0", help="address to listen on (default: all)")
    s.add_argument("--set-pin", action="store_true", help="set or change the PIN, then exit")
    s.set_defaults(func=cmd_serve)

    import fin_wealth
    fin_wealth.register(sub)
    import fin_plan
    fin_plan.register(sub)

    a = p.parse_args()
    a.func(a)


def cmd_inbox(a):
    import fin_sms
    fin_sms.cmd_inbox(a)


def cmd_serve(a):
    import fin_web
    fin_web.serve(a)


if __name__ == "__main__":
    main()
