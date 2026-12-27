package org.offlineconnect;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.NetworkInfo;
import android.net.wifi.WifiManager;
import android.location.LocationManager;
import android.media.AudioManager;
import android.net.wifi.p2p.*;
import android.net.wifi.p2p.nsd.*;
import android.text.InputType;
import android.text.InputFilter;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    private static final UUID SERVICE_UUID=UUID.fromString("76a2f3a0-cbc6-4c5a-b906-533608d69fa4");
    private static final int PORT=38642, REQ_PERMISSION=41, REQ_ENABLE=42, REQ_VISIBLE=43;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService control=Executors.newSingleThreadExecutor(), io=Executors.newCachedThreadPool();
    private final Object lock=new Object();
    private volatile long generation=0;
    private volatile SecureChannel channel;
    private volatile Closeable pending, listener;
    private volatile boolean connecting;
    private String mode="", nickname;
    private volatile String pairingCode;
    private boolean hosting,wifiInvitePending,wifiFallback,btScanned,wifiConfigured;
    private long wifiInviteTime;
    private String lastBtAddress;
    private volatile BluetoothDevice connectingBt;
    private boolean foreground;
    private long callId;
    private int callState; // 0 idle, 1 outgoing, 2 incoming, 3 active
    private volatile VoiceAudio voice;
    private volatile long activeVoiceId;
    private Button callButton;
    private AlertDialog incomingCall;
    private Runnable microphoneAction;
    private BluetoothDevice sdpTarget;
    private final ArrayDeque<BluetoothDevice> sdpQueue=new ArrayDeque<>();
    private boolean dark, registered, wifiStarting;
    private Runnable permissionAction;
    private BluetoothAdapter bt;
    private WifiP2pManager p2p;
    private WifiP2pManager.Channel p2pChannel;
    private final LinkedHashMap<String,BluetoothDevice> btPeers=new LinkedHashMap<>();
    private final LinkedHashMap<String,WifiP2pDevice> wifiPeers=new LinkedHashMap<>();
    private TextView status, info, verifyCode, title, modeText;
    private EditText composer;
    private LinearLayout root, deviceList, chatList, verifyPanel, body, peerPanel, composerBar;
    private ScrollView chatScroll;
    private Button send, confirm;
    private int bg,panel,fg,muted,accent,accentLight,outline;
    private final ArrayList<String[]> chat=new ArrayList<>();

    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        lastBtAddress=getPreferences(MODE_PRIVATE).getString("lastBtPeer","");
        nickname=getPreferences(MODE_PRIVATE).getString("nickname","My device");
        dark=getPreferences(MODE_PRIVATE).getBoolean("dark",(getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES);
        BluetoothManager bm=(BluetoothManager)getSystemService(BLUETOOTH_SERVICE);
        bt=bm==null?null:bm.getAdapter();
        p2p=(WifiP2pManager)getSystemService(WIFI_P2P_SERVICE);
        if(p2p!=null)p2pChannel=p2p.initialize(this,getMainLooper(),()->setStatus("Wi-Fi Direct service disconnected. Reopen the app."));
        registerTransportReceiver();
        buildUi();
    }
    private int dp(float n){return (int)(getResources().getDisplayMetrics().density*n+.5f);}
    private GradientDrawable round(int color,int radius,int stroke){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));if(stroke!=0)d.setStroke(dp(1),stroke);return d;
    }
    private TextView text(String s,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;
    }
    private LinearLayout vertical(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout horizontal(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private void padding(View v,int x,int y){v.setPadding(dp(x),dp(y),dp(x),dp(y));}
    private Button button(String label,boolean primary,Runnable action){
        Button b=new Button(this);b.setText(label);b.setTextSize(13);b.setAllCaps(false);b.setMinHeight(dp(44));b.setMinimumHeight(dp(44));
        b.setTextColor(primary?Color.WHITE:fg);b.setBackground(round(primary?accent:panel,12,primary?0:outline));padding(b,12,7);
        b.setOnClickListener(v->action.run());return b;
    }
    private void gap(LinearLayout l,int d){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(1,dp(d)));}
    private void rowButton(LinearLayout l,Button b){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(45),1);p.setMargins(dp(3),0,dp(3),0);l.addView(b,p);}
    private void buildUi(){
        String previous=status==null?"Offline • choose a connection":status.getText().toString();
        String draft=composer==null?"":composer.getText().toString();
        bg=Color.parseColor(dark?"#10191F":"#F4F8FA");panel=Color.parseColor(dark?"#192A31":"#FFFFFF");
        fg=Color.parseColor(dark?"#F0F6F6":"#16313A");muted=Color.parseColor(dark?"#ABC2CA":"#537078");
        accent=Color.parseColor("#087E75");accentLight=Color.parseColor(dark?"#174943":"#DDF4EE");outline=Color.parseColor(dark?"#385057":"#D8E4E7");
        getWindow().setStatusBarColor(bg);getWindow().setNavigationBarColor(bg);
        getWindow().getDecorView().setSystemUiVisibility(dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        root=vertical();root.setBackgroundColor(bg);padding(root,16,12);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            v.setPadding(dp(16)+insets.getSystemWindowInsetLeft(),dp(12)+insets.getSystemWindowInsetTop(),dp(16)+insets.getSystemWindowInsetRight(),dp(12)+insets.getSystemWindowInsetBottom());return insets;
        });
        LinearLayout head=horizontal();
        LinearLayout labels=vertical();title=text("Offline Connect",25,fg,true);labels.addView(title);
        labels.addView(text("LOCAL • NO ACCOUNT • v0.3",11,muted,true));
        head.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        Button theme=button(dark?"Light":"Dark",false,()->{dark=!dark;getPreferences(MODE_PRIVATE).edit().putBoolean("dark",dark).apply();buildUi();});head.addView(theme);
        root.addView(head);gap(root,12);
        LinearLayout profile=horizontal();profile.setBackground(round(panel,14,outline));padding(profile,12,6);
        TextView p=text("My profile\n"+nickname,15,fg,true);profile.addView(p,new LinearLayout.LayoutParams(0,-2,1));
        profile.addView(button("Edit",false,this::editProfile));root.addView(profile);gap(root,10);
        status=text(previous,14,fg,true);status.setBackground(round(accentLight,12,0));padding(status,12,10);root.addView(status);
        gap(root,8);
        LinearLayout actions=horizontal();
        rowButton(actions,button("Wi-Fi Direct",true,()->withPermission("wifi",()->choosePairing("wifi"))));
        rowButton(actions,button("Bluetooth",false,()->withPermission("bt",()->choosePairing("bt"))));
        root.addView(actions);gap(root,5);
        LinearLayout sub=horizontal();
        rowButton(sub,button("Restart pairing",false,()->{reset(true);setStatus("Choose Wi-Fi Direct or Bluetooth");}));
        rowButton(sub,button("Disconnect",false,()->{reset(true);setStatus("Disconnected • choose a connection");}));
        root.addView(sub);
        body=vertical();root.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        ScrollView details=new ScrollView(this);details.setFillViewport(true);
        LinearLayout content=vertical();padding(content,0,5);details.addView(content);
        peerPanel=vertical();content.addView(peerPanel);
        modeText=text("Nearby devices",16,fg,true);peerPanel.addView(modeText);
        info=text("Open this app on both phones. Choose the same connection method and accept Android's connection prompts.",13,muted,false);peerPanel.addView(info);
        deviceList=vertical();peerPanel.addView(deviceList);
        verifyPanel=vertical();verifyPanel.setBackground(round(panel,14,outline));padding(verifyPanel,12,10);
        verifyPanel.addView(text("Verify your connection",17,fg,true));
        verifyPanel.addView(text("Compare every character of this code in person on both phones. If they differ, disconnect.",13,muted,false));
        verifyCode=text("",23,fg,true);verifyCode.setGravity(Gravity.CENTER);padding(verifyCode,2,12);verifyPanel.addView(verifyCode);
        confirm=button("Codes match — verify",true,this::confirmPeer);verifyPanel.addView(confirm);verifyPanel.addView(button("Reject connection",false,()->{reset(true);setStatus("Connection rejected");}));content.addView(verifyPanel);gap(content,7);
        content.addView(text("Conversation",16,fg,true));
        chatList=vertical();content.addView(chatList);
        if(chat.isEmpty())chatList.addView(text("Messages appear after the eight-digit code is authenticated. Session messages are not saved in this prototype.",13,muted,false));
        else for(String[] v:chat)addBubble(v[0],v[1],false);
        body.addView(details,new LinearLayout.LayoutParams(-1,-1));chatScroll=details;
        composerBar=horizontal();composer=new EditText(this);composer.setTextColor(fg);composer.setHintTextColor(muted);composer.setHint("Write a message");composer.setTextSize(15);composer.setSingleLine(false);composer.setMaxLines(3);composer.setBackground(round(panel,12,outline));padding(composer,12,10);composer.setText(draft);
        composerBar.addView(composer,new LinearLayout.LayoutParams(0,-2,1));
        send=button("Send",true,this::sendText);LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(dp(74),dp(48));sp.setMargins(dp(8),0,0,0);composerBar.addView(send,sp);
        root.addView(composerBar);
        callButton=button("Voice call",true,this::callClicked);root.addView(callButton);setContentView(root);
        renderPeers();refreshConnection();
    }
    private void editProfile(){
        if(channel!=null||connecting){toast("Disconnect before editing your profile.");return;}
        EditText input=new EditText(this);input.setSingleLine(true);input.setText(nickname);input.setSelection(input.length());
        new AlertDialog.Builder(this,dark?android.R.style.Theme_Material_Dialog_Alert:android.R.style.Theme_Material_Light_Dialog_Alert)
          .setTitle("Your local nickname").setView(input).setNegativeButton("Cancel",null).setPositiveButton("Save",(d,w)->{
            String n=input.getText().toString().trim();if(n.isEmpty()||n.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>128){toast("Use a shorter non-empty name.");return;}
            nickname=n;getPreferences(MODE_PRIVATE).edit().putString("nickname",nickname).apply();buildUi();
          }).show();
    }
    private void setStatus(String s){ui.post(()->{if(!isFinishing()&&status!=null)status.setText(s);});}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private void refreshConnection(){
        SecureChannel c=channel;boolean ready=c!=null&&c.verified();
        verifyPanel.setVisibility(View.GONE);
        if(c!=null){verifyCode.setText(c.verificationCode);confirm.setEnabled(!ready&&!confirmationSent);}
        composer.setEnabled(ready);send.setEnabled(ready);send.setAlpha(ready?1f:.5f);composer.setAlpha(ready?1f:.55f);
        if(callButton!=null){callButton.setEnabled(ready);callButton.setAlpha(ready?1f:.5f);
            callButton.setText(callState==1?"Cancel outgoing call":callState==2?"Decline incoming call":callState==3?"End voice call":"Voice call");}
    }
    private boolean confirmationSent;
    private void renderPeers(){
        if(deviceList==null)return;
        deviceList.removeAllViews();
        modeText.setText(mode.isEmpty()?"Connect nearby":mode.equals("wifi")?"Wi-Fi Direct":"Bluetooth");
        if(mode.isEmpty()){
            info.setText("Choose a connection method. On one phone create a code; on the other enter that code. No internet or QR required.");
        }else if(pairingCode!=null&&hosting){
            info.setText("Enter this code on the other phone using the same connection method. It expires in 3 minutes.");
            TextView code=text(pairingCode,32,fg,true);code.setGravity(Gravity.CENTER);padding(code,8,12);deviceList.addView(code);
        }else if(pairingCode!=null){
            info.setText("Finding nearby host and authenticating your code. Accept Android's connection prompt if asked.");
            if(mode.equals("wifi")&&wifiFallback&&!wifiInvitePending&&!connecting&&channel==null){
                info.setText("Automatic host discovery is taking longer. If the other phone is shown below, tap its device name. Your 8-digit code is still required.");
                for(WifiP2pDevice d:wifiPeers.values())if(d.status!=WifiP2pDevice.UNAVAILABLE&&d.status!=WifiP2pDevice.FAILED)peerButton("Connect to "+(d.deviceName==null?"nearby phone":d.deviceName),()->connectWifi(d));
            }
        }else info.setText(channel!=null?"Connected locally.":"Choose the connection method again to start a fresh code.");
    }
    private void choosePairing(String transport){
        if(channel!=null||connecting){toast("Disconnect the current session first.");return;}
        new AlertDialog.Builder(this).setTitle(transport.equals("wifi")?"Wi-Fi Direct":"Bluetooth")
            .setItems(new String[]{"Create 8-digit code","Enter 8-digit code"},(dialog,which)->{
                if(which==0)beginPairing(transport,true,JoinCode.create());
                else {
                    EditText input=new EditText(this);input.setSingleLine(true);input.setInputType(InputType.TYPE_CLASS_NUMBER);
                    input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8)});input.setHint("12345678");
                    AlertDialog d=new AlertDialog.Builder(this).setTitle("Enter 8-digit code").setView(input)
                        .setNegativeButton("Cancel",null).setPositiveButton("Connect",null).create();
                    d.setOnShowListener(v->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
                        String code=input.getText().toString();if(!JoinCode.valid(code)){input.setError("Enter all 8 digits");return;}
                        d.dismiss();beginPairing(transport,false,code);
                    }));d.show();
                }
            }).show();
    }
    private void beginPairing(String transport,boolean host,String code){
        reset(true);mode=transport;hosting=host;pairingCode=code;renderPeers();
        long g=generation;
        ui.postDelayed(()->{if(g==generation&&pairingCode!=null&&(channel==null||!channel.verified())){
            reset(true);setStatus("Code expired • create or enter a new code");
        }},180000);
        if(transport.equals("wifi"))startWifi();else startBluetooth();
    }
    private void peerButton(String name,Runnable action){Button b=button(name,false,action);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(5);deviceList.addView(b,p);}
    private void withPermission(String transport,Runnable action){
        ArrayList<String> permissions=new ArrayList<>();
        if(transport.equals("bt")&&Build.VERSION.SDK_INT>=31){permissions.add(Manifest.permission.BLUETOOTH_SCAN);permissions.add(Manifest.permission.BLUETOOTH_CONNECT);permissions.add(Manifest.permission.BLUETOOTH_ADVERTISE);}
        else if(transport.equals("wifi")&&Build.VERSION.SDK_INT>=33)permissions.add(Manifest.permission.NEARBY_WIFI_DEVICES);
        else permissions.add(Manifest.permission.ACCESS_FINE_LOCATION);
        permissions.removeIf(s->checkSelfPermission(s)==PackageManager.PERMISSION_GRANTED);
        if(!permissions.isEmpty()){permissionAction=action;requestPermissions(permissions.toArray(new String[0]),REQ_PERMISSION);}else action.run();
    }
    @Override public void onRequestPermissionsResult(int req,String[] p,int[] results){
        super.onRequestPermissionsResult(req,p,results);
        if(req==44){Runnable a=microphoneAction;microphoneAction=null;if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED&&a!=null&&foreground)a.run();else{toast("Microphone permission is required for voice calls.");if(callState==2)endCall(true,"Microphone permission denied");}return;}
        if(req!=REQ_PERMISSION)return;
        Runnable action=permissionAction;permissionAction=null;
        for(int r:results)if(r!=PackageManager.PERMISSION_GRANTED){setStatus("Nearby permission denied. Enable it in Android Settings to connect.");return;}
        if(results.length>0&&action!=null)action.run();
    }
    private void registerTransportReceiver(){
        IntentFilter f=new IntentFilter();
        f.addAction(BluetoothDevice.ACTION_FOUND);f.addAction(BluetoothDevice.ACTION_UUID);f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        f.addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION);f.addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION);
        f.addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(receiver,f,Context.RECEIVER_EXPORTED);else registerReceiver(receiver,f);registered=true;
    }
    private final BroadcastReceiver receiver=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){
            String a=i.getAction();
            if(BluetoothDevice.ACTION_FOUND.equals(a)&&mode.equals("bt")&&!hosting&&pairingCode!=null){
                try{BluetoothDevice d=i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);if(d!=null)btPeers.put(d.getAddress(),d);}catch(RuntimeException ignored){}
            }else if(BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(a)&&mode.equals("bt")&&!hosting&&!connecting&&channel==null&&pairingCode!=null){
                sdpQueue.clear();sdpQueue.addAll(btPeers.values());probeBluetooth(generation);
            }else if(BluetoothDevice.ACTION_UUID.equals(a)&&mode.equals("bt")&&!hosting&&pairingCode!=null&&!connecting){
                BluetoothDevice d=i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if(d==null||sdpTarget==null||!d.equals(sdpTarget))return;
                Parcelable[] uuids=i.getParcelableArrayExtra(BluetoothDevice.EXTRA_UUID);
                sdpTarget=null;
                if(uuids!=null)for(Parcelable u:uuids)if(u instanceof ParcelUuid&&((ParcelUuid)u).getUuid().equals(JoinCode.service(pairingCode))){connectBluetooth(d);return;}
                probeBluetooth(generation);
            }
            else if(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION.equals(a)&&mode.equals("wifi"))requestWifiPeers();
            else if(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION.equals(a)&&mode.equals("wifi")){
                NetworkInfo ni=i.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO);
                if(ni==null||ni.isConnected())requestWifiInfo();
                else if(channel!=null){long g=generation;ui.postDelayed(()->{if(g==generation&&channel!=null&&p2p!=null)p2p.requestConnectionInfo(p2pChannel,ci->{if(g==generation&&!ci.groupFormed){reset(false);setStatus("Wi-Fi disconnected • create a new code");}});},1000);}
                // A disconnected broadcast can arrive during group negotiation; do not reset the new attempt.
            }else if(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION.equals(a)&&mode.equals("wifi")&&i.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE,0)!=WifiP2pManager.WIFI_P2P_STATE_ENABLED)setStatus("Enable Wi-Fi in Android settings");
        }
    };
    private void startBluetooth(){
        if(bt==null||pairingCode==null){setStatus("Bluetooth isn't supported on this phone");return;}
        try{
            if(!bt.isEnabled()){startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),REQ_ENABLE);return;}
            if(hosting){
                long g=generation;io.execute(()->listenBluetooth(g));makeVisible();
                setStatus("Bluetooth host • waiting for code entry");
            }else{
                for(BluetoothDevice d:bt.getBondedDevices())btPeers.put(d.getAddress(),d);
                btScanned=false;
                BluetoothDevice previous=btPeers.get(lastBtAddress);
                if(previous!=null){setStatus("Reconnecting to your previous Bluetooth peer…");connectBluetooth(previous,true);return;}
                beginBluetoothScan();
            }
        }catch(SecurityException e){setStatus("Bluetooth permission needed");}
    }
    private void beginBluetoothScan(){
        if(btScanned||connecting||pairingCode==null)return;
        btScanned=true;setStatus("Searching nearby Bluetooth devices…");
        try{if(!bt.startDiscovery()){sdpQueue.addAll(btPeers.values());probeBluetooth(generation);}}catch(SecurityException e){setStatus("Bluetooth permission needed");}
    }
    private void makeVisible(){
        if(bt==null)return;
        try{Intent i=new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);i.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION,180);startActivityForResult(i,REQ_VISIBLE);}
        catch(SecurityException e){setStatus("Bluetooth permission needed");}
    }
    private void probeBluetooth(long g){
        if(g!=generation||pairingCode==null||hosting||connecting||!mode.equals("bt")||sdpTarget!=null)return;
        while(!sdpQueue.isEmpty()){
            BluetoothDevice d=sdpQueue.removeFirst();
            try{if(d.fetchUuidsWithSdp()){
                sdpTarget=d;ui.postDelayed(()->{if(g==generation&&d.equals(sdpTarget)){sdpTarget=null;probeBluetooth(g);}},7000);return;
            }}catch(SecurityException e){setStatus("Bluetooth permission needed");return;}
        }
        setStatus("No matching Bluetooth host yet • retry or use Wi-Fi Direct");
    }
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(req==REQ_ENABLE&&result==RESULT_OK&&mode.equals("bt")&&pairingCode!=null)startBluetooth();
        if(req==REQ_ENABLE&&result!=RESULT_OK){reset(true);setStatus("Bluetooth must be enabled to connect");}
        if(req==REQ_VISIBLE&&result>0)setStatus("Bluetooth host visible • enter the code on the other phone");
        else if(req==REQ_VISIBLE){reset(true);setStatus("Allow Bluetooth visibility before sharing a code");}
    }
    private void listenBluetooth(long g){
        BluetoothServerSocket s=null;
        try{
            String code=pairingCode;if(g!=generation||!JoinCode.valid(code))return;
            s=bt.listenUsingRfcommWithServiceRecord("Offline Connect",JoinCode.service(code));
            if(!installListener(g,s))return;
            BluetoothSocket socket=s.accept();connectingBt=socket.getRemoteDevice();if(!claim(g,socket)){socket.close();return;}
            closeQuiet(s);
            ui.post(()->{try{bt.cancelDiscovery();}catch(Exception ignored){}});
            runChannel(g,socket,socket.getInputStream(),socket.getOutputStream(),false,"Bluetooth");
        }catch(Exception e){onFailure(g,"Bluetooth listener",e);}
        finally{closeQuiet(s);}
    }
    private void connectBluetooth(BluetoothDevice d){connectBluetooth(d,false);}
    private void connectBluetooth(BluetoothDevice d,boolean fast){
        if(!mode.equals("bt")||channel!=null||connecting){toast("Disconnect the current session first");return;}
        long g;connectingBt=d;
        synchronized(lock){g=generation;connecting=true;closeQuiet(listener);listener=null;}
        try{bt.cancelDiscovery();}catch(SecurityException ignored){}
        setStatus("Connecting by Bluetooth… Accept pairing if asked");
        io.execute(()->{
            BluetoothSocket s=null;boolean linked=false;try{
                String code=pairingCode;if(g!=generation||!JoinCode.valid(code))return;
                s=d.createRfcommSocketToServiceRecord(JoinCode.service(code));
                if(!installPending(g,s))return;
                BluetoothSocket attempt=s;
                Runnable timeout=()->{if(g==generation&&pending==attempt&&channel==null)closeQuiet(attempt);};
                if(fast)ui.postDelayed(timeout,5000);
                try{s.connect();linked=true;}finally{ui.removeCallbacks(timeout);}
                runChannel(g,s,s.getInputStream(),s.getOutputStream(),true,"Bluetooth");

            }catch(Exception e){closeQuiet(s);if(fast&&!linked){ui.post(()->{if(g==generation){connecting=false;pending=null;beginBluetoothScan();}});}else onFailure(g,"Bluetooth",e);}
        });
    }
    private void rememberBt(BluetoothDevice peer){
        if(peer!=null){lastBtAddress=peer.getAddress();getPreferences(MODE_PRIVATE).edit().putString("lastBtPeer",lastBtAddress).apply();}
    }
    private void startWifi(){
        if(p2p==null||p2pChannel==null||!getPackageManager().hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)){setStatus("Wi-Fi Direct is unavailable on this phone");return;}
        if(!JoinCode.valid(pairingCode))return;
        long g=generation;
        WifiManager wm=(WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);
        if(wm!=null&&!wm.isWifiEnabled()){setStatus("Turn Wi-Fi on in Android Settings, then restart pairing");return;}
        LocationManager lm=(LocationManager)getSystemService(LOCATION_SERVICE);
        if(Build.VERSION.SDK_INT>=28&&lm!=null&&!lm.isLocationEnabled()){setStatus("Turn Location on temporarily for Wi-Fi Direct discovery, then restart pairing");return;}
        wifiFallback=false;
        // Clear stale discovery state before registering or searching for the new code.
        try{p2p.stopPeerDiscovery(p2pChannel,null);p2p.clearServiceRequests(p2pChannel,new WifiP2pManager.ActionListener(){
            public void onSuccess(){clearWifiServices(g);}
            public void onFailure(int reason){if(g==generation)ui.postDelayed(()->clearWifiServices(g),750);}
        });}catch(RuntimeException e){setStatus("Wi-Fi setup failed • check Nearby devices permission");}
    }
    private void clearWifiServices(long g){
        if(g!=generation||!mode.equals("wifi"))return;
        p2p.clearLocalServices(p2pChannel,new WifiP2pManager.ActionListener(){
            public void onSuccess(){prepareWifiGroup(g);}
            public void onFailure(int reason){if(g==generation)ui.postDelayed(()->prepareWifiGroup(g),750);}
        });
    }
    private void prepareWifiGroup(long g){
        if(g!=generation||!mode.equals("wifi"))return;
        p2p.requestConnectionInfo(p2pChannel,ci->{
            if(g!=generation)return;
            if(!ci.groupFormed){configureWifi(g);return;}
            p2p.removeGroup(p2pChannel,new WifiP2pManager.ActionListener(){
                public void onSuccess(){if(g==generation)ui.postDelayed(()->configureWifi(g),500);}
                public void onFailure(int reason){if(g==generation)setStatus("An existing Wi-Fi Direct group is blocking pairing. Disconnect it in Settings, then restart.");}
            });
        });
    }
    private void configureWifi(long g){
        if(g!=generation||!JoinCode.valid(pairingCode)||!mode.equals("wifi"))return;
        wifiConfigured=true;
        try{
            if(hosting){
                Map<String,String> txt=new HashMap<>();txt.put("v","3");
                WifiP2pDnsSdServiceInfo service=WifiP2pDnsSdServiceInfo.newInstance("oc-"+JoinCode.hint(pairingCode),"_offlineconnect._tcp",txt);
                p2p.addLocalService(p2pChannel,service,new WifiP2pManager.ActionListener(){
                    public void onSuccess(){if(g!=generation)return;setStatus("Wi-Fi Direct host • waiting for code entry");pollWifiHost(g);p2p.discoverPeers(p2pChannel,new WifiP2pManager.ActionListener(){public void onSuccess(){}public void onFailure(int reason){if(g==generation)setStatus("Host discovery failed ("+wifiReason(reason)+") • check Wi-Fi and Location");}});}
                    public void onFailure(int reason){if(g==generation)setStatus("Could not advertise host ("+wifiReason(reason)+"). Restart pairing.");}
                });
            }else{
                setStatus("Searching for your Wi-Fi Direct host…");
                p2p.setDnsSdResponseListeners(p2pChannel,(name,reg,device)->{
                    if(g==generation&&pairingCode!=null&&("oc-"+JoinCode.hint(pairingCode)).equalsIgnoreCase(name)&&reg.toLowerCase(Locale.ROOT).startsWith("_offlineconnect._tcp"))connectWifi(device);
                },(domain,records,device)->{
                    if(g==generation&&pairingCode!=null&&domain.toLowerCase(Locale.ROOT).startsWith("oc-"+JoinCode.hint(pairingCode)+"._offlineconnect._tcp."))connectWifi(device);
                });
                // Broad DNS-SD query avoids firmware-specific service-type filtering.
                WifiP2pDnsSdServiceRequest req=WifiP2pDnsSdServiceRequest.newInstance();
                p2p.addServiceRequest(p2pChannel,req,new WifiP2pManager.ActionListener(){
                    public void onSuccess(){discoverWifiServices(g);}
                    public void onFailure(int c){if(g==generation){setStatus("Wi-Fi service discovery unavailable ("+wifiReason(c)+")");fallbackWifi(g);}}
                });
                ui.postDelayed(()->fallbackWifi(g),15000);
            }
        }catch(SecurityException e){setStatus("Wi-Fi nearby permission needed");}
    }
    private String wifiReason(int c){return c==WifiP2pManager.BUSY?"radio busy":c==WifiP2pManager.P2P_UNSUPPORTED?"unsupported":c==WifiP2pManager.NO_SERVICE_REQUESTS?"no service requests":"error "+c;}
    private void discoverWifiServices(long g){
        if(g!=generation||hosting||wifiInvitePending||connecting||channel!=null||pairingCode==null)return;
        p2p.discoverServices(p2pChannel,new WifiP2pManager.ActionListener(){
            public void onSuccess(){}
            public void onFailure(int c){if(g==generation){setStatus("Discovery: "+wifiReason(c)+" • retrying");ui.postDelayed(()->discoverWifiServices(g),3000);}}
        });
    }
    private void fallbackWifi(long g){
        if(g!=generation||hosting||wifiInvitePending||connecting||channel!=null||pairingCode==null)return;
        wifiFallback=true;requestWifiPeers();renderPeers();
        p2p.discoverPeers(p2pChannel,new WifiP2pManager.ActionListener(){
            public void onSuccess(){if(g==generation)setStatus("Looking for nearby Wi-Fi Direct phones…");}
            public void onFailure(int c){if(g==generation)setStatus("Wi-Fi discovery: "+wifiReason(c)+" • restart pairing if needed");}
        });
        ui.postDelayed(()->{if(g==generation&&!wifiInvitePending&&!connecting&&channel==null){discoverWifiServices(g);ui.postDelayed(()->fallbackWifi(g),15000);}},6000);
    }
    private void requestWifiPeers(){
        try{p2p.requestPeers(p2pChannel,peers->{if(!mode.equals("wifi"))return;wifiPeers.clear();for(WifiP2pDevice d:peers.getDeviceList())wifiPeers.put(d.deviceAddress,d);renderPeers();});}
        catch(SecurityException e){setStatus("Wi-Fi nearby permission needed");}
    }
    private void connectWifi(WifiP2pDevice device){
        if(!mode.equals("wifi")||connecting||channel!=null)return;
        if(wifiInvitePending||hosting||pairingCode==null)return;wifiInvitePending=true;wifiInviteTime=SystemClock.elapsedRealtime();long g=generation;
        WifiP2pConfig config=new WifiP2pConfig();config.deviceAddress=device.deviceAddress;config.groupOwnerIntent=0;
        setStatus("Inviting "+device.deviceName+" • accept on the other phone");
        try{p2p.stopPeerDiscovery(p2pChannel,null);p2p.connect(p2pChannel,config,new WifiP2pManager.ActionListener(){
            public void onSuccess(){pollWifiInfo(g);}
            public void onFailure(int code){if(g==generation){wifiInvitePending=false;setStatus("Wi-Fi invitation failed ("+wifiReason(code)+"). Searching again.");ui.postDelayed(()->fallbackWifi(g),1500);}}
        });}catch(SecurityException e){wifiInvitePending=false;setStatus("Wi-Fi nearby permission needed");}
    }
    private void pollWifiHost(long g){
        if(g!=generation||!hosting||pairingCode==null||connecting||channel!=null)return;
        requestWifiInfo();ui.postDelayed(()->pollWifiHost(g),1500);
    }
    private void pollWifiInfo(long g){
        if(g!=generation||!wifiInvitePending||connecting||channel!=null)return;
        if(SystemClock.elapsedRealtime()-wifiInviteTime>35000){wifiInvitePending=false;p2p.cancelConnect(p2pChannel,null);setStatus("Wi-Fi invitation timed out • accept the prompt on the host");fallbackWifi(g);return;}
        requestWifiInfo();ui.postDelayed(()->pollWifiInfo(g),1000);
    }
    private void requestWifiInfo(){
        if(p2p==null||p2pChannel==null||!mode.equals("wifi")||!wifiConfigured)return;
        long requested=generation;
        try{p2p.requestConnectionInfo(p2pChannel,info->{
            if(requested!=generation||!mode.equals("wifi")||pairingCode==null||!info.groupFormed||wifiStarting||connecting||channel!=null)return;
            wifiStarting=true;connecting=true;long g=generation;
            if(info.isGroupOwner){setStatus("Wi-Fi group formed • waiting for peer…");io.execute(()->listenWifi(g));}
            else if(info.groupOwnerAddress!=null){setStatus("Wi-Fi group formed • connecting…");io.execute(()->connectWifiSocket(g,info.groupOwnerAddress));}
            else{connecting=false;wifiStarting=false;setStatus("Wi-Fi group address unavailable; rescan.");}
        });}catch(SecurityException e){setStatus("Wi-Fi nearby permission needed");}
    }
    private void listenWifi(long g){
        ServerSocket server=null;
        try{
            server=new ServerSocket();server.setReuseAddress(true);server.bind(new InetSocketAddress(PORT));server.setSoTimeout(45000);
            if(!installListener(g,server))return;
            Socket s=server.accept();if(!installPending(g,s))return;
            closeQuiet(server);s.setKeepAlive(true);s.setTcpNoDelay(true);
            runChannel(g,s,s.getInputStream(),s.getOutputStream(),false,"Wi-Fi Direct");
        }catch(Exception e){onFailure(g,"Wi-Fi Direct",e);}finally{closeQuiet(server);}
    }
    private void connectWifiSocket(long g,InetAddress address){
        Exception last=null;
        for(int i=0;i<12&&g==generation;i++){
            Socket s=new Socket();
            try{
                if(!installPending(g,s))return;
                s.connect(new InetSocketAddress(address,PORT),2000);s.setKeepAlive(true);s.setTcpNoDelay(true);
                runChannel(g,s,s.getInputStream(),s.getOutputStream(),true,"Wi-Fi Direct");return;
            }catch(Exception e){last=e;closeQuiet(s);try{Thread.sleep(650);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();return;}}
        }
        if(last!=null)onFailure(g,"Wi-Fi Direct",last);
    }
    private boolean installListener(long g,Closeable c){synchronized(lock){if(g!=generation){closeQuiet(c);return false;}listener=c;return true;}}
    private boolean installPending(long g,Closeable c){synchronized(lock){if(g!=generation){closeQuiet(c);return false;}pending=c;return true;}}
    private boolean claim(long g,Closeable c){synchronized(lock){if(g!=generation||connecting||channel!=null)return false;connecting=true;pending=c;return true;}}
    private void runChannel(long g,Closeable socket,InputStream in,OutputStream out,boolean initiator,String label){
        SecureChannel session=null;
        // A stalled peer cannot hold an unverified connection indefinitely.
        Runnable timeout=()->{if(g==generation&&(channel==null||!channel.verified()))closeQuiet(socket);};
        ui.postDelayed(timeout,90000);
        try{
            String code=pairingCode;if(g!=generation||!JoinCode.valid(code))throw new IOException("Code expired");
            session=SecureChannel.openWithCode(in,out,socket,initiator,nickname,code);
            session.confirm();
            synchronized(lock){if(g!=generation){session.close();return;}channel=session;pending=null;connecting=false;}
            SecureChannel current=session;
            ui.post(()->{if(g!=generation)return;confirmationSent=false;chat.clear();chatList.removeAllViews();
                status.setText(label+" connected • authenticating");refreshConnection();});
            while(g==generation){
                SecureChannel.Event e=session.read();
                if(e.type==SecureChannel.CALL_AUDIO){VoiceAudio audio=voice;if(g==generation&&channel==current&&activeVoiceId==e.callId&&audio!=null)audio.receive(e.audio);continue;}
                ui.post(()->{
                    if(g!=generation||channel!=current)return;
                    if(e.type==SecureChannel.READY){showVerified(current,label);}
                    else if(e.type==SecureChannel.TEXT){addBubble(current.peerName,e.text,true);}
                    else handleCallEvent(e);
                });
            }
        }catch(Exception e){onFailure(g,label,e);}
        finally{ui.removeCallbacks(timeout);if(session!=null)session.close();else closeQuiet(socket);}
    }
    private void confirmPeer(){
        final SecureChannel c=channel;final long g=generation;if(c==null||confirmationSent)return;
        confirmationSent=true;confirm.setEnabled(false);setStatus("Code accepted • waiting for other phone");
        control.execute(()->{try{c.confirm();ui.post(()->{if(g==generation&&channel==c)showVerified(c,mode.equals("wifi")?"Wi-Fi Direct":"Bluetooth");});}catch(Exception e){onFailure(g,"Verification",e);}});
    }
    private void showVerified(SecureChannel c,String label){
        if(c.verified()){if(mode.equals("bt"))rememberBt(connectingBt);pairingCode=null;status.setText("Connected • "+c.peerName+" • "+label);verifyPanel.setVisibility(View.GONE);renderPeers();}
        else status.setText("Authenticating join code…");
        refreshConnection();
    }
    private void sendText(){
        SecureChannel c=channel;if(c==null||!c.verified())return;
        final long g=generation;String msg=composer.getText().toString().trim();if(msg.isEmpty())return;
        if(msg.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>SecureChannel.MAX_TEXT){toast("Message is too long");return;}
        composer.setText("");
        control.execute(()->{try{c.sendText(msg);ui.post(()->{if(g==generation&&channel==c)addBubble("You",msg,true);});}
            catch(Exception e){ui.post(()->{if(composer.getText().length()==0)composer.setText(msg);});onFailure(g,"Message send",e);}});
    }
    private void microphone(Runnable action){
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED){action.run();return;}
        microphoneAction=action;requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},44);
    }
    private void callClicked(){
        if(callState!=0){endCall(true,"Call ended");return;}
        SecureChannel c=channel;if(c==null||!c.verified()||!foreground)return;
        microphone(()->{
            if(channel!=c||!c.verified()||callState!=0)return;
            long id;do{id=new java.security.SecureRandom().nextLong();}while(id==0);
            callId=id;callState=1;refreshConnection();setStatus("Calling "+c.peerName+"…");signalCall(SecureChannel.CALL_OFFER,id);
            long expected=id;ui.postDelayed(()->{if(callId==expected&&callState==1)endCall(true,"No answer");},30000);
        });
    }
    private void signalCall(int type,long id){
        SecureChannel c=channel;long g=generation;if(c==null||id==0)return;
        control.execute(()->{try{if(g==generation&&channel==c)c.sendCall(type,id,null);}catch(Exception e){onFailure(g,"Voice call",e);}});
    }
    private void handleCallEvent(SecureChannel.Event e){
        if(e.type==SecureChannel.CALL_OFFER){
            if(!foreground||callState!=0){signalCall(SecureChannel.CALL_END,e.callId);return;}
            callId=e.callId;callState=2;refreshConnection();
            incomingCall=new AlertDialog.Builder(this).setTitle("Incoming voice call").setMessage(channel.peerName+" is calling.")
                .setNegativeButton("Decline",(d,w)->endCall(true,"Call declined"))
                .setPositiveButton("Accept",(d,w)->microphone(()->{if(callState==2&&callId==e.callId&&foreground){if(startVoice())signalCall(SecureChannel.CALL_ACCEPT,e.callId);}}))
                .setOnCancelListener(d->endCall(true,"Call declined")).create();
            incomingCall.show();
            ui.postDelayed(()->{if(callId==e.callId&&callState==2)endCall(true,"Missed call");},30000);
        }else if(e.callId==callId&&callId!=0){
            if(e.type==SecureChannel.CALL_ACCEPT&&callState==1)startVoice();
            else if(e.type==SecureChannel.CALL_END)endCall(false,"Remote call ended");
        }
    }
    private boolean startVoice(){
        SecureChannel c=channel;long id=callId,g=generation;
        if(c==null||!foreground||checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){endCall(true,"Call unavailable");return false;}
        try{
            VoiceAudio audio=new VoiceAudio((AudioManager)getSystemService(AUDIO_SERVICE),data->{
                if(g==generation&&activeVoiceId==id&&channel==c)c.sendCall(SecureChannel.CALL_AUDIO,id,data);
            },()->ui.post(()->{if(g==generation&&callId==id)endCall(true,"Audio unavailable");}));
            voice=audio;activeVoiceId=id;audio.start();callState=3;
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);refreshConnection();setStatus("Voice call • "+c.peerName+" • "+(mode.equals("wifi")?"Wi-Fi Direct":"Bluetooth"));return true;
        }catch(RuntimeException error){endCall(true,"Could not start microphone or speaker");return false;}
    }
    private void endCall(boolean notifyPeer,String reason){
        long id=callId;callId=0;callState=0;microphoneAction=null;activeVoiceId=0;
        if(incomingCall!=null){incomingCall.dismiss();incomingCall=null;}
        VoiceAudio audio=voice;voice=null;if(audio!=null)audio.close();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if(notifyPeer&&id!=0)signalCall(SecureChannel.CALL_END,id);
        if(id!=0&&reason!=null){if(channel!=null&&channel.verified())setStatus(reason+" • connected to "+channel.peerName);else setStatus(reason);}
        if(callButton!=null)refreshConnection();
    }
    @Override protected void onStart(){super.onStart();foreground=true;}
    @Override protected void onStop(){foreground=false;if(callState!=0)endCall(true,"Call ended while app was in background");super.onStop();}
    private void addBubble(String who,String msg,boolean store){
        if(store){chat.add(new String[]{who,msg});if(chat.size()==1)chatList.removeAllViews();if(chat.size()>200){chat.remove(0);if(chatList.getChildCount()>0)chatList.removeViewAt(0);}}
        LinearLayout bubble=vertical();bubble.setBackground(round(who.equals("You")?accentLight:panel,12,outline));padding(bubble,12,8);
        bubble.addView(text(who,11,muted,true));TextView content=text(msg,15,fg,false);content.setTextIsSelectable(true);bubble.addView(content);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(who.equals("You")?dp(28):0,dp(5),who.equals("You")?0:dp(28),0);chatList.addView(bubble,p);
        if(store)chatScroll.post(()->chatScroll.fullScroll(View.FOCUS_DOWN));
    }
    private void onFailure(long g,String where,Exception e){
        ui.post(()->{if(g!=generation||isFinishing())return;reset(true);
            setStatus(where+" ended • create a fresh code ("+(e instanceof SecurityException?"permission needed":e instanceof java.security.GeneralSecurityException?"authentication failed":e instanceof java.net.SocketTimeoutException?"connection timed out":e.getClass().getSimpleName())+")");renderPeers();refreshConnection();});
    }
    private void reset(boolean removeGroup){
        endCall(false,null);
        synchronized(lock){generation++;connecting=false;closeQuiet(channel);channel=null;closeQuiet(pending);pending=null;closeQuiet(listener);listener=null;}
        wifiStarting=false;wifiConfigured=false;wifiFallback=false;btScanned=false;connectingBt=null;confirmationSent=false;wifiInvitePending=false;pairingCode=null;hosting=false;sdpTarget=null;sdpQueue.clear();
        if(bt!=null)try{bt.cancelDiscovery();}catch(Exception ignored){}
        if(p2p!=null&&p2pChannel!=null&&mode.equals("wifi"))try{p2p.stopPeerDiscovery(p2pChannel,null);p2p.clearLocalServices(p2pChannel,null);p2p.clearServiceRequests(p2pChannel,null);if(removeGroup){p2p.cancelConnect(p2pChannel,null);p2p.removeGroup(p2pChannel,null);}}catch(Exception ignored){}
        mode="";btPeers.clear();wifiPeers.clear();if(deviceList!=null){renderPeers();refreshConnection();}
    }
    private static void closeQuiet(Closeable c){if(c!=null)try{c.close();}catch(Exception ignored){}}
    @Override protected void onDestroy(){reset(true);if(registered)try{unregisterReceiver(receiver);}catch(Exception ignored){};io.shutdownNow();control.shutdownNow();super.onDestroy();}
}
