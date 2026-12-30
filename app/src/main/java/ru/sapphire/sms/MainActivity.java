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
        u.pad(title,18,8);
        title.addView(u.text("SMS по времени",27,u.ink,true),u.flex());
        TextView help=u.button("?",false,v->help());
        help.setContentDescription("Настройки и справка");
        title.addView(help,new LinearLayout.LayoutParams(u.dp(48),-2));
        root.addView(title,u.fill());

        LinearLayout tabs=u.row();
        tabs.setBackground(u.round(u.dark?0xFF282E37:0xFFE2E7EF,16));
        u.pad(tabs,3,3);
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
        scroll.addView(rows,new ScrollView.LayoutParams(-1,-2));
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout bottom=u.col();
        u.pad(bottom,16,10);
        add=u.button("＋  Создать SMS",true,v->compose(0,false));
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
        t.setBackground(u.ripple(selected?u.card:0,13));
        t.setSelected(selected);
        t.setTextColor(selected?u.ink:u.muted);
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
        add.setVisibility(!history && !data.isEmpty()?View.VISIBLE:View.GONE);
        clear.setVisibility(history && !data.isEmpty()?View.VISIBLE:View.GONE);
        rows.setGravity(data.isEmpty()?Gravity.CENTER:Gravity.TOP);
        if(data.isEmpty()) {
            rows.addView(u.empty(history,v->compose(0,false)),u.fill());
            return;
        }
        if(!history) {
            boolean manual=false,auto=false,simChanged=false;
            int sim=-1;
            try { sim=SmsTransport.selectedSim(); } catch(RuntimeException ignored) { }
            for(Item t:data) {
                manual|=t.manual();
                auto|=!t.manual();
                simChanged|=!t.manual() && t.sim!=sim;
            }
            if(!Planner.exact(this)) warning("Расписание приостановлено. Разрешить точные напоминания",
                    v->u.settings(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM));
            if(auto && !SmsTransport.permitted(this)) warning("Нет разрешения SMS. Открыть настройки",
                    v->u.settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS));
            if(simChanged) warning("Проверьте основную SIM для SMS и сохраните расписание заново",v->help());
            if(manual && !Planner.notifications(this)) warning("Включите уведомления для напоминаний",
                    v->notifications());
        }
        LocalDate prev=null;
        for(Item t:data) {
            if(!history && !t.due.toLocalDate().equals(prev)) {
                prev=t.due.toLocalDate();
                TextView date=u.text(Ui.date(prev),16,u.muted,true);
                u.pad(date,4,8);
                rows.addView(date,u.fill());
            }
            rows.addView(card(t),u.fill());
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
    private LinearLayout card(Item t) {
        LinearLayout l=u.panel();
        l.setBackground(u.ripple(u.card,20));
        LinearLayout top=u.row();
        TextView title=u.text(t.title(),18,u.ink,true);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(title,u.flex());
        top.addView(u.hgap(8));
        top.addView(u.text(t.due.format(Ui.CLOCK),20,history?u.muted:u.accent,true));
        l.addView(top,u.fill());
        l.addView(u.gap(8));
        TextView body=u.text(t.body,16,u.ink,false);
        body.setMaxLines(3);
        body.setEllipsize(TextUtils.TruncateAt.END);
        l.addView(body,u.fill());
        l.addView(u.gap(12));
        String foot;
        int color=u.muted;
        if(history) {
            foot=Ui.date(t.due.toLocalDate())+"  ·  "+state(t);
            if ("sent".equals(t.state)) color=u.good;
            else if("missed".equals(t.state)||"failed".equals(t.state)||"unknown".equals(t.state)) color=u.danger;
        } else foot=Rules.repeat(t.mask)+"  ·  "+(t.manual()?"Напоминание":"Автоматически");
        l.addView(u.text(foot,14,color,true),u.fill());
        if(!t.note.isEmpty()) {
            l.addView(u.gap(6));
            l.addView(u.text(t.note,14,u.muted,false),u.fill());
        }
        l.setOnClickListener(v->details(t));
        return l;
    }
    private void compose(long id,boolean copy) {
        startActivity(new Intent(this,ComposeActivity.class).putExtra("id",id).putExtra("copy",copy));
    }
    private void details(Item t) {
        boolean h=!t.state.isEmpty();
        String info=(t.name.isEmpty()?"":t.phone+"\n")+Ui.stamp(t.due)+"\n"
                +(h?state(t):Rules.repeat(t.mask)+" · "+(t.manual()?"Напоминание":"Автоматически"))
                +(t.note.isEmpty()?"":"\n"+t.note)+"\n\n"+t.body;
        if(h && "sent".equals(t.state)) info+="\n\nСеть подтвердила отправку. Доставка получателю не проверялась.";
        if(h && t.state.equals("pending")) info+="\n\nЧтобы избежать дубля, сначала проверьте исходящие.";
        AlertDialog.Builder d=new AlertDialog.Builder(this).setTitle(t.title()).setMessage(info)
             .setNegativeButton("Закрыть",null);
        if(h) {
            if(t.manual()) d.setPositiveButton("В сообщения",(x,y)->openSms(t));
            else d.setPositiveButton("Создать похожее",(x,y)->compose(t.id,true));
            if(!"pending".equals(t.state) || System.currentTimeMillis()-t.started>Rules.GRACE)
                d.setNeutralButton("Удалить",(x,y)->remove(t,true));
        } else {
            d.setPositiveButton("Изменить",(x,y)->compose(t.id,false));
            d.setNeutralButton("Отменить SMS",(x,y)->remove(t,false));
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
        new AlertDialog.Builder(this).setTitle("Как работает расписание")
            .setMessage("Автоотправка идёт через основную SIM для SMS. При её смене сохраните планы заново. "
                +"Стоимость зависит от тарифа и числа частей.\n\nВремя местное. После перезагрузки разблокируйте телефон. "
                +"При задержке более 15 минут отправка пропускается. После принудительной остановки откройте приложение снова."
                +"\n\nДля HONOR разрешите автозапуск и работу в фоне в настройках запуска приложений."
                +"\n\nУведомления нужны для напоминаний и сообщений об ошибках. В истории хранятся до 100 последних записей."
                +"\n\nSMS по времени 1.0")
            .setNegativeButton("Закрыть",null).setNeutralButton("Уведомления",(x,y)->notifications())
            .setPositiveButton("Настройки",(x,y)->u.settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)).show();
    }
}
