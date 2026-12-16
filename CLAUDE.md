# Personal finance ledger (offline)

This folder is the user's personal finance record. Keep everything local: never upload, sync or send this data anywhere.

## Recording entries

- Always write through `python3 fin.py ...` rather than editing the CSVs by hand, so ids, backups and name matching stay consistent. See README.md for the commands.
- When the user mentions money spent, received or moved, record it straight away. Ask only when something you cannot guess is missing (the amount, or which account if they have several and it's unclear).
- Date: use today unless the user says otherwise ("yesterday", "on the 3rd"). Convert to YYYY-MM-DD.
- Category: reuse an existing category where one fits (check `python3 fin.py list` or `data/transactions.csv`) instead of making near-duplicates.
- If the account doesn't exist yet, ask for its current balance, then `python3 fin.py account add`.
- After saving, repeat the saved line back to the user briefly so they can catch mistakes. Fix mistakes with `delete` + `add`.

## Bank SMS inbox

- Bank SMS shared to the Kharcha Android app (it has no SMS permission) land in `data/inbox.csv` as drafts. The user reviews them in the app or on the phone page (`python3 fin.py serve`), and `python3 fin.py inbox` lists the pending ones.
- Don't save inbox drafts into the ledger on the user's behalf unless they ask. The review step exists so they can confirm each one.
- The Kharcha app can also add, edit and delete entries, set budgets and add accounts, and manage investments, FDs, SIPs, insurance and goals. Its changes arrive through `fin_app.py` (logged in `data/app_ops.csv`) and go through the same `fin.py` commands, so the CSVs stay the single source of truth.

## Investments, FDs, SIPs, insurance and goals

- These live in `fin_wealth.py` and its files (`values.csv`, `fds.csv`, `recurring.csv`, `policies.csv`, `goals.csv`). Write them only through `fin.py` too: `value`, `account type`, `recur`, `fd`, `policy`, `goal`. See README.md.
- Money into an investment, FD or loan is a transfer (e.g. Bank → Zerodha), never an expense.
- When the user says an investment is worth some amount, record it with `fin.py value`.
- When the user says a SIP, EMI or premium went through, use `fin.py recur paid <id>` (check `fin.py recur` for the id) so the schedule moves on, rather than a plain `add`.
- For "how am I doing" questions, use `wealth`, `due` and `goals`. For "what should I do with my money", use `plan`.
- The money plan's answers (income, costs, how much to set aside, family, dependents, emergency account) live in `data/plan.csv`: change them with `fin.py plan set key=value`, and only when the user tells you the value.

## Answering questions

Use `summary`, `accounts`, `list` and `budget`, or read the CSVs directly for anything those don't cover.
