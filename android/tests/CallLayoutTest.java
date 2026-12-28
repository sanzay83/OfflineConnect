package org.offlineconnect;
public final class CallLayoutTest {
    static void check(boolean result,String name){if(!result)throw new AssertionError(name);}
    public static void main(String[] args){
        for(boolean verified:new boolean[]{false,true})for(int state=0;state<=3;state++)for(boolean chat:new boolean[]{false,true}){
            boolean call=CallLayoutState.showCall(verified,state,chat),conversation=CallLayoutState.showChat(verified,state,chat);
            check(!call||!conversation,"never overlay chat and call");
            check((call||conversation)==verified,"verified peer always has one working screen");
            check(call==(verified&&state!=0&&!chat),"active/full call view");
        }
        check(CallLayoutState.duration(0).equals("00:00"),"zero timer");
        check(CallLayoutState.duration(154999).equals("02:34"),"elapsed timer");
        check(CallLayoutState.duration(3661000).equals("1:01:01"),"long call timer");
        check(CallLayoutState.bubbleWidth(320,96,270,50)==96,"short bubble");
        check(CallLayoutState.bubbleWidth(320,96,270,800)==270,"bounded long message");
        check(CallLayoutState.bubbleWidth(65,96,270,800)==65,"narrow layout never overflows");
        for(int state=0;state<=3;state++)for(boolean verified:new boolean[]{false,true}){
            check(CallLayoutState.acceptIncomingOffer(verified,state)==(verified&&state==0),"only verified idle session rings");
            check(CallLayoutState.showAnswer(verified,state)==(verified&&state==2),"answer only on incoming call");
        }
        for(boolean incoming:new boolean[]{false,true})for(boolean background:new boolean[]{false,true})
            check(CallLayoutState.showBackgroundIncoming(incoming,background)==(incoming&&background),"background ringing notification only for incoming");
        for(boolean verified:new boolean[]{false,true})for(boolean foregroundMic:new boolean[]{false,true})for(boolean permission:new boolean[]{false,true})
            check(CallLayoutState.canStartAudio(verified,foregroundMic,permission)==(verified&&foregroundMic&&permission),"audio requires authorized microphone service");
        check(CallLayoutState.keepTask(true,false)&&CallLayoutState.keepTask(false,true)&&!CallLayoutState.keepTask(false,false),"back retains authenticated or recovering session");
        System.out.println("PASS call/chat presentation, elapsed timer, bubbles, incoming UI and microphone foreground-service gates");
    }
}
