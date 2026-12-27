package org.offlineconnect;
import java.util.Arrays;
import java.io.IOException;
public final class VoiceTest {
 public static void main(String[] args)throws Exception{
  short[] pcm=new short[VoiceCodec.SAMPLES];
  for(int i=0;i<pcm.length;i++)pcm[i]=(short)(Math.sin(i*0.38)*15000);
  byte[] frame=VoiceCodec.encode(pcm);short[] decoded=VoiceCodec.decode(frame);
  if(frame.length!=160)throw new AssertionError("frame size");
  for(int i=0;i<pcm.length;i++)if(Math.abs(decoded[i]-pcm[i])>512)throw new AssertionError("codec distortion");
  if(VoiceCodec.decode(VoiceCodec.encode(new short[160]))[0]!=0)throw new AssertionError("silence");
  System.out.println("PASS voice codec frame size, bounded distortion and silence");
  for(int bits=0;bits<8;bits++){
   boolean muted=(bits&1)!=0,local=(bits&2)!=0,remote=(bits&4)!=0;
   CallMediaState gate=new CallMediaState(muted,local,remote);
   if(gate.canPlay()!=(!local&&!remote)||gate.canSend()!=(!muted&&!local&&!remote))throw new AssertionError("media gate "+bits);
  }
  System.out.println("PASS all eight mute/independent local and remote hold combinations");
  SecureChannel[] pair=JoinCodeTest.pair("12345678","12345678");
  try{
   try{pair[0].sendCall(SecureChannel.CALL_OFFER,1,null);throw new AssertionError("unverified call");}catch(IOException expected){}
   pair[0].confirm();pair[1].confirm();pair[0].read();pair[1].read();
   pair[0].sendCall(SecureChannel.CALL_OFFER,123,null);
   SecureChannel.Event e=pair[1].read();if(e.type!=SecureChannel.CALL_OFFER||e.callId!=123)throw new AssertionError("offer");
   pair[1].sendCall(SecureChannel.CALL_ACCEPT,123,null);
   if(pair[0].read().type!=SecureChannel.CALL_ACCEPT)throw new AssertionError("accept");
   for(int i=0;i<100;i++){pair[0].sendCall(SecureChannel.CALL_AUDIO,123,frame);pair[1].sendCall(SecureChannel.CALL_AUDIO,123,frame);for(SecureChannel c:pair){e=c.read();if(e.type!=SecureChannel.CALL_AUDIO||e.callId!=123||!Arrays.equals(e.audio,frame))throw new AssertionError("audio");}}
   pair[0].sendCall(SecureChannel.CALL_HOLD,123,null);e=pair[1].read();if(e.type!=SecureChannel.CALL_HOLD||e.callId!=123)throw new AssertionError("hold");
   pair[1].sendCall(SecureChannel.CALL_HOLD,123,null);if(pair[0].read().type!=SecureChannel.CALL_HOLD)throw new AssertionError("remote hold");
   pair[0].sendCall(SecureChannel.CALL_RESUME,123,null);if(pair[1].read().type!=SecureChannel.CALL_RESUME)throw new AssertionError("resume");
   pair[1].sendCall(SecureChannel.CALL_RESUME,123,null);if(pair[0].read().type!=SecureChannel.CALL_RESUME)throw new AssertionError("remote resume");
   try{pair[0].sendCall(SecureChannel.CALL_HOLD,123,frame);throw new AssertionError("hold audio payload");}catch(IOException expected){}
   System.out.println("PASS encrypted bidirectional hold/resume and malformed hold rejection");
   pair[0].sendText("During call");if(!pair[1].read().text.equals("During call"))throw new AssertionError("text");
   pair[1].sendCall(SecureChannel.CALL_END,123,null);if(pair[0].read().type!=SecureChannel.CALL_END)throw new AssertionError("end");
   try{pair[0].sendCall(SecureChannel.CALL_AUDIO,123,new byte[159]);throw new AssertionError("bad frame");}catch(IOException expected){}
   try{pair[0].sendCall(SecureChannel.CALL_OFFER,0,null);throw new AssertionError("zero id");}catch(IOException expected){}
   System.out.println("PASS authenticated call offer, accept, 200 bidirectional voice frames, concurrent text, end and invalid frame rejection");
  }finally{pair[0].close();pair[1].close();}
 }
}
