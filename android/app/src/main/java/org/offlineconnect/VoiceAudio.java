package org.offlineconnect;
import android.media.*;
import android.media.audiofx.*;
import android.os.Process;
import android.os.Build;
import java.util.List;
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
    private volatile VoiceControlState media=new VoiceControlState(new CallMediaState(false,false,false),false,false);
    private volatile float volume=1f;
    private volatile float localVisual,remoteVisual;
    private volatile long localVisualTime,remoteVisualTime;
    float visualLevel(){
        long now=System.nanoTime(),stale=300000000L;
        return Math.max(now-localVisualTime<stale?localVisual:0,now-remoteVisualTime<stale?remoteVisual:0);
    }
    private static float peak(short[] pcm){
        int max=0;for(int i=0;i<pcm.length;i+=4)max=Math.max(max,Math.abs((int)pcm[i]));return max/32768f;
    }
    private AudioRecord record;
    private AudioTrack track;
    private AcousticEchoCanceler echo;
    private NoiseSuppressor noise;
    private Thread capture,playback;
    private int previousMode;
    private boolean modeChanged,routeRequested;
    private boolean previousSpeaker;
    private AudioDeviceInfo previousDevice,previousNonSpeaker;
    VoiceAudio(AudioManager manager,Sender sender,Runnable failure){this.manager=manager;this.sender=sender;this.failure=failure;}
    void start(){
        try{
            int rb=AudioRecord.getMinBufferSize(VoiceCodec.RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
            int tb=AudioTrack.getMinBufferSize(VoiceCodec.RATE,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT);
            if(rb<=0||tb<=0)throw new IllegalStateException("Audio format not supported");
            previousMode=manager.getMode();previousSpeaker=manager.isSpeakerphoneOn();
            if(Build.VERSION.SDK_INT>=31)try{previousDevice=manager.getCommunicationDevice();}catch(RuntimeException ignored){}
            manager.setMode(AudioManager.MODE_IN_COMMUNICATION);modeChanged=true;
            if(Build.VERSION.SDK_INT>=31)try{
                AudioDeviceInfo device=manager.getCommunicationDevice();
                if(device!=null&&device.getType()!=AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)previousNonSpeaker=device;
            }catch(RuntimeException ignored){}
            record=new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,VoiceCodec.RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(rb,640));
            track=new AudioTrack(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                new AudioFormat.Builder().setSampleRate(VoiceCodec.RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),Math.max(tb,640),AudioTrack.MODE_STREAM,AudioManager.AUDIO_SESSION_ID_GENERATE);
            if(record.getState()!=AudioRecord.STATE_INITIALIZED||track.getState()!=AudioTrack.STATE_INITIALIZED)throw new IllegalStateException("Audio initialization failed");
            try{if(AcousticEchoCanceler.isAvailable()){echo=AcousticEchoCanceler.create(record.getAudioSessionId());if(echo!=null)echo.setEnabled(true);}}catch(RuntimeException ignored){}
            try{if(NoiseSuppressor.isAvailable()){noise=NoiseSuppressor.create(record.getAudioSessionId());if(noise!=null)noise.setEnabled(true);}}catch(RuntimeException ignored){}
            track.setVolume(media.playbackGain(volume));record.startRecording();track.play();
            running.set(true);
            capture=new Thread(()->captureLoop(),"OC-voice-capture");playback=new Thread(()->playLoop(),"OC-voice-playback");capture.start();playback.start();
        }catch(RuntimeException e){close();throw e;}
    }
    private void captureLoop(){
        try{Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);short[] pcm=new short[VoiceCodec.SAMPLES];while(running.get()){
            VoiceControlState snapshot=media;int pos=0;while(pos<pcm.length&&running.get()){int n=record.read(pcm,pos,pcm.length-pos,AudioRecord.READ_BLOCKING);if(n<=0)throw new IllegalStateException("Microphone read failed");pos+=n;}
            if(running.get()&&pos==pcm.length&&snapshot==media&&snapshot.canSend()){localVisual=peak(pcm);localVisualTime=System.nanoTime();sender.send(VoiceCodec.encode(pcm));}
        }}catch(Exception e){if(running.get())failure.run();}
    }
    private void playLoop(){
        try{Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);while(running.get()){
            VoiceControlState snapshot=media;byte[] frame=queue.poll(100,TimeUnit.MILLISECONDS);if(frame==null||snapshot!=media||!snapshot.canPlay())continue;
            short[] pcm=VoiceCodec.decode(frame);remoteVisual=peak(pcm);remoteVisualTime=System.nanoTime();int pos=0;while(pos<pcm.length&&running.get()&&snapshot==media&&snapshot.canPlay()){int n=track.write(pcm,pos,pcm.length-pos,AudioTrack.WRITE_BLOCKING);if(n<=0)throw new IllegalStateException("Playback failed");pos+=n;}
        }}catch(Exception e){if(running.get())failure.run();}
    }
    void receive(byte[] data){if(running.get()&&media.canPlay()&&!queue.offer(data)){queue.poll();if(media.canPlay())queue.offer(data);}}
    synchronized void setControls(boolean muted,boolean localHold,boolean remoteHold){
        changeMedia(media.controls(muted,localHold,remoteHold));
    }
    /** Enable half-duplex push-to-talk locally. No frame is sent until pressed. */
    synchronized void setPushToTalk(boolean enabled){changeMedia(media.pushToTalk(enabled));}
    /** Pass false on UP, CANCEL, lost focus, or leaving the call. */
    synchronized void setTalking(boolean pressed){changeMedia(media.talking(pressed));}
    boolean isPushToTalk(){return media.pushToTalk;}
    boolean isTalking(){return media.talking;}
    private void changeMedia(VoiceControlState next){
        VoiceControlState old=media;
        if(next==old)return;
        media=next;if(!next.canSend())localVisual=0;if(!next.canPlay())remoteVisual=0;
        if(old.canPlay()!=next.canPlay()){
            queue.clear();
            updateVolume();
        }
    }
    /** Session-specific playback gain; does not change the phone's global volume. */
    synchronized void setVolume(float gain){volume=VoiceControlState.gain(gain);updateVolume();}
    float getVolume(){return volume;}
    private void updateVolume(){
        AudioTrack output=track;
        if(output!=null)try{output.setVolume(media.playbackGain(volume));}
        catch(RuntimeException e){if(running.get())failure.run();}
    }
    /** Query actual selected communications route, not merely a desired UI flag. */
    boolean isSpeaker(){
        try{
            if(Build.VERSION.SDK_INT>=31){
                AudioDeviceInfo device=manager.getCommunicationDevice();
                return device!=null&&device.getType()==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER;
            }
            return manager.isSpeakerphoneOn();
        }catch(RuntimeException unavailable){return false;}
    }
    /**
     * Request a speakerphone or prior non-speaker communications route.
     * Returns true if the request was accepted. Android 31+ may switch routes
     * asynchronously: call isSpeaker() to display the actual active route.
     */
    synchronized boolean setSpeaker(boolean speaker){
        if(!running.get())return false;
        try{
            if(Build.VERSION.SDK_INT>=31){
                AudioDeviceInfo current=manager.getCommunicationDevice();
                if(current!=null&&current.getType()!=AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)previousNonSpeaker=current;
                if(current!=null&&(current.getType()==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)==speaker)return true;
                List<AudioDeviceInfo> available=manager.getAvailableCommunicationDevices();
                AudioDeviceInfo target=null;
                for(AudioDeviceInfo d:available){
                    if(speaker&&d.getType()==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER){target=d;break;}
                    if(!speaker&&previousNonSpeaker!=null&&d.getId()==previousNonSpeaker.getId()){target=d;break;}
                    if(!speaker&&d.getType()==AudioDeviceInfo.TYPE_BUILTIN_EARPIECE)target=d;
                }
                if(!speaker&&target==null){
                    // Let the platform choose the best existing external route before
                    // declaring failure on speaker-only hardware.
                    for(AudioDeviceInfo d:available)if(d.getType()!=AudioDeviceInfo.TYPE_BUILTIN_SPEAKER){target=d;break;}
                }
                if(target==null)return false;
                boolean selected=manager.setCommunicationDevice(target);
                if(selected)routeRequested=true;
                return selected;
            }
            manager.setSpeakerphoneOn(speaker);routeRequested=true;
            return manager.isSpeakerphoneOn()==speaker;
        }catch(RuntimeException unavailable){return false;}
    }
    public synchronized void close(){
        running.set(false);queue.clear();
        if(record!=null){try{record.stop();}catch(Exception ignored){}}
        if(track!=null){try{track.pause();track.flush();track.stop();}catch(Exception ignored){}}
        if(capture!=null)capture.interrupt();if(playback!=null)playback.interrupt();
        if(echo!=null){echo.release();echo=null;}if(noise!=null){noise.release();noise=null;}
        if(record!=null){record.release();record=null;}if(track!=null){track.release();track=null;}
        if(modeChanged){
            if(routeRequested)try{
                if(Build.VERSION.SDK_INT>=31){
                    manager.clearCommunicationDevice();
                    if(previousMode==AudioManager.MODE_IN_COMMUNICATION&&previousDevice!=null){
                        for(AudioDeviceInfo d:manager.getAvailableCommunicationDevices())if(d.getId()==previousDevice.getId()){
                            manager.setCommunicationDevice(d);break;
                        }
                    }
                }else manager.setSpeakerphoneOn(previousSpeaker);
            }catch(RuntimeException ignored){}
            try{manager.setMode(previousMode);}catch(Exception ignored){}modeChanged=false;routeRequested=false;
        }
    }
}
