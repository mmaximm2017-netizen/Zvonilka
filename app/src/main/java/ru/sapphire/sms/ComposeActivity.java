package ru.sapphire.sms;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.Settings;
import android.telephony.SmsMessage;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;

public final class ComposeActivity extends Activity {
    private static final int PICK=20,SMS=21,NOTIFY=22,EXACT=23,PHONE=25;
    private static final int LIMIT=1000;
    private Ui u;
    SimPicker picker;
    private View simGap;
    private static final DateTimeFormatter SHORT_DATE=DateTimeFormatter.ofPattern("d MMM",Ui.RU);
    private EditText phone,body;
    private TextView person,count,whenDate,whenTime,repeat,mode,hint,commit,next;
    private LocalDateTime when;
    private int mask;
    private long edit;
    private String version="",name="";
    private boolean manual=false,saved=false;
    private String originalNumber="",originalBody="",originalName="";
    private TextView alerts;
    private LocalDateTime originalTime;
    private int originalMask;
    private boolean originalMode;
    private static final DateTimeFormatter CAL=DateTimeFormatter.ofPattern("dd.MM.yyyy",Ui.RU);

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        u=new Ui(this);
        when=LocalDateTime.now().plusMinutes(10).withSecond(0).withNano(0);
        String number="",message="";
        long id=getIntent().getLongExtra("id",0);
        boolean copy=getIntent().getBooleanExtra("copy",false);
        Item source=null;
        if(b==null && id>0) {
            Item t=Store.get(this).find(id,copy);
            if(t==null){u.toast("Запись уже изменилась. Проверьте историю."); finish();return;}
            source=t;
            number=t.phone;
            message=t.body;
            name=t.name;
            manual=t.manual();
            if(!copy) { edit=t.id; version=t.version; when=t.due; mask=t.mask; }
        }
        if(b!=null){
            edit=b.getLong("edit");
            version=b.getString("version","");
            name=b.getString("name","");
            number=b.getString("phone","");
            message=b.getString("body","");
            when=LocalDateTime.parse(b.getString("when"));
            mask=b.getInt("mask");
            manual=b.getBoolean("manual");
        }
        originalName=b==null?name:b.getString("originalName","");
        originalNumber=b==null?number:b.getString("on","");
        originalBody=b==null?message:b.getString("ob","");
        originalTime=b==null?when:LocalDateTime.parse(b.getString("ot"));
        originalMask=b==null?mask:b.getInt("om");
        originalMode=b==null?manual:b.getBoolean("oo");

        boolean compact=getResources().getConfiguration().screenHeightDp<720;
        LinearLayout root=u.col();
        LinearLayout bar=u.row();
        u.pad(bar,16,compact?4:6);
        bar.addView(u.circle("back","Назад",v->leave()),u.size(46,46));
        bar.addView(u.label(edit==0?"Новое SMS":"Изменить SMS",21,u.ink,true),u.flex());
        bar.addView(u.hgap(46));
        root.addView(bar,u.fill());
        ScrollView scroll=new ScrollView(this);
        LinearLayout content=u.col();
        content.setFocusableInTouchMode(true);
        u.pad(content,15,8);
        u.scrollGlass(scroll,content);
        scroll.addView(content,new ScrollView.LayoutParams(-1,-2));
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));

        LinearLayout card=u.panel();
        u.pad(card,16,compact?6:9);
        LinearLayout who=u.row();
        who.addView(u.text("Кому",15,u.muted,true));
        who.addView(u.hgap(12));
        phone=u.field("Номер телефона");
        phone.setInputType(InputType.TYPE_CLASS_PHONE);
        phone.setSingleLine(true);
        phone.setFilters(new InputFilter[]{limit(64,"Слишком длинный номер")});
        phone.setText(number);
        phone.setContentDescription("Номер получателя");
        phone.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_NEXT);
        who.addView(phone,u.flex());
        ImageButton contact=u.circle("contact","Из контактов",v->pick());
        contact.setImageDrawable(u.glyph("contact",u.accent,23));
        contact.setBackground(u.ripple(u.dark?0x4a457dc6:0xabffffff,23));
        who.addView(contact,u.size(44,44));
        card.addView(who,u.fill());
        person=u.text("",15,u.good,true);
        u.pad(person,0,4);
        card.addView(person,u.fill());
        phone.addTextChangedListener(watch(()->{name=""; showName();}));
        showName();
        card.addView(u.gap(compact?4:7));
        card.addView(u.divider());
        card.addView(u.gap(4));
        body=u.field("Текст сообщения");
        body.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        body.setGravity(Gravity.TOP|Gravity.START);
        body.setMinLines(compact?2:3);
        body.setContentDescription("Текст SMS");
        body.setFilters(new InputFilter[]{limit(LIMIT,"Максимум 1000 знаков. Сократите текст.")});
        body.setText(message);
        count=u.text("",12,u.muted,false);
        count.setGravity(Gravity.END);
        body.addTextChangedListener(watch(this::counter));
        card.addView(body,u.fill());
        card.addView(count,u.fill());
        counter();
        content.addView(card,u.fill());
        simGap=u.gap(compact?9:12);
        content.addView(simGap);
        picker=new SimPicker(u,source,b,this::askPhone,this::updateSummary);
        content.addView(picker.box,u.fill());

        content.addView(u.gap(compact?9:12));
        LinearLayout schedule=u.panel();
        u.pad(schedule,13,9);
        LinearLayout datetime=u.row();
        whenDate=u.button("",false,v->pickDate());
        whenTime=u.button("",false,v->pickTime());
        whenDate.setTextSize(16);whenTime.setTextSize(19);
        whenDate.setTextColor(u.ink);whenTime.setTextColor(u.ink);
        u.icon(whenDate,"calendar",u.accent,20);
        u.icon(whenTime,"time",u.accent,20);
        datetime.addView(whenDate,new LinearLayout.LayoutParams(0,-2,1.32f));
        datetime.addView(u.hgap(8));
        datetime.addView(whenTime,u.flex());
        schedule.addView(datetime,u.fill());
        LinearLayout quick=u.row();
        for(String s:new String[]{"+15 мин","+1 час","Завтра"}){
            TextView shortcut=u.action(s,v->{
                LocalDateTime now=LocalDateTime.now().withSecond(0).withNano(0);
                if(s.equals("Завтра")) when=now.toLocalDate().plusDays(1).atTime(when.toLocalTime());
                else when=now.plusMinutes(s.equals("+15 мин")?15:60);
                update();
            });
            shortcut.setTextSize(14);
            u.pad(shortcut,2,6);
            shortcut.setMinimumHeight(u.dp(44));shortcut.setMinHeight(u.dp(44));
            quick.addView(shortcut,u.flex());
        }
        schedule.addView(quick,u.fill());
        schedule.addView(u.divider());
        repeat=u.action("",v->pickRepeat());
        mode=u.action("",v->pickMode());
        schedule.addView(option("repeat","Повтор",repeat),u.fill());
        schedule.addView(u.divider());
        schedule.addView(option("send","Отправка",mode),u.fill());
        content.addView(schedule,u.fill());
        hint=u.label("",13,u.muted,false);
        u.pad(hint,4,8);
        content.addView(hint,u.fill());
        alerts=u.action("Уведомлять об ошибках",v->{
            if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    !=PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},24);
            } else u.notificationSettings();
        });
        alerts.setTextSize(14);
        content.addView(alerts,u.fill());

        LinearLayout bottom=u.col();
        u.pad(bottom,17,8);
        next=u.label("",14,u.ink,true);
        next.setMaxLines(2);next.setEllipsize(TextUtils.TruncateAt.END);
        bottom.addView(next,u.fill());bottom.addView(u.gap(8));
        commit=u.button("",true,v->prepare());
        bottom.addView(commit,u.fill());
        root.addView(bottom,u.fill());
        u.root(root);
        content.requestFocus();
        update();
        if(Build.VERSION.SDK_INT>=33) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,this::leave);
    }

    private LinearLayout option(String glyph,String label,TextView value) {
        LinearLayout r=u.row();
        u.pad(r,4,0);
        r.addView(u.symbol(glyph,u.accent,20),u.size(22,25));
        r.addView(u.hgap(9));
        r.addView(u.text(label,15,u.ink,true));
        r.addView(u.hgap(3));
        value.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        value.setTextColor(u.muted);value.setTextSize(15);
        value.setCompoundDrawablesRelativeWithIntrinsicBounds(null,null,u.glyph("next",u.muted,15),null);
        value.setCompoundDrawablePadding(u.dp(3));u.pad(value,2,6);
        r.addView(value,u.flex());
        r.setOnClickListener(v->value.performClick());
        return r;
    }

    @SuppressWarnings("deprecation") @Override public void onBackPressed(){leave();}
    private void leave(){
        if(saved || (name.equals(originalName) && phone.getText().toString().equals(originalNumber) && body.getText().toString().equals(originalBody)
                && when.equals(originalTime) && mask==originalMask && manual==originalMode && (manual || !picker.dirty()))) {finish();return;}
        new AlertDialog.Builder(this).setTitle("Выйти без сохранения?")
                .setMessage(edit==0?"Черновик будет удалён.":"Прежнее расписание сохранится.")
                .setNegativeButton("Остаться",null).setPositiveButton("Выйти",(d,w)->finish()).show();
    }

    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);
        if(phone==null) return;
        picker.save(b);
        b.putLong("edit",edit); b.putString("version",version);
        b.putString("name",name); b.putString("phone",phone.getText().toString());
        b.putString("body",body.getText().toString()); b.putString("when",when.toString());
        b.putInt("mask",mask); b.putBoolean("manual",manual);
        b.putString("originalName",originalName);
        b.putString("on",originalNumber); b.putString("ob",originalBody);
        b.putString("ot",originalTime.toString()); b.putInt("om",originalMask); b.putBoolean("oo",originalMode);
    }

    private InputFilter limit(int length,String error){
        return (src,start,end,dest,lo,hi)->{
            if(dest.length()-(hi-lo)+(end-start)<=length) return null;
            u.toast(error);
            return dest.subSequence(lo,hi);
        };
    }
    private TextWatcher watch(Runnable r){
        return new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable s){r.run();}
        };
    }
    private void showName(){
        person.setText(name);
        person.setVisibility(name.isEmpty()?View.GONE:View.VISIBLE);
    }
    private int segments(String s) {
        if(s.isEmpty())return 0;
        try { return SmsMessage.calculateLength(s,false)[0]; } catch(RuntimeException e) {return -1;}
    }
    private void counter(){
        String s=body.getText().toString();
        int n=s.length()>LIMIT?-1:segments(s);
        count.setText(s.length()>LIMIT?"Лимит "+LIMIT:s.length()+(n<0?" знаков":"  ·  "+n+" SMS"));
        count.setTextColor(s.length()>LIMIT?u.danger:u.muted);
    }
    @Override protected void onResume(){
        super.onResume();
        if(alerts!=null) update();
    }
    private void update(){
        alerts.setVisibility(manual || Planner.notifications(this)? View.GONE:View.VISIBLE);
        whenDate.setText(when.toLocalDate().equals(LocalDate.now())?"Сегодня":
             when.toLocalDate().equals(LocalDate.now().plusDays(1))?"Завтра":
             when.getYear()==LocalDate.now().getYear()?when.format(SHORT_DATE):when.format(CAL));
        whenTime.setText(when.format(Ui.CLOCK));
        whenDate.setContentDescription("Дата "+when.format(CAL));
        whenTime.setContentDescription("Время "+whenTime.getText());
        repeat.setText(Rules.repeat(mask));
        mode.setText(manual?"Напомнить":"Автоматически");
        simGap.setVisibility(manual?View.GONE:View.VISIBLE);
        picker.refresh(manual);
        updateSummary();
        hint.setText(manual?"Уведомление откроет готовую SMS. Отправьте её вручную.":"Каждая часть SMS оплачивается по тарифу.");
        commit.setText(edit!=0?"Сохранить изменения":manual?"Создать напоминание":"Запланировать SMS");
        u.buttonArt(commit,edit!=0?"check":manual?"bell":"send");
    }
    private void updateSummary(){
        LocalDateTime at=Rules.first(when,mask);
        next.setText(Ui.stamp(at)+(manual?"  ·  Напоминание":"  ·  "+picker.summary()));
    }
    private void askPhone(){
        if(Sims.permitted(this)){ update();return; }
        new AlertDialog.Builder(this).setTitle("С какой SIM отправлять?")
            .setMessage("Разрешите доступ к телефону, чтобы увидеть SIM-карты и их названия. Выбор сохранится для этого SMS и его повторов. Приложение не запрашивает журнал звонков.")
            .setNegativeButton("Позже",null)
            .setPositiveButton("Показать SIM",(d,w)->requestPermissions(
                new String[]{Manifest.permission.READ_PHONE_STATE},PHONE)).show();
    }
    private void pick(){
        try {startActivityForResult(new Intent(Intent.ACTION_PICK,Phone.CONTENT_URI),PICK);}
        catch(RuntimeException e){u.toast("Не удалось открыть контакты. Введите номер вручную.");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==EXACT){
            if(Planner.exact(this)) prepare();
            else u.toast("Нужен доступ к точным напоминаниям. Расписание не изменено.");
            return;
        }
        if(request!=PICK || result!=RESULT_OK || data==null || data.getData()==null)return;
        Uri uri=data.getData();
        if(!"content".equals(uri.getScheme())) return;
        try(Cursor c=getContentResolver().query(uri,new String[]{Phone.NUMBER,Phone.DISPLAY_NAME},null,null,null)) {
            if(c!=null && c.moveToFirst() && !c.isNull(0)){
                if(c.getString(0).length()>64){u.toast("Проверьте номер контакта");return;}
                phone.setText(c.getString(0));
                name=c.isNull(1)?"":c.getString(1);
                showName();
                return;
            }
        } catch(RuntimeException ignored) {}
        u.toast("Не удалось прочитать номер. Введите его вручную.");
    }
    private void pickDate(){
        DatePickerDialog d=new DatePickerDialog(this,(view,y,m,day)->{
            when=LocalDate.of(y,m+1,day).atTime(when.toLocalTime());
            update();
        },when.getYear(),when.getMonthValue()-1,when.getDayOfMonth());
        d.getDatePicker().setMinDate(LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli());
        d.show();
    }
    private void pickTime(){
        new TimePickerDialog(this,(v,h,m)->{
            when=when.toLocalDate().atTime(h,m);
            update();
        },when.getHour(),when.getMinute(),true).show();
    }
    private void pickRepeat(){
        String[] options={"Один раз","Каждый день","По будням","По выходным","Выбрать дни недели"};
        int[] masks={0,127,31,96};
        int selected=4;
        for(int i=0;i<4;i++)if(mask==masks[i])selected=i;
        u.options("Повтор",options,selected,i->{
            if(i<4){mask=masks[i];update();return;}
            String[] days={"Понедельник","Вторник","Среда","Четверг","Пятница","Суббота","Воскресенье"};
            boolean[] on=new boolean[7];
            for(int j=0;j<7;j++) on[j]=(mask&(1<<j))!=0;
            new AlertDialog.Builder(this).setTitle("Дни недели")
                    .setMultiChoiceItems(days,on,(d,j,v)->on[j]=v)
                    .setNegativeButton("Отмена",null).setPositiveButton("Готово",(d,w)->{
                        int m=0;
                        for(int j=0;j<7;j++) if(on[j])m|=1<<j;
                        if(m==0) {u.toast("Выберите хотя бы один день");return;}
                        mask=m;
                        update();
                    }).show();
        });
    }
    private void pickMode(){
        u.options("Способ отправки",new String[]{"Отправить автоматически","Напомнить и открыть «Сообщения»"},
                manual?1:0,i->{manual=i==1;update();});
    }
    private void offerManual(String reason){
        new AlertDialog.Builder(this).setTitle("Автоотправка недоступна")
                .setMessage(reason+"\n\nМожно создать напоминание и подтвердить отправку вручную.")
                .setNegativeButton("Назад",null)
                .setNeutralButton("Настройки",(d,w)->u.settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS))
                .setPositiveButton("Напомнить",(d,w)->{manual=true; update(); prepare();}).show();
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){
        super.onRequestPermissionsResult(code,permissions,results);
        if(code==PHONE){
            update();
            if(!Sims.permitted(this)) {
                new AlertDialog.Builder(this).setTitle("Выбор SIM недоступен")
                    .setMessage("Включите доступ «Телефон» в разрешениях приложения. Без него можно отправлять с основной SIM для SMS, если она задана в Android.")
                    .setNegativeButton("Закрыть",null)
                    .setPositiveButton("Настройки",(d,w)->u.settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)).show();
            }
            return;
        }
        if(code==24){
            if(Planner.notifications(this)) update(); else notifyDenied();
            return;
        }
        if(code!=SMS && code!=NOTIFY)return;
        if(results.length>0 && results[0]==PackageManager.PERMISSION_GRANTED) {prepare();return;}
        if(code==SMS) offerManual("Нет доступа к отправке SMS. Проверьте разрешения в карточке приложения.");
        else notifyDenied();
    }
    private void notifyDenied(){
        new AlertDialog.Builder(this).setTitle("Уведомления выключены")
            .setMessage("Для напоминаний и отчётов об ошибках включите уведомления в настройках Android. Автоматическая отправка может работать без них.")
            .setNegativeButton("Назад",null)
            .setPositiveButton("Настройки",(d,w)->u.notificationSettings()).show();
    }

    private void prepare(){
        if(saved || isFinishing())return;
        Item t=new Item();
        t.id=edit; t.version=version; t.name=name;
        try { t.phone=Rules.number(phone.getText().toString()); }
        catch(IllegalArgumentException ex){phone.setError(ex.getMessage());phone.requestFocus();return;}
        t.body=body.getText().toString();
        if(t.body.trim().isEmpty() || t.body.length()>LIMIT){
            body.setError(t.body.length()>LIMIT?"Не больше "+LIMIT+" знаков":"Введите сообщение");
            body.requestFocus();
            return;
        }
        t.mask=mask;
        t.due=Rules.first(when,mask);
        ZoneId zone=ZoneId.systemDefault();
        if(zone.getRules().getValidOffsets(t.due).isEmpty()){
            u.toast("В этот день часы переводятся. Выберите другое время.");
            return;
        }
        if(Rules.millis(t.due,zone)<=System.currentTimeMillis()){
            u.toast("Это время уже прошло. Выберите дату и время в будущем.");
            return;
        }
        t.sim=-1;
        if(!manual){
            if(!picker.put(t))return;
            if(!SmsTransport.permitted(this)){
                requestPermissions(new String[]{Manifest.permission.SEND_SMS},SMS);
                return;
            }
        } else {
            if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    !=PackageManager.PERMISSION_GRANTED){
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},NOTIFY);
                return;
            }
            if(!Planner.notifications(this)){
                notifyDenied();
                return;
            }
        }
        if(Build.VERSION.SDK_INT>=31 && !Planner.exact(this)){
            new AlertDialog.Builder(this).setTitle("Разрешите точные напоминания")
                .setMessage("Это нужно, чтобы телефон запустил задачу в выбранное время, даже если экран выключен.")
                .setNegativeButton("Назад",null).setPositiveButton("Настройки",(d,w)->{
                    try {startActivityForResult(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:"+getPackageName())),EXACT);}
                    catch(RuntimeException e){u.settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);}
                }).show();
            return;
        }
        int n=segments(t.body);
        LinearLayout content=u.col();
        Dialog d=u.sheet(manual?"Новое напоминание":"Проверьте SMS",content);
        content.addView(u.text(t.title(),19,u.ink,true),u.fill());
        if(!name.isEmpty())content.addView(u.text(t.phone,15,u.muted,false),u.fill());
        content.addView(u.gap(12));
        TextView from=u.text(manual?"Вручную в «Сообщениях»":t.simLabel,16,u.accent,true);
        u.icon(from,manual?"bell":"sim",u.accent,19);
        content.addView(from,u.fill());
        content.addView(u.gap(8));
        TextView date=u.text(t.due.format(CAL)+" в "+t.due.format(Ui.CLOCK),16,u.ink,true);
        u.icon(date,"time",u.accent,19);
        content.addView(date,u.fill());
        content.addView(u.gap(6));
        content.addView(u.text(Rules.repeat(t.mask)+(t.mask!=0?" до отмены":""),15,u.muted,false),u.fill());
        content.addView(u.gap(14));
        TextView msg=u.text(t.body,16,u.ink,false);
        msg.setBackground(u.round(u.dark?0x355691e5:0xbfffffff,17));u.pad(msg,14,12);
        content.addView(msg,u.fill());
        content.addView(u.gap(14));
        content.addView(u.text(manual?"Отправку нужно подтвердить вручную.":(n>0?"Частей SMS ≈ "+n+". ":"")
                +"Оплата по тарифу оператора.",14,u.muted,false),u.fill());
        content.addView(u.gap(14));
        content.addView(u.button(edit!=0?"Сохранить":"Запланировать",true,v->{d.dismiss();save(t);}),u.fill());
        d.show();
    }
    private void save(Item t){
        if(saved)return;
        if(Rules.millis(t.due,ZoneId.systemDefault())<=System.currentTimeMillis()){
            u.toast("Время уже прошло. Измените его.");
            return;
        }
        if(!t.manual()){
            try { if(!SmsTransport.permitted(this) || !Sims.valid(this,t)){
                u.toast("Изменились разрешения или SIM. Проверьте настройки.");return;
            }} catch(RuntimeException ex) {u.toast("Проверьте выбранную SIM для SMS.");return;}
        }
        try {
            Store.get(this).save(this,t);
            saved=true;
            u.toast((manual?"Напоминание":"Отправка")+" · "+Ui.stamp(t.due));
            finish();
        } catch(SecurityException ex){u.toast("Проверьте доступ к точным напоминаниям.");}
        catch(IllegalStateException ex){u.toast("Расписание изменилось. Вернитесь к списку.");}
        catch(RuntimeException ex){u.toast("Не удалось сохранить. Проверьте память телефона и разрешения.");}
    }
}
