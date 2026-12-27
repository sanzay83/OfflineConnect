package org.offlineconnect;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Arrays;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Mutual challenge/response for short-lived, in-memory authenticated session recovery.
 * A reconnect attempt never downgrades into unauthenticated or new-code pairing. */
final class ResumeHandshake {
    private static final int MAGIC=0x4f435237;
    private static final SecureRandom RNG=new SecureRandom();
    static byte[] negotiate(InputStream input,OutputStream output,boolean initiator,byte[] master)throws Exception{
        DataInputStream in=new DataInputStream(input);DataOutputStream out=new DataOutputStream(output);
        boolean resume=master!=null;
        if(resume&&master.length!=32)throw new GeneralSecurityException("Bad recovery key");
        out.writeInt(MAGIC);out.writeBoolean(resume);out.flush();
        if(in.readInt()!=MAGIC)throw new IOException("Update both phones to v0.7");
        if(in.readBoolean()!=resume)throw new GeneralSecurityException("Recovery requires the original peer; reconnect manually");
        if(!resume)return null;
        byte[] ours=new byte[32],theirs=new byte[32];RNG.nextBytes(ours);out.write(ours);out.flush();in.readFully(theirs);
        if(MessageDigest.isEqual(ours,theirs))throw new GeneralSecurityException("Reflected challenge");
        byte[] first=initiator?ours:theirs,second=initiator?theirs:ours;
        byte[] proof=mac(master,first,second,initiator?"client proof":"server proof");
        out.write(proof);out.flush();byte[] remote=new byte[32];in.readFully(remote);
        byte[] expected=mac(master,first,second,initiator?"server proof":"client proof");
        if(!MessageDigest.isEqual(remote,expected))throw new GeneralSecurityException("Recovery peer authentication failed");
        return mac(master,first,second,"fresh recovery key");
    }
    private static byte[] mac(byte[] secret,byte[] a,byte[] b,String label)throws GeneralSecurityException{
        Mac m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(secret,"HmacSHA256"));
        m.update("Offline Connect recovery 1".getBytes(StandardCharsets.US_ASCII));m.update((byte)0);
        m.update(label.getBytes(StandardCharsets.US_ASCII));m.update((byte)0);m.update(a);m.update(b);return m.doFinal();
    }
}
