"""Money coach: what to do with your money next, by fixed rules (no AI, nothing online).

The ladder, in order:
  1 starter emergency fund   1 month of costs, money you can reach the same day
  2 health insurance         your own policy: ₹10 lakh for one person, ₹25 lakh for a family
  3 term insurance           if someone depends on your income: ~10x yearly take-home + loans
  4 clear card debt          credit-card balance carried past the bill (30-48% a year)
  5 full emergency fund      6 months of costs (you can change the months)
  6 invest                   each goal's monthly amount by date, the rest towards financial freedom

Each month: set aside first (20% of income unless you choose an amount), split down the ladder;
what's left after spending, EMIs, bills still due and old dues paid (debts from before you started
tracking) is safe to spend, but never more than your bank, cash and wallets hold once card dues, bills
and what's still to set aside are taken off.

  data/plan.csv   key, value   your answers (all optional):
                  income       monthly take-home        (else: recent months' income)
                  costs        what a month costs you   (else: average spending)
                  family       people your health cover must cover (1 = just you)
                  dependents   yes / no: does anyone depend on your income?
                  save         set aside each month: "20%" or an amount
                  months       months of costs in the full emergency fund (default 6)
                  emergency    account(s) holding the emergency fund, separated by ;
                  work_health  health cover from your employer (shown, not counted: it ends with the job)

The app has the same rules in android/src/app/fin/sms/Plan.java: change both together.
Only kinds of products are ever named (FD, liquid fund, term plan, index fund), never a particular
fund or company: choosing securities for someone is regulated advice.
"""
import calendar
import sys
from datetime import date, timedelta
from decimal import Decimal, ROUND_CEILING

import fin
import fin_wealth as fw
from fin import money, read, resolve_account, write

PLAN = fin.DATA / "plan.csv"
PLAN_FIELDS = ["key", "value"]
KEYS = ("income", "costs", "family", "dependents", "save", "months", "emergency", "work_health")
STEPS = ("starter", "health", "term", "debt", "full", "invest")
DEFAULT_SAVE = "20%"
HEALTH_ONE, HEALTH_FAMILY = Decimal(1000000), Decimal(2500000)
TERM_TIMES = 10                     # x yearly take-home
CARRIED_DAYS = 45                   # card spending older than this and still unpaid is "carried"
DEST_TYPES = ("savings", "pot")     # cash-like accounts that are set aside, not spending money

TITLE = {
    "starter": "Starter emergency fund",
    "health": "Health insurance",
    "term": "Term insurance",
    "debt": "Clear card debt",
    "full": "Full emergency fund",
    "invest": "Invest for your goals",
}
WHY = {
    "starter": "A month of costs set aside means a broken phone or a hospital visit doesn't become "
               "card debt. Keep it in a savings account or a sweep-in FD, never in shares.",
    "health": "One hospital stay can wipe out years of saving. Buy your own policy even if work "
              "covers you: that cover ends when the job does. Prefer no room-rent cap; a super "
              "top-up is a cheap way to raise cover.",
    "term": "If someone lives on your income, a plain term plan replaces it if you die. It's cheap "
            "when you're young. Don't mix insurance with investing: skip endowment, money-back and "
            "ULIP plans.",
    "debt": "Credit cards charge 30-48% a year on a carried balance. No investment reliably beats "
            "that, so paying it off is the best return you can get. Always pay the full bill, not "
            "the minimum.",
    "full": "Six months of costs covers losing a job or a long illness without selling investments "
            "at a bad time. Keep a month in savings and the rest in a sweep-in FD or a liquid fund.",
    "invest": "Now your money can grow. Money for goals under 3 years away stays safe (FD, RD); "
              "for 7+ years equity index funds suit, with a mix in between. Raise your SIPs by "
              "about 10% each year as your income grows.",
}
NOTE = "General guidance from common rules of thumb, not advice on any particular product."


def q(v):
    return fw.q(v, "1")


def fmt(v):
    """₹16,000 rather than ₹16,000.00: plans are in whole rupees."""
    s = fin.fmt(q(v))
    return s[:-3] if s.endswith(".00") else s


def up(v, step):
    """Rounded up to the next `step` (targets read better as ₹16,000 than ₹15,712)."""
    if v <= 0:
        return Decimal(0)
    return (v / step).to_integral_value(rounding=ROUND_CEILING) * step


# ============================================================ your answers

def read_profile():
    return {r["key"]: r["value"] for r in read(PLAN, PLAN_FIELDS) if r["key"] in KEYS}


def parse_save(s):
    """'20%' -> ('pct', 20); '10000' -> ('amount', 10000)."""
    s = (s or DEFAULT_SAVE).strip().replace(",", "")
    if s.endswith("%"):
        return "pct", money(s[:-1])
    return "amount", money(s)


def save_profile(updates):
    """Checks and saves answers; an empty value clears one. Returns the saved answers."""
    prof = read_profile()
    accounts = read(fin.ACCOUNTS, fin.ACC_FIELDS)
    for k, v in updates.items():
        k = k.strip().lower()
        v = "" if v is None else str(v).strip()
        if k not in KEYS:
            sys.exit(f"Unknown setting {k!r}. Use: {', '.join(KEYS)}")
        if v == "":
            prof.pop(k, None)
            continue
        if k in ("income", "costs", "work_health"):
            if fw.amount_of(v, k.capitalize()) < 0:
                sys.exit(f"{k.capitalize()} can't be negative.")
            v = str(fw.amount_of(v, k.capitalize()))
        elif k == "family":
            if not v.isdigit() or not 1 <= int(v) <= 20:
                sys.exit("Family is the number of people to cover, 1 to 20.")
        elif k == "months":
            if not v.isdigit() or not 3 <= int(v) <= 24:
                sys.exit("Months of costs in the emergency fund: 3 to 24.")
        elif k == "dependents":
            v = v.lower()
            if v in ("y", "true", "1"):
                v = "yes"
            if v in ("n", "false", "0"):
                v = "no"
            if v not in ("yes", "no"):
                sys.exit("Dependents is yes or no.")
        elif k == "save":
            try:
                kind, n = parse_save(v)
            except SystemExit:
                sys.exit("Save is a percentage of income (20%) or an amount (10000).")
            if kind == "pct" and not 0 < n <= 90:
                sys.exit("Save a percentage between 1% and 90%.")
            if kind == "amount" and n <= 0:
                sys.exit("Save an amount more than zero.")
            v = f"{n.normalize():f}%" if kind == "pct" else str(n)
        elif k == "emergency":
            v = ";".join(resolve_account(n.strip(), accounts) for n in v.split(";") if n.strip())
        prof[k] = v
    write(PLAN, PLAN_FIELDS, [{"key": k, "value": prof[k]} for k in KEYS if prof.get(k)])
    return prof


# ============================================================ the maths

def month_bounds(on):
    first = date(on.year, on.month, 1)
    last = date(on.year, on.month, calendar.monthrange(on.year, on.month)[1])
    return first, last


def income_estimate(txs, on):
    """Average income of the last 3 calendar months (this one included) that had any."""
    per = []
    for k in range(3):
        m = fw.add_months(date(on.year, on.month, 1), -k, 1).isoformat()[:7]
        s = sum((money(t["amount"]) for t in txs if t["type"] == "income" and t["date"][:7] == m
                 and t["date"] <= on.isoformat()), Decimal(0))
        if s > 0:
            per.append(s)
    return q(sum(per, Decimal(0)) / len(per)) if per else Decimal(0)


def emergency_accounts(prof, accounts, goal_rows):
    names = [a["name"] for a in accounts]
    chosen = [n for n in (prof.get("emergency") or "").split(";") if n in names]
    if chosen:
        return chosen
    for g in goal_rows:
        if g["kind"] == "emergency":
            linked = [n for n in g["accounts"].split(";") if n in names]
            if linked:
                return linked
    return [n for n in names if "emergency" in n.lower()]


def old_dues(accounts, txs, kinds):
    """Per transfer id, how much of it paid off a debt from before you started tracking: an account
    added with a balance below zero, like a card bill or a negative broker balance. Payments clear
    that old debt first. Loans are left out: their EMIs are counted already."""
    portion = {}
    for a in accounts:
        owed = -money(a["opening_balance"] or 0)
        if kinds.get(a["name"]) == "loan" or owed <= 0:
            continue
        pays = sorted((t for t in txs if t["type"] == "transfer" and t["to_account"] == a["name"]
                       and t["account"] != a["name"]), key=lambda t: t["date"])
        for t in pays:
            if owed <= 0:
                break
            amt = min(money(t["amount"]), owed)
            portion[t["id"]] = portion.get(t["id"], Decimal(0)) + amt
            owed -= amt
    return portion


def set_aside(txs, dest, month, old=None):
    """Money moved into savings and investments in a month, less what came back out.
    Paying off an old negative balance (see old_dues) isn't saving, so it doesn't count."""
    old = old or {}
    total = Decimal(0)
    for t in txs:
        if t["type"] != "transfer" or t["date"][:7] != month:
            continue
        into, out = t["to_account"] in dest, t["account"] in dest
        if into and not out:
            total += money(t["amount"]) - old.get(t["id"], Decimal(0))
        elif out and not into:
            total -= money(t["amount"])
    return max(total, Decimal(0))


def save_target(prof, income):
    kind, n = parse_save(prof.get("save"))
    return q(income * n / 100) if kind == "pct" else q(n)


def plan(on=None):
    on = on or fw.today()
    iso = on.isoformat()
    prof = read_profile()
    r = fw.report(on)
    accounts = read(fin.ACCOUNTS, fin.ACC_FIELDS)
    txs = read(fin.TX, fin.TX_FIELDS)
    by_name = {a["name"]: a for a in accounts}
    value = {a["name"]: money(a["value"]) for a in r["accounts"]}
    kinds = {a["name"]: (a["type"] or "").lower() for a in accounts}
    classes = {a["name"]: fw.class_of(a) for a in accounts}

    # your numbers
    est_income = income_estimate(txs, on)
    income = money(prof["income"]) if prof.get("income") else est_income
    first = min((t["date"] for t in txs), default=iso)
    tracked = (on - date.fromisoformat(first)).days + 1
    if prof.get("costs"):
        costs, costs_from = q(money(prof["costs"])), "you"
    elif tracked >= 28 and money(r["avg_expense"]) > 0:
        costs, costs_from = money(r["avg_expense"]), "ledger"
    elif income > 0:                        # under a month of entries: assume you spend what you earn
        costs, costs_from = q(income), "income"
    else:                                   # spending so far, as if over at least a month
        since = max(date.fromisoformat(first), on - timedelta(days=89))
        spent = sum((money(t["amount"]) for t in txs if t["type"] == "expense"
                     and since.isoformat() <= t["date"] <= iso), Decimal(0))
        costs = q(spent / max((on - since).days + 1, 30) * Decimal("30.44"))
        costs_from = "ledger" if costs > 0 else "none"
    months = int(prof.get("months") or 6)
    family = int(prof.get("family") or 1)
    dependents = prof.get("dependents", "")

    ef = emergency_accounts(prof, accounts, r["goal_rows"])
    ef_have = sum((value.get(n, Decimal(0)) for n in ef), Decimal(0))
    goal_rows = [g for g in r["goals"] if g["kind"] == "goal"]
    corpus = next((g for g in r["goals"] if g["kind"] == "corpus"), None)
    linked = {n for g in goal_rows for n in g["accounts"]}
    dest = set(ef) | linked | {n for n in by_name if classes[n] in fw.INVEST or kinds[n] in DEST_TYPES}
    closed = fin.closed_accounts(accounts, txs)

    # card debt carried past the bill, and loans
    cutoff = (on - timedelta(days=CARRIED_DAYS)).isoformat()
    then = fw.book(accounts, txs, cutoff)
    cards, loans = [], []
    for n, a in by_name.items():
        if kinds[n] == "card":
            paid = sum((d for t in txs if cutoff < t["date"] <= iso for acc, d in fw.deltas(t)
                        if acc == n and d > 0), Decimal(0))
            carried = max(Decimal(0), -then.get(n, Decimal(0)) - paid)
            cards.append({"name": n, "owed": str(q(max(Decimal(0), -value[n]))), "carried": str(q(carried))})
        elif kinds[n] == "loan" and value[n] < 0 and n not in closed:
            loans.append({"name": n, "owed": str(q(-value[n]))})
    carried_total = sum((money(c["carried"]) for c in cards), Decimal(0))
    loans_owed = sum((money(x["owed"]) for x in loans), Decimal(0))

    cover = {}
    for p in r["policies"]:
        cover[p["type"]] = cover.get(p["type"], Decimal(0)) + money(p["cover"] or 0)

    # the ladder
    steps = []

    def step(key, status, target=Decimal(0), have=Decimal(0)):
        steps.append({"key": key, "status": status, "target": str(q(target)), "have": str(q(have)),
                      "gap": str(q(max(Decimal(0), target - have)))})

    starter_t = up(costs, 1000)
    step("starter", "ask" if costs <= 0 else "done" if ef and ef_have >= starter_t else "open", starter_t, ef_have)
    health_t = HEALTH_ONE if family <= 1 else HEALTH_FAMILY
    health_have = cover.get("health", Decimal(0))
    step("health", "done" if health_have >= health_t else "open", health_t, health_have)
    term_have = cover.get("term", Decimal(0)) + cover.get("life", Decimal(0))
    if dependents == "no":
        step("term", "skip", Decimal(0), term_have)
    else:
        term_t = up(income * 12 * TERM_TIMES + loans_owed, 500000)
        status = "ask" if dependents != "yes" or income <= 0 else "done" if term_have >= term_t else "open"
        step("term", status, term_t, term_have)
    step("debt", "done" if carried_total <= 0 else "open", carried_total, Decimal(0))
    full_t = up(costs * months, 1000)
    step("full", "ask" if costs <= 0 else "done" if ef and ef_have >= full_t else "open", full_t, ef_have)
    behind = [g for g in goal_rows if g["status"] == "behind"]
    invest_need = sum((max(Decimal(0), money(g["need"]) - money(g["monthly"])) for g in goal_rows + ([corpus] if corpus else [])),
                      Decimal(0))
    step("invest", "done" if corpus and corpus["status"] != "behind" and not behind else "open",
         invest_need, Decimal(0))
    current = next((s["key"] for s in steps if s["status"] in ("open", "ask")), "")

    # this month
    m_first, m_last = month_bounds(on)
    month = iso[:7]
    got = sum((money(t["amount"]) for t in txs if t["type"] == "income" and t["date"][:7] == month), Decimal(0))
    base = got if got > 0 else income
    target = save_target(prof, base)
    old = old_dues(accounts, txs, kinds)
    old_paid = sum((old[t["id"]] for t in txs if t["date"][:7] == month and t["id"] in old), Decimal(0))
    done = set_aside(txs, dest, month, old)
    spent = sum((money(t["amount"]) for t in txs if t["type"] == "expense" and t["date"][:7] == month), Decimal(0))
    emi_paid = sum((money(t["amount"]) for t in txs if t["type"] == "transfer" and t["date"][:7] == month
                    and kinds.get(t["to_account"]) == "loan"), Decimal(0))
    split, bills_left = [], Decimal(0)
    auto = Decimal(0)
    for rec in r["recurring"]:
        if not fw.active(rec) or not rec["next_due"] or rec["next_due"] > m_last.isoformat():
            continue
        amt = money(rec["amount"])
        if rec["type"] == "transfer" and rec["to"] in dest:
            split.append({"key": "auto", "name": rec["name"], "to": rec["to"], "amount": str(q(amt)), "auto": True})
            auto += amt
        elif rec["type"] == "expense" or (rec["type"] == "transfer" and kinds.get(rec["to"]) == "loan"):
            bills_left += amt
    free = max(Decimal(0), target - done - auto)
    ef_to = ef[0] if ef else ""

    def give(key, name, to, want):
        nonlocal free
        amt = q(min(free, max(want, Decimal(0))))
        if amt > 0:
            split.append({"key": key, "name": name, "to": to, "amount": str(amt), "auto": False})
            free -= amt
        return amt

    given = give("starter", TITLE["starter"], ef_to, starter_t - ef_have if costs > 0 else Decimal(0))
    for c in cards:
        give("debt", f"Pay off {c['name']}", c["name"], money(c["carried"]))
    give("full", TITLE["full"], ef_to, full_t - ef_have - given if costs > 0 else Decimal(0))
    for g in sorted(goal_rows, key=lambda g: g["date"]):
        if g["status"] != "done":
            give("goal", g["name"], g["accounts"][0] if g["accounts"] else "",
                 money(g["need"]) - money(g["monthly"]))
    invest_to = next((n for n in by_name if classes[n] in fw.INVEST and n not in linked and n not in ef), "")
    give("freedom", corpus["name"] if corpus else "Investing", invest_to, free)

    kept = max(target, done)
    left = max(Decimal(0), target - done)
    by_plan = base - kept - spent - emi_paid - bills_left - old_paid
    # never more than is really there: bank, cash and wallets (not pots), less card dues, bills still
    # due and what's still to set aside; before income arrives, what you expect counts too
    spending = [n for n in by_name if classes[n] == "cash" and kinds[n] not in DEST_TYPES and n not in dest]
    available = (sum((value[n] for n in spending), Decimal(0)) + (base if got <= 0 else Decimal(0))
                 - sum((max(Decimal(0), -value[n]) for n in by_name if kinds[n] == "card"), Decimal(0))
                 - bills_left - left)
    safe = min(by_plan, available)
    short = by_plan - max(safe, Decimal(0)) if by_plan > 0 else Decimal(0)
    days_left = (m_last - on).days + 1
    per_day = q(safe / days_left) if safe > 0 else Decimal(0)

    # months in a row you set aside the full amount
    streak = 0
    for k in range(0, 25):
        m = fw.add_months(m_first, -k, 1)
        mk = m.isoformat()[:7]
        if mk < first[:7]:
            break
        inc = sum((money(t["amount"]) for t in txs if t["type"] == "income" and t["date"][:7] == mk), Decimal(0))
        ok = inc > 0 and set_aside(txs, dest, mk, old) >= save_target(prof, inc)
        if ok:
            streak += 1
        elif k > 0 and inc > 0:
            break

    return {
        "income": str(q(income)), "income_from": "you" if prof.get("income") else "ledger" if income > 0 else "none",
        "costs": str(q(costs)), "costs_from": costs_from,
        "tracked_days": tracked, "save": prof.get("save") or DEFAULT_SAVE, "months": months, "family": family,
        "dependents": dependents, "work_health": prof.get("work_health", ""),
        "emergency": ef, "emergency_have": str(q(ef_have)),
        "steps": steps, "current": current, "cards": cards, "loans": loans,
        "goals": [{"id": g["id"], "name": g["name"], "status": g["status"], "need": g["need"],
                   "monthly": g["monthly"], "date": g["date"]} for g in goal_rows],
        "month": {"month": month, "income": str(q(got)), "expected": got <= 0, "target": str(q(target)),
                  "set_aside": str(q(done)), "left": str(q(left)), "split": split,
                  "spent": str(q(spent)), "emi_paid": str(q(emi_paid)), "bills_left": str(q(bills_left)),
                  "old_paid": str(q(old_paid)), "available": str(q(available)), "short": str(q(short)),
                  "safe": str(q(safe)), "per_day": str(per_day), "days_left": days_left},
        "streak": streak,
        "profile": prof,
    }


# ============================================================ words

def action(p, s):
    """What to do for a step, in one line."""
    k, gap = s["key"], money(s["gap"])
    ef = " / ".join(p["emergency"]) or "an account just for emergencies"
    if s["status"] == "done":
        return {"starter": "Done. Keep it for emergencies only.",
                "health": f"Done: {fmt(money(s['have']))} of cover. Review it every 2-3 years.",
                "term": f"Done: {fmt(money(s['have']))} of cover.",
                "debt": "No card debt carried. Keep paying the full bill each month.",
                "full": f"Done: {p['months']} months of costs set aside.",
                "invest": "On track. Raise your SIPs by about 10% a year."}[k]
    if s["status"] == "skip":
        return "Not needed while nobody depends on your income."
    if k in ("starter", "full") and s["status"] == "ask":
        return "Add your spending for a few weeks, or tell Kharcha what a month costs you."
    if k == "starter":
        return f"Move {fmt(gap)} more into {ef} (1 month of costs)."
    if k == "health":
        have = money(s["have"])
        who = "you" if p["family"] <= 1 else f"your family of {p['family']}"
        return (f"Top up your cover by {fmt(gap)}." if have > 0 else
                f"Buy your own health cover of {fmt(money(s['target']))} for {who}.")
    if k == "term":
        if s["status"] == "ask":
            return ("Tell Kharcha your monthly income to size it." if p["dependents"] == "yes" else
                    "Does anyone depend on your income? fin.py plan set dependents=yes (or no)")
        return f"Get a term plan of about {fmt(money(s['target']))} (10x a year's income, plus loans)."
    if k == "debt":
        return f"Pay {fmt(money(s['target']))} of carried card balance."
    if k == "full":
        return f"Grow {ef} by {fmt(gap)} to {p['months']} months of costs."
    if k == "invest":
        return (f"Put {fmt(gap)} a month towards your goals." if gap > 0 else
                "Set your financial freedom goal so Kharcha can size your SIPs.")
    return ""


def cmd_plan(a):
    if getattr(a, "action", None) == "set":
        if not a.pairs:
            sys.exit("Usage: fin.py plan set income=50000 costs=30000 family=2 dependents=yes "
                     "save=20% months=6 emergency='Emergency FD' work_health=300000")
        updates = {}
        for pair in a.pairs:
            if "=" not in pair:
                sys.exit(f"Use key=value, not {pair!r}")
            k, v = pair.split("=", 1)
            updates[k] = v
        prof = save_profile(updates)
        print("Saved: " + (", ".join(f"{k}={v}" for k, v in prof.items()) or "(all defaults)"))
        return
    p = plan()
    m = p["month"]
    print("Your money plan\n")
    src = {"you": "", "ledger": " (from your entries)", "income": " (assumed equal to income until you've tracked a month)", "none": ""}
    print(f"Income {fmt(money(p['income']))}/month{src[p['income_from']]} · "
          f"costs {fmt(money(p['costs']))}/month{src[p['costs_from']]}")
    if p["tracked_days"] < 28 and p["costs_from"] != "you":
        days = p["tracked_days"]
        print(f"  {days} day{'s' if days != 1 else ''} of entries so far; "
              "`fin.py plan set costs=…` makes the plan exact.")
    print()
    month_name = date.fromisoformat(m["month"] + "-01").strftime("%B")
    rule = f"{p['save']} of income" if p["save"].endswith("%") else "your fixed amount"
    if money(m["target"]) <= 0:
        print(f"{month_name}: add your income (or `fin.py plan set income=…`) to see what to set aside.")
    else:
        print(f"{month_name}: set aside first {fmt(money(m['target']))} ({rule})"
              + (", from the income you expect" if m["expected"] else ""))
    if money(m["set_aside"]) > 0:
        print(f"  Set aside so far: {fmt(money(m['set_aside']))}" +
              (" ✓" if money(m["left"]) <= 0 else f", {fmt(money(m['left']))} to go"))
    for x in m["split"]:
        to = f" → {x['to']}" if x["to"] else ""
        print(f"  {fmt(money(x['amount'])):>12}  {x['name']}{to}{' (automatic)' if x['auto'] else ''}")
    if money(m["old_paid"]) > 0:
        print(f"  Old dues paid: {fmt(money(m['old_paid']))} (owed before you started tracking)")
    safe = money(m["safe"])
    if money(m["target"]) <= 0 and safe == 0:
        pass
    elif safe > 0:
        print(f"  Safe to spend: {fmt(safe)} ({fmt(money(m['per_day']))} a day for {m['days_left']} days)")
    else:
        print(f"  Over plan by {fmt(-safe)} this month: spend less or set aside less.")
    if money(m["short"]) > 0:
        print(f"  Your bank, cash and wallets hold {fmt(max(Decimal(0), money(m['available'])))} once card dues, "
              f"bills and saving still to do are taken off, so that's the limit ({fmt(money(m['short']))} "
              "the plan expected isn't there).")
    if p["streak"]:
        print(f"  Streak: {p['streak']} month{'s' if p['streak'] != 1 else ''} of paying yourself first")
    print()
    mark = {"done": "✓", "skip": "–", "open": " ", "ask": "?"}
    for i, s in enumerate(p["steps"], 1):
        now = "→" if s["key"] == p["current"] else mark[s["status"]]
        print(f" {now} {i} {TITLE[s['key']]:<24} {action(p, s)}")
    cur = next((s for s in p["steps"] if s["key"] == p["current"]), None)
    if cur:
        print(f"\nWhy {TITLE[cur['key']].lower()} now: {WHY[cur['key']]}")
    for x in p["loans"]:
        print(f"\nLoan {x['name']}: {fmt(money(x['owed']))} owed. If its rate is above ~10% (personal and car loans "
              "usually are), prepay it before investing more than your SIPs.")
    print(f"\n{NOTE}")


def register(sub):
    s = sub.add_parser("plan", help="what to do with your money next (set: your income, costs, family…)")
    s.add_argument("action", nargs="?", choices=["show", "set"], default="show")
    s.add_argument("pairs", nargs="*", help="set: key=value, e.g. income=50000 dependents=no save=10000")
    s.set_defaults(func=cmd_plan)
