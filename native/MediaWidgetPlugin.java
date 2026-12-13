package com.bobik.radio;
import android.content.*;
import java.io.*;
import com.getcapacitor.annotation.ActivityCallback;
import androidx.activity.result.ActivityResult;
import android.os.*;
import android.net.Uri;
import com.getcapacitor.*;
import com.getcapacitor.annotation.CapacitorPlugin;

@CapacitorPlugin(name="MediaWidget")
public class MediaWidgetPlugin extends Plugin {
    static volatile MediaWidgetPlugin self;
    public void load(){self=this;}
    protected void handleOnDestroy(){if(self==this)self=null;super.handleOnDestroy();}
    static void send(String event,String key,String value){
        MediaWidgetPlugin p=self;
        if(p!=null)p.notifyListeners(event,new JSObject().put(key,value));
    }
    void command(PluginCall call,String cmd){
        Context c=getContext();
        Intent i=new Intent(c,MediaService.class).setAction(cmd)
          .putExtra("url",call.getString("url","")).putExtra("title",call.getString("title",""))
          .putExtra("genre",call.getString("genre","")).putExtra("artist",call.getString("artist",""))
          .putExtra("art",call.getString("art","")).putExtra("v",call.getFloat("v",0.8f).floatValue())
          .putExtra("buffer",call.getInt("buffer",2).intValue()).putExtra("queue",call.getString("queue","[]"))
          .putExtra("source",call.getString("source",""));
        try{
            if(cmd.equals("PLAY")||cmd.equals("RESUME")){
                if(Build.VERSION.SDK_INT>=26)c.startForegroundService(i);else c.startService(i);
            }else new Handler(Looper.getMainLooper()).post(()->{if(MediaService.instance!=null)MediaService.instance.command(i);});
            call.resolve();
        }catch(Exception e){call.reject("Не удалось запустить плеер");}
    }
    @PluginMethod public void playUrl(PluginCall c){command(c,"PLAY");}
    @PluginMethod public void pause(PluginCall c){command(c,"PAUSE");}
    @PluginMethod public void resume(PluginCall c){command(c,"RESUME");}
    @PluginMethod public void stop(PluginCall c){command(c,"STOP");}
    @PluginMethod public void stopPlayback(PluginCall c){command(c,"STOP");}
    @PluginMethod public void setVolume(PluginCall c){command(c,"VOLUME");}
    @PluginMethod public void equalizer(PluginCall call){
        String curve=call.getString("levels",RadioDSP.FLAT);
        try{RadioDSP.parse(curve);}catch(Exception e){call.reject("Неверные значения");return;}
        MediaService.prefs(getContext()).edit().putString("curve",curve).putBoolean("equalized",call.getBoolean("on",false)).apply();
        new Handler(Looper.getMainLooper()).post(()->{
            if(MediaService.instance!=null)MediaService.instance.applyEqualizer();
            call.resolve();
        });
    }
    @PluginMethod public void spectrum(PluginCall call){
        new Handler(Looper.getMainLooper()).post(()->{
            MediaService s=MediaService.instance;
            call.resolve(new JSObject().put("bars",s==null?"":s.bars()));
        });
    }
    @PluginMethod public void saveList(PluginCall call){
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
          .setType("application/json").putExtra(Intent.EXTRA_TITLE,"Radio-favorites.json");
        startActivityForResult(call,i,"writeList");
    }
    @PluginMethod public void loadList(PluginCall call){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/json","text/plain","application/octet-stream"});
        startActivityForResult(call,i,"readList");
    }
    private Uri selected(ActivityResult result){
        return result.getResultCode()==android.app.Activity.RESULT_OK&&result.getData()!=null?result.getData().getData():null;
    }
    @ActivityCallback private void writeList(PluginCall call,ActivityResult result){
        if(call==null)return;
        Uri u=selected(result);if(u==null){call.resolve(new JSObject().put("cancel",true));return;}
        new Thread(()->{
            try{
                byte[] bytes=call.getString("data","").getBytes("UTF-8");
                if(bytes.length>2097152)throw new IOException();
                try(OutputStream out=getContext().getContentResolver().openOutputStream(u,"wt")){out.write(bytes);}
                call.resolve(new JSObject().put("ok",true));
            }catch(Exception e){call.reject("Не удалось сохранить файл");}
        }).start();
    }
    @ActivityCallback private void readList(PluginCall call,ActivityResult result){
        if(call==null)return;
        Uri u=selected(result);if(u==null){call.resolve(new JSObject().put("cancel",true));return;}
        new Thread(()->{
            try(InputStream in=getContext().getContentResolver().openInputStream(u)){
                ByteArrayOutputStream data=new ByteArrayOutputStream();
                byte[] block=new byte[8192];int count;
                while((count=in.read(block))!=-1){
                    if(data.size()+count>2097152)throw new IOException();
                    data.write(block,0,count);
                }
                call.resolve(new JSObject().put("data",data.toString("UTF-8")));
            }catch(Exception e){call.reject("Не удалось прочитать файл");}
        }).start();
    }

    @PluginMethod public void update(PluginCall c){command(c,"META");}
    @PluginMethod public void openUrl(PluginCall c){
        try{
            Uri u=Uri.parse(c.getString("url",""));
            if(!"https".equals(u.getScheme())&&!"rustore".equals(u.getScheme()))throw new IllegalArgumentException();
            getContext().startActivity(new Intent(Intent.ACTION_VIEW,u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));c.resolve();
        }catch(Exception e){c.reject("Не удалось открыть ссылку");}
    }
}
