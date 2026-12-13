package com.bobik.radio;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.media.*;
import android.media.session.*;

import android.os.*;
import android.util.Base64;
import org.json.*;
import com.getcapacitor.JSObject;
import com.google.android.exoplayer2.ExoPlayer;
import com.google.android.exoplayer2.MediaItem;
import com.google.android.exoplayer2.DefaultLoadControl;
import com.google.android.exoplayer2.audio.AudioAttributes;
import com.google.android.exoplayer2.upstream.*;
import com.google.android.exoplayer2.source.DefaultMediaSourceFactory;

public final class MediaService extends Service {
    static MediaService instance;
    static final String CHANNEL="radio_media";
    final Handler handler=new Handler(Looper.getMainLooper());
    SharedPreferences p;
    MediaSession session;
    ExoPlayer player;

    MediaPlayer bell;
    ToneGenerator tone;
    PowerManager.WakeLock connecting;
    String state="paused",station="",url="",genre="",track="",lastMeta="",artKey="";
    String source="";
    Bitmap image;
    boolean alarm,desired;
    int attempts;
    long limit,retryAt;
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("player14",0);}
    static long remaining(Context c){return Math.max(0,prefs(c).getLong("until",0)-SystemClock.elapsedRealtime());}
    static void sleep(Context c,int min){
        if(min<0||min>720)throw new IllegalArgumentException();
        prefs(c).edit().putLong("until",min==0?0:SystemClock.elapsedRealtime()+min*60000L).putInt("minutes",min).apply();
        if(instance!=null){instance.armTimer();instance.adjust();}
    }
    void armTimer(){
        handler.removeCallbacks(expire);
        if(p.getLong("until",0)>0)handler.postDelayed(expire,remaining(this));
    }
    final Runnable expire=()->{
        p.edit().putLong("until",0).putInt("minutes",0).apply();
        if(desired&&!alarm)pause("paused");else change();
    };
    static void snapshot(Context c,JSObject j){
        MediaService s=instance;
        long left=remaining(c);
        j.put("remaining",left).put("minutes",left>0?prefs(c).getInt("minutes",0):0);
        if(s!=null)j.put("station",s.station).put("stream",s.url).put("state",s.state).put("alarm",s.alarm).put("source",s.source);
        else {
            SharedPreferences p=prefs(c);
            String name=p.getString("lastStation",p.getString("station",""));
            if(!name.isEmpty())j.put("station",name).put("stream",p.getString("lastUrl",p.getString("url","")))
                .put("source",p.getString("lastSource",p.getString("url",""))).put("state","paused");
        }
    }
    public IBinder onBind(Intent intent){return null;}
    public void onCreate(){
        super.onCreate();instance=this;p=prefs(this);
        if(Build.VERSION.SDK_INT>=26)((NotificationManager)getSystemService(NOTIFICATION_SERVICE))
            .createNotificationChannel(new NotificationChannel(CHANNEL,"Плеер",NotificationManager.IMPORTANCE_LOW));
        connecting=((PowerManager)getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"radio:connecting");
        connecting.setReferenceCounted(false);
        session=new MediaSession(this,"RadioPlus");
        session.setCallback(new MediaSession.Callback(){
            public void onPlay(){if(!desired)start(false);}
            public void onPause(){pause("paused");}
            public void onCustomAction(String action,Bundle extra){if("SNOOZE".equals(action))snooze();}
            public void onStop(){pause("paused");stopSelf();}
            public void onSkipToNext(){skip(1);}
            public void onSkipToPrevious(){skip(-1);}
        });
        source=p.getString("lastSource","");station=p.getString("station","");url=p.getString("url","");genre=p.getString("genre","");
        armTimer();
    }
    public int onStartCommand(Intent i,int flags,int id){
        if(i==null){
            if(!p.getBoolean("active",false)||p.getLong("until",0)>0&&remaining(this)==0){
                p.edit().putBoolean("active",false).apply();stopSelf();return START_NOT_STICKY;
            }
            start(false);
        }else command(i);
        return desired&&!alarm?START_STICKY:START_NOT_STICKY;
    }
    void command(Intent i){
        try{
            switch(i.getAction()){
            case "PLAY":case "WAKE":
                station=i.getStringExtra("title");url=i.getStringExtra("url");genre=i.getStringExtra("genre");
                if(genre==null)genre="";source=i.getStringExtra("source");if(source==null||source.isEmpty())source=url;
                if("PLAY".equals(i.getAction()))p.edit().putInt("buffer",i.getIntExtra("buffer",2))
                    .putString("queue",i.getStringExtra("queue")).putFloat("volume",i.getFloatExtra("v",0.8f)).apply();
                start("WAKE".equals(i.getAction()));break;
            case "RESUME":if(!desired)start(false);break;
            case "PAUSE":pause("paused");break;
            case "STOP":pause("paused");stopSelf();break;
            case "NEXT":skip(1);break;
            case "PREV":skip(-1);break;
            case "VOLUME":
                float v=i.getFloatExtra("v",0.8f);p.edit().putFloat("volume",v).apply();
                if(!alarm)adjust();break;
            case "META":
                if(!desired||alarm)break;
                track=i.getStringExtra("title");
                String art=i.getStringExtra("art");
                if(art!=null&&!art.isEmpty()&&!art.equals(artKey)&&art.length()<300000&&!art.startsWith("http")){
                    artKey=art;
                    byte[] jpg=Base64.decode(art,Base64.DEFAULT);
                    image=BitmapFactory.decodeByteArray(jpg,0,jpg.length);
                }
                publish();break;
            case "SNOOZE":snooze();break;
            }
        }catch(Exception e){android.util.Log.w("RadioPlus","Command failed",e);}
    }
    void skip(int direction){
        if(alarm){pause("paused");return;}
        try{
            JSONArray list=new JSONArray(p.getString("queue","[]"));int n=list.length(),index=-1;
            for(int k=0;k<n;k++)if(list.getJSONObject(k).optString("name").equals(station)){index=k;break;}
            if(n<2){MediaWidgetPlugin.send("control","action",direction>0?"next":"prev");return;}
            JSONObject a=list.getJSONObject((index+n+direction)%n);
            station=a.getString("name");url=a.getString("url");source=a.optString("source",url);genre=a.optString("genre");start(false);
        }catch(Exception ignored){}
    }
    void start(boolean wake){
        clear();alarm=wake;desired=true;attempts=0;track="";image=null;artKey="";
        if(wake)sleep(this,0);else p.edit().putString("lastStation",station).putString("lastUrl",url).putString("lastSource",source).apply();
        p.edit().putString("station",station).putString("url",url).putString("genre",genre).putBoolean("active",!wake).apply();
        session.setActive(true);state="buffer";publish();change();
        if(wake)handler.postDelayed(autoStop,30*60*1000);
        connect();
    }
    void connect(){
        releasePlayer();retryAt=0;lastMeta="";
        if(url==null||!(url.startsWith("https://")||url.startsWith("http://"))){failure();return;}
        try{
            int buffer=alarm?300:Math.min(10000,Math.max(250,p.getInt("buffer",2)*1000));
            connecting.acquire(35000);
            DefaultHttpDataSource.Factory http=new DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
                .setUserAgent("RadioOnline/1.5").setConnectTimeoutMs(12000).setReadTimeoutMs(12000);
            ExoPlayer.Builder builder=new ExoPlayer.Builder(this);
            if(!alarm){
                audio=new RadioAudio();applyEqualizer();builder.setRenderersFactory(audio.factory(this));
            }
            player=builder.setWakeMode(2).setHandleAudioBecomingNoisy(!alarm)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(new DefaultDataSource.Factory(this,http)))
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(alarm?4:1).setContentType(2).build(),!alarm)
                .setLoadControl(new DefaultLoadControl.Builder().setBufferDurationsMs(15000,45000,buffer,Math.min(buffer,3000)).build()).build();
            fadeStart=SystemClock.elapsedRealtime();adjust();
            player.setMediaItem(MediaItem.fromUri(url));player.prepare();player.play();
            limit=SystemClock.elapsedRealtime()+(alarm?9000:25000);
            handler.postDelayed(check,350);
        }catch(Exception e){failure();}
    }
    final Runnable autoStop=()->pause("paused");
    final Runnable check=this::inspect;
    void inspect(){
        if(!desired)return;
        long now=SystemClock.elapsedRealtime();
        if(retryAt>0){if(now>=retryAt)connect();else handler.postDelayed(check,500);return;}
        if(player==null)return;
        if(!player.getPlayWhenReady()){pause("paused");return;}
        if(player.isPlaying()){
            attempts=0;limit=now+(alarm?7000:25000);
            if(connecting.isHeld())connecting.release();
            if(!state.equals("playing")){
                state="playing";publish();change();

            }
            CharSequence meta=player.getMediaMetadata().title;
            if(!alarm&&meta!=null&&meta.length()>1&&!lastMeta.contentEquals(meta)){
                lastMeta=meta.toString();MediaWidgetPlugin.send("track","title",lastMeta);
            }
        }else if(player.getPlaybackState()==1||player.getPlaybackState()==4||now>=limit){
            failure();return;
        }else if(!state.equals("buffer")){state="buffer";publish();change();}
        handler.postDelayed(check,750);
    }
    void failure(){
        releasePlayer();
        if(alarm){fallback();return;}
        if(++attempts>5){pause("error");return;}
        state="retry";retryAt=SystemClock.elapsedRealtime()+Math.min(15000,1200L<<attempts-1);
        connecting.acquire(20000);publish();change();handler.postDelayed(check,500);
    }
    void fallback(){
        state="bell";publish();change();
        try{
            bell=new MediaPlayer();
            bell.setAudioAttributes(new android.media.AudioAttributes.Builder().setUsage(4).setContentType(4).build());
            bell.setWakeMode(this,PowerManager.PARTIAL_WAKE_LOCK);
            bell.setDataSource(this,RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM));
            bell.setLooping(true);bell.setOnPreparedListener(m->{if(m==bell){fadeStart=SystemClock.elapsedRealtime();adjust();m.start();}});
            bell.setOnErrorListener((m,a,b)->{if(m==bell)toneFallback();return true;});
            bell.prepareAsync();
        }catch(Exception e){toneFallback();}
    }
    void toneFallback(){
        if(tone!=null)return;
        try{
            connecting.acquire(1800000);tone=new ToneGenerator(AudioManager.STREAM_ALARM,85);beep.run();
        }catch(Exception e){pause("error");}
    }
    final Runnable beep=new Runnable(){public void run(){if(tone!=null){tone.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD,800);handler.postDelayed(this,1400);}}};
    RadioAudio audio;
    long fadeStart;
    String activeCurve(){return p.getBoolean("equalized",false)?p.getString("curve",RadioDSP.FLAT):RadioDSP.FLAT;}
    String bars(){
        if(audio==null||alarm||!desired)return "";
        audio.visualUntil=SystemClock.elapsedRealtime()+500;
        RadioDSP current=audio.engine;
        return current==null?"":current.spectrum();
    }
    void applyEqualizer(){if(audio!=null)audio.levels=activeCurve();}
    boolean snooze(){
        if(!alarm||!desired)return false;
        try{
            AlarmReceiver.snooze(this);pause("paused");return true;
        }catch(Exception e){
            android.widget.Toast.makeText(this,"Не удалось отложить сигнал",android.widget.Toast.LENGTH_LONG).show();
            return false;
        }
    }
    final Runnable fadeTick=this::adjust;
    void adjust(){
        handler.removeCallbacks(fadeTick);
        if(!desired)return;
        long now=SystemClock.elapsedRealtime();
        float value;long delay;
        if(alarm){
            boolean ramp=AlarmReceiver.prefs(this).getBoolean("fade",true);
            value=ramp?0.12f+0.88f*Math.min(1f,Math.max(0,now-fadeStart)/30000f):1f;
            delay=value<1?200:0;
        }else{
            long until=p.getLong("until",0);
            long left=until-now;
            value=p.getFloat("volume",0.8f);delay=0;
            if(until>0){
                if(left>30000)delay=left-30000;
                else{value*=Math.max(0,left)/30000f;delay=left>0?200:0;}
            }
        }
        if(player!=null)player.setVolume(value);
        if(bell!=null)try{bell.setVolume(value,value);}catch(Exception ignored){}
        if(delay>0)handler.postDelayed(fadeTick,delay);
    }

    final Runnable idleStop=()->{if(!desired)stopSelf();};
    void pause(String why){
        clear();desired=false;alarm=false;state=why;
        p.edit().putBoolean("active",false).apply();
        publish();stopForeground(false);change();handler.postDelayed(idleStop,120000);
    }
    void releasePlayer(){
        handler.removeCallbacks(check);
        handler.removeCallbacks(fadeTick);audio=null;
        if(player!=null){player.release();player=null;}
        if(connecting.isHeld())connecting.release();
    }
    void clear(){
        handler.removeCallbacks(autoStop);handler.removeCallbacks(idleStop);handler.removeCallbacks(beep);
        releasePlayer();
        if(bell!=null){bell.release();bell=null;}
        if(tone!=null){tone.release();tone=null;}
    }
    void change(){MediaWidgetPlugin.send("sync","state",state);}
    PendingIntent action(String cmd){
        return PendingIntent.getService(this,cmd.hashCode(),new Intent(this,MediaService.class).setAction(cmd),AlarmReceiver.flags());
    }
    void publish(){
        String title=alarm?(state.equals("bell")?"Будильник · резервный сигнал":"Будильник · "+station):track.isEmpty()?station:track;
        String line=state.equals("retry")?"Переподключение…":state.equals("buffer")?"Подключение…":state.equals("paused")?"Пауза":state.equals("error")?"Станция недоступна":alarm?"Остановите сигнал кнопкой паузы":title.equals(station)?genre:station;
        MediaMetadata.Builder md=new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,title).putString(MediaMetadata.METADATA_KEY_ARTIST,line);
        if(image!=null)md.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART,image);
        session.setMetadata(md.build());
        PlaybackState.Builder ps=new PlaybackState.Builder();
        if(alarm)ps.addCustomAction("SNOOZE","Ещё 5 минут",android.R.drawable.ic_lock_idle_alarm);
        session.setPlaybackState(ps.setActions(alarm?3L:567L)
          .setState(!desired?2:state.equals("playing")||state.equals("bell")?3:6,PlaybackState.PLAYBACK_POSITION_UNKNOWN,desired?1:0).build());
        Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
        b.setContentTitle(title).setContentText(line).setSmallIcon(android.R.drawable.ic_media_play).setOngoing(desired)
         .setVisibility(Notification.VISIBILITY_PUBLIC).setOnlyAlertOnce(true).setLargeIcon(image)
         .setContentIntent(PendingIntent.getActivity(this,0,getPackageManager().getLaunchIntentForPackage(getPackageName()),AlarmReceiver.flags()));
        if(!alarm)b.addAction(android.R.drawable.ic_media_previous,"Назад",action("PREV"));
        b.addAction(desired?android.R.drawable.ic_media_pause:android.R.drawable.ic_media_play,alarm?"Остановить":desired?"Пауза":"Играть",action(desired?"PAUSE":"RESUME"));
        if(alarm)b.addAction(android.R.drawable.ic_lock_idle_alarm,"Ещё 5 минут",action("SNOOZE"));
        if(!alarm)b.addAction(android.R.drawable.ic_media_next,"Далее",action("NEXT"));
        b.setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(alarm?new int[]{0,1}:new int[]{0,1,2}));
        startForeground(201,b.build());
    }
    public void onDestroy(){
        instance=null;clear();handler.removeCallbacksAndMessages(null);session.release();stopForeground(true);super.onDestroy();
    }
}
