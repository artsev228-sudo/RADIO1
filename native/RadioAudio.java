package com.bobik.radio;
import com.google.android.exoplayer2.DefaultRenderersFactory;
import com.google.android.exoplayer2.audio.*;
import android.content.Context;
import java.nio.ByteBuffer;

/** Uses the decoded stream directly, without recording system or microphone audio. */
final class RadioAudio extends BaseAudioProcessor {
    volatile String levels=RadioDSP.FLAT;
    volatile long visualUntil;
    volatile RadioDSP engine;
    @Override protected AudioFormat onConfigure(AudioFormat fmt){
        return fmt.encoding==2&&fmt.channelCount>0&&fmt.sampleRate>0?fmt:AudioFormat.NOT_SET;
    }
    @Override protected void onFlush(){
        AudioFormat f=inputAudioFormat;
        engine=f.channelCount>0&&f.sampleRate>0?new RadioDSP(f.sampleRate,f.channelCount):null;
    }
    @Override public void queueInput(ByteBuffer input){
        ByteBuffer output=replaceOutputBuffer(input.remaining());
        RadioDSP processor=engine;
        if(processor==null)output.put(input);
        else processor.process(input,output,levels,android.os.SystemClock.elapsedRealtime()<visualUntil);
        output.flip();
    }
    DefaultRenderersFactory factory(Context context){
        return new DefaultRenderersFactory(context){
            @Override protected AudioSink buildAudioSink(Context c,boolean floats,boolean params,boolean offload){
                return new DefaultAudioSink.Builder(c).setAudioProcessors(new AudioProcessor[]{RadioAudio.this}).build();
            }
        };
    }
}
