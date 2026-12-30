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
    final Glass glass;
    final boolean dark;
    final int bg,card,ink,muted,accent,danger,good,line,tint,onAccent=Color.WHITE;
    final Typeface medium=Typeface.create("sans-serif-medium",Typeface.NORMAL);
    static final Locale RU=new Locale("ru","RU");
    static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm",RU);
    static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("d MMMM, EEE",RU);
    Ui(Activity a) {
        this.a=a;
        dark=(a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                ==Configuration.UI_MODE_NIGHT_YES;
        bg=dark?0xff0c1833:0xffe6efff;
        card=dark?0xee142948:0xefffffff;
        ink=dark?0xfff7faff:0xff0d2044;
        muted=dark?0xffc2d4f1:0xff405674;
        accent=dark?0xff9edbff:0xff0055c4;
        danger=dark?0xffffafa9:0xffaf1635;
        good=dark?0xff72efda:0xff00654f;
        line=dark?0x30cee1ff:0x26355787;
        tint=dark?0x3081bdff:0x958fc4ff;
        glass=new Glass(a,dark);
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
    LinearLayout.LayoutParams size(int x,int y){return new LinearLayout.LayoutParams(dp(x),dp(y));}
    LinearLayout col(){
        LinearLayout l=new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setClipChildren(false); l.setClipToPadding(false);
        return l;
    }
    LinearLayout row(){
        LinearLayout l=col();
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
    GradientDrawable gradient(int start,int end,int r,int edge) {
        GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{start,end});
        g.setCornerRadius(dp(r));
        g.setStroke(Math.max(1,dp(1)),edge);
        return g;
    }
    void pad(View v,int x,int y){ v.setPadding(dp(x),dp(y),dp(x),dp(y)); }
    TextView text(String s,int sp,int color,boolean bold){
        TextView t=new TextView(a);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(sp>=20&&bold?Typeface.DEFAULT_BOLD:bold?medium:Typeface.DEFAULT);
        t.setIncludeFontPadding(false);
        if(sp>=20)t.setLetterSpacing(-.025f);
        t.setLineSpacing(0,1.08f);
        return t;
    }
    TextView label(String s,int sp,int color,boolean bold){
        TextView t=text(s,sp,color,bold);
        t.setGravity(Gravity.CENTER);
        return t;
    }
    RippleDrawable press(Drawable content,int radius){
        return new RippleDrawable(ColorStateList.valueOf(dark?0x38ffffff:0x252465ac),content,round(Color.WHITE,radius));
    }
    RippleDrawable ripple(int color,int radius) { return press(round(color,radius),radius); }
    void frost(View v,int radius,boolean subtle){
        v.setBackground(glass.surface(v,dp(radius),subtle));
        v.setElevation(dp(subtle?2:5));
        if(Build.VERSION.SDK_INT>=28){
            v.setOutlineAmbientShadowColor(dark?0xff000711:0xff3a6797);
            v.setOutlineSpotShadowColor(dark?0xff000410:0xff4578bf);
        }
    }
    void scrollGlass(ScrollView scroll,LinearLayout content){
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        scroll.setOnScrollChangeListener((v,x,y,ox,oy)->{
            for(int i=0;i<content.getChildCount();i++){
                View n=content.getChildAt(i);
                if(n.getBackground()!=null && n.getTop()<y+v.getHeight() && n.getBottom()>y)n.invalidate();
            }
        });
    }
    Glyph glyph(String type,int color,int dp){return new Glyph(type,color,dp(dp));}
    void icon(TextView v,String type,int color,int dim){
        v.setCompoundDrawablesRelativeWithIntrinsicBounds(glyph(type,color,dim),null,null,null);
        v.setCompoundDrawablePadding(dp(7));
    }
    ImageView symbol(String type,int color,int dim){
        ImageView v=new ImageView(a);
        v.setImageDrawable(glyph(type,color,dim));
        v.setScaleType(ImageView.ScaleType.CENTER);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return v;
    }
    ImageButton circle(String type,String description,View.OnClickListener action){
        ImageButton b=new ImageButton(a);
        b.setImageDrawable(glyph(type,ink,23));
        b.setScaleType(ImageView.ScaleType.CENTER);
        b.setContentDescription(description);
        b.setPadding(0,0,0,0);
        b.setStateListAnimator(null);
        b.setBackground(press(glass.surface(b,dp(28),false),28));
        b.setOnClickListener(action);
        return b;
    }
    TextView button(String s,boolean primary,View.OnClickListener action){
        Button b=new Button(a);
        b.setAllCaps(false); b.setText(s);
        b.setTextSize(primary?17:15);
        b.setTypeface(medium); b.setLetterSpacing(0);
        b.setTextColor(primary?onAccent:accent);
        b.setGravity(Gravity.CENTER);
        b.setMinWidth(0); b.setMinimumWidth(0);
        b.setMinHeight(dp(primary?56:46));
        b.setMinimumHeight(dp(primary?56:46));
        b.setStateListAnimator(null);
        if(primary){
            GradientDrawable fill=gradient(0xff087def,0xff2648d7,30,0x9fe0f8ff);
            fill.setColors(new int[]{0xff1587f6,0xff0967e9,0xff2e50db});
            b.setBackground(press(fill,30));
            b.setElevation(dp(6));
            if(Build.VERSION.SDK_INT>=28)b.setOutlineSpotShadowColor(0xff0055dd);
        } else b.setBackground(ripple(dark?0x367293d5:0x8cffffff,17));
        pad(b,12,10);
        b.setOnClickListener(action);
        return b;
    }
    TextView action(String s,View.OnClickListener action){
        TextView t=button(s,false,action);
        t.setBackground(ripple(Color.TRANSPARENT,15));
        pad(t,6,6);
        return t;
    }
    void buttonArt(TextView t,String kind){
        t.setCompoundDrawablesRelativeWithIntrinsicBounds(null,null,glyph(kind,onAccent,21),null);
        t.setCompoundDrawablePadding(dp(6));
        t.setPadding(dp(39),dp(10),dp(18),dp(10));
    }
    EditText field(String hint){
        EditText e=new EditText(a);
        e.setHint(hint);
        e.setTextSize(17);
        e.setTextColor(ink);
        e.setHintTextColor(muted);
        e.setMinHeight(dp(44));
        e.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        e.setBackground(null);
        e.setIncludeFontPadding(false);
        pad(e,0,6);
        return e;
    }
    LinearLayout panel(){
        LinearLayout l=col();
        frost(l,25,false);
        pad(l,16,14);
        return l;
    }
    View divider(){
        View d=new View(a);
        d.setBackgroundColor(line);
        d.setLayoutParams(new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(dp(1)*.65f))));
        return d;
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
        // Keep the scrolling list inside its viewport, clear of the fixed header and footer.
        if (v instanceof ViewGroup) {
            ((ViewGroup)v).setClipChildren(true);
            ((ViewGroup)v).setClipToPadding(true);
        }
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        FrameLayout host=new FrameLayout(a);
        host.setBackgroundColor(bg);
        host.addView(glass,new FrameLayout.LayoutParams(-1,-1));
        host.addView(v,new FrameLayout.LayoutParams(-1,-1));
        if(Build.VERSION.SDK_INT>=30){
            w.setDecorFitsSystemWindows(false);
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(Color.TRANSPARENT);
            w.setNavigationBarContrastEnforced(false);
            int l=v.getPaddingLeft(),t=v.getPaddingTop(),r=v.getPaddingRight(),b=v.getPaddingBottom();
            host.setOnApplyWindowInsetsListener((view,insets)->{
                Insets p=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()
                        |WindowInsets.Type.ime());
                v.setPadding(l+p.left,t+p.top,r+p.right,b+p.bottom);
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
    View empty(boolean history){
        LinearLayout box=col();
        box.setGravity(Gravity.CENTER);
        pad(box,12,12);
        box.addView(new EmptyArt(a,dark),new LinearLayout.LayoutParams(-1,dp(164)));
        box.addView(gap(14));
        box.addView(label(history?"История пуста":"Планов пока нет",24,ink,true),fill());
        box.addView(gap(9));
        box.addView(label(history?"Здесь появятся результаты отправки.":
                "Выберите получателя и время.\nТелефон отправит SMS за вас.",16,muted,false),fill());
        box.addView(gap(36));
        return box;
    }

    /** A bottom sheet with native back and outside-tap handling. */
    Dialog sheet(String title,LinearLayout body){
        Dialog d=new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box=col();
        box.setBackground(gradient(dark?0xff183961:0xffeff8ff,dark?0xff0b1c3c:0xfff7f8ff,28,
                dark?0x8db5dcff:Color.WHITE));
        pad(box,18,14);
        LinearLayout top=row();
        top.addView(text(title,21,ink,true),flex());
        ImageButton close=circle("x","Закрыть",v->d.dismiss());
        close.setBackground(ripple(dark?0x297aafff:0x18044c93,23));
        top.addView(close,size(42,42));
        box.addView(top,fill());box.addView(gap(10));
        ScrollView scroll=new ScrollView(a);
        scroll.addView(body,new ScrollView.LayoutParams(-1,-2));
        box.addView(scroll,fill());
        FrameLayout frame=new FrameLayout(a);
        frame.setPadding(dp(10),dp(14),dp(10),dp(12));
        frame.addView(box,new FrameLayout.LayoutParams(-1,-2));
        d.setContentView(frame);
        d.setCanceledOnTouchOutside(true);
        Window w=d.getWindow();
        if(w!=null){
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            w.setDimAmount(.36f);
            w.setLayout(-1,-2);
        }
        return d;
    }
    void options(String title,String[] names,int selected,java.util.function.IntConsumer onPick){
        LinearLayout list=col();
        Dialog d=sheet(title,list);
        for(int i=0;i<names.length;i++){
            int index=i;
            TextView t=button(names[i],false,v->{d.dismiss();onPick.accept(index);});
            t.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            t.setTextColor(i==selected?accent:ink);
            t.setTextSize(16);
            t.setBackground(ripple(i==selected?(dark?0x426ab7ff:0x2175acff):0,16));
            if(i==selected)t.setCompoundDrawables(null,null,glyph("check",accent,20),null);
            t.setMinHeight(dp(51));
            list.addView(t,fill());
        }
        d.show();
    }
}
