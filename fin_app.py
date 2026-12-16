"""JSON API for the Kharcha Android app.

The phone keeps a private copy of what /api/state returns, so it works away from home.
Changes made on the phone arrive later as "ops" through /api/ops. Each op is applied once
(retries return the stored result) through the same fin.py commands as everything else.
"""
import time
from datetime import datetime

import fin
import fin_plan
import fin_sms
import fin_wealth

OPS_LOG = fin.DATA / "app_ops.csv"
OPS_FIELDS = ["op_id", "at", "kind", "ok", "message"]
INBOX_KEYS = ["id", "received", "sender", "body", "type", "amount", "account", "to_account",
              "category", "description", "date", "last4", "note"]


def app_state():
    import fin_web
    cfg = fin.config()
    return {
        "server_id": fin_web.server_id(),
        "currency": cfg.get("currency", ""),
        "grouping": cfg.get("number_grouping", ""),
        "default_account": cfg.get("default_account", ""),
        "accounts": fin.read(fin.ACCOUNTS, fin.ACC_FIELDS),
        "transactions": fin.read(fin.TX, fin.TX_FIELDS),
        "budgets": fin.read(fin.BUDGETS, fin.BUD_FIELDS),
        "inbox": [{k: r[k] for k in INBOX_KEYS} for r in fin_sms.pending()],
        "sms_accounts": cfg.get("sms_accounts", {}),
        "wealth": {**fin_wealth.report(), "plan": fin.read(fin_plan.PLAN, fin_plan.PLAN_FIELDS)},
        "generated": datetime.now().isoformat(timespec="seconds"),
    }


def _s(v):
    return "" if v is None else str(v).strip()


def _apply(op):
    import fin_web
    kind = op.get("kind")
    f = op.get("fields") or {}
    if kind == "add":
        t = _s(f.get("type"))
        if t not in fin.TYPES:
            return False, "Unknown entry type."
        if not _s(f.get("account")):
            return False, "Pick an account."
        return fin_web.run(fin.cmd_add, type=t, amount=_s(f.get("amount")),
                           category=_s(f.get("category")) or None,
                           description=_s(f.get("description")) or None,
                           account=_s(f.get("account")),
                           to=_s(f.get("to")) or None if t == "transfer" else None,
                           date=_s(f.get("date")) or None)
    if kind == "delete":
        tid = _s(f.get("id"))
        if not tid.isdigit():
            return False, "Bad entry id."
        return fin_web.run(fin.cmd_delete, id=int(tid))
    if kind == "review":
        data = {k: _s(v) for k, v in f.items()}
        data["remember"] = "1" if f.get("remember") else ""
        return fin_web.review(data)
    if kind == "budget":
        cat = _s(f.get("category"))
        amt = _s(f.get("amount"))
        if not cat:
            return False, "Budget needs a category."
        if not amt or fin.money(amt) <= 0:
            return fin_web.run(fin.cmd_budget, action="remove", category=cat, amount=None)
        return fin_web.run(fin.cmd_budget, action="set", category=cat, amount=amt)
    if kind == "account_add":
        name = _s(f.get("name"))
        if not name:
            return False, "Account needs a name."
        return fin_web.run(fin.cmd_account_add, name=name, type=_s(f.get("type")) or "bank",
                           opening=_s(f.get("opening")) or "0", date=None)
    if kind == "plan_save":
        return fin_web.run(lambda a: fin_plan.save_profile({k: f[k] for k in fin_plan.KEYS if k in f}))
    w = WEALTH_OPS.get(kind)
    if w:
        func, keys = w
        args = {k: (_s(f.get(k)) or None) for k in keys}
        for k in ("skip", "attach", "replace"):
            if k in keys:
                args[k] = bool(f.get(k))
        return fin_web.run(func, **args)
    return False, f"Unknown change '{kind}'."


# change kind -> (function, the fields it reads)
WEALTH_OPS = {
    "value": (fin_wealth.save_value, ["account", "value", "date"]),
    "account_type": (fin_wealth.set_account_type, ["name", "type"]),
    "recur_save": (fin_wealth.save_recurring, ["id", "name", "amount", "every", "day", "account", "to",
                                               "type", "category", "kind", "start", "end", "policy"]),
    "recur_paid": (fin_wealth.recurring_paid, ["id", "date", "amount", "skip"]),
    "recur_remove": (lambda a: fin_wealth.remove_row(fin_wealth.RECUR, fin_wealth.REC_FIELDS, a.id,
                                                     "recurring payment"), ["id"]),
    "fd_save": (fin_wealth.save_fd, ["name", "principal", "rate", "start", "maturity", "compounding",
                                     "payout", "source", "kind", "attach"]),
    "fd_close": (fin_wealth.close_fd, ["name", "to", "date", "amount"]),
    "policy_save": (fin_wealth.save_policy, ["id", "name", "type", "insurer", "number", "cover", "premium",
                                             "every", "renews", "account", "members", "notes"]),
    "policy_remove": (lambda a: fin_wealth.cmd_policy(fin_wealth.fin_ns(action="remove", id=a.id)), ["id"]),
    "goal_save": (fin_wealth.save_goal, ["id", "kind", "name", "target", "date", "accounts", "inflation",
                                         "ret", "age", "retire", "life", "expense", "post", "notes", "replace"]),
    "goal_remove": (lambda a: fin_wealth.remove_row(fin_wealth.GOALS, fin_wealth.GOAL_FIELDS, a.id, "goal"),
                    ["id"]),
}


def apply_ops(ops):
    """Apply each op once, in order. Returns [{op_id, ok, message}]."""
    log = fin.read(OPS_LOG, OPS_FIELDS)
    done = {r["op_id"]: r for r in log}
    results = []
    for op in ops[:500]:
        if not isinstance(op, dict):
            continue
        oid = _s(op.get("op_id"))[:64]
        if not oid:
            continue
        if oid in done:
            r = done[oid]
            results.append({"op_id": oid, "ok": r["ok"] == "1", "message": r["message"]})
            continue
        try:
            ok, msg = _apply(op)
        except Exception as e:          # never let one bad change stop the rest
            ok, msg = False, f"Couldn't apply this change ({e.__class__.__name__})."
        if ok:
            print(f"Kharcha: {msg}", flush=True)
        row = {"op_id": oid, "at": time.strftime("%Y-%m-%d %H:%M:%S"), "kind": _s(op.get("kind")),
               "ok": "1" if ok else "0", "message": msg}
        log.append(row)
        done[oid] = row
        results.append({"op_id": oid, "ok": ok, "message": msg})
    if results:
        fin.write(OPS_LOG, OPS_FIELDS, log)
    return results
