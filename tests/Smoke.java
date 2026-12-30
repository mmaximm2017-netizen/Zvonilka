package ru.sapphire.sms;

import android.app.*;
import android.content.*;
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
        t.due=at; t.sim=-1;
        return t;
    }
    private void data() {
        check(!SmsTransport.permitted(ctx),"SMS permission must remain denied");
        check(Planner.exact(ctx),"Alarm access");
        Store store=Store.get(ctx);
        SQLiteDatabase db=store.getWritableDatabase();
        check(store.list(false).isEmpty(),"empty");
        LocalDateTime future=LocalDateTime.now().withSecond(0).withNano(0).plusHours(1);
        store.save(ctx,test("Первое",0,future));
        store.save(ctx,test("Второе",0,future));
        check(store.list(false).size()==2,"distinct same-time schedules");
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
        Planner.tick(ctx);
        Planner.tick(ctx);
        check(store.list(false).size()==1,"only series remains");
        check(store.list(false).get(0).due.equals(past.plusDays(1)),"next cycle");
        check(store.list(true).size()==2,"duplicate tick ignored");
        check("manual".equals(store.list(true).get(0).state),"manual notification");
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
                main(()->{
                    View save=find(small.getWindow().getDecorView(),"Запланировать SMS");
                    check(save!=null && save.isShown() && save.getWidth()>0,"compact layout");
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
                Store.get(ctx).save(ctx,test("Встречаемся у входа в 19:00. До встречи!",31,
                        Rules.first(LocalDateTime.now().plusDays(1).withHour(18).withMinute(30),31)));
                MainActivity.changed();
                check(find(a.getWindow().getDecorView(),"Встречаемся")!=null,"list UI");
                check(find(a.getWindow().getDecorView(),"По будням")!=null,"recurring description");
            });
            waitForIdleSync();
            callbacks();
            waitForIdleSync();
            SystemClock.sleep(300);
            main(()->render(a,"queue"));
            Activity form=startActivitySync(new Intent(ctx,ComposeActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            SystemClock.sleep(350);
            main(()->{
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
