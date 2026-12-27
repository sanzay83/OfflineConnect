package org.offlineconnect;
import android.media.*;
import android.media.audiofx.*;
import android.os.Process;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Foreground-only full duplex audio. No recording is saved. */
final class VoiceAudio implements AutoCloseable {
    interface Sender {void send(byte[] data)throws Exception;}
    private final AudioManager manager;
    private final Sender sender;
    private final Runnable failure;
    private final ArrayBlockingQueue<byte[]> queue=new ArrayBlockingQueue<>(5);
    private final AtomicBoolean running=new AtomicBoolean();
    private volatile CallMediaState media=new CallMediaState(false,false,false);
    private AudioRecord record;
    private AudioTrack track;
    private AcousticEchoCanceler echo;
    private NoiseSuppressor noise;
    private Thread capture,playback;
    private int previousMode;
    private boolean modeChanged;
    VoiceAudio(AudioManager manager,Sender sender,Runnable failure){this.manager=manager;this.sender=sender;this.failure=failure;}
    void start(){
        try{
            int rb=AudioRecord.getMinBufferSize(VoiceCodec.RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
            int tb=AudioTrack.getMinBufferSize(VoiceCodec.RATE,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT);
            if(rb<=0||tb<=0)throw new IllegalStateException("Audio format not supported");
            previousMode=manager.getMode();manager.setMode(AudioManager.MODE_IN_COMMUNICATION);modeChanged=true;
            record=new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,VoiceCodec.RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(rb,640));
            track=new AudioTrack(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                new AudioFormat.Builder().setSampleRate(VoiceCodec.RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),Math.max(tb,640),AudioTrack.MODE_STREAM,AudioManager.AUDIO_SESSION_ID_GENERATE);
            if(record.getState()!=AudioRecord.STATE_INITIALIZED||track.getState()!=AudioTrack.STATE_INITIALIZED)throw new IllegalStateException("Audio initialization failed");
            try{if(AcousticEchoCanceler.isAvailable()){echo=AcousticEchoCanceler.create(record.getAudioSessionId());if(echo!=null)echo.setEnabled(true);}}catch(RuntimeException ignored){}
            try{if(NoiseSuppressor.isAvailable()){noise=NoiseSuppressor.create(record.getAudioSessionId());if(noise!=null)noise.setEnabled(true);}}catch(RuntimeException ignored){}
            record.startRecording();track.play();
            running.set(true);
            capture=new Thread(()->captureLoop(),"OC-voice-capture");playback=new Thread(()->playLoop(),"OC-voice-playback");capture.start();playback.start();
        }catch(RuntimeException e){close();throw e;}
    }
    private void captureLoop(){
        try{Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);short[] pcm=new short[VoiceCodec.SAMPLES];while(running.get()){
            CallMediaState snapshot=media;int pos=0;while(pos<pcm.length&&running.get()){int n=record.read(pcm,pos,pcm.length-pos,AudioRecord.READ_BLOCKING);if(n<=0)throw new IllegalStateException("Microphone read failed");pos+=n;}
            if(running.get()&&pos==pcm.length&&snapshot==media&&snapshot.canSend())sender.send(VoiceCodec.encode(pcm));
        }}catch(Exception e){if(running.get())failure.run();}
    }
    private void playLoop(){
        try{Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);while(running.get()){
            CallMediaState snapshot=media;byte[] frame=queue.poll(100,TimeUnit.MILLISECONDS);if(frame==null||snapshot!=media||!snapshot.canPlay())continue;
            short[] pcm=VoiceCodec.decode(frame);int pos=0;while(pos<pcm.length&&running.get()&&snapshot==media&&snapshot.canPlay()){int n=track.write(pcm,pos,pcm.length-pos,AudioTrack.WRITE_BLOCKING);if(n<=0)throw new IllegalStateException("Playback failed");pos+=n;}
        }}catch(Exception e){if(running.get())failure.run();}
    }
    void receive(byte[] data){if(running.get()&&media.canPlay()&&!queue.offer(data)){queue.poll();if(media.canPlay())queue.offer(data);}}
    void setControls(boolean muted,boolean localHold,boolean remoteHold){
        CallMediaState old=media,next=new CallMediaState(muted,localHold,remoteHold);
        media=next;
        if(old.canPlay()!=next.canPlay()){
            queue.clear();
            // Silence any samples already accepted by the device playback buffer.
            AudioTrack output=track;if(output!=null)try{output.setVolume(next.canPlay()?1f:0f);}catch(RuntimeException e){if(running.get())failure.run();}
        }
    }
    public void close(){
        running.set(false);queue.clear();
        if(record!=null){try{record.stop();}catch(Exception ignored){}}
        if(track!=null){try{track.pause();track.flush();track.stop();}catch(Exception ignored){}}
        if(capture!=null)capture.interrupt();if(playback!=null)playback.interrupt();
        if(echo!=null){echo.release();echo=null;}if(noise!=null){noise.release();noise=null;}
        if(record!=null){record.release();record=null;}if(track!=null){track.release();track=null;}
        if(modeChanged){try{manager.setMode(previousMode);}catch(Exception ignored){}modeChanged=false;}
    }
}
