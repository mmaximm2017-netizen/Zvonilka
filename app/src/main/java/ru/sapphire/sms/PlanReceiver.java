package ru.sapphire.sms;

import android.content.*;

public final class PlanReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        // The receiver is private. All data comes from our DB, never the incoming intent.
        if (i==null || i.getAction()==null) return;
        switch(i.getAction()) {
            case "ru.sapphire.sms.WAKE":
            case Intent.ACTION_BOOT_COMPLETED:
            case Intent.ACTION_MY_PACKAGE_REPLACED:
            case Intent.ACTION_TIME_CHANGED:
            case Intent.ACTION_TIMEZONE_CHANGED:
            case "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED":
                if(Planner.exact(c)) Planner.tick(c,
                    i.getAction().equals("ru.sapphire.sms.WAKE")?"Основной таймер":
                    i.getAction().equals(Intent.ACTION_BOOT_COMPLETED)?"После перезагрузки":
                    i.getAction().equals(Intent.ACTION_MY_PACKAGE_REPLACED)?"После обновления":
                    i.getAction().contains("PERMISSION")?"Возврат разрешения":"Смена времени");
                break;
            default: break;
        }
    }
}
