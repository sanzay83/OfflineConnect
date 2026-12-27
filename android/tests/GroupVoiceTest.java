package org.offlineconnect;
import java.util.*;
public final class GroupVoiceTest {
    private static byte[] at(int value){short[] p=new short[VoiceCodec.SAMPLES];Arrays.fill(p,(short)value);return VoiceCodec.encode(p);}
    private static int sample(byte[] frame){return VoiceCodec.decode(frame)[0];}
    private static void near(int actual,int expected){if(Math.abs(actual-expected)>600)throw new AssertionError(actual+" vs "+expected);}
    public static void main(String[] args)throws Exception{
        GroupVoiceMixer mixer=new GroupVoiceMixer();
        for(int i=0;i<4;i++)if(!mixer.add(i))throw new AssertionError("join");
        if(mixer.add(4)||mixer.add(0)||mixer.size()!=4)throw new AssertionError("capacity");
        if(mixer.offer(5,at(7))||mixer.offer(0,new byte[1]))throw new AssertionError("reject malformed");
        mixer.offer(0,at(4000));mixer.offer(1,at(10000));mixer.offer(2,at(-6000));
        Map<Integer,byte[]> out=mixer.mix();
        near(sample(out.get(0)),2000);near(sample(out.get(1)),-1000);near(sample(out.get(2)),7000);near(sample(out.get(3)),2667);
        for(byte[] f:mixer.mix().values())near(sample(f),0);
        for(int i=0;i<10;i++)mixer.offer(3,at(i*1000));
        near(sample(mixer.mix().get(0)),6000);
        mixer.clear(3);near(sample(mixer.mix().get(0)),0);
        mixer.remove(3);if(mixer.size()!=3||!mixer.add(4))throw new AssertionError("replace departed");
        mixer.offer(4,at(16000));out=mixer.mix();near(sample(out.get(4)),0);near(sample(out.get(0)),16000);
        System.out.println("PASS four-party mixer capacity, invalid frames, mix-minus, silence, bounded latency, clear, leave/rejoin");
        SecureChannel[] a=JoinCodeTest.pair("12345678","12345678"), b=JoinCodeTest.pair("87654321","87654321");
        try{
            for(SecureChannel[] pair:new SecureChannel[][]{a,b}){
                pair[0].confirm();pair[1].confirm();pair[0].read();pair[1].read();
                pair[0].sendCall(SecureChannel.CALL_OFFER,99,null);
                SecureChannel.Event offer=pair[1].read();if(offer.type!=SecureChannel.CALL_OFFER||offer.callId!=99)throw new AssertionError("room offer");
                pair[1].sendCall(SecureChannel.CALL_ACCEPT,99,null);if(pair[0].read().type!=SecureChannel.CALL_ACCEPT)throw new AssertionError("join");
            }
            GroupVoiceMixer room=new GroupVoiceMixer();room.add(0);room.add(1);room.add(2);
            a[1].sendCall(SecureChannel.CALL_AUDIO,99,at(12000));b[1].sendCall(SecureChannel.CALL_AUDIO,99,at(4000));
            room.offer(1,a[0].read().audio);room.offer(2,b[0].read().audio);room.offer(0,at(-2000));
            Map<Integer,byte[]> mixed=room.mix();
            a[0].sendCall(SecureChannel.CALL_AUDIO,99,mixed.get(1));b[0].sendCall(SecureChannel.CALL_AUDIO,99,mixed.get(2));
            near(sample(a[1].read().audio),1000);near(sample(b[1].read().audio),5000);near(sample(mixed.get(0)),8000);
            System.out.println("PASS independently authenticated three-party encrypted loopback group relay");
        }finally{for(SecureChannel[] pair:new SecureChannel[][]{a,b})for(SecureChannel c:pair)c.close();}
    }
}
