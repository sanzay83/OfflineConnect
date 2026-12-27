package org.offlineconnect;

import java.util.*;

/** Bounded transport retry schedule and deterministic device hint matching.
 * Hints are only selectors: authentication is mandatory. */
final class RecoveryPlan {
    static final int ROUNDS=3;
    static final long ROUND_MS=42000;
    static String transport(String initial,int round){
        if(round<0||round>=ROUNDS)throw new IllegalArgumentException("Recovery round");
        return round%2==0?initial:initial.equals("wifi")?"bt":"wifi";
    }
    static <T> T select(Map<String,T> devices,String preferredAddress,String name,java.util.function.Function<T,String> label){
        if(preferredAddress!=null&&!preferredAddress.isEmpty()&&devices.containsKey(preferredAddress))return devices.get(preferredAddress);
        if(name==null||name.trim().isEmpty())return null;
        T match=null;for(T d:devices.values()){
            String value=label.apply(d);if(value!=null&&value.trim().equalsIgnoreCase(name.trim())){if(match!=null)return null;match=d;}
        }
        return match;
    }
}
