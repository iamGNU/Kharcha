package app.fin.sms;

import java.util.regex.Pattern;

/**
 * Decides on the phone which SMS are worth sending to the laptop. Deliberately loose about
 * wording (the laptop does the real parsing) but strict about privacy: personal messages from
 * phone numbers, OTPs and anything without an amount never leave the phone.
 */
final class BankFilter {
    private BankFilter() {}

    // Bank alerts come from short alphanumeric headers like "AD-HDFCBK", never from +91 numbers.
    private static final Pattern PHONE_NUMBER = Pattern.compile("^\\+?[0-9 ]{7,}$");
    private static final Pattern AMOUNT = Pattern.compile(
            "(?i)(rs\\.?|inr|₹)\\s*:?\\s*[0-9]|\\b(debited|credited)\\s+(by|with|for)\\s+[0-9]");
    private static final Pattern MONEY_WORDS = Pattern.compile(
            "(?i)\\b(debited|credited|spent|paid|sent|withdrawn|withdrawal|received|deposited|"
                    + "refund(ed)?|reversed|purchase|txn|transaction|transferred)\\b");
    private static final Pattern OTP = Pattern.compile(
            "(?i)\\b(otp|one[ -]time password|verification code)\\b");

    static boolean looksLikeTransaction(String sender, String body) {
        if (sender == null || body == null) return false;
        if (PHONE_NUMBER.matcher(sender.trim()).matches()) return false;
        if (OTP.matcher(body).find()) return false;
        return AMOUNT.matcher(body).find() && MONEY_WORDS.matcher(body).find();
    }
}
