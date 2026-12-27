package org.offlineconnect;
import java.io.*;
import java.net.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;

public final class RecoveryTest {
 static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
 static byte[][] exchange(byte[] a,byte[] b)throws Exception{
  try(ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress());
      Socket client=new Socket(InetAddress.getLoopbackAddress(),server.getLocalPort());Socket peer=server.accept()){
   client.setSoTimeout(2500);peer.setSoTimeout(2500);ExecutorService pool=Executors.newFixedThreadPool(2);
   try{
    Future<byte[]> first=pool.submit(()->ResumeHandshake.negotiate(client.getInputStream(),client.getOutputStream(),true,a));
    Future<byte[]> second=pool.submit(()->ResumeHandshake.negotiate(peer.getInputStream(),peer.getOutputStream(),false,b));
    return new byte[][]{first.get(4,TimeUnit.SECONDS),second.get(4,TimeUnit.SECONDS)};
   }finally{pool.shutdownNow();}
  }
 }
 public static void main(String[] args)throws Exception{
  byte[][] normal=exchange(null,null);check(normal[0]==null&&normal[1]==null,"fresh preflight");
  SecureChannel[] p=JoinCodeTest.pair("12345678","12345678");byte[] master;
  try{
   p[0].confirm();p[1].confirm();p[0].read();p[1].read();
   master=p[0].recoveryKey();check(Arrays.equals(master,p[1].recoveryKey()),"derived master");
   p[0].sendDeviceHints("Wifi phone","Bluetooth phone");check(p[1].read().text.equals("Wifi phone\nBluetooth phone"),"verified radio hints");
   p[0].sendCall(SecureChannel.CALL_PTT_ON,123,null);check(p[1].read().type==SecureChannel.CALL_PTT_ON,"walkie signaling");
   p[0].sendEndSession();check(p[1].read().type==SecureChannel.SESSION_END,"intentional close");
  }finally{p[0].close();p[1].close();}
  byte[][] fresh=exchange(master,master), next=exchange(master,master);
  check(Arrays.equals(fresh[0],fresh[1])&&!Arrays.equals(fresh[0],next[0]),"fresh nonces and shared recovery key");
  byte[] wrong=master.clone();wrong[0]^=1;
  try{exchange(master,wrong);throw new AssertionError("wrong recovery key accepted");}catch(ExecutionException expected){}
  try{exchange(master,null);throw new AssertionError("downgrade accepted");}catch(ExecutionException expected){}
  System.out.println("PASS mutual authenticated recovery, fresh challenges, wrong secret and downgrade rejection");
  try(ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress());Socket client=new Socket(InetAddress.getLoopbackAddress(),server.getLocalPort());Socket peer=server.accept()){
   ExecutorService pool=Executors.newFixedThreadPool(2);
   try{
    Future<SecureChannel> f=pool.submit(()->SecureChannel.openWithSecret(client.getInputStream(),client.getOutputStream(),client,true,"One",fresh[0]));
    Future<SecureChannel> g=pool.submit(()->SecureChannel.openWithSecret(peer.getInputStream(),peer.getOutputStream(),peer,false,"Two",fresh[1]));
    try(SecureChannel c=f.get(4,TimeUnit.SECONDS);SecureChannel d=g.get(4,TimeUnit.SECONDS)){
      c.confirm();d.confirm();c.read();d.read();c.sendText("Recovered chat");check(d.read().text.equals("Recovered chat"),"recovered chat");
    }
   }finally{pool.shutdownNow();}
  }
  System.out.println("PASS new ECDH channel after recovery and secure text; authenticated hints, walkie and intentional close frames");
  check(RecoveryPlan.transport("wifi",0).equals("wifi")&&RecoveryPlan.transport("wifi",1).equals("bt")&&RecoveryPlan.transport("wifi",2).equals("wifi"),"wifi fallback");
  check(RecoveryPlan.transport("bt",1).equals("wifi"),"bt fallback");
  Map<String,String> devices=new LinkedHashMap<>();devices.put("a","Phone");devices.put("b","Phone");
  check(RecoveryPlan.select(devices,"","Phone",x->x)==null,"ambiguous refuses");
  check(RecoveryPlan.select(devices,"a","Phone",x->x).equals("Phone"),"remembered address");
  devices.remove("b");check(RecoveryPlan.select(devices,"","Phone",x->x).equals("Phone"),"unique name");
  System.out.println("PASS bounded alternating retry plan and unique radio hint selection");
 }
}
