// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.ai.dictation;
import android.content.Context;import android.os.Handler;import android.os.Looper;
import java.io.File;import kotlin.Unit;
import helium314.keyboard.latin.ai.dictation.ramblr.RecordingEngine;
import helium314.keyboard.latin.ai.dictation.ramblr.RecordingStateMachine;
/** Main-thread bridge; Ramblr's reader alone drains, stops and releases AudioRecord. */
public final class RamblrAudioCapture implements AutoCloseable {
 public interface Callback {void audio(File pcm);void failed();default void spectrum(float[] levels){}}
 private static boolean cleaned;
 private long lastFrame;
 // Goertzel filter bank on 16 kHz mono PCM. Only normalized magnitudes leave the reader.
 static float[] spectrum(byte[] data, int length) {
    int n=Math.min(512,length/2);
    float[] levels=new float[22];
    if(n<64)return levels;
    for(int band=0;band<levels.length;band++){
        double frequency=110*Math.pow(42,band/21.0);
        double coeff=2*Math.cos(2*Math.PI*frequency/16000);
        double a=0,b=0;
        for(int i=0;i<n;i++){
            int sample=(data[i*2]&255)|(data[i*2+1]<<8);
            double next=sample+coeff*a-b;
            b=a;a=next;
        }
        double power=Math.max(0,a*a+b*b-coeff*a*b);
        levels[band]=(float)Math.min(1,Math.log1p(Math.sqrt(power)/n/6)/5);
    }
    return levels;
 }
 private final RecordingStateMachine state=new RecordingStateMachine();private final RecordingEngine engine;
 private final Handler main=new Handler(Looper.getMainLooper());private boolean closed;
 public RamblrAudioCapture(Context ctx){File cache=new File(ctx.getCacheDir(),"heliboard_ai_audio");if(!cache.isDirectory()&&!cache.mkdirs())throw new IllegalStateException("Audio cache unavailable");synchronized(RamblrAudioCapture.class){if(!cleaned){AudioOrphanCleaner.clean(cache);cleaned=true;}}engine=new RecordingEngine(cache,state);}
 public boolean start(Callback callback){return engine.start(result->{main.post(()->{
  File pcm=result.getPcmFile();
  if(closed||result.getDiscarded()||result.getStopReason()==RecordingEngine.StopReason.ERROR||pcm==null){if(pcm!=null)pcm.delete();if(!closed)callback.failed();}
  else callback.audio(pcm);
 });return Unit.INSTANCE;},(bytes,count)->{
    long now=android.os.SystemClock.elapsedRealtime();
    if(now-lastFrame>=32){
        lastFrame=now;
        float[] levels=spectrum(bytes,count);
        main.post(()->{if(!closed)callback.spectrum(levels);});
    }
    return Unit.INSTANCE;
 });}
 public void stop(){state.tryStartTranscribing();}
 @Override public void close(){closed=true;state.reset();}
}
