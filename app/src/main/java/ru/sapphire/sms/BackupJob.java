package ru.sapphire.sms;

import android.app.job.*;
import android.content.*;
import android.os.PersistableBundle;

/** One independent watchdog for the earliest pending occurrence. */
public final class BackupJob extends JobService {
    static final int ID=640;
    static boolean armed(Context c) {
        try {return c.getSystemService(JobScheduler.class).getPendingJob(ID)!=null;}
        catch(RuntimeException e){return false;}
    }
    static void arm(Context c,long first){
        try {
            JobScheduler scheduler=c.getSystemService(JobScheduler.class);
            if(first==Long.MAX_VALUE){scheduler.cancel(ID);return;}
            long delay=Math.max(0,first-System.currentTimeMillis()+180000L);
            PersistableBundle extras=new PersistableBundle();
            extras.putLong("due",first);
            JobInfo job=new JobInfo.Builder(ID,new ComponentName(c,BackupJob.class))
                .setMinimumLatency(delay).setOverrideDeadline(delay+60000L)
                .setExtras(extras).setPersisted(true).build();
            if(scheduler.schedule(job)!=JobScheduler.RESULT_SUCCESS)
                android.util.Log.w("SMS","Backup was not scheduled");
        } catch(RuntimeException unavailable) {
            android.util.Log.w("SMS","Backup unavailable");
        }
    }
    @Override public boolean onStartJob(JobParameters params){
        if(Planner.exact(this)) Planner.tick(this,"Резервная проверка");
        return false;
    }
    @Override public boolean onStopJob(JobParameters params){return false;}
}
