package ru.sapphire.sms;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.telephony.SmsManager;
import android.telephony.SubscriptionManager;
import java.util.ArrayList;

final class SmsTransport {
    private SmsTransport() {}

    static boolean permitted(Context c) {
        return c.checkSelfPermission(Manifest.permission.SEND_SMS)==PackageManager.PERMISSION_GRANTED;
    }

    static int selectedSim() {
        int sub=SubscriptionManager.getDefaultSmsSubscriptionId();
        if (sub<0 || sub==Integer.MAX_VALUE || (Build.VERSION.SDK_INT>=29 &&
                (!SubscriptionManager.isUsableSubscriptionId(sub) || SubscriptionManager.getSlotIndex(sub)<0)))
            throw new IllegalStateException("Выберите SIM для SMS по умолчанию в настройках телефона");
        return sub;
    }

    @SuppressWarnings("deprecation")
    static void send(Context c, Item h) {
        if (!permitted(c)) throw new SecurityException("Нет разрешения SMS");
        String number=Rules.number(h.phone);
        if(h.body.trim().isEmpty()) throw new IllegalArgumentException("Пустое сообщение");
        String feature=Build.VERSION.SDK_INT>=33?PackageManager.FEATURE_TELEPHONY_MESSAGING
                :PackageManager.FEATURE_TELEPHONY;
        if(!c.getPackageManager().hasSystemFeature(feature))
            throw new UnsupportedOperationException("Телефон не поддерживает SMS");
        if(h.sim!=selectedSim()) throw new IllegalStateException("SIM для SMS изменилась. Проверьте расписание.");
        SmsManager sms;
        if(Build.VERSION.SDK_INT>=31) {
            SmsManager base=c.getSystemService(SmsManager.class);
            if (base==null) throw new IllegalStateException("Служба SMS недоступна");
            sms=base.createForSubscriptionId(h.sim);
        } else sms=SmsManager.getSmsManagerForSubscriptionId(h.sim);

        ArrayList<String> parts=sms.divideMessage(h.body);
        int total=parts.size();
        if(total==0 || total>255 || !h.body.equals(String.join("",parts)))
            throw new IllegalArgumentException("Не удалось разделить SMS. Сократите текст.");
        ArrayList<PendingIntent> sent=new ArrayList<>(total);
        for(int i=0;i<total;i++) sent.add(sentIntent(c,h,i,total));
        if (selectedSim()!=h.sim) throw new IllegalStateException("SIM для SMS изменилась");
        if(total==1) sms.sendTextMessage(number,null,h.body,sent.get(0),null);
        else sms.sendMultipartTextMessage(number,null,parts,sent,null);
    }

    static PendingIntent sentIntent(Context c,Item h,int i,int total) {
        Uri uri=new Uri.Builder().scheme("smsresult").authority(c.getPackageName())
                .appendPath(Long.toString(h.id)).appendPath(h.version)
                .appendPath(Integer.toString(i)).build();
        Intent result=new Intent(c,SentReceiver.class)
                .setAction("ru.sapphire.sms.SENT").setData(uri)
                .putExtra("id",h.id).putExtra("token",h.version)
                .putExtra("part",i).putExtra("total",total);
        return PendingIntent.getBroadcast(c,0,result,
                PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_ONE_SHOT);
    }

    static String error(int code) {
        switch(code) {
            case Activity.RESULT_OK: return null;
            case SmsManager.RESULT_ERROR_RADIO_OFF: return "Сотовая связь выключена. Проверьте авиарежим";
            case SmsManager.RESULT_ERROR_NO_SERVICE:
            case SmsManager.RESULT_RADIO_NOT_AVAILABLE:
            case SmsManager.RESULT_RIL_RADIO_NOT_AVAILABLE:
            case SmsManager.RESULT_RIL_NETWORK_NOT_READY: return "Мобильная сеть недоступна";
            case SmsManager.RESULT_RIL_SIM_ABSENT: return "SIM не обнаружена";
            case SmsManager.RESULT_ERROR_LIMIT_EXCEEDED:
            case SmsManager.RESULT_RIL_REQUEST_RATE_LIMITED: return "Превышен лимит отправки SMS";
            case SmsManager.RESULT_ERROR_FDN_CHECK_FAILURE: return "SIM запрещает отправку на этот номер";
            case SmsManager.RESULT_ERROR_SHORT_CODE_NEVER_ALLOWED:
            case SmsManager.RESULT_ERROR_SHORT_CODE_NOT_ALLOWED: return "Отправка на короткий номер запрещена";
            case SmsManager.RESULT_NETWORK_REJECT:
            case SmsManager.RESULT_RIL_NETWORK_REJECT: return "Сеть отклонила SMS";
            case SmsManager.RESULT_NETWORK_ERROR:
            case SmsManager.RESULT_RIL_NETWORK_ERR: return "Ошибка мобильной сети";
            case SmsManager.RESULT_OPERATION_NOT_ALLOWED:
            case SmsManager.RESULT_RIL_OPERATION_NOT_ALLOWED: return "Отправка SMS запрещена";
            default: return "Ошибка отправки SMS (код "+code+")";
        }
    }
}
