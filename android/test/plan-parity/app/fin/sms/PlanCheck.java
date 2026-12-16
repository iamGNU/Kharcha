package app.fin.sms;

import org.json.JSONObject;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.LocalDate;

public class PlanCheck {
    public static void main(String[] a) throws Exception {
        JSONObject state = new JSONObject(new String(Files.readAllBytes(Paths.get(a[0])), "UTF-8"));
        Ledger l = Ledger.from(state, null);
        System.out.println(Plan.of(l, LocalDate.now()).toJson().toString(1));
    }
}
