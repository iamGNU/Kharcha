package app.fin.sms;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a bank SMS you shared into a draft entry, on the phone (phone-only mode).
 * A straight port of fin_sms.py, so both give the same drafts. Nothing is saved until you review it.
 */
final class SmsParse {
    private SmsParse() {}

    static final class Draft {
        String type = "", amount = "", last4 = "", ref = "", date = "", description = "", bank = "";
        boolean card, atm;
    }

    private static final int I = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final Pattern AMOUNT = Pattern.compile("(?:rs\\.?|inr|₹)\\s*:?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)", I);
    private static final Pattern AMOUNT_BARE = Pattern.compile(
            "\\b(?:debited|credited)\\s+(?:by|with|for)\\s+([0-9][0-9,]*(?:\\.\\d{1,2})?)\\b", I);
    private static final Pattern DEBIT_WORDS = Pattern.compile(
            "\\b(debited|spent|paid|sent|withdrawn|withdrawal|purchase[sd]?|txn of|transaction of|"
                    + "used for|deducted|transferred)\\b", I);
    private static final Pattern CREDIT_WORDS = Pattern.compile("\\b(credited|received|deposited|refund(?:ed)?|reversed|cashback)\\b", I);
    private static final Pattern SKIP = Pattern.compile(
            "\\b(otp|one[ -]time password|verification code|will be debited|to be debited|will be credited|"
                    + "is due|due date|due on|minimum amount|min\\.? amt|statement|bill (?:is )?generated|"
                    + "declined|failed|unsuccessful|not processed|collect request|requested money|has requested|"
                    + "mandate|autopay (?:set|registered)|pre-?approved|offer|congratulations|apply now|eligible)\\b", I);
    private static final Pattern LAST4 = Pattern.compile(
            "(?:a/?c|acct|account|card|ac)\\s*(?:no\\.?|number)?\\s*(?:ending\\s*(?:with|in)?)?\\s*[:\\-]?\\s*"
                    + "[x*#.\\s]*(\\d{3,6})\\b", I);
    private static final Pattern LAST4_LOOSE = Pattern.compile("[x*]{2,}(\\d{3,6})\\b", I);
    private static final Pattern REF = Pattern.compile(
            "(?:upi\\s*ref(?:\\.|erence)?|ref(?:erence)?|utr|rrn|txn\\s*id|imps\\s*ref)"
                    + "\\s*(?:no\\.?|number|#)?\\s*[:\\-]?\\s*([0-9a-z]{6,})|\\bupi[:/]\\s*(\\d{9,})", I);
    private static final Pattern ATM = Pattern.compile("\\batm\\b|cash withdrawal", I);
    private static final Pattern CARD_HINT = Pattern.compile("\\bcredit card\\b|\\bcard\\b", I);
    private static final Pattern CC_PAYMENT = Pattern.compile("credit card", I);
    private static final Pattern PAYMENT = Pattern.compile("\\bpayment\\b", I);
    private static final String STOP = "(?=\\s+on\\b|\\s+ref(?:no)?\\b|\\s+upi\\b|\\s+avl\\b|\\s+avbl\\b|\\s+bal\\b|\\s+via\\b|\\s+using\\b|\\s+at\\b|\\s+from\\b|"
            + "\\s+for\\b|\\s+if\\b|\\s+not\\b|\\s+info\\b|\\s+dt\\b|\\s+date\\b|\\s+credited\\b|\\s+debited\\b|"
            + "[,;(]|\\.(?!\\d)|$)";
    private static final Pattern[] COUNTER_DEBIT = {
            Pattern.compile(";\\s*([A-Za-z0-9][A-Za-z0-9 &\\-]{1,40}?)\\s+credited\\b", I),
            Pattern.compile("\\bat\\s+(.{2,40}?)" + STOP, I),
            Pattern.compile("\\bto\\s+(?:vpa\\s+|a/c\\s+\\S+\\s+)?(.{2,40}?)" + STOP, I),
            Pattern.compile("\\btrf to\\s+(.{2,40}?)" + STOP, I),
            Pattern.compile("\\binfo[:\\s]+(.{2,40}?)" + STOP, I),
    };
    private static final Pattern[] COUNTER_CREDIT = {
            Pattern.compile("\\bfor\\s+(?:neft|imps|rtgs)\\s*(?:cr)?[-/ ]+(.{2,40}?)" + STOP, I),
            Pattern.compile("\\b(?:by|from)\\s+(?:vpa\\s+)?(?!a/?c\\b|ac\\b|acct\\b|account\\b|upi\\b|neft\\b|imps\\b|rtgs\\b)(.{2,40}?)" + STOP, I),
            Pattern.compile("\\binfo[:\\s]+(.{2,40}?)" + STOP, I),
    };
    private static final Pattern BAD_COUNTER = Pattern.compile("\\b(your|a/?c|account|card|bank|rs|inr)\\b", I);
    private static final Pattern[] DATES = {
            Pattern.compile("\\b(\\d{1,2})[-/](\\d{1,2})[-/](\\d{4})\\b"),
            Pattern.compile("\\b(\\d{4})[-/](\\d{1,2})[-/](\\d{1,2})\\b"),
            Pattern.compile("\\b(\\d{1,2})[-/](\\d{1,2})[-/](\\d{2})\\b"),
            Pattern.compile("\\b(\\d{1,2})[- ]?([a-z]{3})[a-z]*[- ,]?(\\d{2,4})\\b", I),
    };
    private static final String[] MONTHS = {"jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec"};

    private static final String[][] BANKS = {
            {"HDFCBK", "HDFC"}, {"HDFCBN", "HDFC"}, {"SBIINB", "SBI"}, {"SBIUPI", "SBI"}, {"SBICRD", "SBI Card"},
            {"ICICIB", "ICICI"}, {"ICICIT", "ICICI"}, {"AXISBK", "Axis"}, {"KOTAKB", "Kotak"}, {"KOTAK", "Kotak"},
            {"PNBSMS", "PNB"}, {"BOIIND", "Bank of India"}, {"CANBNK", "Canara"}, {"UNIONB", "Union Bank"},
            {"IDFCFB", "IDFC First"}, {"YESBNK", "Yes Bank"}, {"INDUSB", "IndusInd"}, {"FEDBNK", "Federal"},
            {"AUBANK", "AU Bank"}, {"PAYTMB", "Paytm"}, {"AMEXIN", "Amex"}, {"ONECRD", "OneCard"}};

    /** Category hints, used only when that category already exists in your ledger. */
    static final Map<String, String[]> KEYWORDS = new LinkedHashMap<>();
    static {
        KEYWORDS.put("Food", new String[]{"swiggy", "zomato", "dominos", "domino", "mcdonald", "kfc", "pizza", "cafe", "restaurant",
                "starbucks", "burger", "eatsure", "blinkit", "zepto", "instamart", "bigbasket"});
        KEYWORDS.put("Travel", new String[]{"uber", "ola", "rapido", "irctc", "redbus", "makemytrip", "goibibo", "metro", "fastag",
                "petrol", "fuel", "indianoil", "iocl", "hpcl", "bpcl", "indigo", "air india", "yatra"});
        KEYWORDS.put("Clothing", new String[]{"myntra", "ajio", "zara", "h&m", "uniqlo", "max fashion", "westside"});
        KEYWORDS.put("Salary", new String[]{"salary", "sal cr", "payroll"});
        KEYWORDS.put("Cashback", new String[]{"cashback"});
    }

    static String bankFromSender(String sender) {
        String code = (sender == null ? "" : sender.toUpperCase(Locale.ROOT)).replaceFirst("^[A-Z]{2}-", "").split("-")[0];
        for (String[] b : BANKS) if (code.contains(b[0])) return b[1];
        return "";
    }

    private static BigDecimal money(String s) {
        try {
            return new BigDecimal(s.replace(",", ""));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static BigDecimal findAmount(String body) {
        Matcher m = AMOUNT.matcher(body);
        while (m.find()) {
            String before = body.substring(Math.max(0, m.start() - 18), m.start()).toLowerCase(Locale.ROOT);
            if (before.contains("bal") || before.contains("limit") || before.contains("avl")
                    || before.contains("avbl") || before.contains("available")) continue;
            return money(m.group(1));
        }
        return null;
    }

    static LocalDate findDate(String body, LocalDate received) {
        for (int k = 0; k < DATES.length; k++) {
            Matcher m = DATES[k].matcher(body);
            if (!m.find()) continue;
            LocalDate d;
            try {
                String a = m.group(1), b = m.group(2), c = m.group(3);
                if (k == 0) d = LocalDate.of(Integer.parseInt(c), Integer.parseInt(b), Integer.parseInt(a));
                else if (k == 1) d = LocalDate.of(Integer.parseInt(a), Integer.parseInt(b), Integer.parseInt(c));
                else if (k == 2) d = LocalDate.of(2000 + Integer.parseInt(c), Integer.parseInt(b), Integer.parseInt(a));
                else {
                    int mon = 0;
                    String b3 = b.substring(0, 3).toLowerCase(Locale.ROOT);
                    for (int i = 0; i < 12; i++) if (MONTHS[i].equals(b3)) mon = i + 1;
                    if (mon == 0) continue;
                    int y = c.length() == 4 ? Integer.parseInt(c) : 2000 + Integer.parseInt(c);
                    d = LocalDate.of(y, mon, Integer.parseInt(a));
                }
            } catch (RuntimeException e) {
                continue;
            }
            // Trust it only if it's close to when the SMS arrived.
            if (Math.abs(d.toEpochDay() - received.toEpochDay()) <= 10) return d;
        }
        return received;
    }

    static String cleanCounterparty(String s) {
        s = s.replaceAll("\\s+", " ").trim().replaceAll("^[ .:\\-*]+|[ .:\\-*]+$", "");
        s = Pattern.compile("^(vpa|upi|mr\\.?|ms\\.?|m/s\\.?)\\s+", I).matcher(s).replaceFirst("");
        if (s.contains("/")) {                       // UPI/434577778888/RAVI KUMAR
            String[] p = s.replaceAll("/+$", "").split("/");
            s = p.length == 0 ? "" : p[p.length - 1];
        }
        if (s.contains("@")) s = s.split("@", -1)[0];  // UPI id: keep the readable part
        s = s.replaceAll("[._]+", " ").trim();
        if (s.matches("[\\dXx*]+") || s.length() < 2) return "";
        boolean upper = s.equals(s.toUpperCase(Locale.ROOT)) && !s.equals(s.toLowerCase(Locale.ROOT));
        boolean lower = s.equals(s.toLowerCase(Locale.ROOT)) && !s.equals(s.toUpperCase(Locale.ROOT));
        return upper || lower ? title(s) : s;
    }

    /** Python's str.title(): capitalise the first letter after anything that isn't a letter. */
    private static String title(String s) {
        StringBuilder b = new StringBuilder(s.length());
        boolean prevLetter = false;
        for (char ch : s.toCharArray()) {
            b.append(prevLetter ? Character.toLowerCase(ch) : Character.toUpperCase(ch));
            prevLetter = Character.isLetter(ch);
        }
        return b.toString();
    }

    static String counterparty(String body, String kind) {
        for (Pattern rx : "income".equals(kind) ? COUNTER_CREDIT : COUNTER_DEBIT) {
            Matcher m = rx.matcher(body);
            while (m.find()) {
                String c = cleanCounterparty(m.group(1));
                if (!c.isEmpty() && !BAD_COUNTER.matcher(c).find()) return c;
            }
        }
        return "";
    }

    /** A draft, or null when the SMS isn't a completed transaction. */
    static Draft parse(String sender, String body, LocalDate received) {
        String text = (body == null ? "" : body).replaceAll("\\s+", " ").trim();
        if (text.isEmpty() || SKIP.matcher(text).find()) return null;
        BigDecimal amount = findAmount(text);
        if (amount == null) {
            Matcher b = AMOUNT_BARE.matcher(text);
            if (b.find()) amount = money(b.group(1));
        }
        if (amount == null || amount.signum() <= 0) return null;
        Matcher deb = DEBIT_WORDS.matcher(text), cred = CREDIT_WORDS.matcher(text);
        boolean hasDeb = deb.find(), hasCred = cred.find();
        if (!hasDeb && !hasCred) return null;
        String kind = hasDeb && (!hasCred || deb.start() < cred.start()) ? "expense" : "income";

        Draft d = new Draft();
        Matcher m = LAST4.matcher(text);
        if (!m.find()) {
            m = LAST4_LOOSE.matcher(text);
            if (!m.find()) m = null;
        }
        if (m != null) {
            String g = m.group(1);
            d.last4 = g.substring(Math.max(0, g.length() - 4));
        }
        Matcher rm = REF.matcher(text);
        if (rm.find()) d.ref = rm.group(1) != null ? rm.group(1) : rm.group(2);
        d.bank = bankFromSender(sender);
        d.card = CARD_HINT.matcher(text).find() && !text.toLowerCase(Locale.ROOT).contains("debit card");
        boolean ccPayment = CC_PAYMENT.matcher(text).find() && PAYMENT.matcher(text).find();
        d.type = kind;
        d.amount = amount.stripTrailingZeros().scale() <= 0 ? amount.setScale(0).toPlainString() : amount.toPlainString();
        d.date = findDate(text, received).toString();
        if ("expense".equals(kind) && ATM.matcher(text).find()) {
            d.type = "transfer";
            d.description = "ATM withdrawal";
            d.atm = true;
        } else if (ccPayment) {
            d.type = "transfer";
            d.description = "Credit card bill payment";
        } else {
            String cp = counterparty(text, kind);
            d.description = !cp.isEmpty() ? cp : d.bank.isEmpty() ? "" : d.bank + " " + kind;
        }
        return d;
    }

    // ------------------------------------------------------------ guessing account and category

    /** {from, to, note} for a draft, from your accounts and the card digits you told Kharcha to remember. */
    static String[] guessAccounts(Draft d, List<Ledger.Account> accounts, Map<String, String> remembered) {
        java.util.List<String> cards = new java.util.ArrayList<>(), banks = new java.util.ArrayList<>(), cash = new java.util.ArrayList<>();
        for (Ledger.Account a : accounts) {
            if ("card".equals(a.type)) cards.add(a.name);
            else if ("bank".equals(a.type)) banks.add(a.name);
            else if ("cash".equals(a.type)) cash.add(a.name);
        }
        String mapped = d.last4.isEmpty() ? null : remembered.get(d.last4);
        if (d.atm) {
            String from = mapped != null && banks.contains(mapped) ? mapped : banks.size() == 1 ? banks.get(0) : "";
            return new String[]{from, cash.size() == 1 ? cash.get(0) : "", ""};
        }
        if ("transfer".equals(d.type)) {
            String card = mapped != null && cards.contains(mapped) ? mapped : cards.size() == 1 ? cards.get(0) : "";
            String from = mapped != null && banks.contains(mapped) ? mapped : banks.size() == 1 ? banks.get(0) : "";
            return new String[]{from, card, ""};
        }
        if (mapped != null) return new String[]{mapped, "", ""};
        java.util.List<String> pool = d.card ? cards : banks;
        if (pool.size() == 1) return new String[]{pool.get(0), "", d.last4.isEmpty() ? "" : "guessed from ••" + d.last4};
        return new String[]{"", "", "pick the account"};
    }

    static String guessCategory(Draft d, String body, java.util.Collection<String> existing, Map<String, String> learned) {
        if ("transfer".equals(d.type)) return "Transfer";
        String key = d.description.toLowerCase(Locale.ROOT);
        if (!key.isEmpty() && learned.containsKey(key)) return learned.get(key);
        Map<String, String> lower = new java.util.HashMap<>();
        for (String c : existing) lower.put(c.toLowerCase(Locale.ROOT), c);
        String hay = (d.description + " " + body).toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String[]> e : KEYWORDS.entrySet()) {
            String cat = e.getKey().toLowerCase(Locale.ROOT);
            if (!lower.containsKey(cat)) continue;
            for (String w : e.getValue()) if (hay.contains(w)) return lower.get(cat);
        }
        return "";
    }
}
