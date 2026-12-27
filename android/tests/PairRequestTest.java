package org.offlineconnect;

import java.io.*;
import java.net.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

public final class PairRequestTest {
    static final String CODE="01234567";
    static void check(boolean v,String label){if(!v)throw new AssertionError(label);System.out.println("PASS "+label);}
    static void exercise(boolean clientRequests,boolean accepted,boolean wrong,boolean bothSend)throws Exception{
        ExecutorService pool=Executors.newSingleThreadExecutor();
        try(ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress());Socket client=new Socket(InetAddress.getLoopbackAddress(),server.getLocalPort());Socket host=server.accept()){
            client.setSoTimeout(12000);host.setSoTimeout(12000);
            AtomicBoolean receiverAccepted=new AtomicBoolean(),senderPrompted=new AtomicBoolean();
            AtomicInteger prompts=new AtomicInteger();
            PairRequest.Consent consent=(peer,outgoing)->{
                prompts.incrementAndGet();
                if(outgoing){if(!receiverAccepted.get())throw new AssertionError("Prompt occurred before acceptance");senderPrompted.set(true);return wrong?"12345678":CODE;}
                if(!accepted)return null;
                receiverAccepted.set(true);return CODE;
            };
            Future<Boolean> other=pool.submit(()->{
                try{
                    String code=PairRequest.negotiate(host.getInputStream(),host.getOutputStream(),bothSend||!clientRequests,"Phone B",consent);
                    SecureChannel c=SecureChannel.openWithCode(host.getInputStream(),host.getOutputStream(),host,false,"Phone B",code);
                    c.confirm();c.read();if(!c.verified())return false;
                    return c.read().text.equals("request accepted");
                }catch(Exception e){return false;}
            });
            boolean result=false;
            try{
                String code=PairRequest.negotiate(client.getInputStream(),client.getOutputStream(),clientRequests,"Phone A",consent);
                SecureChannel c=SecureChannel.openWithCode(client.getInputStream(),client.getOutputStream(),client,true,"Phone A",code);
                c.confirm();c.read();c.sendText("request accepted");result=c.verified();
            }catch(Exception e){}
            boolean remote=other.get(15,TimeUnit.SECONDS);
            if(bothSend){check(!result&&!remote&&prompts.get()==0,"Simultaneous requests rejected before code");}
            else if(!accepted){check(!result&&!remote&&!senderPrompted.get()&&prompts.get()==1,"Decline prevents code prompt and secure session");}
            else if(wrong){check(!result&&!remote&&senderPrompted.get(),"Wrong eight-digit code rejects both peers");}
            else{check(result&&remote&&senderPrompted.get()&&prompts.get()==2,"Accept then authenticate and chat (requester is "+(clientRequests?"socket client":"group owner/socket server")+")");}
        }finally{pool.shutdownNow();}
    }
    public static void main(String[] args)throws Exception{
        exercise(true,true,false,false);
        exercise(false,true,false,false);
        exercise(true,false,false,false);
        exercise(false,false,false,false);
        exercise(true,true,true,false);
        exercise(true,true,false,true);
        System.out.println("Pair request tests passed");
    }
}
