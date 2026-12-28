package org.offlineconnect;
import java.util.Locale;
/** UI-only visibility and sizing policy; never changes transport or call state. */
final class CallLayoutState {
    static boolean showCall(boolean verified,int state,boolean chatDuringCall){return verified&&state!=0&&!chatDuringCall;}
    static boolean showChat(boolean verified,int state,boolean chatDuringCall){return verified&&!showCall(true,state,chatDuringCall);}
    static String duration(long elapsedMillis){
        long seconds=Math.max(0,elapsedMillis/1000);
        return seconds>=3600?String.format(Locale.ROOT,"%d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60):String.format(Locale.ROOT,"%02d:%02d",seconds/60,seconds%60);
    }
    static int bubbleWidth(int available,int min,int max,float desired){
        return Math.max(1,Math.min(Math.max(1,available),Math.min(max,Math.max(min,(int)Math.ceil(desired)))));
    }
}
