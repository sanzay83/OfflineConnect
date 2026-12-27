package org.offlineconnect;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

public class ProtocolTest {
    static int checks;
    static void check(boolean yes,String label){if(!yes)throw new AssertionError(label);checks++;System.out.println("PASS "+label);}
    static final class Pair implements Closeable {
        final SecureChannel a,b;final Socket socketA,socketB;
        Pair()throws Exception{
            try(ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress())){
                ExecutorService exec=Executors.newSingleThreadExecutor();
                Future<Object[]> f=exec.submit(()->{Socket s=server.accept();s.setSoTimeout(5000);return new Object[]{s,SecureChannel.open(s.getInputStream(),s.getOutputStream(),s,false,"Bob")};});
                socketA=new Socket(InetAddress.getLoopbackAddress(),server.getLocalPort());socketA.setSoTimeout(5000);
                a=SecureChannel.open(socketA.getInputStream(),socketA.getOutputStream(),socketA,true,"Alice");
                Object[] result=f.get(5,TimeUnit.SECONDS);socketB=(Socket)result[0];b=(SecureChannel)result[1];exec.shutdown();
            }
        }
        public void close(){a.close();b.close();}
        void verify()throws Exception{
            a.confirm();b.confirm();
            check(a.read().type==SecureChannel.READY,"initiator receives encrypted verification");
            check(b.read().type==SecureChannel.READY,"responder receives encrypted verification");
            check(a.verified()&&b.verified(),"both peers verified");
        }
    }
    public static void main(String[] args)throws Exception{
        String old;
        try(Pair p=new Pair()){
            check("Bob".equals(p.a.peerName)&&"Alice".equals(p.b.peerName),"peer names exchanged");
            check(p.a.verificationCode.equals(p.b.verificationCode),"session comparison code agrees");
            check(p.a.verificationCode.matches("[0-9A-F]{4}( [0-9A-F]{4}){3}"),"64-bit human-verifiable code");
            old=p.a.verificationCode;
            try{p.a.sendText("bad");throw new AssertionError("sent before verification");}catch(IOException expected){check(true,"unverified send blocked");}
            p.a.confirm();p.b.read();
            check(!p.b.verified()&&!p.a.verified(),"one-sided acceptance is insufficient");
            p.b.confirm();p.a.read();
            check(p.a.verified()&&p.b.verified(),"two-sided acceptance required");
            p.a.sendText("Hello नमस्ते 👋");check(p.b.read().text.equals("Hello नमस्ते 👋"),"UTF-8 text delivered over real loopback socket");
            p.b.sendText("Reply");check("Reply".equals(p.a.read().text),"reverse message");
            for(int i=0;i<100;i++){p.a.sendText("message "+i);if(!p.b.read().text.equals("message "+i))throw new AssertionError("sequence");}
            check(true,"100 consecutive encrypted frames");
            String max=new String(new char[SecureChannel.MAX_TEXT]).replace('\0','a');p.b.sendText(max);check(p.a.read().text.equals(max),"maximum-sized message");
            try{p.b.sendText(max+"a");throw new AssertionError();}catch(IOException e){check(true,"oversized message blocked");}
            try{p.b.sendText("");throw new AssertionError();}catch(IOException e){check(true,"empty message blocked");}
            // Corrupt an injected frame: receiver must not deliver any plaintext.
            DataOutputStream raw=new DataOutputStream(p.socketA.getOutputStream());raw.writeInt(17);raw.write(new byte[17]);raw.flush();
            try{p.b.read();throw new AssertionError("accepted forged frame");}catch(java.security.GeneralSecurityException expected){check(true,"GCM rejects forged ciphertext");}
        }
        try(Pair p=new Pair()){
            check(!old.equals(p.a.verificationCode),"fresh session code after reconnect");p.verify();
            p.a.sendText("reconnected");check(p.b.read().text.equals("reconnected"),"fresh connection works");
            // Length prefix is checked before allocation.
            DataOutputStream raw=new DataOutputStream(p.socketA.getOutputStream());raw.writeInt(Integer.MAX_VALUE);raw.flush();
            try{p.b.read();throw new AssertionError("accepted huge frame");}catch(IOException expected){check(true,"untrusted length bounded");}
        }
        System.out.println("TOTAL "+checks+" checks passed");
    }
}
