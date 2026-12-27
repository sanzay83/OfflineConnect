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
import android.net.wifi.p2p.*;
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
        labels.addView(text("LOCAL • NO ACCOUNT • v0.1",11,muted,true));
        head.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        Button theme=button(dark?"Light":"Dark",false,()->{dark=!dark;getPreferences(MODE_PRIVATE).edit().putBoolean("dark",dark).apply();buildUi();});head.addView(theme);
        root.addView(head);gap(root,12);
        LinearLayout profile=horizontal();profile.setBackground(round(panel,14,outline));padding(profile,12,6);
        TextView p=text("My profile\n"+nickname,15,fg,true);profile.addView(p,new LinearLayout.LayoutParams(0,-2,1));
        profile.addView(button("Edit",false,this::editProfile));root.addView(profile);gap(root,10);
        status=text(previous,14,fg,true);status.setBackground(round(accentLight,12,0));padding(status,12,10);root.addView(status);
        gap(root,8);
        LinearLayout actions=horizontal();
        rowButton(actions,button("Wi-Fi Direct",true,()->withPermission("wifi",this::startWifi)));
        rowButton(actions,button("Bluetooth",false,()->withPermission("bt",this::startBluetooth)));
        root.addView(actions);gap(root,5);
        LinearLayout sub=horizontal();
        rowButton(sub,button("Make BT visible",false,()->withPermission("bt",this::makeVisible)));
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
        if(chat.isEmpty())chatList.addView(text("Messages appear here after both users verify. Session messages are not saved in this prototype.",13,muted,false));
        else for(String[] v:chat)addBubble(v[0],v[1],false);
        body.addView(details,new LinearLayout.LayoutParams(-1,-1));chatScroll=details;
        composerBar=horizontal();composer=new EditText(this);composer.setTextColor(fg);composer.setHintTextColor(muted);composer.setHint("Write a message");composer.setTextSize(15);composer.setSingleLine(false);composer.setMaxLines(3);composer.setBackground(round(panel,12,outline));padding(composer,12,10);composer.setText(draft);
        composerBar.addView(composer,new LinearLayout.LayoutParams(0,-2,1));
        send=button("Send",true,this::sendText);LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(dp(74),dp(48));sp.setMargins(dp(8),0,0,0);composerBar.addView(send,sp);
        root.addView(composerBar);setContentView(root);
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
        verifyPanel.setVisibility(c!=null&&!ready?View.VISIBLE:View.GONE);
        if(c!=null){verifyCode.setText(c.verificationCode);confirm.setEnabled(!ready&&!confirmationSent);}
        composer.setEnabled(ready);send.setEnabled(ready);send.setAlpha(ready?1f:.5f);composer.setAlpha(ready?1f:.55f);
    }
    private boolean confirmationSent;
    private void renderPeers(){
        if(deviceList==null)return;
        deviceList.removeAllViews();
        modeText.setText(mode.isEmpty()?"Nearby devices":mode.equals("wifi")?"Wi-Fi Direct devices":"Bluetooth devices");
        if(mode.equals("wifi")){
            info.setText("Scan on both phones; tap one device on either phone. Wi-Fi and, if required by Android, Location must be on.");
            for(WifiP2pDevice d:wifiPeers.values())peerButton(d.deviceName==null?"Wi-Fi device":d.deviceName,()->connectWifi(d));
        }else if(mode.equals("bt")){
            info.setText("Scan on both phones. Use Make BT visible on the receiving phone. Select a device on the other.");
            for(BluetoothDevice d:btPeers.values()){String label;
                try{label=d.getName();if(label==null||label.isEmpty())label="Bluetooth device";label+=" • "+d.getAddress();}catch(SecurityException e){label="Bluetooth device";}
                peerButton(label,()->connectBluetooth(d));}
        }else info.setText("Open this app on both phones. Pick Wi-Fi Direct or Bluetooth.");
        if(deviceList.getChildCount()==0)deviceList.addView(text(mode.isEmpty()?"No connection selected":"No devices listed yet. Keep both phones nearby.",12,muted,false));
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
        super.onRequestPermissionsResult(req,p,results);if(req!=REQ_PERMISSION)return;
        Runnable action=permissionAction;permissionAction=null;
        for(int r:results)if(r!=PackageManager.PERMISSION_GRANTED){setStatus("Nearby permission denied. Enable it in Android Settings to connect.");return;}
        if(results.length>0&&action!=null)action.run();
    }
    private void registerTransportReceiver(){
        IntentFilter f=new IntentFilter();
        f.addAction(BluetoothDevice.ACTION_FOUND);f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        f.addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION);f.addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION);
        f.addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(receiver,f,Context.RECEIVER_EXPORTED);else registerReceiver(receiver,f);registered=true;
    }
    private final BroadcastReceiver receiver=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){
            String a=i.getAction();
            if(BluetoothDevice.ACTION_FOUND.equals(a)&&mode.equals("bt")){
                try{BluetoothDevice d=i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);if(d!=null){btPeers.put(d.getAddress(),d);renderPeers();}}catch(RuntimeException ignored){}
            }else if(BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(a)&&mode.equals("bt")&&!connecting&&channel==null)setStatus("Bluetooth ready • choose a listed device or wait for incoming connection");
            else if(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION.equals(a)&&mode.equals("wifi"))requestWifiPeers();
            else if(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION.equals(a)&&mode.equals("wifi")){
                NetworkInfo ni=i.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO);
                if(ni!=null&&ni.isConnected())requestWifiInfo();
                else if(wifiStarting||channel!=null){reset(false);mode="wifi";setStatus("Wi-Fi disconnected • rescan to connect");renderPeers();}
            }else if(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION.equals(a)&&mode.equals("wifi")&&i.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE,0)!=WifiP2pManager.WIFI_P2P_STATE_ENABLED)setStatus("Enable Wi-Fi in Android settings");
        }
    };
    private void startBluetooth(){
        if(bt==null){setStatus("Bluetooth isn't supported on this phone");return;}
        try{if(!bt.isEnabled()){startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),REQ_ENABLE);return;}
            reset(true);mode="bt";renderPeers();long g=generation;
            for(BluetoothDevice d:bt.getBondedDevices())btPeers.put(d.getAddress(),d);
            renderPeers();setStatus("Bluetooth listening and scanning…");
            io.execute(()->listenBluetooth(g));
            if(!bt.startDiscovery())setStatus("Bluetooth listening • discovery unavailable; paired devices still listed");
        }catch(SecurityException e){setStatus("Bluetooth permission needed");}
    }
    private void makeVisible(){
        if(!mode.equals("bt"))startBluetooth();
        if(bt==null)return;
        try{if(!bt.isEnabled())return;
            Intent i=new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);i.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION,120);startActivityForResult(i,REQ_VISIBLE);
        }catch(SecurityException e){setStatus("Bluetooth permission needed");}
    }
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(req==REQ_ENABLE&&result==RESULT_OK)startBluetooth();
        if(req==REQ_VISIBLE&&result>0)setStatus("Visible to nearby Bluetooth devices for "+result+" seconds");
    }
    private void listenBluetooth(long g){
        BluetoothServerSocket s=null;
        try{
            s=bt.listenUsingRfcommWithServiceRecord("Offline Connect",SERVICE_UUID);
            if(!installListener(g,s))return;
            BluetoothSocket socket=s.accept();if(!claim(g,socket)){socket.close();return;}
            closeQuiet(s);
            ui.post(()->{try{bt.cancelDiscovery();}catch(Exception ignored){}});
            runChannel(g,socket,socket.getInputStream(),socket.getOutputStream(),false,"Bluetooth");
        }catch(Exception e){onFailure(g,"Bluetooth listener",e);}
        finally{closeQuiet(s);}
    }
    private void connectBluetooth(BluetoothDevice d){
        if(!mode.equals("bt")||channel!=null||connecting){toast("Disconnect the current session first");return;}
        long g;
        synchronized(lock){g=++generation;connecting=true;closeQuiet(listener);listener=null;}
        try{bt.cancelDiscovery();}catch(SecurityException ignored){}
        setStatus("Connecting by Bluetooth… Accept pairing if asked");
        io.execute(()->{
            BluetoothSocket s=null;try{
                s=d.createRfcommSocketToServiceRecord(SERVICE_UUID);
                if(!installPending(g,s))return;
                s.connect();runChannel(g,s,s.getInputStream(),s.getOutputStream(),true,"Bluetooth");
            }catch(Exception e){closeQuiet(s);onFailure(g,"Bluetooth",e);}
        });
    }
    private void startWifi(){
        if(p2p==null||p2pChannel==null||!getPackageManager().hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)){setStatus("Wi-Fi Direct is unavailable on this phone");return;}
        reset(true);mode="wifi";renderPeers();
        setStatus("Scanning Wi-Fi Direct devices…");
        try{p2p.discoverPeers(p2pChannel,new WifiP2pManager.ActionListener(){
            public void onSuccess(){if(mode.equals("wifi"))requestWifiPeers();}
            public void onFailure(int code){if(mode.equals("wifi"))setStatus("Wi-Fi scan unavailable ("+code+"). Enable Wi-Fi/Location and retry.");}
        });}catch(SecurityException e){setStatus("Wi-Fi nearby permission needed");}
    }
    private void requestWifiPeers(){
        try{p2p.requestPeers(p2pChannel,peers->{if(!mode.equals("wifi"))return;wifiPeers.clear();for(WifiP2pDevice d:peers.getDeviceList())wifiPeers.put(d.deviceAddress,d);renderPeers();if(!connecting&&channel==null)setStatus("Wi-Fi Direct ready • select a peer");});}
        catch(SecurityException e){setStatus("Wi-Fi nearby permission needed");}
    }
    private void connectWifi(WifiP2pDevice device){
        if(!mode.equals("wifi")||connecting||channel!=null){toast("Disconnect the current session first");return;}
        WifiP2pConfig config=new WifiP2pConfig();config.deviceAddress=device.deviceAddress;
        setStatus("Inviting "+device.deviceName+" • accept on the other phone");
        try{p2p.connect(p2pChannel,config,new WifiP2pManager.ActionListener(){
            public void onSuccess(){requestWifiInfo();}
            public void onFailure(int code){setStatus("Wi-Fi invitation failed ("+code+"). Retry or use Bluetooth.");}
        });}catch(SecurityException e){setStatus("Wi-Fi nearby permission needed");}
    }
    private void requestWifiInfo(){
        if(p2p==null||p2pChannel==null||!mode.equals("wifi"))return;
        try{p2p.requestConnectionInfo(p2pChannel,info->{
            if(!mode.equals("wifi")||!info.groupFormed||wifiStarting||connecting||channel!=null)return;
            wifiStarting=true;connecting=true;long g=generation;
            if(info.isGroupOwner){setStatus("Wi-Fi group formed • waiting for peer…");io.execute(()->listenWifi(g));}
            else if(info.groupOwnerAddress!=null){setStatus("Wi-Fi group formed • connecting…");io.execute(()->connectWifiSocket(g,info.groupOwnerAddress));}
            else{connecting=false;wifiStarting=false;setStatus("Wi-Fi group address unavailable; rescan.");}
        });}catch(SecurityException e){setStatus("Wi-Fi nearby permission needed");}
    }
    private void listenWifi(long g){
        ServerSocket server=null;
        try{
            server=new ServerSocket();server.setReuseAddress(true);server.bind(new InetSocketAddress(PORT));server.setSoTimeout(30000);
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
            session=SecureChannel.open(in,out,socket,initiator,nickname);
            synchronized(lock){if(g!=generation){session.close();return;}channel=session;pending=null;connecting=false;}
            SecureChannel current=session;
            ui.post(()->{if(g!=generation)return;confirmationSent=false;chat.clear();chatList.removeAllViews();
                status.setText(label+" connected • verify "+current.peerName);refreshConnection();});
            while(g==generation){
                SecureChannel.Event e=session.read();
                ui.post(()->{
                    if(g!=generation||channel!=current)return;
                    if(e.type==SecureChannel.READY){showVerified(current,label);}
                    else if(e.type==SecureChannel.TEXT){addBubble(current.peerName,e.text,true);}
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
        if(c.verified()){status.setText("Verified • "+c.peerName+" • "+label);verifyPanel.setVisibility(View.GONE);}
        else status.setText("Verification pending • both phones must confirm");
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
    private void addBubble(String who,String msg,boolean store){
        if(store){chat.add(new String[]{who,msg});if(chat.size()==1)chatList.removeAllViews();if(chat.size()>200){chat.remove(0);if(chatList.getChildCount()>0)chatList.removeViewAt(0);}}
        LinearLayout bubble=vertical();bubble.setBackground(round(who.equals("You")?accentLight:panel,12,outline));padding(bubble,12,8);
        bubble.addView(text(who,11,muted,true));TextView content=text(msg,15,fg,false);content.setTextIsSelectable(true);bubble.addView(content);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(who.equals("You")?dp(28):0,dp(5),who.equals("You")?0:dp(28),0);chatList.addView(bubble,p);
        if(store)chatScroll.post(()->chatScroll.fullScroll(View.FOCUS_DOWN));
    }
    private void onFailure(long g,String where,Exception e){
        ui.post(()->{if(g!=generation||isFinishing())return;String oldMode=mode;reset(false);mode=oldMode;
            setStatus(where+" ended • rescan or reconnect"+(e instanceof SecurityException?" (permission needed)":""));renderPeers();refreshConnection();});
    }
    private void reset(boolean removeGroup){
        synchronized(lock){generation++;connecting=false;closeQuiet(channel);channel=null;closeQuiet(pending);pending=null;closeQuiet(listener);listener=null;}
        wifiStarting=false;confirmationSent=false;
        if(bt!=null)try{bt.cancelDiscovery();}catch(Exception ignored){}
        if(removeGroup&&p2p!=null&&p2pChannel!=null&&mode.equals("wifi"))try{p2p.cancelConnect(p2pChannel,null);p2p.removeGroup(p2pChannel,null);}catch(Exception ignored){}
        mode="";btPeers.clear();wifiPeers.clear();if(deviceList!=null){renderPeers();refreshConnection();}
    }
    private static void closeQuiet(Closeable c){if(c!=null)try{c.close();}catch(Exception ignored){}}
    @Override protected void onDestroy(){reset(true);if(registered)try{unregisterReceiver(receiver);}catch(Exception ignored){};io.shutdownNow();control.shutdownNow();super.onDestroy();}
}
