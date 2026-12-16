package app.fin.sms;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

/**
 * "Share → Kharcha" from the messages app. A way to bring in a bank SMS without giving the app
 * SMS access: the text joins the same queue as SMS read automatically, and shows up in Activity
 * for review after the next sync. Anything that isn't a bank transaction is dropped right here.
 */
public class ShareActivity extends Activity {
    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Intent i = getIntent();
        CharSequence text = i == null ? null : i.getCharSequenceExtra(Intent.EXTRA_TEXT);
        String body = text == null ? "" : text.toString().trim();
        String msg;
        if (body.isEmpty()) {
            msg = "Nothing to add";
        } else if (!BankFilter.looksLikeTransaction("Shared", body)) {
            msg = "That doesn't look like a bank SMS with an amount";
        } else {
            Store.enqueue(this, "Shared", body, System.currentTimeMillis());
            Store.version++;
            SyncJob.scheduleNow(this);
            msg = Store.paired(this) || Store.phoneOnly(this) ? "Added to Kharcha. Check it in Activity."
                    : "Saved. Open Kharcha to finish setting it up.";
        }
        Toast.makeText(getApplicationContext(), msg, Toast.LENGTH_LONG).show();
        finish();
    }
}
