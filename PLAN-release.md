# Kharcha for other people: installing without warnings

Goal: anyone can install Kharcha and use it, with no "harmful app" or "blocked" warning, by meeting Android's and Google Play's rules. No workarounds.

## Why the warning appears

1. **SMS permissions.** Kharcha asks to read SMS (`RECEIVE_SMS`, `READ_SMS`). In India, Play Protect's *enhanced fraud protection* blocks any app that asks for these when it is installed from a browser, a messaging app or a file manager. Fraud apps use these permissions to steal OTPs, so Google treats them as high-risk. This is the block you hit.
2. **Restricted settings.** On Android 13 and later, apps installed outside a store can't be given SMS access without extra steps. This is why the permission wouldn't turn on.
3. **Unknown developer.** The app is signed by you, not published on Play, and not from a registered developer. Play Protect may ask to scan it. From 2027, certified Android phones will only install apps from *verified developers*. India is expected in the 2027 global rollout, but no date has been confirmed.

## What we will not do

- Ask anyone to turn off Play Protect or scanning.
- Install with a USB cable or adb to get around the check.
- Hide permissions or code, or add permissions later through an update, to get past detection.
- Add other high-risk permissions (notification access, accessibility). Kharcha will never use them.

## Steps

### 1. Remove the trigger (me, about one session)
- Remove SMS reading from the app: the SMS permissions, the background SMS listener, and "import last 30 days".
- Bank SMS still come in through **Share → Kharcha**, which is already built and needs no permission.
- Change the first screen to teach sharing instead of asking for SMS access.
- Result: the fraud-protection block no longer applies. A gentler "Play Protect doesn't recognise this app, scan it?" prompt can still appear until step 3.

### 2. Make it work without a laptop (me, a few sessions)
Other people won't have `fin.py serve` running at home. The app needs a **phone-only mode**:
- The ledger is stored on the phone. The app already does all the sums itself (`Ledger.java`, `Wealth.java`).
- Bank SMS reading (`fin_sms.py`) gets a Java version, so shared SMS are filled in on the phone.
- Backups: export everything as CSV files through the share sheet, and import them back.
- Laptop sync stays as an option. Your setup keeps working exactly as now.

### 3. Hand it out the official way
**Route A: Google Play (recommended).** It is the only route where nobody sees a warning.

You do these, because they need your identity and payment:
- Create a Google Play Console developer account (one-time fee, ID check) and choose the public developer name.
- Publish the privacy policy page I write (any free page works).
- Run a closed test with at least 12 testers for 14 days. This applies to personal accounts made after November 2023. Then apply for production.

I do these:
- Give the app its own package id (e.g. `com.<yourname>.kharcha`) and target the Android version Play currently requires.
- Make `build.sh` also produce an app bundle (.aab), which Play requires.
- Set up an upload key with Play App Signing.
- Fill in the Data safety answers: no data collected, everything stays on the phone or the home network.
- Write the store listing text, and take screenshots with sample data only, never your real ledger.
- Don't ask Play for the SMS exception. "SMS-based money management" is a temporary exception that Google grants case by case, and the Share route doesn't need it.

**Route B: direct download as a verified developer.** Only if Play is a no.
- When developer verification reaches India, register in the Android Developer Console and register Kharcha's package and signing key.
- Host the APK on a web page.
- Installs work, but people may still see Play Protect prompts. This route has more friction than Play.

### 4. Test it like a stranger would
- Use a fresh test phone with Play Protect on and download the APK from a browser. Confirm there is no block.
- Then install through Play's internal test track.

## Decisions
1. Route: **Google Play** (decided).
2. Phone-only mode: **yes** (decided).
3. SMS reading: **in stages** (decided):
   - The first Play version ships without SMS permission. Bank SMS come in through Share → Kharcha.
   - Then, through Play Console's Permissions Declaration Form, apply for the "SMS-based money management" exception. This is how finance apps on Play read SMS. If Google approves, an update turns on automatic reading for Play installs. Before asking for SMS access, the app shows a clear screen explaining what it reads and why.
   - If Google says no, Share keeps working.
   - The APK shared outside Play never asks for SMS access.

## Build order
- [x] 1. Remove SMS access from the app. Keep the SMS code aside in `android/later-sms/` for the approved update.
- [x] 2. Phone-only mode: data on the phone, SMS parsing on the phone, CSV export and import, a welcome screen that offers phone-only or laptop.
  - Done in v4.0, tested on an emulator. The phone and the laptop gave identical drafts for 16 sample SMS. Backups open in `fin.py` with the same numbers (net worth, FD maturity, goal, next SIP). Restore matched the original exactly. Laptop mode still syncs entries and shared SMS.
- [x] 3. Play packaging: package id, target API, .aab, upload key, privacy policy, Data safety answers, listing text and sample screenshots.
  - Done in v4.0, all in `android/play/` (start with its README).
  - `./build.sh play` builds a separate Play bundle with **no internet and no SMS permission**: phone-only, laptop option hidden. Your own build keeps laptop sync.
  - Both builds target Android 16 (API 36), as Play requires. Back navigation moved to Android's new back callback and was tested.
  - The upload key is in `android/signing/upload.keystore`.
  - **Waiting on you:** the package id (`android/play-package.txt`), the Play Console account, hosting the privacy policy, and 12 testers.
- [ ] 4. Stranger test: fresh test phone with Play Protect on, install from a browser download.
- [ ] 5. After launch: apply for the SMS exception. If approved, ship the SMS update for Play installs only.
