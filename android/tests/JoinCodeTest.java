package org.offlineconnect;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
public final class JoinCodeTest {
 static int checks;
 static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);checks++;System.out.println("PASS "+label);}
 static SecureChannel[] pair(String a,String b)throws Exception{
  ExecutorService pool=Executors.newFixedThreadPool(2);
  try(ServerSocket srv=new ServerSocket(0,1,InetAddress.getLoopbackAddress())){
   Socket client=new Socket(InetAddress.getLoopbackAddress(),srv.getLocalPort());Socket server=srv.accept();client.setSoTimeout(10000);server.setSoTimeout(10000);
   Future<SecureChannel> f=pool.submit(()->SecureChannel.openWithCode(server.getInputStream(),server.getOutputStream(),server,false,"Host",b));
   Future<SecureChannel> g=pool.submit(()->SecureChannel.openWithCode(client.getInputStream(),client.getOutputStream(),client,true,"Join",a));
   try{return new SecureChannel[]{f.get(15,TimeUnit.SECONDS),g.get(15,TimeUnit.SECONDS)};}
   catch(Exception e){client.close();server.close();throw e;}
  }finally{pool.shutdownNow();}
 }
 public static void main(String[] args)throws Exception{
  Set<String> codes=new HashSet<>();for(int i=0;i<100;i++){String c=JoinCode.create();if(!JoinCode.valid(c))throw new AssertionError();codes.add(c);}
  check(codes.size()>95,"random eight-digit numeric codes");
  check(JoinCode.valid("00000001")&&!JoinCode.valid("1234567")&&!JoinCode.valid("1234567a"),"leading zero accepted; invalid formats rejected");
  check(JoinCode.service("12345678").equals(JoinCode.service("12999999"))&&!JoinCode.service("11345678").equals(JoinCode.service("12345678")),"discovery hint exposes only two digits");
  SecureChannel[] p=pair("00123456","00123456");
  try{check(!p[0].verified()&&!p[1].verified(),"message gate closed until authenticated ready");
    p[0].confirm();p[1].confirm();p[0].read();p[1].read();
    check(p[0].verified()&&p[1].verified(),"matching code authenticates both ends");
    p[0].sendText("Code joined ✓");check(p[1].read().text.equals("Code joined ✓"),"encrypted text over real socket");
    p[1].sendText("Reply");check(p[0].read().text.equals("Reply"),"encrypted reverse text");
  }finally{p[0].close();p[1].close();}
  try{pair("12345678","12345679");throw new AssertionError("wrong code accepted");}catch(ExecutionException expected){check(expected.getCause() instanceof java.security.GeneralSecurityException,"incorrect code rejected despite matching hint");}
  System.out.println("TOTAL "+checks+" code checks passed");
 }
}
