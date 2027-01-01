package ru.sapphire.sms;

import android.content.ContentValues;
import android.database.Cursor;
import java.time.LocalDateTime;

final class Item {
    long id;
    String phone="", name="", body="", version="", state="", note="";
    LocalDateTime due;
    int mask, sim=-1;
    String simLabel="",trace="";
    boolean explicitSim;
    long started;

    boolean manual() { return sim < 0; }
    String title() { return name.isEmpty() ? phone : name; }

    ContentValues data() {
        ContentValues v=new ContentValues();
        v.put("phone", phone);
        v.put("name", name);
        v.put("body", body);
        v.put("due", due.toString());
        v.put("mask",mask);
        v.put("sim",sim);
        v.put("sim_label",simLabel);
        v.put("explicit_sim",explicitSim ? 1 : 0);
        v.put("version",version);
        return v;
    }

    private static String value(Cursor c,String key) {
        return c.getString(c.getColumnIndexOrThrow(key));
    }

    static Item read(Cursor c) {
        Item t=new Item();
        t.id=c.getLong(c.getColumnIndexOrThrow("id"));
        t.phone=value(c,"phone");
        t.name=value(c,"name");
        t.body=value(c,"body");
        t.due=LocalDateTime.parse(value(c,"due"));
        t.version=value(c,"version");
        t.mask=c.getInt(c.getColumnIndexOrThrow("mask"));
        t.sim=c.getInt(c.getColumnIndexOrThrow("sim"));
        t.simLabel=value(c,"sim_label");
        t.explicitSim=c.getInt(c.getColumnIndexOrThrow("explicit_sim"))!=0;
        if (c.getColumnIndex("state")>=0) {
            t.state=value(c,"state");t.trace=value(c,"trace");
            t.note=value(c,"note");
            t.started=c.getLong(c.getColumnIndexOrThrow("started"));
        }
        return t;
    }
}
