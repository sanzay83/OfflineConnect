package org.offlineconnect;

/**
 * Immutable audio-path state. Replacing it at a control transition invalidates
 * partially captured/decoded frames in the audio threads.
 */
final class VoiceControlState {
    final CallMediaState call;
    final boolean pushToTalk, talking;
    VoiceControlState(CallMediaState call,boolean pushToTalk,boolean talking){
        this.call=call;
        this.pushToTalk=pushToTalk;
        this.talking=pushToTalk&&talking;
    }
    boolean canSend(){return call.canSend()&&(!pushToTalk||talking);}
    boolean canPlay(){return call.canPlay()&&!(pushToTalk&&talking);}
    VoiceControlState controls(boolean muted,boolean localHold,boolean remoteHold){
        return new VoiceControlState(new CallMediaState(muted,localHold,remoteHold),pushToTalk,
            talking&&!muted&&!localHold&&!remoteHold);
    }
    VoiceControlState pushToTalk(boolean enabled){
        if(enabled==pushToTalk)return this;
        return new VoiceControlState(call,enabled,false);
    }
    VoiceControlState talking(boolean pressed){
        boolean next=pressed&&pushToTalk&&call.canSend();
        if(next==talking)return this;
        return new VoiceControlState(call,pushToTalk,next);
    }
    static float gain(float volume){return Float.isNaN(volume)?0f:Math.max(0f,Math.min(1f,volume));}
    float playbackGain(float volume){return canPlay()?gain(volume):0f;}
}
