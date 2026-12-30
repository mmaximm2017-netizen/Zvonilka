package ru.sapphire.sms;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/** Only subscription IDs are used for routing. Slot and name are display metadata. */
final class Sims {
    private static final Pattern SPACES=Pattern.compile("[\\s\\p{Zs}]+");
    private static final Pattern SLOT_PREFIX=Pattern.compile(
            "^(?:sim|сим)(?:[- ]?(?:card|карта))? *[0-9]+(?: *[·:–-] *| +|$)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private Sims() {}

    static final class Line {
        final int id, slot;
        final String name;

        Line(int id, int slot, String name) {
            this(id,slot,name,null);
        }

        private Line(int id, int slot, CharSequence displayName, CharSequence carrier) {
            this.id=id;
            this.slot=slot;
            String display=clean(displayName);
            this.name=display.isEmpty() ? clean(carrier) : display;
        }

        String label() {
            String prefix=slot>=0 ? "SIM "+(slot+1) : "SIM";
            return name.isEmpty() ? prefix : prefix+" · "+name;
        }
    }

    private static String clean(CharSequence text) {
        if (text==null) return "";
        String s=SPACES.matcher(text).replaceAll(" ").trim();
        return SLOT_PREFIX.matcher(s).replaceFirst("").trim();
    }

    static boolean permitted(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_PHONE_STATE)==PackageManager.PERMISSION_GRANTED;
    }

    static List<Line> active(Context c) {
        try {
            if (!permitted(c)) return Collections.emptyList();
            SubscriptionManager manager=c.getSystemService(SubscriptionManager.class);
            if (manager==null) return Collections.emptyList();
            List<SubscriptionInfo> subscriptions=manager.getActiveSubscriptionInfoList();
            if (subscriptions==null) return Collections.emptyList();
            ArrayList<Line> lines=new ArrayList<>(subscriptions.size());
            for (SubscriptionInfo info : subscriptions) {
                if (info==null) continue;
                int id=info.getSubscriptionId();
                if (id<0 || id==Integer.MAX_VALUE) continue;
                lines.add(new Line(id,info.getSimSlotIndex(),info.getDisplayName(),info.getCarrierName()));
            }
            return lines;
        } catch (RuntimeException unavailable) {
            // Permission may be revoked or the telephony service restarted mid-query.
            return Collections.emptyList();
        }
    }

    static Line find(List<Line> lines, int id) {
        for (Line line : lines) if (line.id==id) return line;
        return null;
    }

    static boolean valid(Context c, Item t) {
        try {
            if (t.manual() && !t.explicitSim) return true;
            require(c,t);
            return true;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    static void require(Context c, Item t) {
        if (t.manual() || t.sim==Integer.MAX_VALUE)
            throw new IllegalStateException("Выберите SIM для отправки SMS.");
        if (t.explicitSim) {
            if (!permitted(c))
                throw new IllegalStateException("Для проверки выбранной SIM разрешите доступ к телефону в настройках приложения.");
            if (find(active(c),t.sim)==null)
                throw new IllegalStateException("Выбранная SIM недоступна. Включите её или выберите другую в расписании.");
            return;
        }
        if (t.sim!=SmsTransport.selectedSim())
            throw new IllegalStateException("SIM для SMS по умолчанию изменилась. Проверьте расписание.");
    }
}
