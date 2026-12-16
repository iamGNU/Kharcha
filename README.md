<p align="center"><img src="docs/logo.png" width="96" alt="Kharcha logo"></p>

# Kharcha

An offline personal finance ledger with an Android app that tells you what's safe to spend today and what to do with the rest: emergency fund first, then insurance, then investing. Fixed rules, no AI, no account, nothing sent anywhere.

- **`fin.py`**: the ledger on your computer. Everything is plain CSV files in `data/`, which you can open in LibreOffice Calc, Excel or a text editor.
- **Kharcha (Android)**: the same ledger on your phone, either on its own or synced with `fin.py` over your home Wi-Fi.

**[Download Kharcha for Android](https://github.com/iamGNU/Kharcha/releases/latest/download/Kharcha.apk)** (Android 10 or newer) · [all versions](https://github.com/iamGNU/Kharcha/releases)

![Today, adding an entry, Plan and Wealth](docs/screens.png)

*Screens show sample data.*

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

## Kharcha (Android app)

**Kharcha** is the ledger on your phone: version 5.1, in `android5/`. It works in one of two ways, chosen on its first screen:
- **On the phone only** (tap **Start**): the phone keeps everything itself. No laptop, account or internet needed. Three questions (take-home pay, a normal month's costs, where your money is now) and you're on the Today screen with a plan. **Explore with sample data** lets you look around before typing anything real.
- **With this laptop** (tap **I use fin.py on my laptop**): the phone syncs with `fin.py serve`, and this folder stays the master copy.

It has four tabs with a **+** button in the middle of the bar.

- **Today:** one number, what's **left to spend today**, with a bar that fills as you spend and the amount left for the rest of the month. Tap it for the month in four parts: savings, spent, bills to come and free to spend. Below it is one **Do next** card with the most useful thing to do now: a bank SMS to check, a bill due in the next 3 days, a budget that's 80% used or passed, this month's savings to move, last month's review, a repeated bill to turn into a regular payment, or the current step of your plan. Then the entries you added today. The eye icon hides every amount; the person icon opens Settings.
- **+ (adding an entry):** a sheet with its own number pad. Type the amount (it adds: `120+80`), tap a category, and it's saved, with **Undo** for a few seconds. Or type it in words in the note box, like `120 chai` or `60 metro cash`: the number is the amount, an account name picks the account, and the rest finds the category. **Again** offers what you add repeatedly, in one tap. **Commute** always has its own tile. The account is the one you last used for that category. **Split** divides one payment across categories. **Moved** records a transfer between accounts.
- **Entries:** every entry under its day, with what you spent that day. Search, and filter by **All · Spent · Received · Moved**. Swipe left to delete (with Undo; deleted entries wait 30 days in **Settings → Recently deleted**). Tap one to change it. **Insights** at the top opens to six months of spending as bars and each category with its bar; set a budget with the slider icon. Commute also shows its cost per working day.
- **Plan:** **This month's money** shows how much to move to savings first and where, with a **Move** button for each part. **Your path** is the six steps in order: starter emergency fund, health insurance, term insurance, card debt, the full emergency fund, investing. The step to do now has its progress and a button; tap any step for why it comes there, what to look out for, and the money words it uses (tap a word for its meaning). **Goals** shows each goal with a ring and what it needs a month, plus financial freedom. **About you** holds the answers the plan uses. **Can I afford this?** answers from this month's free money and what a usual month leaves. **Month in review** sums up last month with one thing to try.
- **Wealth:** net worth with a line you can drag along, a **What you own** donut, then accounts in groups. Tap an account for its entries and actions: **Check balance** (type what the bank really shows and one entry fixes the difference), **Update value** for an investment, **Close the FD**. Then what's coming up (with **Paid**), regular payments with what each costs a year, and insurance. **I lent money** and **I borrowed** record a loan to or from a person without setting up an account; it closes itself when it's paid back.
- **Settings:** app lock (fingerprint, face or the phone's PIN), hide amounts, bill reminders, encrypted automatic backup and restore (phone-only), recently deleted, a plain-words page on your data, money words, and finding the laptop again or disconnecting.

There is also a home-screen widget (what's left today, and a +) and an **Add entry** shortcut when you long-press the app icon.

**The money plan** works like a careful finance person, with fixed rules and no AI or internet:
- **Set aside first.** When income arrives, 20% (or your fixed amount) goes out before you spend. SIPs into savings count towards it. The rest of it goes down the ladder: starter emergency fund, then card debt carried past the bill, then the full emergency fund, then each goal's monthly need by date, then financial freedom.
- **Safe to spend** = this month's income − what you set aside − what you've spent − EMIs − bills still due − old dues paid. **Old dues** are payments this month towards a debt an account already had when you added it (a card bill or a negative broker balance from before you started tracking). Payments clear that old debt first, and they don't count as setting money aside. Loans are left out because their EMIs are already counted.
- It's never more than you really have: your bank, cash and wallet accounts (not savings pots), less card dues, bills still due and what you still have to set aside. Before your income arrives, the income you expect counts too.
- **Targets:** health cover of ₹10 lakh for one person, ₹25 lakh for a family; term cover of about 10× a year's income plus loans; until you've tracked a month, costs are assumed to equal income.
- It names kinds of product (savings account, sweep-in FD, liquid fund, term plan, index fund), never a particular fund or company. It's general guidance, not advice on specific products.
- `python3 fin.py plan` shows the same plan on the laptop. The rules live in `fin_plan.py` and `android/src/app/fin/sms/Plan.java`, and `android/test/plan-parity/run.sh` checks that both give the same numbers.

**How the numbers work**
- An investment, FD, PPF or loan is just an account, so putting money in is a transfer (e.g. Bank → Zerodha). What you've put in is that account's balance.
- For mutual funds, stocks and the like, update the value now and then (Wealth → tap it → **Update value**, or `python3 fin.py value Zerodha 12500`). Kharcha adds anything you put in after that date. Nothing is fetched from the internet.
- FDs grow on their own using the rate and compounding you entered. **Close** an FD at maturity: the interest is recorded as income and the money moves to the account you pick.
- A SIP or bill counts as paid when you tap **Paid**, or when an entry with the same accounts and amount is within 5 days of its date. Nothing is recorded without you.
- Goals count the value of the accounts you link to them. Financial freedom counts every investment and FD not linked to another goal.
- Every sum is the same on the laptop (`fin.py wealth`, `due`, `goals`) and in the app.

**With the laptop, it works away from home.** The app keeps a copy of your finances from the last sync. Anything you add or change is saved on the phone and sent the next time you're on home Wi-Fi with `serve` running; entries that haven't gone across say *not synced*. The line under **Today** shows when it last synced or how many changes are waiting: tap it to sync now, and to look for the laptop if its address changed. Don't use **Disconnect** for that: it deletes changes that haven't synced.

**Install**
1. On your phone, download [Kharcha.apk](https://github.com/iamGNU/Kharcha/releases/latest/download/Kharcha.apk), or build it yourself (see below).
2. Open it on the phone and allow installing from that source when Android asks.
3. Open **Kharcha**. For the laptop setup, tap **I use fin.py on my laptop**, run `python3 fin.py serve` on the laptop, type the PIN it shows and tap **Connect**. The app finds the laptop on your Wi-Fi; if it can't, type the address `serve` prints.

**Bank SMS: share them to Kharcha.** In your messages app, long-press a bank SMS, tap **Share**, then **Kharcha**. It shows up as a **Do next** card on Today, already filled in: **Review** to check and save it, or **Skip**. Nothing goes into your ledger until you save it.
- Kharcha has no SMS permission. You choose each message you share.
- It catches UPI payments, card spends, money received, salary, refunds, ATM withdrawals and card bill payments, and skips OTPs, statements, reminders, failed payments and offers.
- With the laptop, shared SMS are read by `fin_sms.py`. On the phone only, the app reads them the same way (`SmsParse.java` follows the same rules).

**Backups (phone only).** **Settings → Automatic backup**: pick a folder once and choose a passphrase. Kharcha saves an encrypted copy there every week when you open it. **Restore from a backup** brings it back on a new phone. Without the passphrase nobody can read the file, including you. With the laptop, this folder is the master copy.

**Privacy**
- No account, no ads, no analytics. On the phone only, nothing leaves the phone unless you set up a backup folder.
- With the laptop, the app talks only to your laptop, and checks it's the same laptop before sending anything.
- Permissions: network (for the laptop sync), start after restart, notifications, and fingerprint for app lock. No SMS, contacts, location or storage access.
- Your finances are in the app's private storage and are excluded from Android's cloud backups.

**Building the app:** `cd android5 && ./gradlew :app:assembleRelease`. This needs the Android SDK (path in `android5/local.properties` as `sdk.dir=…`), a JDK 21, Gradle 8.14, and a signing key in `android/signing/` (`fin.keystore` with its password in `password.txt`). Libraries are downloaded the first time; the app itself needs no internet. `android/` holds the money rules, storage and sync that the app compiles in, the older 4.5 screens, and the parity test. `PLAN-redesign.md` lists what's built, untested and still missing.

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
