package org.offlineconnect;

import java.util.Arrays;

/** Preserve multi-line and multilingual input through the actual encrypted stream. */
public class ChatTextTest {
    static void verify(boolean result, String label) {
        if(!result)throw new AssertionError(label);
        System.out.println("PASS "+label);
    }
    public static void main(String[] args)throws Exception{
        for(String empty : new String[]{"","  \n\t","\u00a0","\u200b"})verify(!ChatText.hasContent(empty),"empty or invisible-only input rejected");
        String[] messages={"Hi","  hello  ","काठमाडौँ","नमस्ते 👋","తెలుగు","first line\nsecond line", "a\u200db","👍🏽", "مرحبا", "Ӝ", "A  B"};
        try(ProtocolTest.Pair p = new ProtocolTest.Pair()){
            p.verify();
            for(String message:messages){
                verify(ChatText.hasContent(message)&&ChatText.fits(message),"real text accepted");
                p.a.sendText(message);
                SecureChannel.Event received=p.b.read();
                verify(received.type==SecureChannel.TEXT&&message.equals(received.text),"exact caller-to-peer text");
                p.b.sendText(message);
                received=p.a.read();
                verify(received.type==SecureChannel.TEXT&&message.equals(received.text),"exact peer-to-caller text");
            }
            char[] chars=new char[SecureChannel.MAX_TEXT];Arrays.fill(chars,'x');
            verify(ChatText.fits(new String(chars)),"maximum message fits");
            verify(!ChatText.fits(new String(chars)+"x"),"oversize message rejected by composer");
        }
    }
}
