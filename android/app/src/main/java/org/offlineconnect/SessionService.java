package org.offlineconnect;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;
import android.media.RingtoneManager;

/** Foreground lifetime for an explicitly connected local session.
 * The existing session engine remains in the same process and is not recreated
 * when its Activity is stopped. Mic foreground type is acquired only from a
 * visible Activity after permission, before sending/accepting a voice offer.
 * No silent restart after process death; authentication keys are RAM-only.
 */
public final class SessionService extends Service {
    private static final String CONNECTION="local_connection_v1", RINGING="incoming_voice_v1";
    private static final int STATUS_ID=401, RING_ID=402;
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static SessionService instance;
    private static Session current;
    private static long nextToken;
    private PowerManager.WakeLock awake;
    private boolean mic;
    private boolean ringDisplayed;
    private static final class Session {
        final Activity owner;final long token;final Runnable disconnect,end,decline;
        String title,detail;boolean incoming,background;long callId,started;
        boolean wantMic;
        Session(Activity owner,String title,String detail,Runnable disconnect,Runnable end,Runnable decline){
            this.owner=owner;this.token=++nextToken;this.title=title;this.detail=detail;
            this.disconnect=disconnect;this.end=end;this.decline=decline;
        }
    }
    static boolean owns(Activity owner){return current!=null&&current.owner==owner;}
    static boolean microphoneReady(Activity owner){return owns(owner)&&instance!=null&&instance.mic;}
    static boolean begin(Activity owner,String title,String detail,Runnable disconnect,Runnable end,Runnable decline){
        if(owns(owner))return true;
        if(current!=null)return false;
        Session s=new Session(owner,title,detail,disconnect,end,decline);current=s;
        try{
            if(instance!=null){instance.apply();}
            else owner.startForegroundService(new Intent(owner,SessionService.class));
            return true;
        }catch(RuntimeException denied){current=null;return false;}
    }
    static void update(Activity owner,String title,String detail,boolean incoming,boolean background,long callId,long started){
        if(!owns(owner))return;
        Session s=current;
        boolean changed=!title.equals(s.title)||!detail.equals(s.detail)||incoming!=s.incoming||background!=s.background||callId!=s.callId||started!=s.started;
        s.title=title;s.detail=detail;s.incoming=incoming;s.background=background;s.callId=callId;s.started=started;
        if(changed&&instance!=null)instance.applySafely();
    }
    /** Run after the service is alive and has microphone foreground access.
     * Caller must have a visible window and RECORD_AUDIO permission.
     */
    static void enableMicrophone(Activity owner,java.util.function.BooleanSupplier visible,java.util.function.Consumer<Boolean> done){
        waitForService(owner,visible,done,30);
    }
    private static void waitForService(Activity owner,java.util.function.BooleanSupplier visible,java.util.function.Consumer<Boolean> done,int attempts){
        if(!owns(owner)||owner.isFinishing()||owner.isDestroyed()||!visible.getAsBoolean()){done.accept(false);return;}
        if(instance==null){
            if(attempts<=0){done.accept(false);return;}
            MAIN.postDelayed(()->waitForService(owner,visible,done,attempts-1),100);return;
        }
        Session s=current;
        s.wantMic=true;
        try{instance.apply();done.accept(instance.mic);}
        catch(RuntimeException denied){s.wantMic=false;instance.applySafely();done.accept(false);}
    }
    static void disableMicrophone(Activity owner){
        if(!owns(owner))return;
        current.wantMic=false;if(instance!=null)instance.applySafely();
    }
    static void finish(Activity owner){
        if(!owns(owner))return;
        current=null;
        if(instance!=null){SessionService old=instance;instance=null;old.clearNotifications();old.stopForeground(STOP_FOREGROUND_REMOVE);old.stopSelf();}
        // A pending startForegroundService must get its onStartCommand before stopping.
    }
    @Override public void onCreate(){
        super.onCreate();instance=this;
        NotificationManager nm=getSystemService(NotificationManager.class);
        NotificationChannel channel=new NotificationChannel(CONNECTION,"Nearby connection",NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Shows your active offline connection and call");channel.setShowBadge(false);nm.createNotificationChannel(channel);
        NotificationChannel ring=new NotificationChannel(RINGING,"Incoming voice calls",NotificationManager.IMPORTANCE_HIGH);
        ring.setDescription("Incoming offline calls");ring.enableVibration(true);ring.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
        ring.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build());
        nm.createNotificationChannel(ring);
        PowerManager pm=(PowerManager)getSystemService(POWER_SERVICE);awake=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"OfflineConnect:session");awake.setReferenceCounted(false);
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        instance=this;
        if(current==null){
            Notification n=new Notification.Builder(this,CONNECTION).setSmallIcon(R.drawable.ic_call).setContentTitle("Offline Connect").setContentText("No active session").build();
            try{if(Build.VERSION.SDK_INT>=29)startForeground(STATUS_ID,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);else startForeground(STATUS_ID,n);}catch(RuntimeException ignored){}
            stopSelf();return START_NOT_STICKY;
        }
        if(intent!=null&&intent.hasExtra("token")){
            Session s=current;
            if(intent.getLongExtra("token",-1)==s.token){
                String action=intent.getAction();long id=intent.getLongExtra("call",-1);
                if("disconnect".equals(action))s.disconnect.run();
                else if(id==s.callId&&id!=0&&"decline".equals(action)&&s.incoming)s.decline.run();
                else if(id==s.callId&&id!=0&&"end".equals(action)&&!s.incoming)s.end.run();
            }
        }
        if(current!=null)applySafely();
        return START_NOT_STICKY;
    }
    private PendingIntent open(Session s,boolean call){
        Intent i=new Intent(this,s.owner.getClass()).setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_NEW_TASK);
        i.putExtra("notificationCall",call);i.putExtra("notificationCallId",s.callId);
        return PendingIntent.getActivity(this,call?102:101,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }
    private PendingIntent action(Session s,String action,int request){
        Intent i=new Intent(this,SessionService.class).setAction(action).putExtra("token",s.token).putExtra("call",s.callId);
        return PendingIntent.getService(this,request,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }
    private void applySafely(){
        try{apply();}catch(RuntimeException denied){
            Session s=current;if(s!=null){s.wantMic=false;try{apply();}catch(RuntimeException failed){s.disconnect.run();}}
        }
    }
    private void apply(){
        Session s=current;if(s==null)return;
        Notification.Builder n=new Notification.Builder(this,CONNECTION).setSmallIcon(R.drawable.ic_call).setContentTitle(s.title).setContentText(s.detail)
            .setCategory(Notification.CATEGORY_SERVICE).setVisibility(Notification.VISIBILITY_PRIVATE).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .setContentIntent(open(s,s.callId!=0));
        if(s.started>0){n.setWhen(System.currentTimeMillis()-Math.max(0,SystemClock.elapsedRealtime()-s.started)).setShowWhen(true).setUsesChronometer(true);}
        if(s.callId!=0){
            if(s.incoming)n.addAction(new Notification.Action.Builder(R.drawable.ic_call,"Open call",open(s,true)).build());
            else n.addAction(new Notification.Action.Builder(R.drawable.ic_hangup,"End call",action(s,"end",111)).build());
        }
        n.addAction(new Notification.Action.Builder(R.drawable.ic_disconnect,"Disconnect",action(s,"disconnect",112)).build());
        int type=ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;
        if(s.wantMic&&Build.VERSION.SDK_INT>=30)type|=ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
        if(Build.VERSION.SDK_INT>=29)startForeground(STATUS_ID,n.build(),type);else startForeground(STATUS_ID,n.build());
        mic=s.wantMic;
        if(awake!=null&&!awake.isHeld())awake.acquire();
        NotificationManager nm=getSystemService(NotificationManager.class);
        if(CallLayoutState.showBackgroundIncoming(s.incoming,s.background)&&!ringDisplayed){
            PendingIntent show=open(s,true);
            Notification.Builder incoming=new Notification.Builder(this,RINGING).setSmallIcon(R.drawable.ic_call).setContentTitle(s.title)
                .setContentText("Incoming voice call • tap to answer").setCategory(Notification.CATEGORY_CALL).setVisibility(Notification.VISIBILITY_PRIVATE)
                .setContentIntent(show).setOngoing(true).setAutoCancel(false).setTimeoutAfter(30000)
                .addAction(new Notification.Action.Builder(R.drawable.ic_call,"Open / answer",show).build())
                .addAction(new Notification.Action.Builder(R.drawable.ic_hangup,"Decline",action(s,"decline",113)).build());
            if(Build.VERSION.SDK_INT<34||nm.canUseFullScreenIntent())incoming.setFullScreenIntent(show,true);
            nm.notify(RING_ID,incoming.build());ringDisplayed=true;
        }else if((!s.incoming||!s.background)&&ringDisplayed){nm.cancel(RING_ID);ringDisplayed=false;}
    }
    private void clearNotifications(){
        getSystemService(NotificationManager.class).cancel(RING_ID);ringDisplayed=false;
        if(awake!=null&&awake.isHeld())awake.release();mic=false;
    }
    @Override public void onTaskRemoved(Intent rootIntent){
        Session s=current;if(s!=null)s.disconnect.run();
        if(current!=null&&current==s){current=null;clearNotifications();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();}
        super.onTaskRemoved(rootIntent);
    }
    @Override public void onDestroy(){
        Session s=instance==this?current:null;if(instance==this){current=null;instance=null;}clearNotifications();
        if(s!=null)s.disconnect.run();
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent){return null;}
}
