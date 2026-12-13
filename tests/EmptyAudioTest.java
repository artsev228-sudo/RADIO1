package com.bobik.radio;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Reproduce ExoPlayer draining an empty pipeline before its first PCM block. */
public final class EmptyAudioTest {
    public static void main(String[] args) {
        ByteBuffer empty=ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder());
        for (int channels : new int[]{1,2}) {
            RadioDSP dsp=new RadioDSP(48000,channels);
            for (int i=0;i<200;i++) {
                boolean display=(i%2)!=0;
                String curve=(i%4<2)?RadioDSP.FLAT:"400,0,0,0,0,0,0";
                dsp.process(empty,empty,curve,display);
                ByteBuffer input=ByteBuffer.allocateDirect(512);
                for(int j=0;j<input.capacity();j++)input.put((byte)(j+i));
                input.flip();
                ByteBuffer output=ByteBuffer.allocateDirect(input.remaining());
                dsp.process(input,output,curve,display);
                if(input.hasRemaining()||output.hasRemaining())throw new AssertionError("Lost audio");
                if(curve.equals(RadioDSP.FLAT)){
                    input.rewind();output.flip();
                    if(!input.equals(output))throw new AssertionError("Bypass changed PCM");
                }
                dsp.process(empty,empty,curve,display);
            }
        }
        System.out.println("OK: 800 empty calls alternating with 400 mono/stereo PCM blocks");
    }
}
