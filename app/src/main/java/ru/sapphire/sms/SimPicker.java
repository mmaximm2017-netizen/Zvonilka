package ru.sapphire.sms;

import android.content.Context;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import android.text.TextUtils;
import java.util.List;

/** Selection is always an Android subscription ID. Labels and slot numbers are presentation only. */
final class SimPicker {
    private final Ui u;
    private final Runnable request,changed;
    private final Context context;
    final LinearLayout box;
    private int chosen=-1,original=-1;
    private String label="";
    private boolean explicit,wasExplicit,stale;
    private String summary="Основная SIM";

    SimPicker(Ui ui,Item from,Bundle saved,Runnable ask,Runnable notify) {
        u=ui; context=ui.a; request=ask;changed=notify;
        box=u.panel();u.pad(box,12,10);
        if(from!=null && !from.manual()){
            original=chosen=from.sim;
            label=from.simLabel;
            wasExplicit=explicit=from.explicitSim;
        }
        if(saved!=null){
            original=saved.getInt("origSim",-1);
            chosen=saved.getInt("sim",-1);
            label=saved.getString("simLabel","");
            explicit=saved.getBoolean("explicit");
            wasExplicit=saved.getBoolean("wasExplicit");
        }
    }
    void save(Bundle b) {
        b.putInt("origSim",original); b.putInt("sim",chosen);
        b.putString("simLabel",label); b.putBoolean("explicit",explicit);
        b.putBoolean("wasExplicit",wasExplicit);
    }
    boolean dirty(){return chosen!=original || explicit!=wasExplicit;}
    String summary(){return summary;}
    void refresh(boolean manual){
        box.setVisibility(manual?View.GONE:View.VISIBLE);
        if(!manual) render(Sims.active(context),Sims.permitted(context));
    }

    /** Rebuilds the visible choices on resume and after a permission result. */
    void render(List<Sims.Line> lines,boolean allowed) {
        box.removeAllViews();
        LinearLayout row=u.row();
        box.addView(row,u.fill());
        stale=false;
        if(!allowed || lines.isEmpty()) {
            stale=explicit;
            summary=stale?"Проверьте SIM":"Основная SIM";
            TextView desc=u.text(stale?"SIM недоступна":allowed?"Нет активных SIM":"Основная SIM",15,stale?u.danger:u.ink,true);
            u.icon(desc,"sim",stale?u.danger:u.accent,20);
            desc.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(desc,u.flex());
            row.addView(u.hgap(6));
            TextView ask=u.button(allowed?"Обновить":"Выбрать SIM",false,v->{
                if(allowed){ refresh(false); changed.run(); }
                else request.run();
            });
            ask.setTextSize(14);
            u.pad(ask,11,8);
            row.addView(ask);
            if(stale){
                box.addView(u.gap(5));
                box.addView(u.text("Была выбрана "+label+". Для отправки нужен доступ к этой SIM.",13,u.danger,false),u.fill());
            }
            return;
        }

        Sims.Line picked=Sims.find(lines,chosen);
        stale=chosen>=0 && picked==null;
        if(picked!=null && explicit)label=picked.label();
        summary=stale?"Проверьте SIM":picked!=null?picked.label():lines.size()==1
                ?lines.get(0).label():"Выберите SIM";
        for(int i=0;i<lines.size();i++) {
            Sims.Line line=lines.get(i);
            boolean on=chosen==line.id || (chosen<0 && lines.size()==1);
            if(i>0 && i%2==0){
                row=u.row();box.addView(u.gap(7));box.addView(row,u.fill());
            }
            if(i%2==1)row.addView(u.hgap(8));
            LinearLayout segment=u.row();
            segment.setMinimumHeight(u.dp(54));
            u.pad(segment,10,8);
            int color=on?u.accent:u.ink;
            segment.setBackground(u.press(u.gradient(
                on?(u.dark?0xbb275a9c:0xedffffff):(u.dark?0x25163e68:0x45ffffff),
                on?(u.dark?0xbd174277:0xc2c3e3ff):(u.dark?0x30032143:0x30e6f4ff),
                17,on?(u.dark?0xff75cdff:0xff2684ee):u.line),17));
            segment.addView(u.symbol("sim",on?u.accent:u.muted,20),u.size(21,24));
            segment.addView(u.hgap(6));
            LinearLayout text=u.col();
            String slot="SIM "+(line.slot>=0?line.slot+1:i+1);
            text.addView(u.text(slot,15,color,true),u.fill());
            if(!line.name.isEmpty()){
                text.addView(u.gap(1));
                TextView name=u.text(line.name,12,u.muted,false);
                name.setSingleLine(true);name.setEllipsize(TextUtils.TruncateAt.END);
                text.addView(name,u.fill());
            }
            segment.addView(text,u.flex());
            View mark=on?u.symbol("check",0xffffffff,13):new View(context);
            mark.setBackground(on?u.round(0xff0769e8,12):u.gradient(0,0,12,u.muted));
            segment.addView(mark,u.size(17,17));
            segment.setTag(line.id);
            segment.setContentDescription(line.label());
            segment.setSelected(on);
            segment.setFocusable(true);
            segment.setOnClickListener(v->{
                chosen=line.id;explicit=true;label=line.label();
                render(lines,true);changed.run();
            });
            row.addView(segment,u.flex());
        }
        if(stale) {
            box.addView(u.gap(7));box.addView(u.text(
                "Прежняя SIM недоступна. Выберите другую карту.",14,u.danger,true),u.fill());
        }
    }

    /** Resolve fresh data at the confirmation boundary. Never route a stale selection to a default. */
    boolean put(Item t) {
        if(chosen>=0 && explicit){
            if(!Sims.permitted(context)){request.run();return false;}
            Sims.Line found=Sims.find(Sims.active(context),chosen);
            if(found==null){u.toast("Выбранная SIM недоступна. Проверьте подключение.");refresh(false);changed.run();return false;}
            t.sim=found.id;t.simLabel=found.label();t.explicitSim=true;
            return true;
        }
        List<Sims.Line> list=Sims.active(context);
        if(!list.isEmpty()){
            Sims.Line current=Sims.find(list,chosen);
            if(chosen<0 && list.size()==1)current=list.get(0);
            if(current==null){u.toast("Выберите SIM для отправки");refresh(false);changed.run();return false;}
            t.sim=current.id;t.simLabel=current.label();t.explicitSim=true;
            return true;
        }
        if(Sims.permitted(context)){
            u.toast("Активных SIM нет. Проверьте подключение или выберите напоминание.");
            refresh(false);changed.run();return false;
        }
        int primary;
        try{ primary=SmsTransport.selectedSim(); }
        catch(RuntimeException ex){request.run();return false;}
        if(chosen>=0 && chosen!=primary){
            u.toast("Основная SIM изменилась. Выберите карту заново.");request.run();return false;
        }
        t.sim=primary;t.simLabel="Основная SIM";t.explicitSim=false;
        return true;
    }
}
