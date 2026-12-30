package ru.sapphire.sms;

import android.app.*;
import android.content.*;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

final class Ui {
    final Activity a;
    final boolean dark;
    final int bg,card,ink,muted,accent,danger,good,line,tint,onAccent;
    final Typeface medium=Typeface.create("sans-serif-medium",Typeface.NORMAL);
    static final Locale RU=new Locale("ru","RU");
    static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm",RU);
    static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("d MMMM, EEE",RU);
    Ui(Activity a) {
        this.a=a;
        dark=(a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                ==Configuration.UI_MODE_NIGHT_YES;
        bg=dark?0xFF101216:0xFFF3F5F9;
        card=dark?0xFF1D2026:0xFFFFFFFF;
        ink=dark?0xFFF1F4FA:0xFF171D2A;
        muted=dark?0xFFADB6C6:0xFF586579;
        accent=dark?0xFF92BCFF:0xFF175BC2;
        danger=dark?0xFFFF9999:0xFFB32C36;
        good=dark?0xFF77D8B1:0xFF087453;
        line=dark?0xFF404651:0xFFDCE2EC;
        tint=dark?0xFF233653:0xFFE5EFFF;
        onAccent=dark?0xFF102644:Color.WHITE;
    }
    static String date(LocalDate d) {
        LocalDate n=LocalDate.now();
        if (d.equals(n)) return "Сегодня";
        if (d.equals(n.plusDays(1))) return "Завтра";
        if (d.equals(n.minusDays(1))) return "Вчера";
        return d.format(DATE)+(n.getYear()==d.getYear()?"":" "+d.getYear());
    }
    static String stamp(LocalDateTime t) { return date(t.toLocalDate())+" в "+t.format(CLOCK); }
    int dp(int n) { return Math.round(n*a.getResources().getDisplayMetrics().density); }
    LinearLayout.LayoutParams fill(){ return new LinearLayout.LayoutParams(-1,-2); }
    LinearLayout.LayoutParams flex(){ return new LinearLayout.LayoutParams(0,-2,1); }
    LinearLayout col(){
        LinearLayout l=new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
    LinearLayout row(){
        LinearLayout l=new LinearLayout(a);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setBaselineAligned(false);
        return l;
    }
    GradientDrawable round(int color,int r){
        GradientDrawable d=new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(r));
        return d;
    }
    void pad(View v,int x,int y){ v.setPadding(dp(x),dp(y),dp(x),dp(y)); }
    TextView text(String s,int sp,int color,boolean bold){
        TextView t=new TextView(a);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(bold?medium:Typeface.DEFAULT);
        t.setIncludeFontPadding(false);
        t.setLineSpacing(0,1.12f);
        return t;
    }
    RippleDrawable ripple(int color,int radius) {
        return new RippleDrawable(ColorStateList.valueOf(dark?0x30FFFFFF:0x20001D55),
            round(color,radius), round(Color.WHITE,radius));
    }
    TextView button(String s,boolean primary,View.OnClickListener action){
        Button b=new Button(a);
        b.setAllCaps(false);
        b.setText(s);
        b.setTextSize(16);
        b.setTypeface(medium);
        b.setTextColor(primary?onAccent:accent);
        b.setGravity(Gravity.CENTER);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
        b.setStateListAnimator(null);
        b.setBackground(ripple(primary?accent:tint,15));
        pad(b,12,12);
        b.setOnClickListener(action);
        return b;
    }
    TextView action(String s,View.OnClickListener onClick){
        TextView t=button(s,false,onClick);
        t.setBackground(ripple(Color.TRANSPARENT,12));
        pad(t,8,7);
        return t;
    }
    EditText field(String hint){
        EditText e=new EditText(a);
        e.setHint(hint);
        e.setTextSize(17);
        e.setTextColor(ink);
        e.setHintTextColor(muted);
        e.setMinHeight(dp(52));
        e.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        GradientDrawable idle=round(bg,13);
        idle.setStroke(dp(1),line);
        GradientDrawable active=round(card,13);
        active.setStroke(dp(2),accent);
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused},active);
        states.addState(new int[0],idle);
        e.setBackground(states);
        pad(e,13,12);
        return e;
    }
    LinearLayout panel(){
        LinearLayout l=col();
        l.setBackground(round(card,20));
        pad(l,16,16);
        return l;
    }
    View gap(int h){
        Space s=new Space(a);
        s.setLayoutParams(new LinearLayout.LayoutParams(1,dp(h)));
        return s;
    }
    View hgap(int w){
        Space s=new Space(a);
        s.setLayoutParams(new LinearLayout.LayoutParams(dp(w),1));
        return s;
    }
    void settings(String action) {
        try { a.startActivity(new Intent(action,Uri.parse("package:"+a.getPackageName()))); }
        catch(RuntimeException e) {
            try { a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:"+a.getPackageName()))); }
            catch(RuntimeException ignored) { toast("Откройте настройки приложения вручную"); }
        }
    }
    void notificationSettings(){
        try { a.startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE,a.getPackageName())); }
        catch(RuntimeException e) { settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS); }
    }
    void toast(String s){ Toast.makeText(a,s,Toast.LENGTH_LONG).show(); }
    @SuppressWarnings("deprecation") void root(View v){
        Window w=a.getWindow();
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        FrameLayout host=new FrameLayout(a);
        host.setBackgroundColor(bg);
        host.addView(v,new FrameLayout.LayoutParams(-1,-1));
        if(Build.VERSION.SDK_INT>=30){
            w.setDecorFitsSystemWindows(false);
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(Color.TRANSPARENT);
            w.setNavigationBarContrastEnforced(false);
            host.setOnApplyWindowInsetsListener((view,insets)->{
                Insets p=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()
                        |WindowInsets.Type.ime());
                view.setPadding(p.left,p.top,p.right,p.bottom);
                return WindowInsets.CONSUMED;
            });
        } else {
            w.setStatusBarColor(bg);
            w.setNavigationBarColor(bg);
            w.getDecorView().setSystemUiVisibility(dark?0:
                 View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
        a.setContentView(host);
        if(Build.VERSION.SDK_INT>=30){
            int flags=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    |WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            WindowInsetsController c=w.getInsetsController();
            if(c!=null) c.setSystemBarsAppearance(dark?0:flags,flags);
            host.requestApplyInsets();
        }
    }
    View empty(boolean history,View.OnClickListener compose){
        LinearLayout box=col();
        box.setGravity(Gravity.CENTER);
        pad(box,12,24);
        View art=new View(a){
            final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            final Path tail=new Path();
            @Override protected void onDraw(Canvas c) {
                float scale=Math.min(getWidth()/180f,getHeight()/136f);
                c.save();
                c.translate(getWidth()/2f,getHeight()/2f);
                c.scale(scale,scale);
                p.setStyle(Paint.Style.FILL);
                p.setColor(tint);
                c.drawCircle(-5,0,62,p);
                c.drawCircle(65,-34,5,p);
                c.drawCircle(-69,32,4,p);
                c.save();
                c.rotate(-8);
                p.setColor(accent);
                c.drawRoundRect(-56,-39,39,23,18,18,p);
                tail.rewind();
                tail.moveTo(-44,13);
                tail.lineTo(-45,37);
                tail.lineTo(-19,19);
                tail.close();
                c.drawPath(tail,p);
                p.setColor(onAccent);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeWidth(5);
                c.drawLine(-36,-18,15,-18,p);
                c.drawLine(-36,-4,-4,-4,p);
                c.restore();
                p.setColor(bg);
                c.drawCircle(34,22,32,p);
                p.setColor(card);
                c.drawCircle(34,22,27,p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(4);
                p.setColor(good);
                c.drawCircle(34,22,26,p);
                p.setColor(ink);
                c.drawLine(34,8,34,22,p);
                c.drawLine(34,22,44,28,p);
                c.restore();
            }
        };
        art.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        box.addView(art,new LinearLayout.LayoutParams(-1,dp(136)));
        box.addView(gap(14));
        TextView title=text(history?"История пока пуста":"Нет запланированных SMS",21,ink,true);
        title.setGravity(Gravity.CENTER);
        box.addView(title,fill());
        box.addView(gap(8));
        TextView note=text(history?"Здесь появятся результаты отправки.":
                "Выберите получателя, напишите текст и укажите время отправки.",16,muted,false);
        note.setGravity(Gravity.CENTER);
        box.addView(note,fill());
        if(!history && compose!=null){
            box.addView(gap(22));
            box.addView(button("Создать SMS",true,compose),new LinearLayout.LayoutParams(-2,-2));
        }
        return box;
    }
}
