package app.fin.sms;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.telephony.SmsMessage;

import java.util.LinkedHashMap;
import java.util.Map;

/** Runs when an SMS arrives. Keeps bank transaction alerts and asks for a sync. */
public class SmsReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) return;
        SmsMessage[] parts = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (parts == null || parts.length == 0) return;

        // A long SMS arrives in several parts; join them per sender.
        Map<String, StringBuilder> bodies = new LinkedHashMap<>();
        Map<String, Long> times = new LinkedHashMap<>();
        for (SmsMessage m : parts) {
            if (m == null) continue;
            String from = m.getDisplayOriginatingAddress();
            if (from == null) from = "";
            StringBuilder sb = bodies.get(from);
            if (sb == null) {
                sb = new StringBuilder();
                bodies.put(from, sb);
                times.put(from, m.getTimestampMillis());
            }
            String b = m.getDisplayMessageBody();
            if (b != null) sb.append(b);
        }

        boolean added = false;
        for (Map.Entry<String, StringBuilder> e : bodies.entrySet()) {
            String sender = e.getKey(), body = e.getValue().toString();
            if (BankFilter.looksLikeTransaction(sender, body)) {
                added |= Store.enqueue(context, sender, body, times.get(sender));
            }
        }
        if (added) SyncJob.scheduleNow(context);
    }
}
