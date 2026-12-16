# Kharcha: the complete plan

Goal: one calm app that answers four questions at a glance, without the user doing bookkeeping.

1. **Where did my money go this month?** (spending, budgets)
2. **What's coming up?** (SIPs, premiums, EMIs, FD maturities, renewals)
3. **What do I own and owe?** (net worth, investments, FDs, insurance)
4. **Am I on track?** (goals, and the final "financial freedom" corpus)

## Principles

- **One source of truth.** The CSV files on the laptop, written only through `fin.py`. The app keeps a copy for offline use and sends its changes back, as it does now.
- **Everything is an account.** An FD, a mutual fund, PPF or a credit card is an account. Money moving into it is a transfer, so net worth, history and balances keep working with no special cases. Extra details (FD rate, latest market value, policy cover) sit in small side files keyed by account name.
- **The maths lives in one place.** Python (`fin_wealth.py`) computes FD interest, market values, goal projections and what's due. The CLI prints it and the app shows it. The app only adjusts for changes it hasn't synced yet.
- **Nothing is recorded behind the user's back.** A due SIP shows up as "due" with a one-tap **Paid** button. It's only recorded when the user confirms, same as reviewing bank SMS.
- **Minimal design.** Four tabs. Each screen leads with one big number, then a short list. No charts beyond one net-worth line and one allocation bar. Details appear only when you tap.
- **Private, and within the rules.** Nothing leaves home Wi-Fi. No internet price feeds: investment values come from what you type (a 10-second monthly update from Kite/CAMS). Bank SMS can be shared into the app, so it works without the SMS permission Play Protect blocks.

## What it tracks

| Thing | Stored as | What the app shows |
|---|---|---|
| Spending, income, transfers | `transactions.csv` (as now) | Month totals, budgets, history |
| Bank, cash, wallet | account | Balance |
| Credit card, loan | account (negative) | What you owe |
| Money lent | account (`receivable`) | Owed to you |
| Mutual funds, stocks, NPS, gold | account + `values.csv` (date, value) | Current value, invested, gain % |
| PPF, EPF | account + `values.csv` | Current value |
| FD / RD | account + `fds.csv` (principal, rate, start, maturity, compounding) | Value today (interest accrued), maturity amount and date |
| SIPs, RD instalments, premiums, EMIs, bills, salary | `recurring.csv` (amount, from, to/category, every, day, start, end, last paid) | "Coming up" list with **Paid** |
| Insurance (health, term, vehicle…) | `policies.csv` (type, insurer, cover, premium, renews, members) | Total cover by type, renewal dates |
| Goals | `goals.csv` (target in today's ₹, date, inflation, expected return, linked accounts) | Progress, monthly amount needed, on track or not |
| Financial freedom | `goals.csv` row of kind `corpus` (age, retire age, monthly expenses, returns) | Corpus needed, have, monthly SIP needed, freedom age |
| Net worth history | computed from transactions + values | 12-month line |

**How investment values work.** "Invested" is the account's book balance: the money moved in, minus the money moved out. "Value" is the latest figure you entered plus any money moved in since then. Gain is value minus invested.

**How goals work.** A goal's target is grown by inflation to its date. Its money is the current value of its linked accounts. The monthly amount it gets is the recurring transfers into those accounts. The monthly amount it needs comes from the standard SIP future-value formula. The result is "On track", or "Needs ₹X more a month".

**Financial freedom.** Today's monthly expenses (from the last 3 months of the ledger, editable) are inflated to retirement age. The corpus needed is what funds those expenses, still rising with inflation, until the life-expectancy age, at a post-retirement return. The goal uses every investment not linked to another goal.

## Screens (4 tabs + one button)

- **Home:** this month (spent, income, saved %), **Coming up** (next 30 days: SIPs, premiums, FD maturities, renewals, each with **Paid** or **Done**), the bank-SMS review nudge, budgets.
- **Activity:** bank SMS to review at the top, then all entries with search. Tap an entry to edit or delete it.
- **Wealth:** net worth with a 12-month line, one allocation bar (Equity · Debt · Cash · Gold), then sections: Cash & bank · Investments · Fixed deposits · Owed to you · You owe · Insurance. Tap anything for its detail page (update value, see entries, edit details).
- **Goals:** a Financial freedom card at the top, then each goal with a progress bar and "₹X/month needed".
- **+ button:** a new entry on Home and Activity, an "add" sheet on Wealth (account, investment, FD, insurance, SIP/recurring), a new goal on Goals.
- Reminders: a daily on-phone check that notifies about items due today, FD maturities within 7 days and policy renewals within 15 days. This uses the notification permission only, not a restricted one.

## Build phases

1. **Laptop data and CLI:** `fin_wealth.py` with the new files and maths. New `fin.py` commands: `account type`, `value`, `fd`, `recur`, `policy`, `goal`, `wealth`, `goals`, `due`. Test them on a scratch copy.
2. **App API:** `/api/state` gains the new lists plus the computed wealth, due and goals. `/api/ops` gains a kind for each new action.
3. **App:** the four-tab structure, Coming up with Paid, the Wealth tab and detail pages, the Goals tab, add forms, share-a-bank-SMS-to-Kharcha, and reminders.
4. **Test and ship:** emulator flows offline and online, five screen setups and dark mode, README and CLAUDE.md, build the APK.
5. **Later, if wanted:** tax-saving tracker (80C/80D) for the old regime, monthly trend bars, CSV/PDF export, parsing SIP-allotment SMS from CAMS/KFintech.

## Status

- [x] Phase 1: `fin_wealth.py` and the new `fin.py` commands, tested on a scratch copy
- [x] Phase 2: `/api/state` has `wealth`, `/api/ops` has the wealth changes
- [x] Phase 3: four tabs (Home with Coming up, Activity, Wealth, Goals), forms for SIP/EMI/bill, FD, insurance, investment, goal and financial freedom; Share → Kharcha; daily reminders. The same sums in `Wealth.java`, so it works offline.
- [x] Phase 4: tested on an emulator against a scratch copy (offline changes sync exactly once, numbers match `fin.py`, five screen setups plus dark mode); README and CLAUDE.md updated; Kharcha 3.0 built.
