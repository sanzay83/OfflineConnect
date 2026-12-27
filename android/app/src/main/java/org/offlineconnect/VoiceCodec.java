package org.offlineconnect;
/** 8 kHz G.711 mu-law; fixed 20 ms frames, 64 kb/s payload. */
public final class VoiceCodec {
    public static final int RATE=8000,SAMPLES=160;
    private VoiceCodec(){}
    public static byte[] encode(short[] pcm){
        if(pcm.length!=SAMPLES)throw new IllegalArgumentException("frame length");
        byte[] out=new byte[SAMPLES];
        for(int i=0;i<SAMPLES;i++){
            int v=pcm[i], sign=v<0?128:0;
            v=Math.min(32635,Math.abs(v))+132;
            int exp=7;for(int mask=0x4000;exp>0&&(v&mask)==0;mask>>=1)exp--;
            out[i]=(byte)~(sign|(exp<<4)|((v>>(exp+3))&15));
        }
        return out;
    }
    public static short[] decode(byte[] audio){
        if(audio.length!=SAMPLES)throw new IllegalArgumentException("frame length");
        short[] pcm=new short[SAMPLES];
        for(int i=0;i<SAMPLES;i++){
            int v=(~audio[i])&255, x=(((v&15)<<3)+132)<<((v>>4)&7);
            pcm[i]=(short)((v&128)!=0?132-x:x-132);
        }
        return pcm;
    }
}
