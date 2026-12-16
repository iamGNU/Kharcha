# Kharcha 4.4: easier to use

4.3 turned rows of numbers into pictures. 4.4 makes the everyday jobs quicker and the screens easier to understand.

## What people do most, and what gets in the way

| Job | Today | Fix |
|---|---|---|
| Add an entry | Type amount, type or pick category, pick account, every time, even for the same metro ride | **Again** row of your usual entries, one tap fills the form; category chips with icons; the account you last used for that category is picked for you |
| Know it saved | The form just closes | A short **Saved: ₹112 · Travel · Bank** note at the bottom (and **Deleted …**) |
| "Can I spend today?" | Only a per-day figure inside the ring | A **Today** line under the ring: spent today against today's share, with a small bar |
| Understand the ring | Words like "To set aside" with no explanation | **What do these mean?** opens a plain-language explanation of each part |
| "Where did my Food money go?" | Tapping a category only opens its budget | Tapping a category opens its entries for that month, with the budget button there |
| Long Home screen | Every category listed | Top 5 categories, then **Show all** |
| Scan Activity | Only dates between entries | Each day shows what you spent that day; filter chips **All · Spent · Received · Moved** |
| Goals | Red **Behind** on almost every goal, which reads as failure | **Not started** (grey) or **Needs more** (amber); red only for real problems |
| Sync after the laptop's address changes | Only Disconnect, which loses waiting changes | Tap the sync line to find the laptop, or **Change laptop address** (done in 4.3.1) |

## Rules kept

- Exact amounts in entries, forms and pay buttons; short amounts in summaries.
- Colours: blue / orange / aqua for charts (validated); status colours only with words or icons.
- No new permissions. The Plan numbers still match `fin.py plan` (parity test).

## Check before shipping

- Emulator with the made-up ledger: Home, Activity filters, drill-down, Again, Today line, goals, light and dark, a brand-new empty phone.
- Parity test passes; no crashes in the log.
