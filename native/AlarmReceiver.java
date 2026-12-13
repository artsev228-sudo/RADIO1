package com.bobik.radio;
import android.app.*;
import android.content.*;
import android.os.*;
import java.util.Calendar;

public final class AlarmReceiver extends BroadcastReceiver {
    static final String FIRE="com.bobik.radio.WAKE";
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("alarm14",0);}
    static AlarmManager manager(Context c){return (AlarmManager)c.getSystemService(Context.ALARM_SERVICE);}
    static boolean allowed(Context c){return Build.VERSION.SDK_INT<31 || manager(c).canScheduleExactAlarms();}
    static int flags(){return PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT>=23 ? PendingIntent.FLAG_IMMUTABLE:0);}
    static final String NAP=FIRE+".NAP";
    static long next(String time){return next(time,0,Calendar.getInstance());}
    static long next(String time,int mask,Calendar now){
        if(mask<0||mask>127)throw new IllegalArgumentException();
        Calendar t=(Calendar)now.clone();
        int hour=Integer.parseInt(time.substring(0,2)),minute=Integer.parseInt(time.substring(3));
        for(int i=0;i<8;i++){
            t.set(Calendar.HOUR_OF_DAY,hour);t.set(Calendar.MINUTE,minute);
            t.set(Calendar.SECOND,0);t.set(Calendar.MILLISECOND,0);
            int day=(t.get(Calendar.DAY_OF_WEEK)+5)%7;
            if(t.after(now)&&(mask==0||(mask&(1<<day))!=0))return t.getTimeInMillis();
            t.add(Calendar.DATE,1);
        }
        throw new IllegalArgumentException();
    }
    static int days(SharedPreferences p){return p.getInt("days",p.getBoolean("daily",true)?127:0);}
    static PendingIntent op(Context c,long time,boolean nap){
        Intent i=new Intent(c,AlarmReceiver.class).setAction(nap?NAP:FIRE).putExtra("time",time);
        return PendingIntent.getBroadcast(c,nap?7778:7777,i,flags());
    }
    static void set(Context c,long at,boolean nap){
        if(!allowed(c))throw new SecurityException();
        PendingIntent show=PendingIntent.getActivity(c,99,c.getPackageManager().getLaunchIntentForPackage(c.getPackageName()),flags());
        manager(c).setAlarmClock(new AlarmManager.AlarmClockInfo(at,show),op(c,at,nap));
    }
    static void cancelNap(Context c){
        manager(c).cancel(op(c,0,true));
        prefs(c).edit().putLong("nap",0).apply();
    }
    static void snooze(Context c){
        long at=System.currentTimeMillis()+300000;
        set(c,at,true);
        prefs(c).edit().putLong("nap",at).putBoolean("failed",false).apply();
    }
    static void schedule(Context c,String time,String station,String url,int mask,boolean fade){
        long at=next(time,mask,Calendar.getInstance());
        set(c,at,false);
        cancelNap(c);
        prefs(c).edit().putBoolean("migrated",true).putString("time",time).putString("name",station).putString("url",url)
          .putInt("days",mask).putBoolean("daily",mask==127).putBoolean("fade",fade)
          .putLong("at",at).putBoolean("failed",false).apply();
    }
    static void cancel(Context c){
        manager(c).cancel(op(c,0,false));cancelNap(c);
        prefs(c).edit().putBoolean("migrated",true).putLong("at",0).putBoolean("failed",false).apply();
    }
    public void onReceive(Context c,Intent i){
        if(Intent.ACTION_BOOT_COMPLETED.equals(i.getAction()))
            MediaService.prefs(c).edit().putLong("until",0).putBoolean("active",false).apply();
        SharedPreferences p=prefs(c);
        // An existing 1.3.0 alarm may arrive before the first launch after updating.
        if("RADIO_ALARM".equals(i.getAction())){
            if(p.getBoolean("migrated",false)||p.contains("at"))return;
            SharedPreferences old=c.getSharedPreferences("radio_alarm",0);
            long legacy=old.getLong("at",0);
            if(legacy<=0||Math.abs(legacy-System.currentTimeMillis())>600000)return;
            p.edit().putString("name",old.getString("name","Радио")).putString("url",old.getString("url",""))
              .putLong("at",legacy).putInt("days",0).apply();
            i=new Intent(FIRE).putExtra("time",legacy);
        }
        long regular=p.getLong("at",0),nap=p.getLong("nap",0);
        boolean fromNap=NAP.equals(i.getAction()),fire=fromNap||FIRE.equals(i.getAction());
        long due=fromNap?nap:regular;
        if(fire&&(due==0||i.getLongExtra("time",-1)!=due))return;
        if(regular==0&&nap==0)return;
        long now=System.currentTimeMillis();
        int mask=days(p);
        SharedPreferences.Editor edit=p.edit().putBoolean("failed",false);
        if(!fire||fromNap){
            if(fromNap||nap<=now)edit.putLong("nap",0);
            else try{set(c,nap,true);}catch(RuntimeException e){edit.putBoolean("failed",true);}
        }
        if(!fromNap&&regular!=0){
            if(mask==0&&(fire||regular<=now))edit.putLong("at",0);
            else try{
                long at=next(p.getString("time","07:00"),mask,Calendar.getInstance());
                set(c,at,false);edit.putLong("at",at);
            }catch(RuntimeException e){edit.putBoolean("failed",true);}
        }
        edit.apply();
        if(fire){
            Intent start=new Intent(c,MediaService.class).setAction("WAKE")
                .putExtra("title",p.getString("name","Радио")).putExtra("url",p.getString("url",""));
            try{
                if(Build.VERSION.SDK_INT>=26)c.startForegroundService(start);else c.startService(start);
            }catch(RuntimeException e){p.edit().putBoolean("failed",true).apply();}
        }
    }
}
