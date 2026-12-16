# Kharcha money coach: plan

Goal: Kharcha acts like a careful finance person. You enter income and spending; it tells you
exactly what to do with your money next, using fixed rules (no AI, no internet), the same in the
app and in `fin.py`.

## The ladder (decided 2026-12-13: split the emergency fund)

1. **Starter emergency fund**: 1 month of costs, kept where you can reach it the same day.
2. **Health insurance**: your own policy, even if work covers you (that cover ends with the job).
   Aim: ₹10 lakh for one person; ₹25 lakh for a family (₹10 lakh base plus a super top-up).
3. **Term insurance**, only if someone depends on your income: about 10× yearly take-home, plus
   any loans. A plain term plan, not endowment, money-back or ULIP.
4. **Clear costly debt**: credit-card balances carried past the bill (cards charge 30–48% a year).
   Loans are listed with a note: prepay ones above ~10% before investing extra.
5. **Full emergency fund**: 6 months of costs (you can change the number of months).
6. **Invest for your goals**: each goal's monthly amount, by date, then the rest towards financial
   freedom. Short goals (<3 years) stay safe (FD/RD); long ones (7+ years) can be in equity.

## Every month: pay yourself first

- **Set aside first**: 20% of income by default, or your own fixed amount (e.g. ₹10,000).
  SIPs and RDs that already run count towards it.
- The rest of the amount is split down the ladder: starter fund → card debt → full fund →
  goals by date → freedom. Each line names an account and an amount, with a one-tap "Move".
- **Safe to spend** = income − set aside − spent − EMIs − bills still due this month, shown per
  day for the rest of the month.
- **Streak**: months in a row you set aside the full amount.

## What it needs from you ("About you", all optional)

Monthly take-home (else: average of recent months' income), monthly costs (else: average
spending), people your health cover must cover, whether anyone depends on your income, how much
to set aside, which account holds the emergency fund (else: an emergency goal's account, or an
account with "emergency" in its name), and any health cover from work.

## Rules we keep

- Only kinds of products are named (savings account, sweep-in FD, liquid fund, term plan, index
  fund), never a specific fund, insurer or company. Picking particular securities for someone is
  regulated investment advice in India (SEBI), and the app stays on the education side of that line.
- Every step says why, in a sentence or two, and the app shows a line that this is general guidance.
- Everything stays on the device or in `data/`; nothing is sent anywhere.

## Where it lives

- `fin_plan.py` (the rules) + `data/plan.csv` (your answers); `fin.py plan` and `fin.py plan set`.
- App: `Plan.java` (the same rules, checked against `fin_plan.py` on the same data). The Goals tab
  becomes **Plan**: the foundation steps join your goals on the path to financial freedom. Home
  gets a "Set aside first" card with safe-to-spend and the next step.
- The plan travels with sync (`plan_save` op) and with phone backups (`plan.csv`).
- After changing the rules in either place, run `android/test/plan-parity/run.sh`: it builds six
  made-up ledgers in a temporary folder and checks both engines give the same numbers.

## Stages

- [x] 1. Rules engine (Python + Java, parity-tested), `fin.py plan`, About-you form, Plan tab
      path, Home card, Move buttons, step pages with why and tips. (v4.2, 2026-12-13)
      Checked: both engines give identical numbers on 6 sample ledgers; on the emulator: pick and
      create the emergency account, Move fills a transfer, About you saves, dependents yes/no,
      backups carry plan.csv and fin.py reads it; `plan_save` from the app applies on the laptop.
      Rule added while testing: until a month is tracked, costs are assumed to equal income
      (one day of spending scaled to a month gave silly targets).
- [ ] 2. Habits: payday reminder when income lands, month-end review, "Can I afford this?" check.
- [ ] 3. Phone page (fin_web) card; yearly prompts (step up SIPs by 10%, review cover).
