package org.offlineconnect;

public final class VoiceControlTest {
    static void require(boolean good,String label){if(!good)throw new AssertionError(label);}
    public static void main(String[] args){
        int count=0;
        // Every independent muted/held/talking/mode combination.
        for(int i=0;i<32;i++){
            boolean mute=(i&1)!=0,lh=(i&2)!=0,rh=(i&4)!=0,ptt=(i&8)!=0,talk=(i&16)!=0;
            VoiceControlState state=new VoiceControlState(new CallMediaState(mute,lh,rh),ptt,talk);
            require(state.canSend()==(!mute&&!lh&&!rh&&(!ptt||talk)),"send "+i);
            require(state.canPlay()==(!lh&&!rh&&!(ptt&&talk)),"play "+i);
            require(state.playbackGain(.42f)==(state.canPlay()?.42f:0f),"gain "+i);
            count++;
        }
        VoiceControlState s=new VoiceControlState(new CallMediaState(false,false,false),false,false);
        require(s.canSend()&&s.canPlay(),"default full duplex");
        VoiceControlState p=s.pushToTalk(true);
        require(p!=s&&!p.canSend()&&p.canPlay(),"ptt enabled idle");
        VoiceControlState speaking=p.talking(true);
        require(speaking!=p&&speaking.canSend()&&!speaking.canPlay(),"pressed half-duplex");
        VoiceControlState released=speaking.talking(false);
        require(released!=speaking&&!released.canSend()&&released.canPlay(),"release invalidates captured frame");
        require(speaking.controls(true,false,false).talking==false,"mute during talk resets press");
        VoiceControlState held=speaking.controls(false,true,false);
        require(!held.canSend()&&!held.canPlay()&&!held.talking,"hold resets press");
        require(!held.controls(false,false,false).canSend(),"resume requires fresh press");
        require(!held.talking(true).talking,"held call prevents press");
        require(released.pushToTalk(false).canSend(),"disable returns full duplex");
        require(VoiceControlState.gain(-1)==0&&VoiceControlState.gain(2)==1&&VoiceControlState.gain(Float.NaN)==0,"gain bounded");
        System.out.println("PASS VoiceControlTest: "+count+" gate combinations, mode/press/release transitions, hold/mute safety, volume bounds");
    }
}
