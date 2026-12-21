#!/bin/bash
# Builds made-up ledgers (never the real one) and dumps, per scenario: app state JSON + fin_plan JSON.
set -e
S=$1; SRC=$(cd "$(dirname "$0")/../../.." && pwd)
D() { date -d "$1" +%F; }
M0=$(date +%Y-%m); M1=$(date -d "$(date +%Y-%m-15) -1 month" +%Y-%m); M2=$(date -d "$(date +%Y-%m-15) -2 month" +%Y-%m)
mk() { rm -rf $S/$1 && mkdir -p $S/$1 && cp $SRC/fin*.py $S/$1/ && cd $S/$1; }
f() { python3 fin.py "$@" >/dev/null; }

# 1: new user, no answers, a salary and some spending this month
mk s1
f account add Bank --type bank --opening 12000 --date $M1-01
f account add Cash --type cash --opening 500 --date $M1-01
f add income 60000 Salary --account Bank --date $M0-01
f add expense 15000 Rent --account Bank --date $M0-02
f add expense 2300 Food --account Cash --date $M0-03
f add expense 900 Travel --account Bank --date $(D "$M1-20")

# 2: answers set, card debt carried, loan, cover, goals, SIP, EMI, rent bill
mk s2
f account add Bank --type bank --opening 40000 --date $(D "-120 days")
f account add "Rainy Day" --type savings --opening 25000 --date $(D "-120 days")
f account add "HDFC Card" --type card --opening -20000 --date $(D "-70 days")
f account add "Car Loan" --type loan --opening -300000 --date $(D "-120 days")
f account add "Index MF" --type mf --opening 0 --date $(D "-120 days")
f account add "Scooter Fund" --type savings --opening 5000 --date $(D "-120 days")
f add income 80000 Salary --account Bank --date $M2-01
f add income 80000 Salary --account Bank --date $M1-01
f add income 82000 Salary --account Bank --date $M0-01
f add transfer 5000 --account Bank --to "HDFC Card" --date $(D "-10 days")
f add expense 3000 Food --account "HDFC Card" --date $(D "-5 days")
f add transfer 9000 --account Bank --to "Car Loan" --date $M0-05
f add transfer 16000 --account Bank --to "Rainy Day" --date $M1-03
f add transfer 18000 --account Bank --to "Rainy Day" --date $M2-03
f add transfer 4000 --account Bank --to "Rainy Day" --date $M0-02
f add expense 22000 Rent --account Bank --date $M0-03
f policy add "Family health" --type health --cover 500000 --premium 18000 --renews $(D "+200 days")
f policy add "Term" --type term --cover 5000000 --premium 9000 --renews $(D "+100 days")
f goal add Scooter --target 150000 --by $(date -d "+20 months" +%Y-%m) --accounts "Scooter Fund"
f goal add Trip --target 60000 --by $(date -d "+8 months" +%Y-%m)
f goal corpus --age 30 --retire 55
f recur add "Nifty SIP" 6000 --from Bank --to "Index MF" --day 28 --kind sip --start $M0-28
f recur add "Car EMI" 9000 --from Bank --to "Car Loan" --day 5 --kind emi --start $M2-05
f recur add Internet 800 --from Bank --category Bills --day 25 --kind bill --start $M1-25
f plan set income=80000 costs=35000 family=3 dependents=yes save=25% emergency="Rainy Day" work_health=300000

# 3: income not in yet this month, fixed saving, past months streak, no emergency account
mk s3
f account add Bank --type bank --opening 5000 --date $M2-01
f account add Zerodha --type investment --date $M2-01
f add income 30000 Salary --account Bank --date $M2-02
f add income 31000 Salary --account Bank --date $M1-02
f add transfer 6000 --account Bank --to Zerodha --date $M2-05
f add transfer 7000 --account Bank --to Zerodha --date $M1-05
f add expense 12000 Rent --account Bank --date $M1-06
f add expense 1500 Food --account Bank --date $M0-01
f plan set save=6000 dependents=no months=9

# 4: everything empty
mk s4
f account add Cash --type cash

# 5: only a salary so far
mk s5
f account add Bank --type bank --opening 20000
f add income 50000 Salary --account Bank

# 6: spending only, a few days in
mk s6
f account add Cash --type cash --opening 3000
f add expense 450 Food --account Cash --date $(D "-3 days")
f add expense 1200 Travel --account Cash

# 7: debts from before tracking paid this month (card, negative broker balance), last month's rent
#    left the bank short, so the cap kicks in
mk s7
f account add Bank --type bank --opening 0 --date $M1-01
f account add Cash --type cash --opening 0 --date $M1-01
f account add "Old Card" --type card --opening -4000 --date $M0-01
f account add Zerodha --type investment --opening -500 --date $M0-01
f account add "Emergency savings" --type savings --opening 0 --date $M0-01
f add expense 9000 Rent --account Bank --date $M1-28
f add income 30000 Salary --account Bank --date $M0-01
f add transfer 4000 --account Bank --to "Old Card" --date $M0-01
f add transfer 500 --account Bank --to Zerodha --date $M0-01
f add transfer 300 --account Bank --to Zerodha --date $M0-01
f add transfer 6000 --account Bank --to "Emergency savings" --date $M0-01
f add expense 5000 Food --account Bank --date $M0-01
f add expense 1500 Shopping --account "Old Card" --date $M0-01

# 8: income not in yet, an old card bill still unpaid, so the cap uses the income you expect
mk s8
f account add Bank --type bank --opening 2000 --date $M1-01
f account add Card --type card --opening -3000 --date $M1-01
f add expense 500 Food --account Bank --date $M0-01
f plan set income=40000 costs=30000

# 9: a goal whose money is set aside in a pot inside the bank, plus a pot with no goal: neither is spending money
mk s9
f account add Bank --type bank --opening 20000 --date $M1-01
f account add Cash --type cash --opening 300 --date $M1-01
f account add Scooter --type pot --opening 0 --date $M1-01
f account add Holiday --type pot --opening 0 --date $M1-01
f account add "Emergency FD" --type savings --opening 0 --date $M1-01
f add income 35000 Salary --account Bank --date $M0-01
f add transfer 3000 --account Bank --to Scooter --date $M1-10
f add transfer 2000 --account Bank --to Scooter --date $M0-02
f add transfer 500 --account Scooter --to Bank --date $M0-03
f add transfer 1500 --account Bank --to Holiday --date $M0-02
f add transfer 6000 --account Bank --to "Emergency FD" --date $M0-02
f add expense 4000 Rent --account Bank --date $M0-03
f add expense 250 Food --account Holiday --date $M0-04
f goal add Scooter --target 110000 --by $(date -d "+14 months" +%Y-%m) --accounts Scooter
f plan set costs=20000

for s in s1 s2 s3 s4 s5 s6 s7 s8 s9; do
  cd $S/$s
  python3 -c "import json, fin_app; print(json.dumps(fin_app.app_state()))" > state.json
  python3 -c "import json, fin_plan; p = fin_plan.plan(); p.pop('profile'); p.pop('goals'); p.pop('work_health'); print(json.dumps(p, indent=1))" > py.json
done
