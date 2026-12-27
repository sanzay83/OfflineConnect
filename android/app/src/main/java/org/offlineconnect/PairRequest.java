package org.offlineconnect;

import java.io.*;
import java.nio.charset.StandardCharsets;

/** Consent before generating a short PAKE code. No code or chat is sent here.
 * The discovery name is unauthenticated; identity is established by the subsequent PAKE. */
public final class PairRequest {
    private static final int MAGIC=0x4f435034;
    public interface Consent { String codeFor(String peer,boolean outgoing) throws Exception; }
    public static String negotiate(InputStream input,OutputStream output,boolean outgoing,String name,Consent consent) throws Exception {
        DataInputStream in=new DataInputStream(input);
        DataOutputStream out=new DataOutputStream(output);
        byte[] bytes=name.getBytes(StandardCharsets.UTF_8);
        if(bytes.length==0||bytes.length>128)throw new IOException("Invalid nickname");
        out.writeInt(MAGIC);out.writeBoolean(outgoing);out.writeByte(bytes.length);out.write(bytes);out.flush();
        if(in.readInt()!=MAGIC)throw new IOException("Update both phones to the same version");
        boolean peerOutgoing=in.readBoolean();
        int length=in.readUnsignedByte();
        if(length<1||length>128)throw new IOException("Invalid nickname");
        byte[] remote=new byte[length];in.readFully(remote);
        String peer=new String(remote,StandardCharsets.UTF_8).replaceAll("[\\p{Cntrl}\\p{Cf}]","").trim();
        if(peer.isEmpty())peer="Nearby device";
        if(outgoing==peerOutgoing)throw new IOException("Only one phone should send a request");
        if(!outgoing){
            String code=consent.codeFor(peer,false);
            boolean accepted=JoinCode.valid(code);
            out.writeBoolean(accepted);out.flush();
            if(!accepted)throw new IOException("Request declined");
            return code;
        }
        if(!in.readBoolean())throw new IOException("Request declined");
        String code=consent.codeFor(peer,true);
        if(!JoinCode.valid(code))throw new IOException("Code entry cancelled");
        return code;
    }
}
