package ru.sapphire.sms;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.util.List;
import java.lang.ref.WeakReference;

public final class MainActivity extends Activity {
    private static WeakReference<MainActivity> current=new WeakReference<>(null);
    private Ui u;
    private Store store;
    private boolean history;
    private ScrollView scroll;
    private LinearLayout rows;
    private TextView scheduleTab, historyTab, add, clear;
    private long showId;
    private final Runnable refresh=this::render;

    static void changed() {
        MainActivity a=current.get();
        if(a!=null) a.render();
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        u=new Ui(this);
        store=Store.get(this);
        history=b!=null && b.getBoolean("history");
        if(b==null) showId=getIntent().getLongExtra("show",0);
        LinearLayout root=u.col();
        LinearLayout title=u.row();
        u.pad(title,18,10);
        TextView heading=u.text("SMS по времени",27,u.ink,true);
        title.addView(heading,u.flex());
        title.addView(u.circle("settings","Настройки и справка",v->help()),u.size(48,48));
        root.addView(title,u.fill());

        LinearLayout tabs=u.row();
        u.frost(tabs,28,true);
        u.pad(tabs,4,4);
        scheduleTab=u.button("В планах",false,v->tab(false));
        historyTab=u.button("История",false,v->tab(true));
        tabs.addView(scheduleTab,u.flex());
        tabs.addView(historyTab,u.flex());
        LinearLayout.LayoutParams tp=u.fill();
        tp.setMargins(u.dp(16),u.dp(4),u.dp(16),0);
        root.addView(tabs,tp);
        scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        rows=u.col();
        u.pad(rows,16,16);
        u.scrollGlass(scroll,rows);
        scroll.addView(rows,new ScrollView.LayoutParams(-1,-2));
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout bottom=u.col();
        u.pad(bottom,18,12);
        add=u.button("Создать SMS",true,v->compose(0,false));
        u.buttonArt(add,"plus");
        clear=u.action("Очистить историю",v->clearHistory());
        bottom.addView(add,u.fill());
        bottom.addView(clear,u.fill());
        root.addView(bottom,u.fill());
        u.root(root);
    }

    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        out.putBoolean("history",history);
    }
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        showId=i.getLongExtra("show",0);
    }
    @Override protected void onResume() {
        super.onResume();
        if(showId>0) history=true;
        try { Planner.arm(this); } catch(RuntimeException ignored) { }
        current=new WeakReference<>(this);
        render();
        if(showId>0) {
            Item h=store.find(showId,true);
            showId=0;
            if(h!=null) details(h);
        }
    }
    @Override protected void onPause() {
        rows.removeCallbacks(refresh);
        current.clear();
        super.onPause();
    }
    private void tab(boolean h) {
        history=h;
        render();
        scroll.scrollTo(0,0);
    }
    private void activeTab(TextView t,boolean selected) {
        t.setBackground(selected? u.press(u.gradient(u.dark?0xbb4164a1:0xfeffffff,
                u.dark?0xb92f4676:0xd9f4faff,23,u.dark?0x7ea7d7ff:0xfaffffff),23):u.ripple(0,23));
        t.setSelected(selected);
        int color=selected?u.accent:u.muted;
        t.setTextColor(color);
        t.setTextSize(15);
        u.icon(t,t==historyTab?"history":"clock",color,19);
        t.setMinHeight(u.dp(44));
        t.setMinimumHeight(u.dp(44));
        u.pad(t,getResources().getConfiguration().screenWidthDp>=360?16:9,7);
    }
    private void warning(String s,View.OnClickListener action) {
        TextView warn=u.button(s,false,action);
        warn.setTextColor(u.danger);
        warn.setBackground(u.ripple(u.card,16));
        warn.setTextSize(15);
        rows.addView(warn,u.fill());
        rows.addView(u.gap(12));
    }
    private void render() {
        rows.removeCallbacks(refresh);
        rows.removeAllViews();
        activeTab(scheduleTab,!history);
        activeTab(historyTab,history);
        List<Item> data=store.list(history);
        add.setVisibility(history?View.GONE:View.VISIBLE);
        clear.setVisibility(history && !data.isEmpty()?View.VISIBLE:View.GONE);
        rows.setGravity(data.isEmpty()?Gravity.CENTER:Gravity.TOP);
        if(data.isEmpty()) {
            rows.addView(u.empty(history),u.fill());
            return;
        }
        if(!history) {
            boolean manual=false,auto=false,needsPhone=false;
            for(Item t:data) {
                manual|=t.manual();
                auto|=!t.manual();
                needsPhone|=t.explicitSim;
            }
            if(!Planner.exact(this)) warning("Расписание приостановлено. Разрешить точные напоминания",
                    v->u.settings(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM));
            if(auto && !SmsTransport.permitted(this)) warning("Нет разрешения SMS. Открыть настройки",
                    v->u.settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS));
            if(needsPhone && !Sims.permitted(this)) warning("Вернуть доступ к выбранным SIM",
                    v->u.settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS));
            if(manual && !Planner.notifications(this)) warning("Включите уведомления для напоминаний",
                    v->notifications());
        }
        List<Sims.Line> active=history?java.util.Collections.emptyList():Sims.active(this);
        int primary=-1;
        if(!history)try { primary=SmsTransport.selectedSim(); } catch(RuntimeException ignored) {}
        LocalDate prev=null;
        for(Item t:data) {
            if(!t.due.toLocalDate().equals(prev)) {
                prev=t.due.toLocalDate();
                TextView date=u.text(Ui.date(prev),18,u.ink,true);
                u.pad(date,4,8);
                rows.addView(date,u.fill());
            }
            boolean missing=!history && !t.manual() && (t.explicitSim
                    ? Sims.find(active,t.sim)==null : t.sim!=primary);
            rows.addView(card(t,missing),u.fill());
            rows.addView(u.gap(12));
        }
        rows.postDelayed(refresh,60_000L);
    }
    private String state(Item t) {
        switch(t.state) {
            case "pending": return System.currentTimeMillis()-t.started>Rules.GRACE?
                    "Отправка не подтверждена":"Ждём ответ сети";
            case "sent": return "Отправлено";
            case "manual": return "Ждёт отправки вручную";
            case "opened": return "Открыто в «Сообщениях»";
            case "failed": return "Ошибка";
            case "missed": return "Пропущено";
            default: return "Отправка не подтверждена";
        }
    }
    private static String sender(Item t) {
        return t.manual()?"Напоминание":t.simLabel.isEmpty()?"Основная SIM":t.simLabel;
    }
    private LinearLayout card(Item t,boolean missing) {
        LinearLayout l=u.panel();
        l.setForeground(u.ripple(0,25));
        LinearLayout top=u.row();
        String initials="";
        for(String word:t.name.trim().split("\\s+")){
            if(word.isEmpty()) continue;
            initials+=word.substring(0,word.offsetByCodePoints(0,1));
            if(initials.codePointCount(0,initials.length())==2) break;
        }
        TextView avatar=u.label(initials.toUpperCase(Ui.RU),16,0xffffffff,true);
        int[] starts={0xff258bff,0xff796bff,0xff00b7bf,0xffb05feb};
        int[] ends={0xff2951d4,0xff5842cf,0xff00858b,0xff883dd1};
        int idx=t.title().hashCode() & 3;
        avatar.setBackground(u.gradient(starts[idx],ends[idx],24,0x88ffffff));
        if(t.name.isEmpty()){
            avatar.setCompoundDrawables(u.glyph("person",0xffffffff,22),null,null,null);
            u.pad(avatar,10,0);
        }
        top.addView(avatar,u.size(42,42));
        top.addView(u.hgap(11));
        LinearLayout names=u.col();
        TextView title=u.text(t.title(),17,u.ink,true);
        title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);
        names.addView(title,u.fill());
        if(!t.name.isEmpty()){
            names.addView(u.gap(2));
            TextView phone=u.text(t.phone,13,u.muted,false);
            phone.setSingleLine(true);phone.setEllipsize(TextUtils.TruncateAt.END);
            names.addView(phone,u.fill());
        }
        top.addView(names,u.flex());
        top.addView(u.hgap(5));
        top.addView(u.text(t.due.format(Ui.CLOCK),21,history?u.muted:u.ink,true));
        l.addView(top,u.fill());
        l.addView(u.gap(11));
        TextView body=u.text(t.body,16,u.ink,false);
        body.setMaxLines(3);
        body.setEllipsize(TextUtils.TruncateAt.END);
        l.addView(body,u.fill());
        l.addView(u.gap(12));
        l.addView(u.divider());
        l.addView(u.gap(10));
        LinearLayout meta=u.row();
        int color=u.muted;
        if(history) {
            if ("sent".equals(t.state)) color=u.good;
            else if("missed".equals(t.state)||"failed".equals(t.state)||"unknown".equals(t.state)) color=u.danger;
        }
        int ink=missing?u.danger:u.accent;
        TextView badge=u.text(sender(t),13,ink,true);
        badge.setMaxLines(2);badge.setEllipsize(TextUtils.TruncateAt.END);
        u.icon(badge,t.manual()?"bell":"sim",ink,16);
        badge.setBackground(u.round(u.dark?0x289ac9ff:0x160070ff,14));
        u.pad(badge,9,5);
        badge.setMaxWidth(u.dp(Math.max(110,(getResources().getConfiguration().screenWidthDp-64)*56/100)));
        meta.addView(badge,new LinearLayout.LayoutParams(-2,-2));
        meta.addView(u.hgap(6));
        TextView status=u.text(history?state(t):Rules.repeat(t.mask),13,color,true);
        status.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        meta.addView(status,u.flex());
        l.addView(meta,u.fill());
        if(missing || !t.note.isEmpty()) {
            l.addView(u.gap(8));
            l.addView(u.text(missing?"SIM недоступна. Выберите другую в настройках этого SMS.":t.note,
                    14,missing?u.danger:u.muted,false),u.fill());
        }
        l.setOnClickListener(v->details(t));
        return l;
    }
    private void compose(long id,boolean copy) {
        startActivity(new Intent(this,ComposeActivity.class).putExtra("id",id).putExtra("copy",copy));
    }
    private void details(Item t) {
        boolean h=!t.state.isEmpty();
        LinearLayout content=u.col();
        Dialog d=u.sheet(t.title(),content);
        if(!t.name.isEmpty()) {
            content.addView(u.text(t.phone,16,u.muted,false),u.fill());
            content.addView(u.gap(8));
        }
        content.addView(u.text(Ui.stamp(t.due)+" · "+Rules.repeat(t.mask),16,u.ink,true),u.fill());
        content.addView(u.gap(6));
        TextView via=u.text(sender(t),15,u.accent,true);
        u.icon(via,t.manual()?"bell":"sim",u.accent,18);
        content.addView(via,u.fill());
        content.addView(u.gap(12));
        TextView msg=u.text(t.body,17,u.ink,false);
        msg.setBackground(u.round(u.dark?0x28549fee:0xbfffffff,17));u.pad(msg,14,14);
        msg.setTextIsSelectable(true);
        content.addView(msg,u.fill());
        if(h) {
            content.addView(u.gap(12));
            if(!t.trace.isEmpty()){content.addView(u.text(t.trace,14,u.muted,false),u.fill());content.addView(u.gap(10));}
            String detail=state(t)+(t.note.isEmpty()?"":"\n"+t.note);
            if("sent".equals(t.state))detail+="\nДоставка адресату не проверялась.";
            if("pending".equals(t.state))detail+="\nПеред повтором проверьте исходящие.";
            content.addView(u.text(detail,15,u.muted,false),u.fill());
        }
        content.addView(u.gap(18));
        content.addView(u.button(h?(t.manual()?"В сообщения":"Создать похожее"):"Изменить SMS",true,v->{
            d.dismiss();
            if(h && t.manual())openSms(t);else compose(t.id,h);
        }),u.fill());
        if(!h || !"pending".equals(t.state) || System.currentTimeMillis()-t.started>Rules.GRACE){
            TextView remove=u.action(h?"Удалить запись":"Отменить отправку",v->{d.dismiss();remove(t,h);});
            remove.setTextColor(u.danger);content.addView(remove,u.fill());
        }
        d.show();
    }
    private void openSms(Item t) {
        try {
            startActivity(new Intent(Intent.ACTION_SENDTO,Uri.fromParts("smsto",t.phone,null))
                    .putExtra("sms_body",t.body));
            store.state(t,"opened","Отправку нужно подтвердить в приложении SMS.");
            getSystemService(NotificationManager.class).cancel((int)t.id);
        } catch(ActivityNotFoundException e) { u.toast("Не найдено приложение для SMS"); }
    }
    private void remove(Item t,boolean h) {
        new AlertDialog.Builder(this).setTitle(h?"Удалить запись?":"Отменить отправку?")
            .setMessage(t.title()+"\n"+Ui.stamp(t.due)+(!h && t.mask!=0?"\nВсе будущие повторы также отменятся.":""))
            .setNegativeButton("Назад",null).setPositiveButton(h?"Удалить":"Отменить отправку",(x,y)->{
                if(!store.remove(t,h)) u.toast("Запись уже изменилась. Проверьте историю.");
                if(h) getSystemService(NotificationManager.class).cancel((int)t.id);
                else try{ Planner.arm(this); } catch(RuntimeException ignored) {}
                render();
            }).show();
    }
    private void clearHistory() {
        new AlertDialog.Builder(this).setTitle("Очистить историю?")
            .setMessage("Сообщения в планах и текущие отправки сохранятся. Системная история SMS останется на телефоне.")
            .setNegativeButton("Назад",null).setPositiveButton("Очистить",(x,y)->{
                store.clearHistory();
                getSystemService(NotificationManager.class).cancelAll();
                render();
            }).show();
    }
    private void notifications() {
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                !=android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},45);
        else u.notificationSettings();
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){
        super.onRequestPermissionsResult(code,permissions,results);
        if(code==45 && !Planner.notifications(this)) {
            new AlertDialog.Builder(this).setTitle("Уведомления выключены")
                .setMessage("Для напоминаний и отчётов об ошибках включите уведомления приложения.")
                .setNegativeButton("Позже",null)
                .setPositiveButton("Настройки",(d,w)->u.notificationSettings()).show();
        }
    }
    private void help() {
        LinearLayout column=u.col();
        Dialog dialog=u.sheet("Настройки",column);
        int[] limits={5,15,30,60,120};
        String[] labels={"5 минут","15 минут","30 минут","1 час","2 часа"};
        int index=0;
        for(int i=0;i<limits.length;i++) if(Planner.grace(this)==limits[i])index=i;
        final int selected=index;
        column.addView(u.button("Допуск опоздания · "+labels[index],false,v->{
            dialog.dismiss();
            u.options("Допуск опоздания",labels,selected,i->{
                getSharedPreferences("schedule",0).edit().putInt("minutes",limits[i]).apply();
                help();
            });
        }),u.fill());
        column.addView(u.gap(8));
        column.addView(u.text("Для всех заданий, включая уже созданные. При большем опоздании отправка пропускается. Через 3 минуты после срока предусмотрена резервная проверка.",14,u.muted,false),u.fill());
        column.addView(u.gap(14));
        boolean restricted=Build.VERSION.SDK_INT>=28 && getSystemService(ActivityManager.class).isBackgroundRestricted();
        boolean exempt=getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
        boolean pending=!store.list(false).isEmpty();
        String status="Точные напоминания · "+(Planner.exact(this)?"разрешены":"отключены")
             +"\nРезерв · "+(!pending?"нет заданий":BackupJob.armed(this)?"назначен":"не назначен")
             +"\nФоновая работа · "+(restricted?"ограничена Android":"нет системного запрета")
             +"\nОптимизация батареи · "+(exempt?"исключение":"стандартная");
        column.addView(u.text(status,15,u.ink,true),u.fill());
        column.addView(u.gap(8));
        column.addView(u.button("Настройки батареи",false,v->{
            try{startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));}
            catch(RuntimeException e){u.settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);}
        }),u.fill());
        column.addView(u.gap(16));
        TextView sim=u.text("SIM для отправки",17,u.ink,true);
        u.icon(sim,"sim",u.accent,20);column.addView(sim,u.fill());
        column.addView(u.gap(8));
        column.addView(u.text("В каждом SMS можно выбрать отдельную SIM. Для списка карт разрешите доступ к телефону. Если карта отключена, сообщение не уйдёт с другой SIM.",15,u.muted,false),u.fill());
        column.addView(u.gap(14));
        column.addView(u.button("Разрешения приложения",false,v->{dialog.dismiss();u.settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);}),u.fill());
        column.addView(u.gap(8));
        column.addView(u.button("Уведомления об ошибках",false,v->{dialog.dismiss();notifications();}),u.fill());
        column.addView(u.gap(20));
        column.addView(u.text("Как работает расписание",17,u.ink,true),u.fill());
        column.addView(u.gap(8));
        column.addView(u.text("Время местное. После перезагрузки разблокируйте телефон. После принудительной остановки откройте приложение. Откройте запись в истории, чтобы увидеть время проверки и задержку."
            +"\n\nНа HONOR разрешите автозапуск и работу в фоне. Стоимость каждой части SMS зависит от тарифа оператора."
            +"\n\nВ истории хранятся до 100 последних записей.",15,u.muted,false),u.fill());
        column.addView(u.gap(18));
        column.addView(u.label("SMS по времени  ·  1.2",13,u.muted,false),u.fill());
        dialog.show();
    }
}
