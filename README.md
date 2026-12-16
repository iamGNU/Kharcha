<p align="center"><img src="docs/logo.png" width="96" alt="Kharcha logo"></p>

<h1 align="center">Kharcha</h1>

<p align="center">A simple money app for Android that tells you how much you can spend today.<br>
Works offline. No account, no ads.</p>

<p align="center"><a href="https://github.com/iamGNU/Kharcha/releases/latest/download/Kharcha.apk"><b>Download Kharcha.apk</b></a> · Android 10 or newer · <a href="https://github.com/iamGNU/Kharcha/releases">all versions</a></p>

![Kharcha screens: Today, adding an entry, Plan and Wealth](docs/screens.png)

<p align="center"><i>Screens show sample data.</i></p>

## What it does

- **One number to watch:** how much you can spend today and still be fine at the end of the month.
- **Quick to add:** type the amount and tap a category. Or just type `120 chai`.
- **Tells you what to do with your money,** one step at a time: an emergency fund first, then health insurance, term insurance, paying off card debt, and then investing.
- **Shows where your money goes:** spending by category and by month, and budgets that warn you at 80%.
- **Everything you own in one place:** bank, cash, FDs, mutual funds, insurance and goals.
- **Bank SMS without typing:** share a bank message to Kharcha and it fills in the entry for you. It never reads your messages by itself.

## Install

1. On your Android phone, tap **[Download Kharcha.apk](https://github.com/iamGNU/Kharcha/releases/latest/download/Kharcha.apk)**.
2. Open the downloaded file. If Android asks, allow installing apps from your browser.
3. Open Kharcha, tap **Start** and answer three questions: your monthly income, your usual monthly costs, and how much money you have now. That's it.

Want to look around first? Tap **Explore with sample data**.
Already have Kharcha? Installing the new file updates it and keeps your data.

## The app at a glance

| Tab | What you'll find |
|---|---|
| **Today** | What's left to spend today, and the one thing worth doing next |
| **+** | Add money you spent, received, or moved between accounts |
| **Entries** | Everything you've added, with search and monthly charts |
| **Plan** | Your money steps, your goals, and "Can I afford this?" |
| **Wealth** | Your net worth, accounts, investments, bills and insurance |

## Your data stays with you

- Everything is stored on your phone. Nothing goes to the internet.
- No account, no ads, no tracking.
- No permission to read your SMS, contacts or location.
- Lock the app with your fingerprint, and hide amounts with one tap.
- Turn on **Settings → Automatic backup** to keep an encrypted copy in a folder you choose.

Kharcha follows fixed rules, not AI. Its suggestions are general guidance, not financial advice, and it never recommends a particular fund or company.

## Use it with your computer (optional)

You can also keep your records on your own computer and sync the phone with it over home Wi-Fi. The computer stores everything as plain spreadsheet files (CSV) in a `data/` folder, and `fin.py` adds entries and shows reports from the terminal. It needs only Python 3.

1. Download this repository and open a terminal in its folder.
2. Add your first account, for example: `python3 fin.py account add Bank --type bank --opening 15000`
3. Run `python3 fin.py serve` and choose a PIN.
4. In the app, tap **I use fin.py on my laptop** and type the PIN.

The phone keeps working away from home. Your changes sync the next time you're on home Wi-Fi with `serve` running.

Copy the whole folder to a USB drive now and then: that's your backup.

### Commands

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

## For developers

| Folder | What's in it |
|---|---|
| `android5/` | The app (Kotlin, Jetpack Compose) |
| `android/` | The money rules, storage and sync code the app is built on (Java), and a test that checks the app and `fin.py` give the same numbers |
| `fin.py`, `fin_*.py` | The computer side (Python 3, no extra packages) |
| `docs/GUIDE.md` | The full guide: every screen, how the numbers are worked out, every file |

To build the app: `cd android5 && ./gradlew :app:assembleRelease`. You need the Android SDK, JDK 21, Gradle 8.14, and your own signing key at `android/signing/fin.keystore` with its password in `android/signing/password.txt` (not included in this repository).
