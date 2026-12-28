package org.offlineconnect;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.PowerManager;
import android.view.MotionEvent;

/**
 * Foreground call-only proximity protection. Prefer Android's native screen-off
 * wake lock, which automatically powers the display back on when proximity clears.
 * On phones without that facility, a proximity listener can block touch gestures.
 * Calls to update/close and shouldBlockTouch belong on the activity's UI thread.
 */
final class CallProximityGuard implements AutoCloseable, SensorEventListener {
    private final PowerManager power;
    private final SensorManager sensors;
    private final Sensor proximity;
    private final Runnable nearCallback;
    private PowerManager.WakeLock lock;
    private boolean listening, enabled, near, blockedGesture;

    CallProximityGuard(Context context,Runnable nearCallback){
        Context app=context.getApplicationContext();
        power=(PowerManager)app.getSystemService(Context.POWER_SERVICE);
        sensors=(SensorManager)app.getSystemService(Context.SENSOR_SERVICE);
        proximity=sensors==null?null:sensors.getDefaultSensor(Sensor.TYPE_PROXIMITY);
        this.nearCallback=nearCallback;
    }

    /** active means live, foreground earpiece call; speakerphone bypasses the guard. */
    void update(boolean active,boolean speakerphone){
        boolean wanted=active&&!speakerphone;
        if(wanted==enabled)return;
        if(!wanted){close();return;}
        enabled=true;
        try{
            if(power!=null&&power.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)){
                lock=power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,"OfflineConnect:CallProximity");
                lock.setReferenceCounted(false);
                lock.acquire();
                return;
            }
        }catch(RuntimeException unavailable){
            if(lock!=null)try{if(lock.isHeld())lock.release();}catch(RuntimeException ignored){}
            lock=null;
        }
        if(sensors!=null&&proximity!=null){
            try{listening=sensors.registerListener(this,proximity,SensorManager.SENSOR_DELAY_NORMAL);}
            catch(RuntimeException unavailable){listening=false;}
        }
    }

    static boolean isNear(float reading,float range){
        return !Float.isNaN(reading)&&!Float.isInfinite(reading)&&range>0f
            &&reading>=0f&&reading<Math.min(range,5f);
    }

    @Override public void onSensorChanged(SensorEvent event){
        if(!enabled||!listening||event.sensor.getType()!=Sensor.TYPE_PROXIMITY||event.values.length==0)return;
        boolean next=isNear(event.values[0],event.sensor.getMaximumRange());
        if(next&&!near){
            near=true;blockedGesture=true;
            // Caller can immediately cancel a held PTT or ongoing UI gesture.
            if(nearCallback!=null)nearCallback.run();
        }else near=next;
    }
    @Override public void onAccuracyChanged(Sensor sensor,int accuracy){}

    /**
     * Use from Activity.dispatchTouchEvent for the fallback. Discard the complete
     * gesture when it touches while near (including an UP received after far).
     * Native wake-lock mode leaves dispatching to Android.
     */
    boolean shouldBlockTouch(MotionEvent event){
        if(!enabled||!listening)return false;
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN)blockedGesture=near;
        if(near)blockedGesture=true;
        boolean block=blockedGesture;
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)blockedGesture=false;
        return block;
    }

    boolean isNativeScreenOffSupported(){return lock!=null&&lock.isHeld();}
    boolean isSensorFallbackActive(){return listening;}

    @Override public void close(){
        enabled=false;near=false;blockedGesture=false;
        if(listening&&sensors!=null)try{sensors.unregisterListener(this);}catch(RuntimeException ignored){}
        listening=false;
        if(lock!=null){
            // Release immediately on hang-up, suspend, speakerphone or destruction;
            // WAIT_FOR_NO_PROXIMITY could strand a phone with a covered sensor.
            try{if(lock.isHeld())lock.release();}catch(RuntimeException ignored){}
            lock=null;
        }
    }
}
