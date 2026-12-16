# My Finances (offline)

Everything is stored in this folder as plain CSV files. There is no cloud, no account, and no internet needed. You can open any of the files in LibreOffice Calc, Excel or a text editor.

## Where things are

| File | What it holds |
|---|---|
| `data/transactions.csv` | Every expense, income and transfer |
| `data/accounts.csv` | Your accounts (cash, bank, card…) and their opening balances |
| `data/budgets.csv` | Monthly spending limits per category |
| `data/values.csv` | What your investments were worth on the dates you checked (mutual funds, stocks, PPF…) |
| `data/fds.csv` | Fixed deposit details: amount, rate, start and maturity |
| `data/recurring.csv` | SIPs, RDs, EMIs, insurance premiums, bills and salary, and when each was last paid |
| `data/policies.csv` | Insurance policies: cover, premium, renewal date, who is covered |
| `data/goals.csv` | Goals, and your financial freedom (retirement) plan |
| `data/plan.csv` | Your answers for the money plan: income, costs, how much to set aside, family, dependents |
| `config.json` | Currency label and default account |
| `backups/` | Automatic daily copy of each file, taken before the first change that day |
| `fin.py` | The tool that adds entries and shows reports |
| `fin_web.py` | The phone page started by `fin.py serve` |
| `fin_sms.py` | Turns bank SMS shared from the app into draft entries |
| `fin_wealth.py` | Investments, FDs, SIPs, insurance and goals: the files above and all the sums |
| `fin_plan.py` | The money plan: what to do with your money next, by fixed rules (the app has the same rules) |
| `PLAN-coach.md` | How the money plan was designed, and what's still to come |
| `PLAN.md` | The plan Kharcha was built from |
| `fin_app.py` | What the Kharcha app talks to: sends it your finances and applies changes made on the phone |
| `data/inbox.csv` | Shared bank SMS drafts waiting for review, plus ones you saved or skipped |
| `data/app_ops.csv` | Log of changes the app sent, so a change sent twice is only applied once |
| `android/` | The Kharcha app: `Kharcha.apk` to install, its source, and `build.sh` to rebuild it |
| `android/signing/` | Your private key for signing the app. Keep it, and don't share it: updates must be signed with the same key |

## Ways to record things

1. **Ask Claude** in this folder, e.g. *"spent 450 on groceries today from my card"*. Claude records it with `fin.py`.
2. **Run it yourself** in a terminal opened in this folder:

```bash
python3 fin.py add expense 450 Groceries "Weekly shop" --account Card
```

3. **From your phone** on home Wi-Fi. See below.
4. **With the Kharcha Android app**: add entries, review bank SMS you share to it (it fills them in), track investments, FDs, SIPs, insurance and goals, even away from home. See below.

## Phone page (home Wi-Fi only)

```bash
python3 fin.py serve
```

- The first time, it asks you to choose a PIN. Only a scrambled hash is saved in `config.json`. To change the PIN later, run `python3 fin.py serve --set-pin`.
- It prints an address like `http://192.168.29.115:8000`. Open that on your phone, typing the `http://` part yourself, then enter the PIN and use the browser's **Add to Home Screen** so it opens like an app.
- From the phone you can add expenses, income and transfers, delete mistakes, and see balances, this month's totals and recent entries.
- The phone writes straight into this folder through `fin.py`. There's only one copy, so there's nothing to sync and nothing goes to the internet.
- It only answers devices on your home network. After 5 wrong PINs it locks for 10 minutes. The phone stays unlocked for 30 days or until you press **Lock** or restart the server.
- It only works while this computer is on and the command is running. Press Ctrl+C to stop it.
- **If the phone can't connect:**
  - Make sure the address starts with `http://`, not `https://`. Phone browsers often switch to https on their own. If the browser warns that the page isn't secure, choose to continue. When this happens, the terminal shows a "tried https://" line.
  - If the terminal shows nothing at all when the phone tries, the firewall is blocking it. Allow your home network once with: `sudo ufw allow from 192.168.29.0/24 to any port 8000 proto tcp`. Use the first three numbers of the printed address in place of `192.168.29`.
- The connection is plain HTTP, so only use it on your own Wi-Fi, never on public Wi-Fi.

## Kharcha 5 (the current app)

`android5/Kharcha.apk` is the app to install: version 5.1, the redesign from `PLAN-redesign.md`. It updates straight
over 4.5 and keeps your data and laptop link. It uses the same money rules and sync as before (it compiles those
files from `android/src`), with new screens. Rebuild with `cd android5 && ./gradlew :app:assembleRelease` (needs
internet the first time, to fetch libraries; the app itself needs none). The top of `PLAN-redesign.md` lists what's
built, untested and missing. The section below describes the 4.5 screens; the rules and "how the numbers work" still apply.

## Kharcha (Android app)

**Kharcha** is your ledger on the phone. It works in one of two ways, chosen on its first screen:
- **On the phone only** (tap **Start**): the phone keeps everything itself. No laptop, account or internet needed. This is how anyone else would use it. **Start** goes straight into a short guide: it explains the six steps (emergency fund, health insurance, term insurance, card debt, the full emergency fund, investing), asks for your take-home pay, a normal month's costs, where your money is now, your emergency savings, family and dependents, insurance and how much to set aside, then shows your plan with your own numbers. Every question can be skipped, and **Later** leaves it for another time.
- **With this laptop** (tap **I use fin.py on my laptop**): the phone syncs with `fin.py serve`, and this folder stays the master copy. This is your setup.
  - If the app says changes wait for home Wi-Fi while you're at home, the laptop has probably got a new address from the router. Tap that line: the app searches your Wi-Fi for the same laptop and moves over to it. Or go to **Wealth → Change laptop address** and type the address `fin.py serve` shows. Either way, changes waiting on the phone are kept. Don't use **Disconnect** for this: it deletes them.

If you set things up before the guide existed, Home offers it as **Get your money plan** (it starts from the answers Kharcha already has), and the Plan tab has **Go through the guide again**.

It has four tabs and a **+** button. **+** opens a new entry with **Again** at the top: your most repeated entries lately (the metro ride, the lunch), one tap fills them in. Category chips have icons, and picking a category picks the account you used for it last time. After saving or deleting, a note at the bottom says what was saved.
- **Home:** a ring shows where this month's income goes: set aside, still to set aside (striped), spent, bills still due (striped), **old dues** (grey: paid towards money you owed before you started tracking, like an old card bill), **already gone** (money the plan expected that isn't in your bank, cash or wallets) and what's **safe to spend**, with the per-day figure in the middle. Tap any part of the ring, or its row in the key, to see its exact amount, its share of your income and what it means; tap it again to go back. **What's this?** explains every part at once. Under the ring, **Today** shows what you've spent today against today's share. **Pay yourself first** fills a ring as you set money aside, lists where each part goes (with a **Move** button that fills in the transfer) and shows your streak (🔥). **Your path** draws the six base steps as icons and says what to do next. **Coming up** lists SIPs, EMIs, premiums, bills and FD maturities due in the next 30 days, each with a date tile. Tap **Paid** when one is done, or tap the row to pay a different amount, skip it or edit it. **Spending** shows your five biggest categories (and any over budget) with an icon and a bar; a budget is the tick on the bar, and the bar turns red past it. **Show all** lists the rest. Tap a category to see its entries for that month, and set or change its budget there. **Month by month** shows six months of spending as bars against your usual month (dashed line); drag across the bars to see each month's amount, and lift (or tap a bar, or use ‹ ›) to open that month. Tap a step's icon on **Your path** to open that step. Summaries use short amounts (₹5.6K, ₹2.49L, ₹4.43Cr); entries and forms keep the exact figure.
- **Activity:** bank SMS to review at the top, already filled in. Tap **Save**, **Skip**, or the card to change anything first. Nothing goes into your ledger until you save it. Below that is every entry, with search and **All · Spent · Received · Moved** filters. Each day shows what you spent that day. Tap an entry to edit or delete it.
- **Wealth:** net worth with the change since last month and a chart of it (touch and drag along it to see any month's figure), a **What you own** donut (equity, debt, gold, cash; tap a slice or its row for the amount), then your accounts in groups, each with an icon: cash & bank, investments (with gain), fixed deposits (with interest so far), money owed. Then your SIPs and regular payments, and your insurance. Tap an account to update an investment's value, close an FD, see its entries or add a SIP into it. **Add account, investment, FD…** is at the bottom, along with SMS settings, **Change laptop address** and **Disconnect**.
- **Plan:** one path from **Today** to **Financial freedom**, the big goal at the end. First come the base steps, in order: a starter emergency fund (1 month of costs), your own health insurance, term insurance if someone depends on your income, clearing card debt, and the full emergency fund (6 months). Each step has its icon on the path, with a ring for how far along it is. The step to do now is a card with exactly what to do and a button for it; tap any step for why it matters and what to look out for. **About you** (top right) holds your income, costs, how much to set aside (20% or a fixed amount), family size and dependents; anything left empty comes from your entries. After the base come your goals. Financial freedom works out the amount you need to stop working by a chosen age (or tracks your own target), and the monthly investment to get there. Short-term goals (scooter, trip, emergency fund…) are the milestones along the way, in date order. Each shows a progress ring, its state (**On track**, **Needs more**, **Not started** or **Reached**) and how much a month it needs. Prices rising is taken into account. Tap any of them to change it.
- **+** adds an entry on Home and Activity, opens the add menu on Wealth, and adds a goal on Plan.

**The money plan** works like a careful finance person, with fixed rules and no AI or internet:
- **Set aside first.** When income arrives, 20% (or your fixed amount) goes out before you spend. SIPs into savings count towards it. The rest of it goes down the ladder: starter emergency fund, then card debt carried past the bill, then the full emergency fund, then each goal's monthly need by date, then financial freedom.
- **Safe to spend** = this month's income − what you set aside − what you've spent − EMIs − bills still due − old dues paid. **Old dues** are payments this month towards a debt an account already had when you added it (a card bill or a negative broker balance from before you started tracking). Payments clear that old debt first, and they don't count as setting money aside. Loans are left out because their EMIs are already counted.
- It's never more than you really have: your bank, cash and wallet accounts (not savings pots), less card dues, bills still due and what you still have to set aside. Before your income arrives, the income you expect counts too. When this limit applies, the difference shows as **Already gone**.
- **Targets:** health cover of ₹10 lakh for one person, ₹25 lakh for a family; term cover of about 10× a year's income plus loans; until you've tracked a month, costs are assumed to equal income.
- It names kinds of product (savings account, sweep-in FD, liquid fund, term plan, index fund), never a particular fund or company. It's general guidance, not advice on specific products.
- `python3 fin.py plan` shows the same plan on the laptop.

**How the numbers work**
- An investment, FD, PPF or loan is just an account, so putting money in is a transfer (e.g. Bank → Zerodha). What you've put in is that account's balance.
- For mutual funds, stocks and the like, update the value now and then (Wealth → tap it → **Update value**, or `python3 fin.py value Zerodha 12500`). Kharcha adds anything you put in after that date. Nothing is fetched from the internet.
- FDs grow on their own using the rate and compounding you entered. **Close** an FD at maturity: the interest is recorded as income and the money moves to the account you pick.
- A SIP or bill counts as paid when you tap **Paid**, or when an entry with the same accounts and amount is within 5 days of its date (say, from a bank SMS). Nothing is recorded without you.
- Goals count the value of the accounts you link to them. SIPs into those accounts count as money going in. Financial freedom counts every investment and FD not linked to another goal. Its target pays your expenses (your average, unless you type one), rising with prices, until the age you plan for. If you already have a number in mind, type it in **Your target amount** (the total you want by then) and Kharcha tracks that instead.
- Every sum is the same on the laptop (`fin.py wealth`, `due`, `goals`) and in the app.

**With the laptop, it works away from home.** The app keeps a copy of your finances from the last sync, and anything you add, edit or review is saved on the phone and sent to the laptop the next time you're on home Wi-Fi with `serve` running. Entries that haven't gone across yet say *not synced*. The laptop's files stay the master copy, and the app fetches a fresh copy after every sync.

**Install (one time)**
1. Copy `android5/Kharcha.apk` to your phone, using a USB cable or by sharing the file to yourself. (For other people, the plan is Google Play: see `PLAN-release.md`.)
2. Open it on the phone and allow installing from that source when Android asks. Android may say the app is from an unknown developer, which is expected because you built it yourself.
3. Open **Kharcha**. Tap **I use fin.py on my laptop**, then on the laptop run `python3 fin.py serve`. In the app, type your PIN and tap **Connect**. The app finds the laptop on your Wi-Fi by itself.
   - If it can't, tap **Enter the address myself** and type the address `serve` prints, e.g. `192.168.29.115:8000`.

**Bank SMS: share them to Kharcha.** In your messages app, long-press a bank SMS, tap **Share**, then **Kharcha**. It shows up in Activity, already filled in. Anything that isn't a bank transaction with an amount is dropped on the phone.
- Kharcha doesn't ask for SMS access (since v4.0). Android blocks apps that read SMS when they're installed from outside Google Play, and you choose each message you share.
- With the laptop, shared SMS are read by `fin_sms.py`. On the phone only, the app reads them itself in the same way (`SmsParse.java` is a copy of `fin_sms.py`'s rules, so both give the same drafts).

**On the phone only: backups.** Everything lives only on that phone, so save a backup now and then: **Wealth → This phone → Save a backup**. You pick where it goes (Downloads, Drive or anywhere else); Kharcha never sends it anywhere itself. Home reminds you every 30 days once there are 20 entries.
- A backup is a `.zip` of the same CSV files as this folder's `data/` (plus `kharcha-settings.json` with the currency and learned cards and shops). So it also moves data between phone and laptop: unzip a backup into `data/` to carry on with `fin.py`, or zip `data/` and use **Restore from a backup** on a phone. The laptop's `config.json` (with your PIN) is never read from a backup.
- **Erase everything on this phone** deletes it all and goes back to the first screen.

**Reminders:** after you add your first SIP, FD or policy, the app asks whether it may show notifications. If you allow it, you get at most one quiet notification a day (after 8 am) when a payment is due or overdue, a premium is due within a week, an FD matures within a week, or a policy renews within 15 days. It works from the copy on the phone, with no internet.

**Day to day**
- The app syncs when you open it, and in the background whenever you're on Wi-Fi and the laptop is running `serve`.
- With the laptop, the grey line under each tab's title shows when it last synced, or how many changes are waiting for home Wi-Fi. Tap it to sync now.
- A red dot on **Activity** shows how many bank SMS are waiting.
- If the laptop refuses a change (for example an account that was created on the laptop meanwhile), Home shows it in a red box so nothing is lost silently.
- You can still review on the phone page too; both stay in step.
- It learns as you go:
  - **Remember ••1234 is this account** links those card or account digits to an account.
  - Each category you save for a shop is used the next time that shop appears.
- `python3 fin.py inbox` lists what's waiting, from the terminal.

**What it catches and skips**
- **Catches:** UPI payments, card spends, money received, salary, refunds, ATM withdrawals (recorded as a Bank → Cash transfer) and credit card bill payments (recorded as a Bank → Credit Card transfer).
- **Skips:** OTPs, statements, due-date reminders, upcoming mandates or autopays, failed or declined payments, and offers.
- Drafts that look like a repeat of something already in the ledger or the inbox get a red "maybe duplicate" note, for example a card bill seen from both the bank and the card.

**Privacy**
- Kharcha has no SMS permission and no internet use except your own laptop. On the phone only, nothing leaves the phone unless you save a backup somewhere.
- Shared messages without an amount, and OTPs, are dropped on the phone.
- With the laptop, the app only talks to your laptop. Before sending anything, it checks that it's your laptop, so on another Wi-Fi it won't send to a different computer that happens to have the same address.
- Your finances on the phone are in the app's private storage and are excluded from Android's cloud backups. **Disconnect** (laptop) or **Erase everything** (phone only) deletes them.

**Rebuilding the app** after changing its code: `cd android && ./build.sh`. This needs the Android SDK in `~/Android/Sdk` and a JDK, but no internet. It signs with your key in `android/signing/`, so the new version installs over the old one.

## Commands

```bash
python3 fin.py add expense 250 Food "Lunch"                  # uses default account, today's date
python3 fin.py add income 50000 Salary "December" -a Bank
python3 fin.py add expense 1200 Fuel -a Card -d 2026-12-01   # a past date
python3 fin.py add transfer 2000 -a Bank --to Cash           # move money between accounts
python3 fin.py account add Bank --type bank --opening 15000  # new account with its current balance
python3 fin.py account set Cash --opening 160                # fix an account's starting balance
python3 fin.py accounts                                      # balances and net worth
python3 fin.py list --month 2026-12                          # filter with -c CATEGORY, -a ACCOUNT, -s TEXT, -n 20
python3 fin.py summary                                       # this month; add -m 2026-11 for another
python3 fin.py budget set Food 8000                          # monthly limit
python3 fin.py budget                                        # show budgets
python3 fin.py delete 12                                     # remove transaction #12
```

Investments, FDs, SIPs, insurance and goals:

```bash
python3 fin.py wealth                                        # net worth by kind, gains, FDs, insurance
python3 fin.py account type Zerodha mf                       # mf, stocks, ppf, epf, nps, gold, fd, rd, loan, receivable…
python3 fin.py value Zerodha 12500                           # what an investment is worth today
python3 fin.py recur add "Nifty SIP" 1000 --day 10 --from Bank --to Zerodha
python3 fin.py recur add Rent 8000 --day 1 --from Bank --category Rent --kind bill
python3 fin.py recur                                         # all regular payments and their next date
python3 fin.py due                                           # what's due in the next 30 days
python3 fin.py recur paid 1                                  # record #1's instalment (recur skip 1 skips it)
python3 fin.py fd add "SBI FD" --principal 50000 --rate 7.1 --start 2026-12-01 --maturity 2027-12 --from Bank
python3 fin.py fd close "SBI FD" --to Bank                   # interest in as income, money to Bank
python3 fin.py policy add "Health cover" --type health --cover 500000 --premium 12000 --renews 2027-03-01 --from Bank
python3 fin.py goal add Scooter --target 120000 --by 2027-10 --accounts "Scooter Fund"
python3 fin.py goal corpus --age 25 --retire 50              # financial freedom; --expense, --life, --post to adjust
python3 fin.py goal corpus --target 50000000                 # your own target corpus (₹5 Cr by the freedom age)
python3 fin.py goals                                         # progress on every goal
python3 fin.py plan                                          # what to do with your money next
python3 fin.py plan set income=50000 costs=30000 save=20%    # your answers: also family=2 dependents=yes|no
python3 fin.py plan set months=6 emergency="Emergency FD" work_health=300000   # empty value (costs=) clears one
```

Amounts are always positive. The type (`expense`, `income`, `transfer`) sets the direction.
Category names are matched without regard to case, so `food` and `Food` are the same.

## Backing up

The `backups/` folder protects against mistakes, not against losing the computer. Copy the whole `Fin` folder to a USB drive now and then.
