package com.bobik.radio;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import com.getcapacitor.*;
import com.getcapacitor.annotation.CapacitorPlugin;

@CapacitorPlugin(name="Alarm")
public class AlarmPlugin extends Plugin {
    private void run(PluginCall call,String action){
        new Handler(Looper.getMainLooper()).post(()->{
            Context c=getContext();
            try{
                if(action.equals("access")&&!AlarmReceiver.allowed(c)){
                    Intent ask=new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:"+c.getPackageName()));
                    c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                }
                if(action.equals("set")){
                    String time=call.getString("time","");
                    if(!time.matches("([01][0-9]|2[0-3]):[0-5][0-9]"))throw new IllegalArgumentException();
                    AlarmReceiver.schedule(c,time,call.getString("name","Радио"),call.getString("url",""),call.getInt("days",0),call.getBoolean("fade",true));
                }
                if(action.equals("cancel"))AlarmReceiver.cancel(c);
                if(action.equals("snooze")&&(MediaService.instance==null||!MediaService.instance.snooze()))throw new IllegalStateException();
                if(action.equals("cancelNap"))AlarmReceiver.cancelNap(c);
                if(action.equals("sleep"))MediaService.sleep(c,call.getInt("minutes",0));
                SharedPreferences p=AlarmReceiver.prefs(c);
                SharedPreferences old=c.getSharedPreferences("radio_alarm",0);
                JSObject j=new JSObject();
                j.put("migrated",p.getBoolean("migrated",false))
                 .put("oldAt",old.getLong("at",0)).put("oldUrl",old.getString("url",""));
                j.put("allowed",AlarmReceiver.allowed(c)).put("at",p.getLong("at",0))
                 .put("failed",p.getBoolean("failed",false)).put("time",p.getString("time","07:00"))
                 .put("days",AlarmReceiver.days(p)).put("nap",p.getLong("nap",0)).put("fade",p.getBoolean("fade",true)).put("daily",AlarmReceiver.days(p)==127).put("name",p.getString("name","")).put("url",p.getString("url",""));
                MediaService.snapshot(c,j);
                call.resolve(j);
            }catch(SecurityException ex){call.reject("Нет разрешения на точные будильники");}
            catch(Exception ex){call.reject("Не удалось сохранить настройку");}
        });
    }
    @PluginMethod public void snooze(PluginCall c){run(c,"snooze");}
    @PluginMethod public void cancelNap(PluginCall c){run(c,"cancelNap");}
    @PluginMethod public void status(PluginCall call){run(call,"status");}
    @PluginMethod public void setAlarm(PluginCall call){run(call,"set");}
    @PluginMethod public void cancelAlarm(PluginCall call){run(call,"cancel");}
    @PluginMethod public void access(PluginCall call){run(call,"access");}
    @PluginMethod public void sleep(PluginCall call){run(call,"sleep");}
}
