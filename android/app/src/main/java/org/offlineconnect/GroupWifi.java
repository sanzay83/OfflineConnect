package org.offlineconnect;
import android.content.*;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.wifi.WifiManager;
import android.net.wifi.WpsInfo;
import android.net.wifi.p2p.*;
import android.os.*;
import java.net.*;
import java.util.*;

/** One explicit Android P2P group owner and up to three invited guests.
 * Callbacks run on the Activity main thread. TCP binds to the actual P2P interface. */
final class GroupWifi {
    interface Callbacks {
        void status(String message);
        void failed(String message);
        void peers(Collection<WifiP2pDevice> peers);
        void connected(boolean host,InetAddress owner,String iface);
    }
    static final int PORT=38647;
    private final Context context;
    private final Handler ui;
    private final Callbacks cb;
    private final WifiP2pManager manager;
    private WifiP2pManager.Channel channel;
    private final boolean host;
    private boolean closed,started,forming,established,involved;
    private String selectedAddress;
    private long deadline;
    private int ticks,missing;
    GroupWifi(Context context, Handler ui, boolean host,Callbacks cb){
        this.context=context;this.ui=ui;this.host=host;this.cb=cb;
        manager=(WifiP2pManager)context.getSystemService(Context.WIFI_P2P_SERVICE);
    }
    void start(){
        if(manager==null||!context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)){fail("Wi-Fi Direct unavailable on this phone");return;}
        WifiManager wm=(WifiManager)context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        LocationManager lm=(LocationManager)context.getSystemService(Context.LOCATION_SERVICE);
        if(wm!=null&&!wm.isWifiEnabled()){fail("Enable Wi-Fi in Android Settings, then retry.");return;}
        if(Build.VERSION.SDK_INT>=28&&lm!=null&&!lm.isLocationEnabled()){fail("Enable Location for Wi-Fi Direct discovery, then retry.");return;}
        try{
            channel=manager.initialize(context,ui.getLooper(),()->fail("Wi-Fi Direct radio disconnected"));
            if(channel==null){fail("Wi-Fi Direct not available");return;}
            deadline=SystemClock.elapsedRealtime()+30000;
            manager.requestConnectionInfo(channel, info->{
                if(closed)return;
                if(info.groupFormed){
                    // A previous room/direct session must be torn down before starting a new one.
                    manager.removeGroup(channel,action(()->ui.postDelayed(this::begin,700),"Leaving existing Wi-Fi Direct group"));
                }else begin();
            });
            ui.postDelayed(this::poll,1000);
        }catch(RuntimeException e){fail("Wi-Fi Direct setup failed: "+e.getClass().getSimpleName());}
    }
    private void begin(){
        if(closed)return;started=true;
        if(host){forming=true;involved=true;deadline=SystemClock.elapsedRealtime()+45000;cb.status("Creating Wi-Fi Direct group…");
            try{manager.createGroup(channel,action(()->cb.status("Group created · waiting for Wi-Fi address"),"Creating Wi-Fi Direct group"));}
            catch(RuntimeException e){fail("Cannot create Wi-Fi Direct group");}
        }else{cb.status("Searching for Wi-Fi Direct hosts…");discover();}
    }
    private WifiP2pManager.ActionListener action(Runnable ok,String label){
        return new WifiP2pManager.ActionListener(){public void onSuccess(){if(!closed)ok.run();}public void onFailure(int reason){fail(label+" failed ("+reason+"). Retry.");}};
    }
    private void discover(){
        if(closed||forming||established)return;
        try{manager.discoverPeers(channel,new WifiP2pManager.ActionListener(){
            public void onSuccess(){}
            public void onFailure(int reason){if(!closed&&!forming)cb.status("Wi-Fi discovery busy · retrying ("+reason+")");}
        });}catch(RuntimeException e){fail("Wi-Fi discovery failed");}
    }
    void join(WifiP2pDevice device){
        if(closed||host||forming||established||!started)return;
        selectedAddress=device.deviceAddress;forming=true;involved=true;deadline=SystemClock.elapsedRealtime()+60000;
        cb.status("Request sent · accept Android Wi-Fi Direct invitation on host");
        WifiP2pConfig config=new WifiP2pConfig();config.deviceAddress=selectedAddress;config.wps.setup=WpsInfo.PBC;config.groupOwnerIntent=0;
        try{manager.connect(channel,config,action(()->{},"Wi-Fi Direct invitation"));}
        catch(RuntimeException e){fail("Wi-Fi Direct invitation failed");}
    }
    private void poll(){
        if(closed)return;
        if((!started||forming&&!established)&&SystemClock.elapsedRealtime()>deadline){fail("Wi-Fi Direct setup timed out · retry and allow Android invitation");return;}
        if(started)try{
            if(!host&&!forming&&!established){
                manager.requestPeers(channel,list->{if(!closed&&!forming)cb.peers(list.getDeviceList());});
                if(++ticks%10==0)discover();
            }
            if(forming||established)manager.requestConnectionInfo(channel,info->{
                if(closed)return;
                if(!info.groupFormed){if(established&&++missing>=3)fail("Wi-Fi Direct group disconnected");return;}
                missing=0;
                if(established)return;
                if(info.isGroupOwner!=host){fail("Wrong Wi-Fi Direct role. Host must create group first; please restart.");return;}
                if(info.groupOwnerAddress==null)return;
                manager.requestGroupInfo(channel,group->{
                    if(closed||established||group==null||group.getInterface()==null||group.getInterface().isEmpty())return;
                    if(!host&&(group.getOwner()==null||!selectedAddress.equalsIgnoreCase(group.getOwner().deviceAddress))){
                        fail("Joined an unexpected Wi-Fi Direct owner. Select the intended host again.");return;
                    }
                    established=true;forming=false;involved=true;cb.connected(host,info.groupOwnerAddress,group.getInterface());
                });
            });
        }catch(RuntimeException e){fail("Wi-Fi Direct polling failed");}
        ui.postDelayed(this::poll,1200);
    }
    private void fail(String text){if(!closed)cb.failed(text);}
    void close(){
        if(closed)return;closed=true;
        if(manager!=null&&channel!=null){
            try{manager.stopPeerDiscovery(channel,null);}catch(RuntimeException ignored){}
            if(involved){
                try{manager.cancelConnect(channel,null);}catch(RuntimeException ignored){}
                try{manager.removeGroup(channel,null);}catch(RuntimeException ignored){}
            }
            // Do not close channel immediately: asynchronous removeGroup must be dispatched.
            WifiP2pManager.Channel c=channel;
            if(Build.VERSION.SDK_INT>=27)ui.postDelayed(()->{try{c.close();}catch(RuntimeException ignored){}},700);
        }
    }
}
