package ru.sapphire.sms;

import android.content.*;

public final class SentReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (i==null || !"ru.sapphire.sms.SENT".equals(i.getAction())) return;
        Store db=Store.get(c);
        long id=i.getLongExtra("id",-1);
        String error=SmsTransport.error(getResultCode());
        if (!db.part(id,i.getStringExtra("token"),i.getIntExtra("part",-1),
                i.getIntExtra("total",0),error)) return;
        if(error!=null) Planner.alert(c,db.find(id,true),"Ошибка отправки SMS");
        MainActivity.changed();
    }
}
