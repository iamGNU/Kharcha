package app.fin.sms

import java.math.BigDecimal
import java.util.Locale

/** Accounts you pay from and get paid into day to day. Savings, pots, FDs and investments are left out, so a
 *  snack can't land in the emergency fund by a slip of the finger. */
internal val SPENDING_TYPES = setOf("bank", "cash", "wallet", "card")

internal fun spendingNames(L: Ledger): List<String> =
    L.accountNames().filter { n -> (L.account(n)?.type ?: "").lowercase(Locale.ROOT) in SPENDING_TYPES }

internal fun isPot(a: Ledger.Account?): Boolean = a != null && a.type.equals("pot", true)

/**
 * A pot is money set aside that never leaves its bank account: a goal's savings kept inside Bank. Its home is the
 * account most of its money came from (like fin.pot_homes), so your bank app shows the home plus its pots.
 */
internal fun potHomes(L: Ledger): Map<String, String> {
    val pots = L.accounts.filter { isPot(it) }.map { it.name }.toSet()
    if (pots.isEmpty()) return emptyMap()
    val flow = LinkedHashMap<Pair<String, String>, BigDecimal>()
    for (t in L.txs.sortedBy { it.seq }.sortedBy { it.date }) {
        if (t.type != "transfer") continue
        if (t.to in pots && t.account !in pots) flow.merge(t.to to t.account, t.amount, BigDecimal::add)
        else if (t.account in pots && t.to !in pots) flow.merge(t.account to t.to, t.amount.negate(), BigDecimal::add)
    }
    val homes = LinkedHashMap<String, String>()
    for ((k, v) in flow.entries.sortedByDescending { it.value }) if (v.signum() > 0 && k.first !in homes) homes[k.first] = k.second
    return homes
}

/** Where a pot lives: from its money, else what was picked when it was made, else the usual bank account. */
internal fun homeOf(m: Model, pot: String): String =
    potHomes(m.L)[pot] ?: Store.prefs(m.ctx).getString("pot_home:$pot", null)?.takeIf { m.L.account(it) != null } ?: incomeAccount(m.L)

/** The pots kept inside this account, with money in them. */
internal fun potsIn(L: Ledger, name: String, homes: Map<String, String> = potHomes(L)): List<Ledger.Account> =
    L.accounts.filter { isPot(it) && homes[it.name] == name && it.value.signum() != 0 }

/** What your bank app shows for this account: its own balance plus the pots kept inside it. */
internal fun inBank(L: Ledger, a: Ledger.Account, homes: Map<String, String> = potHomes(L)): BigDecimal =
    potsIn(L, a.name, homes).fold(a.value) { s, p -> s + p.value }

/** A name for a new pot: the goal's own name unless an account already has it. */
internal fun potName(L: Ledger, goal: String): String {
    val base = goal.trim()
    if (L.account(base) == null) return base
    var n = "$base pot"
    var k = 2
    while (L.account(n) != null) n = "$base pot ${k++}"
    return n
}
