package ru.sapphire.sms;

import android.app.*;
import android.content.*;
import android.os.Build;
import java.time.*;
import java.util.List;

final class Planner {
    private static final String CHANNEL="schedule";
    private static final int IMM=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
    private Planner() {}

    static boolean exact(Context c) {
        return Build.VERSION.SDK_INT<31 || c.getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }
    static void arm(Context c) {
        long first=Long.MAX_VALUE;
        ZoneId zone=ZoneId.systemDefault();
        for(Item t:Store.get(c).list(false)) first=Math.min(first,Rules.millis(t.due,zone));
        schedule(c,first);
        BackupJob.arm(c,first);
    }
    private static void schedule(Context c,long first) {
        AlarmManager alarms=c.getSystemService(AlarmManager.class);
        PendingIntent pi=PendingIntent.getBroadcast(c,1,new Intent(c,PlanReceiver.class)
                .setAction("ru.sapphire.sms.WAKE"),IMM);
        if(first==Long.MAX_VALUE) { alarms.cancel(pi); return; }
        if(!exact(c)) throw new SecurityException("Разрешите точные напоминания");
        alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,first,pi);
    }

    static boolean notifications(Context c) {
        NotificationManager m=c.getSystemService(NotificationManager.class);
        m.createNotificationChannel(new NotificationChannel(CHANNEL,"Напоминания и ошибки",
                NotificationManager.IMPORTANCE_DEFAULT));
        return m.areNotificationsEnabled() && m.getNotificationChannel(CHANNEL).getImportance()!=NotificationManager.IMPORTANCE_NONE;
    }
    static boolean alert(Context c,Item h,String title) {
        try {
            if (!notifications(c)) return false;
            PendingIntent show=PendingIntent.getActivity(c,(int)h.id,
                    new Intent(c,MainActivity.class).putExtra("show",h.id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),IMM);
            Notification n=new Notification.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_notice)
                    .setContentTitle(title).setContentText("Откройте историю, чтобы посмотреть подробности.")
                    .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true)
                    .setContentIntent(show).build();
            c.getSystemService(NotificationManager.class).notify((int)h.id,n);
            return true;
        } catch(RuntimeException denied) { return false; }
    }

    private static void dispatch(Context c,Store store,Item h) {
        if ("missed".equals(h.state)) {
            alert(c,h,"Пропущено время SMS");
            return;
        }
        if (h.manual()) {
            if(!alert(c,h,"Пора отправить SMS"))
                store.state(h,"failed","Уведомления отключены. SMS не отправлено.");
            return;
        }
        try {
            SmsTransport.send(c,h);
            return;
        } catch(SecurityException denied) {
            store.state(h,"failed","Android запретил отправку. Проверьте разрешение SMS.");
        } catch(IllegalArgumentException|IllegalStateException|UnsupportedOperationException ex) {
            store.state(h,"failed",ex.getMessage()==null?"Проверьте SIM и номер":ex.getMessage());
        } catch(RuntimeException uncertain) {
            store.state(h,"unknown","Нет подтверждения от Android. Сначала проверьте исходящие.");
        }
        alert(c,h,"Проверьте отправку SMS");
    }

    /** Single alarm, one pass for all due items. Boot and clock changes use the same path. */
    static int grace(Context c){
        return c.getSharedPreferences("schedule",0).getInt("minutes",15);
    }
    static void tick(Context c) {tick(c,"Основной таймер");}
    static void tick(Context c,String source) {
        Store db=Store.get(c);
        ZoneId zone=ZoneId.systemDefault();
        List<Item> rows=db.list(false);
        // Keep a wakeup if the process dies after a durable claim. Only unclaimed
        // rows can be picked up. The normal finally block replaces it on success.
        if(!rows.isEmpty()) {
            long now=System.currentTimeMillis();
            long guard=now+60_000L;
            for(Item t:rows) {
                long time=Rules.millis(t.due,zone);
                if(time>now) guard=Math.min(time,guard);
            }
            try { schedule(c,guard); } catch(RuntimeException ignored) { }
        }
        try {
            for(Item t:rows) {
                long now=System.currentTimeMillis();
                int minutes=grace(c);
                Rules.Step s=Rules.due(t.due,t.mask,now,zone,minutes*60000L);
                if (s==null) continue;
                long lag=Math.max(0,now-Rules.millis(s.due,zone))/1000;
                String trace=source+" · "+Instant.ofEpochMilli(now).atZone(zone).format(
                    java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss"))
                    +"\nЗадержка "+lag/60+" мин "+lag%60+" с. Допуск "+minutes+" мин.";
                if(s.expired) trace+=zone.getRules().getValidOffsets(s.due).isEmpty()
                    ?" Время пропущено при переводе часов.":" Превышен допуск. Попытки отправки не было.";
                Item h=db.claim(t,s,now,trace);
                if (h!=null) dispatch(c,db,h);
            }
        } finally {
            try { arm(c); } catch(RuntimeException e) {
                if(!rows.isEmpty()) alert(c,rows.get(0),"Проверьте доступ к точным напоминаниям");
            }
            MainActivity.changed();
        }
    }
}
