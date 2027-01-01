package ru.sapphire.sms;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import java.util.*;
import java.time.*;

/** All writes, broadcasts and UI events run on this process' main looper. */
final class Store extends SQLiteOpenHelper {
    private static Store instance;
    static synchronized Store get(Context c) {
        if (instance==null) instance=new Store(c.getApplicationContext());
        return instance;
    }
    private static final String SIM_LABEL="sim_label TEXT NOT NULL DEFAULT ''";
    private static final String EXPLICIT_SIM="explicit_sim INTEGER NOT NULL DEFAULT 0";
    private Store(Context c) { super(c,"schedule.db",null,3); }
    @Override public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }
    @Override public void onCreate(SQLiteDatabase db) {
        String common="id INTEGER PRIMARY KEY AUTOINCREMENT,phone TEXT NOT NULL,name TEXT NOT NULL,"
                +"body TEXT NOT NULL,due TEXT NOT NULL,mask INTEGER NOT NULL,sim INTEGER NOT NULL,"
                +"version TEXT UNIQUE NOT NULL,"+SIM_LABEL+","+EXPLICIT_SIM;
        db.execSQL("CREATE TABLE queue("+common+")");
        db.execSQL("CREATE INDEX next_due ON queue(due)");
        db.execSQL("CREATE TABLE history("+common+",state TEXT NOT NULL,note TEXT NOT NULL DEFAULT '',"
                +"trace TEXT NOT NULL DEFAULT '',started INTEGER NOT NULL,total INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE parts(hid INTEGER REFERENCES history(id) ON DELETE CASCADE,"
                +"part INTEGER NOT NULL,ok INTEGER NOT NULL,PRIMARY KEY(hid,part))");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int before,int after) {
        if (before<1 || after>3)
            throw new IllegalStateException("Нет миграции с версии "+before);
        // Existing rows retain the exact default subscription captured when scheduled.
        if(before<2) for (String table : new String[]{"queue","history"}) {
            db.execSQL("ALTER TABLE "+table+" ADD COLUMN "+SIM_LABEL);
            db.execSQL("ALTER TABLE "+table+" ADD COLUMN "+EXPLICIT_SIM);
        }
        if(before<3 && after>=3) db.execSQL("ALTER TABLE history ADD COLUMN trace TEXT NOT NULL DEFAULT ''");
    }

    private static String[] args(long id) { return new String[]{Long.toString(id)}; }
    private static String[] key(Item t) { return new String[]{Long.toString(t.id),t.version}; }
    static String token() { return UUID.randomUUID().toString(); }
    private static final String MATCH="id=? AND version=?";

    List<Item> list(boolean history) {
        ArrayList<Item> rows=new ArrayList<>();
        String query=history ? "SELECT * FROM history ORDER BY id DESC LIMIT 100"
                : "SELECT * FROM queue ORDER BY due,id";
        try(Cursor c=getReadableDatabase().rawQuery(query,null)) {
            while(c.moveToNext()) rows.add(Item.read(c));
        }
        return rows;
    }
    Item find(long id, boolean history) {
        try(Cursor c=getReadableDatabase().query(history?"history":"queue",null,"id=?",args(id),null,null,null)) {
            return c.moveToFirst()?Item.read(c):null;
        }
    }

    /** Arm while the transaction is open. If Android refuses, roll back the edit. */
    void save(Context c, Item t) {
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues v=t.data();
            v.put("version",token());
            if (t.id==0) db.insertOrThrow("queue",null,v);
            else if(db.update("queue",v,MATCH,key(t))!=1)
                throw new IllegalStateException("Расписание уже изменилось. Обновите список.");
            Planner.arm(c);
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    boolean remove(Item t, boolean history) {
        return getWritableDatabase().delete(history?"history":"queue",MATCH,key(t))==1;
    }
    void clearHistory() {
        getWritableDatabase().delete("history","state<>? OR started<?",
                new String[]{"pending",Long.toString(System.currentTimeMillis()-Rules.GRACE)});
    }

    /** Commit consumption before the external call. A crash cannot retry this SMS. */
    Item claim(Item t, Rules.Step step, long now) {return claim(t,step,now,"");}
    Item claim(Item t, Rules.Step step, long now,String trace) {
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            int count;
            if (step.next==null) count=db.delete("queue",MATCH,key(t));
            else {
                ContentValues advance=new ContentValues();
                advance.put("due",step.next.toString());
                advance.put("version",token());
                count=db.update("queue",advance,MATCH,key(t));
            }
            if (count!=1) return null;
            ContentValues v=t.data();
            v.put("version",token());
            v.put("due",step.due.toString());
            v.put("started",now);v.put("trace",trace);
            v.put("state",step.expired?"missed":t.manual()?"manual":"pending");
            long hid=db.insertOrThrow("history",null,v);
            db.execSQL("DELETE FROM history WHERE id <= ? AND (state<>'pending' OR started<?)",
                    new Object[]{hid-100,now-Rules.GRACE});
            Item history=find(hid,true);
            db.setTransactionSuccessful();
            return history;
        } finally { db.endTransaction(); }
    }

    void state(Item history,String state,String note) {
        ContentValues v=new ContentValues();
        v.put("state",state);
        v.put("note",note);
        getWritableDatabase().update("history",v,MATCH,key(history));
    }

    /** A callback may be late, arrive twice, or finish out of order. */
    boolean part(long id,String token,int part,int total,String error) {
        if (part<0 || part>=total || total>255 || token==null || id<1) return false;
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            Item h=find(id,true);
            if (h==null || !Rules.same(token,h.version) || !"pending".equals(h.state)) return false;
            try(Cursor c=db.rawQuery("SELECT total FROM history WHERE id=?",args(id))) {
                if (!c.moveToFirst() || (c.getInt(0)!=0 && c.getInt(0)!=total)) return false;
            }
            ContentValues p=new ContentValues();
            p.put("hid",id);
            p.put("part",part);
            p.put("ok",error==null?1:0);
            if (db.insertWithOnConflict("parts",null,p,SQLiteDatabase.CONFLICT_IGNORE)<0) return false;
            ContentValues v=new ContentValues();
            try(Cursor count=db.rawQuery("SELECT count(*),sum(1-ok) FROM parts WHERE hid=?",args(id))) {
                count.moveToFirst();
                v.put("state",Rules.result(total,count.getInt(0),count.getInt(1)));
            }
            v.put("total",total);
            if (error!=null) v.put("note",total==1?error:error+". Часть сообщения могла уйти.");
            db.update("history",v,MATCH,key(h));
            db.setTransactionSuccessful();
            return true;
        } finally { db.endTransaction(); }
    }
}
