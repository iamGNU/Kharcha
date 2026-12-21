# Kharcha 5: a redesign from scratch

A plan only. Nothing here is built yet.

## Status (16 Dec 2026): 5.0 is the main Kharcha

`android5/` holds the app. `android5/Kharcha.apk` is version 5.6 (code 18; 5.1 added a Commute tile and insight, 5.2 fixed Undo after a swipe and the Done button, 5.3 has the new icon made in PhotoCraft, 5.4 brings the number pad back after a note: tap the amount, Done or closing the keyboard, and an existing amount shows selected so typing replaces it, 5.5 makes the whole amount area tappable and the update note shows only what changed since your last version, 5.6 adds the bank balance check, lending from the add sheet, spending accounts only in Spent and Received, goals set aside in a pot inside the bank, trips, and milestone celebrations, and removes notifications entirely: the user's rule is that Kharcha never sends one): same package (`app.fin.sms`) and
signing key as 4.5, so it installs as an update and keeps the data and the laptop link. The user tried the
preview on their phone and asked for it to become the main app. Build: `cd android5 && ./gradlew :app:assembleRelease`.
The old 4.5 screens in `android/src` are no longer shipped, but `android/` still holds the shared money rules,
the signing key and the parity test. An update from 4.5 was tested on the emulator: a change waiting on the
phone survived the update and synced afterwards.

**How it was built, and where that differs from the plan below**
- New screens in Kotlin + Compose, as planned.
- The money rules, storage and laptop sync are **not** rewritten: the new app compiles the same Java files 4.5 uses
  (`android/src/.../Plan.java`, `Ledger`, `Wealth`, `Store`, `Api`…). So there is still one copy of the rules,
  the parity test still covers it, and no numbers can drift. The on-phone database (Room) was skipped for the same reason.
- Phase 0 (mock-ups first) was skipped: the preview itself is the thing to react to.

**Built and tried on the emulator with made-up data**
Today (one number, breakdown, Do next) · add sheet (number pad, 120+80, typing "85 dinner cash", Again, split,
Undo) · Entries (sticky days, search, filters, swipe to delete, insights with budgets and month bars) ·
Plan (payday split, path, lessons, word meanings, goals, About you, Can I afford this?, Month in review) ·
Wealth (net worth line, donut, accounts, Check balance, Update value, regular payments with yearly cost,
insurance, FDs, I lent / I borrowed) · three-question first run · sample data · settings (hide amounts,
Recently deleted, your data, what's new, money words) · dark mode · laptop mode (pair, sync, an entry reaching the laptop).

**Built but not yet tried on a device**
App lock (the emulator has no fingerprint or screen lock) · encrypted automatic backup and restore ·
home-screen widget and the app-icon "Add entry" shortcut · milestones · the bill-reminder switch ·
split entries · FD, policy, goal and regular-payment forms · large-text sizes.

**Not built yet**
Play build of the new app · repeat of the 4.5 guide's later questions as Do next cards (only the dependents
question is) · renaming/merging categories · forgiving streak and budget carry-over (both need a rule change
in `fin_plan.py` and `Plan.java` together) · quick-settings tile · automated screen tests · everything marked **Later**.

## What Kharcha is for

Someone who has never managed money opens the app, types what they earn and spend, and is told exactly what
to do next: build an emergency fund, get insured, then invest. Fixed rules, no AI, nothing online, no account.

Everything in the redesign serves three moments:

1. **"Can I spend this?"** Answered in one glance.
2. **"I just spent ₹120."** Recorded in about five seconds.
3. **"What should I do with my money?"** One clear next action, never a list of six.

## What's wrong with today's app (4.5)

| Problem | Why it happens |
|---|---|
| Home is a long scroll of seven cards | Every feature was added as another card |
| The ring has up to seven parts | It tries to explain the whole month at once |
| Adding an entry is a full page of chips and the system keyboard | The form grew field by field |
| Screens redraw from nothing on every change, with no motion | Views are built by hand in code; a tab is wiped and rebuilt |
| Activity shows the latest 80 entries, then "more" | No recycling list |
| The guide asks 8 questions before showing anything | It was bolted on after the screens existed |
| Settings sit at the bottom of Wealth | There was nowhere else to put them |
| Balances drift and need manual "reconciliation gap" entries | No way to say "my bank actually shows ₹X" |
| Lending money needs a special account | No simple "lent / borrowed" idea |
| The plan rules live twice (Python and Java) | Kept in step only by the parity test |

## Ideas borrowed from other apps

From what I know of these apps; I haven't re-checked them today.

| App | What it does well | What Kharcha takes |
|---|---|---|
| Simple (the old US bank), PocketGuard | One number: "Safe-to-Spend" / "In My Pocket" | Home leads with one number |
| YNAB | On payday, every rupee gets a job | A **Payday** flow that splits income down the plan |
| Duolingo | One next lesson, a path, streaks, gentle nudges | One **Do next** card, the path, the streak |
| Money Manager (Realbyte), Spendee | Amount first, big number pad, category grid | The new add sheet |
| Copilot, Monarch | Calm screens, a monthly review | Layout, motion, **Month in review** |
| axio (Walnut) | Bank SMS become entries | Kept as "share an SMS" until Play allows more |
| CRED | Bill reminders you act on in one tap | **Paid** from the notification |
| Splitwise | "You are owed ₹100 by Ravi" | **Lent & borrowed** without accounts |

## The new app

### Four places, one + button

**Today · Entries · Plan · Wealth**, with **+** in the middle of the bar, in thumb reach. Settings, backup and
the laptop link move behind a profile icon at the top right of every tab.

### Today

- **One number at the top: "₹490 left today".** Under it: "₹8,400 for the rest of December · 17 days", and a
  thin bar that fills as you spend. It turns amber near the limit and red past it, always with words.
- **Tap the number** for the month's breakdown: a ring with four parts only (Saved, Spent, Bills to come,
  Free). Old dues and money already gone appear as a line of text only when they exist.
- **Do next: one card.** The single most useful action right now, with one button:
  - a bank SMS to confirm
  - a bill due in the next 3 days (**Paid**)
  - payday (**Split my salary**)
  - the plan's current step (**Move ₹10,000 to Emergency FD**)
  - a question the plan needs answered
  When it's done, the next one slides in. Nothing to do shows "You're all set today".
- **Today's entries**, then "See all".

Spending by category and the month-by-month chart move to Entries. Home fits on one screen.

### Adding an entry (+)

A sheet slides up, already showing a number pad. No system keyboard, no page change.

1. Type the amount (it can add: 120+80).
2. Tap a category from a grid of your eight most used, ordered by time of day (chai in the morning, dinner at
   night). **Again** suggestions sit above it: one tap fills everything.
3. It saves on that tap. Account and date are already picked (last used for that category, today) and show as
   two small chips you can change before or after.

A short buzz and "Saved ₹120 · Food · **Undo**". Editing and deleting use Undo instead of "Are you sure?".

Other ways in: a home-screen widget ("₹490 left · +"), a quick-settings tile, and long-press on the app icon.

### Entries

- Days as sticky headers with each day's total, loading smoothly however long the history is.
- Search, filter chips (All · Spent · Received · Moved), month switcher.
- **Insights** at the top, collapsed to one line ("December: ₹24,500 spent, Rent is highest"). Open it for
  categories with budgets and the month-by-month bars.
- Swipe an entry left to delete (with Undo), tap to edit in the same add sheet.

### Plan

- **The path** stays: six base steps, then your goals, then financial freedom. The current step is open with
  its progress, one button and "why this comes now"; the others are one line each.
- **Payday.** When income is recorded: "₹25,000 came in. Here's where it goes": ₹5,000 to Emergency FD, bills
  ₹1,200, free ₹18,800. One tap on each line records the transfer.
- **Can I afford this?** Type a price. The answer is "Yes, from this month's free money", "Yes, if you wait
  until the 1st", or "Save ₹3,000 a month for 4 months", with a button to make it a goal.
- **Month in review** on the 1st: what you earned, saved and spent, the streak, and one suggestion.

### Wealth

- Net worth with its chart, then accounts in groups, upcoming payments and insurance, as today.
- **Check balance.** On any bank or cash account: type what it really shows, and Kharcha records the
  difference as one adjustment entry and asks what it was for.
- **Lent & borrowed.** "Lent ₹100 to Ravi" is one entry; it shows under "Owed to you" until you mark it
  repaid. No account to create or close.

### First run

Three questions, about a minute, then straight to Today with a working plan:

1. Monthly take-home.
2. What a normal month costs (or "not sure").
3. Where your money is now: bank balance, cash, any unpaid card bill.

The other questions (emergency savings, family, health cover, term cover, how much to set aside) arrive later
as **Do next** cards, each when the plan reaches that step, with the same explanations the guide has now.
Nobody answers a term-insurance question on day one.

### Feel

- Screens slide and fade; numbers count up; rings draw in; a buzz on save.
- No blocking dialogs for routine things: sheets and Undo.
- Opens in well under a second, straight to Today.
- Works one-handed: actions in the lower half of the screen.
- Light and dark, large-text sizes, full TalkBack labels, colour never the only signal.
- Words a first-timer knows. "Saved" for money set aside. Short amounts in summaries, exact ones in entries.

## More for a complete, modern app

Added after the first draft. **5.0** means part of the first release; **Later** means after it.

### Trust and safety

| Change | What the user gets | When |
|---|---|---|
| App lock | Fingerprint, face or PIN to open Kharcha; locks again after a few minutes away | 5.0 |
| Hide amounts | One tap on the eye icon blurs every figure, for use in public; the app is hidden in the recent-apps view | 5.0 |
| Automatic backup | Pick a folder once (phone storage, or a cloud folder you already use); Kharcha saves an encrypted backup there every week. Restoring on a new phone is one screen | 5.0 |
| Recently deleted | Deleted entries wait 30 days before they're gone | 5.0 |
| Nothing typed is lost | A half-filled form comes back as you left it after a call or a crash | 5.0 |
| "Your data" page | Plain words on what is stored, where, and that nothing leaves the phone | 5.0 |
| Export | A month or year as a spreadsheet file or a PDF report | Later |

App lock uses Android's standard fingerprint permission. It is granted silently and shows no warning at
install or on Play. Backup uses Android's folder picker, so it needs no storage permission.

### Faster and smarter entry (still fixed rules, no AI)

| Change | What the user gets | When |
|---|---|---|
| Type it in words | "120 chai" or "auto 60 cash" in one box fills amount, category and account | 5.0 |
| Paste or share a bank SMS | Same as today, plus a Paste button for people who copy the message | 5.0 |
| Spots repeats | After the same bill three months running: "Make Internet ₹1,199 a monthly bill?" | 5.0 |
| Split an entry | One ₹1,400 payment as ₹1,000 Gifts + ₹400 Travel | 5.0 |
| Split with people | "Dinner ₹900, split 3 ways": your share is spent, the rest is owed to you | Later |
| Photo of a receipt | Attach from the camera or gallery picker (no permission needed) | Later |
| Bring in old data | Import a bank statement or another app's export as a spreadsheet file, with a review step | Later |

### Understanding money

| Change | What the user gets | When |
|---|---|---|
| Tap any money word | "Emergency fund", "SIP", "term plan", "sweep-in FD": a two-line meaning wherever the word appears | 5.0 |
| Learn | A one-minute lesson for each step of the path, offered when you reach it | 5.0 |
| Try it first | "Explore with sample data" on the first screen, before typing anything real | 5.0 |
| Budgets that warn early | A nudge at 80% of a budget, not only after it's broken; unspent budget can carry over | 5.0 |
| Subscriptions and bills in one list | Every regular payment with its yearly cost, so forgotten ones stand out | 5.0 |
| Calendar view | A month grid shaded by how much was spent each day | Later |
| Year in review | Earned, saved, spent, biggest wins | Later |

### Motivation

| Change | What the user gets | When |
|---|---|---|
| Milestones | A short celebration at real moments: first month's target met, starter fund full, a goal reached | 5.0 |
| Streaks that forgive | The saving streak survives one missed month if you catch up the next | 5.0 |
| Goal pictures | A photo or icon and a "42% there" ring for each goal | Later |

### Notifications you control

**Dropped (21 Dec 2026):** Kharcha never sends notifications; that's the user's rule. Reminders are cards inside the
app (Do next on Today, Coming up on Wealth), and 5.6 removed the old bill reminder and its permission. Kept below for the record.

- One settings screen with a switch for each kind: bills due, payday, a daily "anything to add?" at a time
  you choose, a weekly summary, backup reminders.
- Quiet by default: only bills due are on at first. No streak guilt, no marketing.
- Actions on the notification itself: **Paid**, **Add entry**, **Snooze**.

### Look and build quality

| Change | What the user gets | When |
|---|---|---|
| One design system | The same spacing, type sizes, buttons and sheets on every screen | 5.0 |
| Drawn icons instead of emoji | Categories and steps look the same on every phone (emoji differ by brand) | 5.0 |
| Fits the phone | Edge-to-edge screens, the system back gesture with preview, a themed home-screen icon, a proper splash screen | 5.0 |
| Your categories | Rename, merge, reorder, and pick an icon and colour | 5.0 |
| Useful empty screens | Every empty screen says what goes there and has one button to start | 5.0 |
| What's new | A short sheet after each update | 5.0 |
| Less motion, no buzz | Follows the phone's "reduce motion" setting; haptics can be turned off | 5.0 |
| Works on cheap phones | Tested on a low-memory phone profile: opens in under a second, lists never stutter | 5.0 |
| Hindi and other languages | Per-app language choice; English first, Hindi next | Later |
| Tablets and foldables | Two-pane layout on wide screens | Later |
| Accent colour from wallpaper | Optional; chart colours stay fixed so they remain colour-blind safe | Later |

### Quality behind the scenes

- Automated tests that drive every main flow, and picture comparisons of each screen in light, dark and
  large text, run before every release.
- If the app crashes, the report stays on the phone. The user can choose to share it; nothing is sent
  automatically.

## How it would be built

**Recommendation: rebuild in Kotlin with Jetpack Compose (Google's current UI toolkit) and a proper on-phone
database.** Smooth lists, sheets, gestures, motion and accessibility come built in. In today's hand-built
views each of those is custom code, which is why the app feels stiff.

| | Today | Rebuild |
|---|---|---|
| App size | 0.2 MB | about 3 MB |
| Build | A shell script, no downloads | Gradle; libraries downloaded once at build time |
| Storage on phone | Whole ledger rewritten as one file per change | Database (Room/SQLite) |
| Plan rules | Python + Java copies | Python + one Kotlin module, same parity test, shared test ledgers |

What does not change:

- Offline, no account, no ads, no analytics. The same four permissions, no SMS permission.
- Fixed rules, the same ladder, only kinds of products named.
- Same package id and signing key, so it installs as an update over 4.5.
- Your laptop setup: `fin.py` stays the master copy and the sync protocol stays as it is.
- `fin.py` and the laptop phone page are untouched.

## Order of work

| Phase | What | Done when |
|---|---|---|
| 0 | Mock-ups of Today, the add sheet, Plan and first run for you to react to | You've approved the look and the flows |
| 1 | New project, database, rules module, import from 4.5 and from the laptop | Parity test passes; a 4.5 phone updates with nothing lost |
| 2 | Design system and icons; Today, add sheet (number pad, typing in words, split), Entries, Recently deleted | A day of real use needs nothing from 4.5 |
| 3 | First run with sample-data mode, Do next cards, Plan, Payday, Learn and tap-a-word meanings, milestones | A new user gets from install to a plan in a minute |
| 4 | Wealth, recurring payments (with repeat spotting), insurance, goals, budgets with early warning, Check balance, Lent & borrowed, your categories | Everything 4.5 can do is there |
| 5 | App lock, hide amounts, automatic encrypted backup, notification settings, widget, motion, accessibility pass, Month in review, Can I afford this? | Automated flow and picture tests pass in light, dark and large text on a low-memory phone |
| 6 | New Play screenshots and listing | Ready to submit |
| After 5.0 | The **Later** items: Hindi, split with people, receipts, import, export, calendar, year in review, tablets | One at a time, by what you want most |

4.5 stays installable until phase 4 is finished, so there is never a day without a working app.

## Risks

- **A rewrite can lose behaviour.** The parity test, the eight test ledgers and an import test from a real
  4.5 backup guard the numbers. Phase 4's checklist is the 4.5 README, feature by feature.
- **Bigger app and a heavier build.** 3 MB is still small. The build needs internet once; the app never does.
- **Fewer first-run questions means a rougher first plan.** It says which numbers are assumed, and the Do
  next cards fill them in within the first week.

## Decisions needed from you

1. Rebuild in Kotlin/Compose (recommended), or keep the current code and only reshape the screens?
2. Today as one number with one Do next card, with the detail a tap away?
3. First run cut to three questions, the rest asked later in context?
4. Start with mock-ups (phase 0) before any code?
5. Is the 5.0 / Later split right? In particular: should Hindi be in 5.0, and is app lock wanted from day one?
6. Drawn icons instead of emoji: fine to change the look that way?
