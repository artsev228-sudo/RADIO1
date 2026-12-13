package com.bobik.radio;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/** Per-channel peaking filters. Levels are stored in hundredths of a dB. */
final class RadioDSP {
    static final int[] CENTERS={63,160,400,1000,2500,6300,14000};
    static final String FLAT="0,0,0,0,0,0,0";
    static final int SIZE=1024, BINS=28;
    private static final class Filter {
        double b0,b1,b2,a1,a2;
        final double[] u,v;
        Filter(int count,int rate,int hz,int level){
            u=new double[count];v=new double[count];
            double w=2*Math.PI*hz/rate;
            double a= Math.pow(10,level/4000.0),alpha=Math.sin(w)/2.1,d=1+alpha/a;
            b0=(1+alpha*a)/d;b1=a1=-2*Math.cos(w)/d;
            b2=(1-alpha*a)/d;a2=(1-alpha/a)/d;
        }
        double sample(int c,double x){
            double y=b0*x+u[c];
            u[c]=b1*x-a1*y+v[c];v[c]=b2*x-a2*y;
            return y;
        }
    }
    final int rate,channels;
    private String curve;
    private Filter[] filters={};
    private final double[] window=new double[SIZE],signal=new double[SIZE],coeff=new double[BINS];
    private int pos,wait;
    private volatile String spectrum="";
    RadioDSP(int rate,int channels){
        this.rate=rate;this.channels=channels;
        for(int i=0;i<SIZE;i++)window[i]=.5-.5*Math.cos(i*2*Math.PI/(SIZE-1));
        for(int i=0;i<BINS;i++){
            double f=50*Math.pow(Math.min(16000,rate*.46)/50,i/(BINS-1.0));
            coeff[i]=2*Math.cos(2*Math.PI*f/rate);
        }
    }
    static int[] parse(String curve){
        String[] parts=curve.split(",",-1);
        if(parts.length!=CENTERS.length)throw new IllegalArgumentException();
        int[] levels=new int[CENTERS.length];
        for(int i=0;i<levels.length;i++)levels[i]=Math.max(-1200,Math.min(1200,Integer.parseInt(parts[i])));
        return levels;
    }
    void configure(String next){
        if(next.equals(curve))return;
        int[] values=parse(next);
        Filter[] bank=new Filter[values.length];int n=0;
        for(int k=0;k<values.length;k++)if(values[k]!=0&&CENTERS[k]<rate*.49)
            bank[n++]=new Filter(channels,rate,CENTERS[k],values[k]);
        filters=Arrays.copyOf(bank,n);curve=next;
    }
    String spectrum(){return spectrum;}
    private void measure(double x){
        if(wait>0){wait--;return;}
        signal[pos]=x*window[pos];
        if(++pos<SIZE)return;
        pos=0;wait=Math.max(0,rate/14-SIZE);
        StringBuilder bars=new StringBuilder();
        for(int k=0;k<BINS;k++){
            double a=0,b=0,c=coeff[k];
            for(double s:signal){double t=c*a-b+s;b=a;a=t;}
            double power=Math.max(0,a*a+b*b-c*a*b);
            double db=10*Math.log10(1e-12+power/(SIZE*SIZE*67108864.0));
            if(k>0)bars.append(',');
            bars.append((int)Math.min(100,Math.max(0,(db+69+k*.42)*1.62)));
        }
        spectrum=bars.toString();
    }
    void process(ByteBuffer input,ByteBuffer output,String levels,boolean display){
        if(!input.hasRemaining())return;
        configure(levels);
        if(filters.length==0&&!display){output.put(input);return;}
        input.order(ByteOrder.LITTLE_ENDIAN);output.order(ByteOrder.LITTLE_ENDIAN);
        while(input.remaining()>=2*channels){
            double mono=0;
            for(int ch=0;ch<channels;ch++){
                double x=input.getShort();
                for(Filter f:filters)x=f.sample(ch,x);
                if(filters.length>0&&Math.abs(x)>28000)
                    x=Math.copySign(28000+4767*Math.tanh((Math.abs(x)-28000)/4767),x);
                short val=(short)Math.round(x);
                output.putShort(val);mono+=val;
            }
            if(display)measure(mono/channels);
        }
        if(input.hasRemaining())output.put(input);
    }
}
