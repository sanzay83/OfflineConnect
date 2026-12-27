package org.offlineconnect;

import java.io.*;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.bouncycastle.crypto.agreement.jpake.*;

/** Eight-digit one-use password, authenticated through J-PAKE (RFC 8236).
 * In v0.4 the whole code remains undisclosed; legacy hint helpers are retained only for tests.
 */
final class JoinCode {
    private static final SecureRandom RANDOM=new SecureRandom();
    static String create(){return String.format(Locale.ROOT,"%08d",RANDOM.nextInt(100000000));}
    static boolean valid(String code){return code!=null&&code.matches("[0-9]{8}");}
    static String hint(String code){if(!valid(code))throw new IllegalArgumentException("Eight digits required");return code.substring(0,2);}
    static UUID service(String code){return UUID.fromString("76a2f3a0-cbc6-4c5a-b906-533608d69f"+hint(code));}
    static byte[] agree(DataInputStream in,DataOutputStream out,boolean initiator,String code)throws IOException,GeneralSecurityException {
        if(!valid(code))throw new GeneralSecurityException("Invalid join code");
        String id=initiator?"OC2-client":"OC2-server", peerId=initiator?"OC2-server":"OC2-client";
        JPAKEParticipant p=new JPAKEParticipant(id,code.toCharArray());
        try{
            JPAKERound1Payload r1=p.createRound1PayloadToSend();
            out.writeInt(0x4f433231);
            put(out,r1.getGx1());put(out,r1.getGx2());putAll(out,r1.getKnowledgeProofForX1());putAll(out,r1.getKnowledgeProofForX2());out.flush();
            if(in.readInt()!=0x4f433231)throw new IOException("Incompatible pairing protocol");
            p.validateRound1PayloadReceived(new JPAKERound1Payload(peerId,get(in),get(in),getAll(in),getAll(in)));
            JPAKERound2Payload r2=p.createRound2PayloadToSend();
            put(out,r2.getA());putAll(out,r2.getKnowledgeProofForX2s());out.flush();
            p.validateRound2PayloadReceived(new JPAKERound2Payload(peerId,get(in),getAll(in)));
            BigInteger key=p.calculateKeyingMaterial();
            JPAKERound3Payload r3=p.createRound3PayloadToSend(key);
            put(out,r3.getMacTag());out.flush();
            p.validateRound3PayloadReceived(new JPAKERound3Payload(peerId,get(in)),key);
            return MessageDigest.getInstance("SHA-256").digest(key.toByteArray());
        }catch(org.bouncycastle.crypto.CryptoException|IllegalArgumentException|IllegalStateException e){
            throw new GeneralSecurityException("Join code authentication failed",e);
        }
    }
    private static void put(DataOutputStream out,BigInteger x)throws IOException{
        byte[] data=x.toByteArray();if(data.length<1||data.length>513)throw new IOException("Invalid PAKE field");
        out.writeShort(data.length);out.write(data);
    }
    private static BigInteger get(DataInputStream in)throws IOException{
        int n=in.readUnsignedShort();if(n<1||n>513)throw new IOException("Invalid PAKE field");
        byte[] data=new byte[n];in.readFully(data);return new BigInteger(data);
    }
    private static void putAll(DataOutputStream out,BigInteger[] xs)throws IOException{if(xs.length!=2)throw new IOException("Invalid proof");for(BigInteger x:xs)put(out,x);}
    private static BigInteger[] getAll(DataInputStream in)throws IOException{return new BigInteger[]{get(in),get(in)};}
}
