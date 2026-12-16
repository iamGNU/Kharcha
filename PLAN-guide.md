# Kharcha 4.5: honest safe-to-spend, charts you can tap, a guided start

## 1. Safe to spend that matches your real money

**Problem.** The ring could say far more was safe to spend than the bank and cash accounts held. Paying an old
card bill and a broker's negative balance (both owed before tracking began) came out of the
month's salary, but the ring never counted them.

**Fix (same rules in `fin_plan.py` and `Plan.java`, checked by the parity test):**

- **Old dues paid**: money paid this month towards a debt an account already had when you started tracking
  (it was added with a balance below zero). Payments clear that old debt first. Loans are left out because
  their EMIs are already counted. A payment like this is no longer counted as "set aside" either, so the
  a payment to a broker's negative balance stops looking like an investment.
- **Never more than you have**: Safe to spend is capped at the money in your spending accounts (bank, cash,
  wallet), less card dues, bills still due this month, and what you still have to set aside. Before your
  income arrives, the expected income counts too.
- When the cap applies, the difference is shown as **Not in your accounts**: money the plan expected to be
  there that isn't (spent in an earlier month, or not added yet).

The ring now has up to seven parts: Set aside, To set aside (striped), Spent, Bills due (striped), Old dues
(grey), Not in your accounts (the empty track) and Safe to spend. The new grey was checked with the dataviz
validator against the three ring colours in light and dark mode.

## 2. Charts you can tap

| Chart | Tap / drag |
|---|---|
| Home ring | Tap a slice or its row in the key: the others fade, the middle shows that part's exact amount and share, and a line below explains it. Tap again to go back. |
| What you own (Wealth) | Same: tap a slice or row to see its amount and share. |
| Net worth line (Wealth) | Touch and drag: a marker follows your finger with the month and amount. |
| Month by month (Home) | Drag across the bars to scrub; lift to open that month (tap still works). |
| Your path (Home) | Tap a step's icon to open that step's page. |

Key rows are buttons for TalkBack and say what a tap does.

## 3. A guided start

New installs go from **Start** straight into a short guide. Existing users get a Home card,
**Get your money plan**, which they can start or put off, and the Plan tab gets **Go through the setup
questions again**.

Each screen explains one idea in plain words, then asks one or two questions:

1. **The six steps**: the path picture and one line for each step, in order.
2. **Income**: monthly take-home, and whether it's steady (6-month emergency fund) or changes (9 months).
3. **Costs**: what a normal month costs. It shows what's left over, and you can skip it ("Not sure").
4. **Your money now** (only when there are no accounts yet): bank balance, cash, and any unpaid card bill.
5. **Emergency fund**: what it is and your first target (1 month of costs). Where it's kept now: an existing
   account, a new "Emergency fund" account with what's in it, or "Not yet, start one".
6. **Family**: who your health cover must cover, and whether anyone depends on your income.
7. **Health insurance**: why your own policy matters. Your own policy, from work only, both, or none, plus
   the cover amounts.
8. **Term insurance** (only if someone depends on you): have one or not, plus the cover.
9. **Pay yourself first**: 10%, 20% or 30% (shown in ₹), or a fixed amount. It suggests a lower share when
   costs leave little room.
10. **Your plan**: the six steps with your own numbers, which one to do now and why, and this month's
    "set aside first" and safe to spend.

Answers are saved through the existing changes (accounts, plan answers, policies). They stay on the phone,
or go to `fin.py` on the laptop in the same way.

## Rules kept

- No new permissions, nothing online, no AI: fixed rules only.
- Only kinds of products are named (term plan, FD, index fund), never a company.
- Status colours always come with words, and red is only for real problems.

## Checks before shipping

- Parity test with a new scenario (old card debt, negative investment balance, the cap kicking in), plus the
  six existing ones.
- A real ledger's numbers checked by hand against `fin.py plan`.
- Emulator with made-up data: a fresh install running the guide end to end (skip, back, every answer
  type), an existing user's card, tapping every chart, light and dark, no crashes.
