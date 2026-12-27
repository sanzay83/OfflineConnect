package org.offlineconnect;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.*;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.*;

/**
 * Experimental v1 point-to-point protocol. Fresh P-256 ECDH on every connection,
 * HKDF-SHA256 and independent directional AES-256-GCM keys. Both users must
 * compare the full 64-bit session code in person and explicitly accept.
 * No unauthenticated chat is delivered. Not an audited secure messenger.
 */
public final class SecureChannel implements Closeable {
    public static final int READY=1, TEXT=2, CALL_OFFER=3, CALL_ACCEPT=4, CALL_END=5, CALL_AUDIO=6, CALL_HOLD=7, CALL_RESUME=8, DEVICE_HINTS=9, SESSION_END=10, CALL_PTT_ON=11;
    public static final int MAX_TEXT=8192, MAX_FRAME=MAX_TEXT+32;
    private static final byte[] MAGIC="OFFLINE-CONNECT/3".getBytes(StandardCharsets.US_ASCII);
    private final DataInputStream in;
    private final DataOutputStream out;
    private final Closeable transport;
    private final byte[] sendKey, receiveKey, transcript, recoveryKey;
    public final String peerName, verificationCode;
    private long tx, rx;
    private volatile boolean localReady, remoteReady, closed;
    private final Object sendLock=new Object();
    private SecureChannel(DataInputStream in,DataOutputStream out,Closeable transport,
                          byte[] sendKey,byte[] receiveKey,byte[] transcript,byte[] recoveryKey,String name,String code){
        this.in=in;this.out=out;this.transport=transport;this.sendKey=sendKey;this.receiveKey=receiveKey;
        this.transcript=transcript;this.recoveryKey=recoveryKey;peerName=name;verificationCode=code;
    }
    public static SecureChannel open(InputStream input, OutputStream output, Closeable transport,
                                     boolean initiator, String localName)throws IOException,GeneralSecurityException{
        return openInternal(input,output,transport,initiator,localName,null,null);
    }
    public static SecureChannel openWithCode(InputStream input, OutputStream output, Closeable transport, boolean initiator, String localName,String joinCode)throws IOException,GeneralSecurityException{
        if(!JoinCode.valid(joinCode))throw new GeneralSecurityException("Eight digits required");
        return openInternal(input,output,transport,initiator,localName,joinCode,null);
    }
    static SecureChannel openWithSecret(InputStream input,OutputStream output,Closeable transport,boolean initiator,String name,byte[] sessionKey)throws IOException,GeneralSecurityException{
        if(sessionKey==null||sessionKey.length!=32)throw new GeneralSecurityException("Recovery key required");
        return openInternal(input,output,transport,initiator,name,null,sessionKey);
    }
    byte[] recoveryKey(){if(!verified())throw new IllegalStateException("Not verified");return recoveryKey.clone();}
    private static SecureChannel openInternal(InputStream input, OutputStream output, Closeable transport, boolean initiator,String localName,String joinCode,byte[] sessionKey)throws IOException,GeneralSecurityException{
        DataInputStream in=new DataInputStream(new BufferedInputStream(input));
        DataOutputStream out=new DataOutputStream(new BufferedOutputStream(output));
        byte[] authenticated=joinCode==null?(sessionKey==null?null:sessionKey.clone()):JoinCode.agree(in,out,initiator,joinCode);
        KeyPairGenerator gen=KeyPairGenerator.getInstance("EC");
        gen.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair kp=gen.generateKeyPair();
        byte[] key=kp.getPublic().getEncoded(), name=localName.getBytes(StandardCharsets.UTF_8);
        if(name.length==0||name.length>128)throw new IOException("Invalid profile name");
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        DataOutputStream hello=new DataOutputStream(buffer);
        hello.write(MAGIC);hello.writeBoolean(initiator);writeBytes(hello,key);writeBytes(hello,name);
        byte[] ours=buffer.toByteArray();
        writeBytes(out,ours);out.flush();
        byte[] theirs=readBytes(in,512);
        DataInputStream peer=new DataInputStream(new ByteArrayInputStream(theirs));
        byte[] magic=new byte[MAGIC.length];peer.readFully(magic);
        if(!Arrays.equals(magic,MAGIC)||peer.readBoolean()==initiator)throw new IOException("Incompatible peer");
        byte[] remoteKey=readBytes(peer,256), remoteName=readBytes(peer,128);
        if(peer.available()!=0||Arrays.equals(remoteKey,key)||remoteName.length==0)throw new IOException("Bad handshake");
        PublicKey publicKey=KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(remoteKey));
        KeyAgreement agreement=KeyAgreement.getInstance("ECDH");agreement.init(kp.getPrivate());agreement.doPhase(publicKey,true);
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        // The role byte and length-prefixed fields bind both ends to one transcript.
        sha.update(initiator?ours:theirs);sha.update(initiator?theirs:ours);
        byte[] transcript=sha.digest();
        byte[] shared=agreement.generateSecret();
        byte[] prk;
        if(authenticated==null)prk=hmac(transcript,shared);
        else { byte[] combined=hmac(authenticated,shared);prk=hmac(transcript,combined);Arrays.fill(authenticated,(byte)0);Arrays.fill(combined,(byte)0); }
        Arrays.fill(shared,(byte)0);
        byte[] c2s=expand(prk,"OC1 initiator-to-responder"),s2c=expand(prk,"OC1 responder-to-initiator");
        byte[] sas=expand(prk,"OC1 human verification"), recovery=expand(prk,"OC7 memory-only reconnect");
        Arrays.fill(prk,(byte)0);
        StringBuilder code=new StringBuilder();
        for(int i=0;i<8;i++){if(i>0&&i%2==0)code.append(' ');code.append(String.format(java.util.Locale.ROOT,"%02X",sas[i]&255));}
        String display=new String(remoteName,StandardCharsets.UTF_8).replaceAll("[\\p{Cntrl}\\p{Cf}]","").trim();
        if(display.isEmpty())display="Nearby device";
        return new SecureChannel(in,out,transport,initiator?c2s:s2c,initiator?s2c:c2s,transcript,recovery,display,code.toString());
    }
    private static byte[] hmac(byte[] key,byte[] data)throws GeneralSecurityException{
        Mac m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(key,"HmacSHA256"));return m.doFinal(data);
    }
    private static byte[] expand(byte[] prk,String purpose)throws GeneralSecurityException{
        byte[] context=purpose.getBytes(StandardCharsets.US_ASCII);
        byte[] input=Arrays.copyOf(context,context.length+1);input[input.length-1]=1;
        return hmac(prk,input);
    }
    private static void writeBytes(DataOutputStream o,byte[] b)throws IOException{o.writeInt(b.length);o.write(b);}
    private static byte[] readBytes(DataInputStream i,int max)throws IOException{
        int len=i.readInt();if(len<=0||len>max)throw new IOException("Invalid frame length");
        byte[] b=new byte[len];i.readFully(b);return b;
    }
    private byte[] crypt(int mode,byte[] key,long seq,byte[] body)throws GeneralSecurityException{
        byte[] nonce=ByteBuffer.allocate(12).putInt(0).putLong(seq).array();
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce));
        c.updateAAD(transcript);c.updateAAD(ByteBuffer.allocate(8).putLong(seq).array());
        return c.doFinal(body);
    }
    private void writeFrame(int type,byte[] body)throws IOException,GeneralSecurityException{
        synchronized(sendLock){
            if(closed||tx==Long.MAX_VALUE)throw new IOException("Channel closed");
            byte[] p=new byte[body.length+1];p[0]=(byte)type;System.arraycopy(body,0,p,1,body.length);
            byte[] enc=crypt(Cipher.ENCRYPT_MODE,sendKey,tx,p);
            writeBytes(out,enc);out.flush();tx++;
        }
    }
    public void confirm()throws IOException,GeneralSecurityException{
        synchronized(sendLock){if(localReady)return;writeFrame(READY,new byte[0]);localReady=true;}
    }
    public boolean verified(){return !closed&&localReady&&remoteReady;}
    public void sendText(String message)throws IOException,GeneralSecurityException{
        byte[] b=message.getBytes(StandardCharsets.UTF_8);
        if(!verified())throw new IOException("Both devices must verify first");
        if(b.length==0||b.length>MAX_TEXT)throw new IOException("Message is empty or too long");
        writeFrame(TEXT,b);
    }
    private static boolean isCallKind(int kind){return (kind>=CALL_OFFER&&kind<=CALL_RESUME)||kind==CALL_PTT_ON;}
    public void sendCall(int kind,long id,byte[] audio)throws IOException,GeneralSecurityException{
        if(!verified()||id==0||!isCallKind(kind)||
           (kind==CALL_AUDIO?(audio==null||audio.length!=VoiceCodec.SAMPLES):audio!=null))
            throw new IOException("Invalid call frame");
        ByteBuffer data=ByteBuffer.allocate(8+(audio==null?0:audio.length)).putLong(id);
        if(audio!=null)data.put(audio);
        writeFrame(kind,data.array());
    }
    void sendDeviceHints(String wifi,String bluetooth)throws IOException,GeneralSecurityException{
        if(!verified())throw new IOException("Unverified hints");
        byte[] body=(wifi.replace("\n"," ")+"\n"+bluetooth.replace("\n"," ")).getBytes(StandardCharsets.UTF_8);
        if(body.length>512)throw new IOException("Hints too long");writeFrame(DEVICE_HINTS,body);
    }
    void sendEndSession()throws IOException,GeneralSecurityException{if(verified())writeFrame(SESSION_END,new byte[0]);}
    public Event read()throws IOException,GeneralSecurityException{
        if(closed||rx==Long.MAX_VALUE)throw new EOFException("Channel closed");
        byte[] encrypted=readBytes(in,MAX_FRAME);
        byte[] plain=crypt(Cipher.DECRYPT_MODE,receiveKey,rx,encrypted);rx++;
        if(plain.length==0)throw new IOException("Empty frame");
        if(plain[0]==READY&&plain.length==1&&!remoteReady){remoteReady=true;return new Event(READY,"");}
        if(plain[0]==TEXT&&verified()&&plain.length>1&&plain.length<=MAX_TEXT+1)
            return new Event(TEXT,new String(plain,1,plain.length-1,StandardCharsets.UTF_8));
        int kind=plain[0];
        if(verified()&&kind==SESSION_END&&plain.length==1)return new Event(SESSION_END,"");
        if(verified()&&kind==DEVICE_HINTS&&plain.length>1&&plain.length<=513)return new Event(DEVICE_HINTS,new String(plain,1,plain.length-1,StandardCharsets.UTF_8));
        if(verified()&&isCallKind(kind)&&plain.length==9+(kind==CALL_AUDIO?VoiceCodec.SAMPLES:0)){
            long id=ByteBuffer.wrap(plain,1,8).getLong();
            if(id!=0)return new Event(kind,"",id,kind==CALL_AUDIO?Arrays.copyOfRange(plain,9,plain.length):null);
        }
        throw new IOException("Unverified, invalid or replayed message");
    }
    @Override public void close(){closed=true;try{transport.close();}catch(IOException ignored){}}
    public static final class Event{public final int type;public final String text;public final long callId;public final byte[] audio;Event(int type,String text){this(type,text,0,null);}Event(int type,String text,long id,byte[] audio){this.type=type;this.text=text;this.callId=id;this.audio=audio;}}
}
