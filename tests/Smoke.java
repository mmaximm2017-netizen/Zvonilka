package ru.sapphire.sms;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.sqlite.SQLiteDatabase;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.time.*;

public final class Smoke extends Instrumentation {
    private int checks=0;
    private Throwable failed;
    private Context ctx;
    private boolean compact;

    @Override public void onCreate(Bundle b) {super.onCreate(b);compact=b!=null && "1".equals(b.getString("compact"));start();}
    private void check(boolean yes,String what) {
        if(!yes) throw new AssertionError(what);
        checks++;
    }
    private void main(Runnable work) throws Throwable {
        failed=null;
        runOnMainSync(()->{
            try { work.run(); } catch(Throwable ex) { failed=ex; }
        });
        if(failed!=null) throw failed;
    }
    private static View find(View v,String label) {
        if(v instanceof TextView && ((TextView)v).getText().toString().contains(label))return v;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){
                View found=find(g.getChildAt(i),label);
                if(found!=null)return found;
            }
        }
        return null;
    }
    private static Item test(String text,int mask,LocalDateTime at) {
        Item t=new Item();
        t.phone="+12025550123"; t.name="Пример"; t.body=text; t.mask=mask;
        t.due=at; t.sim=-1; t.simLabel=""; t.explicitSim=false;
        return t;
    }
    private static void choose(Item t,Sims.Line line) {
        t.sim=line.id;
        t.simLabel=line.label();
        t.explicitSim=true;
    }
    private void selected(Item t,Sims.Line line,String what) {
        check(t!=null && !t.manual() && t.explicitSim && t.sim==line.id
                && line.label().equals(t.simLabel),what);
    }
    private void rejected(Context context,Item t,String what) {
        check(!Sims.valid(context,t),what+" (validation)");
        boolean blocked=false;
        try { Sims.require(context,t); }
        catch(IllegalStateException|SecurityException expected) { blocked=true; }
        check(blocked,what+" (send guard)");
    }
    private void upgrade(Store store) {
        // Isolated v1 fixtures, never modify the application's schema.
        try(SQLiteDatabase old=SQLiteDatabase.create(null)) {
            String[] tables={"queue","history"};
            for(String table:tables) {
                old.execSQL("CREATE TABLE "+table+"(sim INTEGER NOT NULL)");
                old.execSQL("INSERT INTO "+table+"(sim) VALUES(123451),(-1)");
            }
            store.onUpgrade(old,1,2);
            store.onUpgrade(old,2,3);
            try(android.database.Cursor r=old.rawQuery("SELECT trace FROM history WHERE trace=''",null)){
                check(r.getCount()==2,"upgrade preserves old history");
            }
            for(String table:tables) {
                try(android.database.Cursor c=old.rawQuery(
                        "SELECT sim FROM "+table+" WHERE sim_label='' AND explicit_sim=0 ORDER BY sim",null)) {
                    check(c.getCount()==2 && c.moveToFirst() && c.getInt(0)==-1 && c.moveToNext()
                            && c.getInt(0)==123451,"v1 "+table+" retains manual and default SIM");
                }
            }
        }
    }
    private void simData(Store store,LocalDateTime future) {
        // IDs deliberately differ from slot indices.
        Sims.Line first=new Sims.Line(123451,0,"Личная");
        Sims.Line second=new Sims.Line(123452,1,"Рабочая");
        Sims.Line replacement=new Sims.Line(123453,second.slot,second.name);
        check(Sims.find(Collections.singletonList(replacement),second.id)==null,
                "same slot and carrier must not select a replacement SIM");
        check(Sims.find(Collections.emptyList(),second.id)==null,"no active SIM");

        Item t=test("Проверка SIM",127,future);
        choose(t,first);
        store.save(ctx,t);
        Item original=store.list(false).get(0);
        selected(original,first,"queue restores SIM 1");
        Item edit=store.find(original.id,false);
        choose(edit,second);
        store.save(ctx,edit);
        Item current=store.find(original.id,false);
        selected(current,second,"edit restores SIM 2");
        check(!original.version.equals(current.version),"SIM change invalidates old version");
        ZoneId zone=ZoneId.systemDefault();
        long due=Rules.millis(future,zone);
        Rules.Step step=Rules.due(future,127,due,zone);
        check(store.claim(original,step,due)==null,"old SIM selection cannot be claimed");

        check(ctx.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE)
                ==PackageManager.PERMISSION_DENIED,"READ_PHONE_STATE must remain denied");
        check(Sims.active(ctx).isEmpty(),"no subscriptions exposed without permission");
        rejected(ctx,current,"explicit SIM without phone access");
        // Only the validator sees this fake permission. No real service or SMS access.
        Context offline=new ContextWrapper(ctx) {
            @Override public int checkSelfPermission(String permission) {
                return android.Manifest.permission.READ_PHONE_STATE.equals(permission)
                        ? PackageManager.PERMISSION_GRANTED : PackageManager.PERMISSION_DENIED;
            }
            @Override public Object getSystemService(String name) { return null; }
        };
        check(Sims.permitted(offline) && Sims.active(offline).isEmpty(),"offline subscription service");
        rejected(offline,current,"unavailable explicit SIM");
        selected(current,second,"failed validation never switches SIM");
        Item formerDefault=test("Прежняя SIM",0,future);
        formerDefault.sim=first.id;
        rejected(ctx,formerDefault,"changed default SIM");

        // Simulate the deadline in the database only, without invoking the transport.
        Item attempt=store.claim(current,step,due);
        selected(attempt,second,"claim carries selected SIM");
        check("pending".equals(attempt.state),"explicit SIM is automatic");
        Item repeat=store.find(current.id,false);
        selected(repeat,second,"next occurrence keeps SIM");
        check(repeat.due.equals(future.plusDays(1)),"repeat advanced");
        choose(repeat,first);
        store.save(ctx,repeat);
        selected(store.find(attempt.id,true),second,"later edit preserves history SIM");
        check(store.part(attempt.id,attempt.version,0,1,"Нет сети"),"synthetic error callback");
        selected(store.find(attempt.id,true),second,"callback preserves history SIM");
        Item reminder=store.find(current.id,false);
        reminder.sim=-1; reminder.simLabel=""; reminder.explicitSim=false;
        store.save(ctx,reminder);
        Item manual=store.find(current.id,false);
        check(manual.manual() && !manual.explicitSim && "".equals(manual.simLabel) && Sims.valid(ctx,manual),
                "manual reminder drops previous SIM");
        check(store.remove(manual,false),"remove test reminder");
        store.clearHistory();
        Planner.arm(ctx);
        check(store.list(false).isEmpty() && store.list(true).isEmpty(),"SIM fixtures removed");
    }
    private void pickSim(ComposeActivity a) {
        List<Sims.Line> lines=Arrays.asList(new Sims.Line(642,0,"МегаФон"),new Sims.Line(819,1,"МТС"));
        SimPicker p=a.picker;
        p.render(lines,true);
        check(p.summary().equals("Выберите SIM"),"no hidden choice with two SIMs");
        View first=p.box.findViewWithTag(642);
        check(first!=null && first.performClick(),"tap SIM 1");
        check(p.summary().equals("SIM 1 · МегаФон"),"selected first");
        View second=p.box.findViewWithTag(819);
        check(second!=null && second.performClick(),"tap SIM 2");
        check(p.summary().equals("SIM 2 · МТС"),"selected second");
        Bundle restore=new Bundle();
        p.save(restore);
        check(restore.getInt("sim")==819 && restore.getBoolean("explicit"),"selection survives rotation");
        SimPicker rotated=new SimPicker(new Ui(a),null,restore,()->{},()->{});
        rotated.render(Arrays.asList(lines.get(1),lines.get(0)),true);
        check(rotated.summary().equals(p.summary()),"list order cannot change selected SIM");
        rotated.render(Collections.singletonList(new Sims.Line(1000,1,"МТС")),true);
        check(rotated.summary().equals("Проверьте SIM"),"replacement card not silently selected");
        check(!SmsTransport.permitted(ctx),"no real message sent");
    }
    private void checkFooter(Activity form) {
        View decor=form.getWindow().getDecorView();
        View option=find(decor,"Автоматически");
        View summary=find(decor,"SIM 2 · МТС");
        View submit=find(decor,"Запланировать SMS");
        check(option!=null && summary!=null && submit!=null,"form controls present");
        int[] loc=new int[2];
        option.getLocationInWindow(loc);
        int rowEnd=loc[1]+option.getHeight();
        summary.getLocationInWindow(loc);
        float density=form.getResources().getDisplayMetrics().density;
        check(loc[1]-rowEnd>=density*6,"selected SIM summary clear of options");
        int summaryEnd=loc[1]+summary.getHeight();
        submit.getLocationInWindow(loc);
        check(loc[1]-summaryEnd>=density*6,"footer clear of submit button");
    }
    private void data() {
        check(!SmsTransport.permitted(ctx),"SMS permission must remain denied");
        check(Planner.exact(ctx),"Alarm access");
        Store store=Store.get(ctx);
        SQLiteDatabase db=store.getWritableDatabase();
        check(store.list(false).isEmpty(),"empty");
        LocalDateTime future=LocalDateTime.now().withSecond(0).withNano(0).plusHours(1);
        upgrade(store);
        simData(store,future);
        store.save(ctx,test("Первое",0,future));
        store.save(ctx,test("Второе",0,future));
        check(store.list(false).size()==2,"distinct same-time schedules");
        check(BackupJob.armed(ctx),"backup scheduled");
        Item old=store.list(false).get(0);
        Item changed=store.find(old.id,false);
        changed.due=future.plusDays(2);
        store.save(ctx,changed);
        check(!store.remove(old,false),"stale cancellation blocked");
        Rules.Step late=Rules.due(old.due,0,Rules.millis(future,ZoneId.systemDefault()),ZoneId.systemDefault());
        check(store.claim(old,late,System.currentTimeMillis())==null,"stale launch blocked");
        check(store.find(old.id,false).due.equals(changed.due),"edit persisted");
        check(store.remove(store.find(old.id,false),false),"cancel");
        check(store.remove(store.list(false).get(0),false),"cancel second");
        check(store.list(false).isEmpty(),"both gone");
        long now=System.currentTimeMillis();
        LocalDateTime past=future.minusMinutes(62);
        store.save(ctx,test("Серия",127,past));
        store.save(ctx,test("Слишком поздно",0,past.minusMinutes(30)));
        Planner.tick(ctx,"Резервная проверка");
        Planner.tick(ctx);
        check(store.list(true).get(0).trace.contains("Резервная"),"backup source");
        check(store.list(true).get(1).trace.contains("Превышен"),"expired diagnostics");
        check(store.list(false).size()==1,"only series remains");
        check(store.list(false).get(0).due.equals(past.plusDays(1)),"next cycle");
        check(store.list(true).size()==2,"duplicate tick ignored");
        check("manual".equals(store.list(true).get(0).state),"manual notification");
        Item reminder=store.list(true).get(0);
        check(reminder.manual() && !reminder.explicitSim && "".equals(reminder.simLabel),
                "manual history has no SIM binding");
        check("missed".equals(store.list(true).get(1).state),"expired skipped");
        store.remove(store.list(false).get(0),false);
        for(int mode=0;mode<2;mode++){
            Item pending=test("Части",0,past);
            pending.sim=123456;
            // Directly claim, never call SmsManager.
            ContentValues v=pending.data();
            v.put("version",Store.token());
            long id=db.insertOrThrow("queue",null,v);
            pending=store.find(id,false);
            Item h=store.claim(pending,Rules.due(past,0,now,ZoneId.systemDefault()),now);
            check(h!=null && "pending".equals(h.state),"claimed");
            check(!store.part(h.id,"stale",0,3,null),"wrong attempt");
            check(store.part(h.id,h.version,2,3,null),"last part first");
            check(!store.part(h.id,h.version,2,3,null),"replayed callback");
            check(!store.part(h.id,h.version,0,4,null),"different total");
            check(store.part(h.id,h.version,0,3,null),"first part");
            check("pending".equals(store.find(h.id,true).state),"not sent yet");
            check(store.part(h.id,h.version,1,3,mode==0?null:"Ошибка"),"final callback");
            check((mode==0?"sent":"failed").equals(store.find(h.id,true).state),"aggregate");
            check(!store.part(h.id,h.version,1,3,null),"no rewrite of final state");
        }
        // The sender must fail before touching a modem when SEND_SMS is denied.
        check(!SmsTransport.permitted(ctx),"no send permission");
        Item denied=test("Заблокировано",0,past);
        denied.sim=123456;
        store.save(ctx,denied);
        Planner.tick(ctx);
        check("failed".equals(store.list(true).get(0).state),"permission failure recorded");
        check(store.list(false).isEmpty(),"no automatic retry");
        store.clearHistory();
        check(store.list(true).isEmpty(),"clear history");
        ctx.getSystemService(NotificationManager.class).cancelAll();
    }
    private void callbacks() throws Throwable {
        Store db=Store.get(ctx);
        for(int mode=0;mode<2;mode++) {
            Item[] recipient=new Item[1];
            main(()->{
                LocalDateTime time=LocalDateTime.now().minusMinutes(1).withSecond(0).withNano(0);
                Item t=test("Эмуляция отчёта об отправке",0,time);
                t.sim=123456;
                ContentValues values=t.data();
                values.put("version",Store.token());
                long id=db.getWritableDatabase().insertOrThrow("queue",null,values);
                long now=System.currentTimeMillis();
                recipient[0]=db.claim(db.find(id,false),Rules.due(time,0,now,ZoneId.systemDefault()),now);
            });
            Item h=recipient[0];
            SmsTransport.sentIntent(ctx,h,1,2).send(Activity.RESULT_OK);
            SmsTransport.sentIntent(ctx,h,0,2).send(mode==0? Activity.RESULT_OK:
                    android.telephony.SmsManager.RESULT_ERROR_NO_SERVICE);
            long limit=SystemClock.elapsedRealtime()+5000L;
            while(SystemClock.elapsedRealtime()<limit && "pending".equals(db.find(h.id,true).state))
                SystemClock.sleep(100);
            Item result=db.find(h.id,true);
            check((mode==0?"sent":"failed").equals(result.state),"result broadcast "+result.state+" "+result.note);
            if(mode==1)check(result.note.contains("сеть"),"network unavailable");
        }
        main(()->{
            db.clearHistory();
            ctx.getSystemService(NotificationManager.class).cancelAll();
        });
    }
    /** Small device renders for CI review using only synthetic text. */
    private void render(Activity activity,String key) {
        View decor=activity.getWindow().getDecorView();
        int w=decor.getWidth(),h=decor.getHeight();
        check(w>0 && h>0,"visible layout");
        android.graphics.Bitmap b=android.graphics.Bitmap.createBitmap(360,360*h/w,android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c=new android.graphics.Canvas(b);
        c.scale(360f/w,360f/w);
        decor.draw(c);
        java.io.ByteArrayOutputStream o=new java.io.ByteArrayOutputStream();
        b.compress(android.graphics.Bitmap.CompressFormat.JPEG,72,o);
        b.recycle();
        Bundle shot=new Bundle();
        shot.putString("capture",key+"_"+android.util.Base64.encodeToString(o.toByteArray(),android.util.Base64.NO_WRAP));
        sendStatus(2,shot);
    }
    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            ctx=getTargetContext();
            check(ctx.getPackageName().equals("ru.sapphire.sms"),"target package");
            MainActivity a=(MainActivity)startActivitySync(new Intent(ctx,MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            if(compact) {
                SystemClock.sleep(300);
                main(()->{
                    check(!SmsTransport.permitted(ctx),"no SMS permission");
                    check(find(a.getWindow().getDecorView(),"Создать SMS")!=null,"empty dark UI");
                    render(a,"empty");
                });
                Activity small=startActivitySync(new Intent(ctx,ComposeActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                waitForIdleSync();
                SystemClock.sleep(300);
                main(()->pickSim((ComposeActivity)small));
                waitForIdleSync();
                SystemClock.sleep(200);
                main(()->{
                    View save=find(small.getWindow().getDecorView(),"Запланировать SMS");
                    check(save!=null && save.isShown() && save.getWidth()>0,"compact layout");
                    checkFooter(small);
                    render(small,"compact");
                    small.finish();
                });
                main(a::finish);
                result.putString("result","SMS_COMPACT_OK checks="+checks+" API="+Build.VERSION.SDK_INT);
                finish(Activity.RESULT_OK,result);
                return;
            }
            main(()->{
                check(find(a.getWindow().getDecorView(),"Создать SMS")!=null,"empty UI");
                data();
                LocalDateTime at=Rules.first(LocalDateTime.now().plusDays(1).withHour(18).withMinute(30),31);
                Item meeting=test("Встречаемся у входа в 19:00. До встречи!",31,at);
                meeting.name="Анна";
                Item home=test("Я дома, всё хорошо. Позвоню утром!",0,at.plusHours(2));
                home.name="Мама";
                Store.get(ctx).save(ctx,meeting);
                Store.get(ctx).save(ctx,home);
                MainActivity.changed();
                check(find(a.getWindow().getDecorView(),"Встречаемся")!=null,"list UI");
                check(find(a.getWindow().getDecorView(),"По будням")!=null,"recurring description");
                check(find(a.getWindow().getDecorView(),"Я дома")!=null,"second reminder UI");
            });
            waitForIdleSync();
            SystemClock.sleep(300);
            main(()->{
                render(a,"queue");
                Store store=Store.get(ctx);
                Item extra=store.list(false).get(1);
                check(extra.manual() && extra.mask==0 && store.remove(extra,false),"remove second reminder");
                Planner.arm(ctx);
                MainActivity.changed();
            });
            callbacks();
            waitForIdleSync();
            Activity form=startActivitySync(new Intent(ctx,ComposeActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            SystemClock.sleep(350);
            main(()->{render(form,"locked");pickSim((ComposeActivity)form);});
            waitForIdleSync();
            SystemClock.sleep(250);
            main(()->{
                checkFooter(form);
                render(form,"composer");
                check(find(form.getWindow().getDecorView(),"Новое SMS")!=null,"compose UI");
                View save=find(form.getWindow().getDecorView(),"Запланировать SMS");
                check(save!=null,"save button");
                save.performClick();
                check(Store.get(ctx).list(false).size()==1,"empty form blocked");
                form.finish();
            });
            waitForIdleSync();
            main(()->{
                Store store=Store.get(ctx);
                Item t=store.list(false).get(0);
                t.due=Rules.first(LocalDateTime.now().minusMinutes(1),127);
                t.mask=0;
                store.save(ctx,t);
            });
            // Verify real AlarmManager dispatch with notification-only mode.
            long deadline=SystemClock.elapsedRealtime()+18_000L;
            while(SystemClock.elapsedRealtime()<deadline && !Store.get(ctx).list(false).isEmpty())
                SystemClock.sleep(250);
            main(()->{
                Store store=Store.get(ctx);
                check(store.list(false).isEmpty(),"system alarm fired");
                check(!BackupJob.armed(ctx),"backup cancelled");
                check(store.list(true).get(0).trace.contains("Основной таймер"),"primary trace");
                check(store.list(true).size()==1 && "manual".equals(store.list(true).get(0).state),
                        "real reminder callback");
                check(!SmsTransport.permitted(ctx),"never granted SMS");
                store.clearHistory();
                ctx.getSystemService(NotificationManager.class).cancelAll();
                a.finish();
            });
            result.putString("result","SMS_SMOKE_OK checks="+checks+" API="+Build.VERSION.SDK_INT);
            finish(Activity.RESULT_OK,result);
        } catch(Throwable error) {
            result.putString("failure",android.util.Log.getStackTraceString(error));
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
