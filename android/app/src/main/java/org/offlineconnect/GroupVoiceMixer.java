package org.offlineconnect;

import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;

/** Bounded 4-party host mixer. A party never hears its own submitted frame. */
final class GroupVoiceMixer {
    static final int MAX_PARTICIPANTS=4, QUEUE_FRAMES=4;
    private final Map<Integer,ArrayBlockingQueue<byte[]>> sources=new HashMap<>();
    synchronized boolean add(int id){
        if(sources.containsKey(id)||sources.size()>=MAX_PARTICIPANTS)return false;
        sources.put(id,new ArrayBlockingQueue<>(QUEUE_FRAMES));return true;
    }
    synchronized void remove(int id){sources.remove(id);}
    synchronized int size(){return sources.size();}
    synchronized void clear(int id){
        ArrayBlockingQueue<byte[]> q=sources.get(id);if(q!=null)q.clear();
    }
    synchronized boolean offer(int id,byte[] frame){
        ArrayBlockingQueue<byte[]> q=sources.get(id);
        if(q==null||frame==null||frame.length!=VoiceCodec.SAMPLES)return false;
        if(!q.offer(frame.clone())){q.poll();q.offer(frame.clone());}
        return true;
    }
    synchronized Map<Integer,byte[]> mix(){
        Map<Integer,short[]> frames=new HashMap<>();
        for(Map.Entry<Integer,ArrayBlockingQueue<byte[]>> e:sources.entrySet()){
            byte[] frame=e.getValue().poll();if(frame!=null)frames.put(e.getKey(),VoiceCodec.decode(frame));
        }
        Map<Integer,byte[]> out=new HashMap<>();
        for(int destination:sources.keySet()){
            int[] sum=new int[VoiceCodec.SAMPLES];int count=0;
            for(Map.Entry<Integer,short[]> e:frames.entrySet())if(e.getKey()!=destination){
                count++;
                for(int i=0;i<sum.length;i++)sum[i]+=e.getValue()[i];
            }
            short[] result=new short[VoiceCodec.SAMPLES];
            // Average simultaneous sources; avoids clipping and preserves a lone speaker.
            if(count>0)for(int i=0;i<sum.length;i++)result[i]=(short)Math.max(Short.MIN_VALUE,Math.min(Short.MAX_VALUE,sum[i]/count));
            out.put(destination,VoiceCodec.encode(result));
        }
        return out;
    }
}
