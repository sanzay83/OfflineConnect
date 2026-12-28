package org.offlineconnect;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.*;
import android.net.wifi.p2p.WifiP2pDevice;
import java.net.*;
import android.text.InputFilter;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Optional Bluetooth or Wi-Fi Direct group voice room, independent of direct sessions.
 * Each guest authenticates with host individually. Host decrypts and mix-minus
 * relays audio; guests do not have end-to-end encrypted links to one another. */
public final class GroupActivity extends Activity {
    private static final UUID UUID_GROUP=UUID.fromString("63dbe739-cb22-4eae-8eae-bcf7e4c4f17b");
    private static final int PERMS=71, ENABLE_BT=72, VISIBLE=73, WIFI_PERMS=74;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private BluetoothAdapter adapter;
    private final ConcurrentHashMap<Integer,Peer> guests=new ConcurrentHashMap<>();
    private final LinkedHashMap<String,BluetoothDevice> nearby=new LinkedHashMap<>();
    private final Set<GroupWifiLink> sockets=ConcurrentHashMap.newKeySet();
    private final ExecutorService io=Executors.newCachedThreadPool();
    private volatile GroupVoiceMixer mixer=new GroupVoiceMixer();
    private final AtomicBoolean running=new AtomicBoolean();
    private volatile int epoch;
    private volatile Closeable server;
    private GroupWifi wifi;
    private boolean foreground;
    private CallProximityGuard proximity;
    private volatile VoiceAudio voice;
    private volatile Peer hostPeer;
    private volatile boolean hosting, muted;
    private boolean receiverRegistered, choosing, makingVisible;
    private volatile boolean joining;
    private int participants;
    private long room;
    private long groupStartedAt;
    private String name="My device";
    private Runnable afterPermission;
    private TextView status,members;
    private LinearLayout choices,devices,actions;
    private ImageButton muteButton,leaveButton;
    private Button backButton;
    private AlertDialog dialog;
    private CompletableFuture<String> consent;
    private ThemePalette palette;
    private int ink,accent,pale;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);palette=ThemePalette.read(this);ink=palette.fg;accent=palette.accent;pale=palette.accentLight;proximity=new CallProximityGuard(this,()->{});
        String n=getIntent().getStringExtra("nickname");if(n!=null&&!n.trim().isEmpty()&&n.getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=128)name=n;
        BluetoothManager bm=(BluetoothManager)getSystemService(BLUETOOTH_SERVICE);adapter=bm==null?null:bm.getAdapter();
        LinearLayout root=column();root.setPadding(dp(16),dp(18),dp(16),dp(12));root.setBackground(palette.background());
        root.setFitsSystemWindows(true);
        palette.applyWindow(this);
        root.addView(label("Group voice",24,true));root.addView(label("Wi-Fi Direct or Bluetooth · Up to four participants",13,false));
        TextView disclosure=label("Choose a trusted host. Each guest authenticates with an 8-digit code. Audio is encrypted to and from the host; the host decrypts and mixes it. Not end-to-end encrypted between guests.",13,false);
        disclosure.setPadding(dp(12),dp(12),dp(12),dp(12));disclosure.setBackground(round(pale,14));root.addView(disclosure,margins(-1,-2,12));
        status=label("Choose Host or Join on your phones.",15,true);root.addView(status,margins(-1,-2,12));
        members=label("",14,false);root.addView(members);members.setVisibility(View.GONE);
        choices=column();root.addView(choices,margins(-1,-2,8));
        choices.addView(button("Host Wi-Fi Direct group (beta)",()->ensureWifiPermissions(()->beginWifi(true))));
        choices.addView(button("Join Wi-Fi Direct group (beta)",()->ensureWifiPermissions(()->beginWifi(false))));
        choices.addView(button("Host Bluetooth group",()->ensurePermissions(this::hostRoom)));
        choices.addView(button("Join Bluetooth group",()->ensurePermissions(this::scan)));
        actions=new LinearLayout(this);actions.setGravity(Gravity.CENTER);
        muteButton=icon(android.R.drawable.ic_btn_speak_now,"Mute microphone",this::toggleMute);
        leaveButton=icon(android.R.drawable.ic_menu_close_clear_cancel,"Leave group",()->stopRoom("Left the group"));
        actions.addView(muteButton,new LinearLayout.LayoutParams(dp(60),dp(60)));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(60),dp(60));lp.leftMargin=dp(12);actions.addView(leaveButton,lp);
        root.addView(actions,margins(-1,-2,8));actions.setVisibility(View.GONE);
        ScrollView scroll=new ScrollView(this);devices=column();scroll.addView(devices);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        backButton=button("Back to direct calling",()->{stopRoom("");finish();});root.addView(backButton);
        setContentView(root);
        IntentFilter f=new IntentFilter(BluetoothDevice.ACTION_FOUND);f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(receiver,f,Context.RECEIVER_EXPORTED);else registerReceiver(receiver,f);
        receiverRegistered=true;
    }
    private int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private GradientDrawable round(int c,int r){GradientDrawable d=new GradientDrawable();d.setColor(c);d.setCornerRadius(dp(r));return d;}
    private LinearLayout.LayoutParams margins(int w,int h,int top){LinearLayout.LayoutParams l=new LinearLayout.LayoutParams(w,h);l.topMargin=dp(top);return l;}
    private TextView label(String text,int size,boolean bold){TextView v=new TextView(this);v.setText(text);v.setTextColor(ink);v.setTextSize(size);if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return v;}
    private Button button(String text,Runnable action){Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setTextColor(ink);b.setBackground(round(palette.panel,palette.buttonRadius));b.setMinHeight(dp(48));b.setOnClickListener(v->action.run());return b;}
    private ImageButton icon(int res,String desc,Runnable action){ImageButton b=new ImageButton(this);b.setImageResource(res);b.setColorFilter(palette.onAccent);b.setBackground(round(accent,28));b.setContentDescription(desc);b.setTooltipText(desc);b.setOnClickListener(v->action.run());return b;}
    private void ensurePermissions(Runnable next){
        if(adapter==null){status.setText("Bluetooth is unavailable on this device.");return;}
        afterPermission=next;
        ArrayList<String> p=new ArrayList<>();p.add(Manifest.permission.RECORD_AUDIO);
        if(Build.VERSION.SDK_INT>=31){p.add(Manifest.permission.BLUETOOTH_SCAN);p.add(Manifest.permission.BLUETOOTH_CONNECT);p.add(Manifest.permission.BLUETOOTH_ADVERTISE);}
        else p.add(Manifest.permission.ACCESS_FINE_LOCATION);
        p.removeIf(x->checkSelfPermission(x)==PackageManager.PERMISSION_GRANTED);
        if(p.isEmpty())enableBluetooth();else requestPermissions(p.toArray(new String[0]),PERMS);
    }
    @Override public void onRequestPermissionsResult(int req,String[] p,int[] result){super.onRequestPermissionsResult(req,p,result);if(req==WIFI_PERMS){Runnable a=afterPermission;afterPermission=null;for(int r:result)if(r!=PackageManager.PERMISSION_GRANTED){status.setText("Wi-Fi Direct and microphone permission required.");return;}if(result.length>0&&a!=null)a.run();}else if(req==PERMS){for(int r:result)if(r!=PackageManager.PERMISSION_GRANTED){afterPermission=null;status.setText("Bluetooth and microphone permission required.");return;}if(result.length>0)enableBluetooth();}}
    private void ensureWifiPermissions(Runnable action){
        if(running.get())return;
        ArrayList<String> p=new ArrayList<>();p.add(Manifest.permission.RECORD_AUDIO);
        p.add(Build.VERSION.SDK_INT>=33?Manifest.permission.NEARBY_WIFI_DEVICES:Manifest.permission.ACCESS_FINE_LOCATION);
        p.removeIf(x->checkSelfPermission(x)==PackageManager.PERMISSION_GRANTED);
        if(p.isEmpty())action.run();else{afterPermission=action;requestPermissions(p.toArray(new String[0]),WIFI_PERMS);}
    }
    private void beginWifi(boolean host){
        stopRoom("");hosting=host;running.set(true);int g=++epoch;
        showRoom();
        if(host){do{room=new java.security.SecureRandom().nextLong();}while(room==0);mixer.add(0);}
        wifi=new GroupWifi(this,ui,host,new GroupWifi.Callbacks(){
            public void status(String message){if(valid(g))status.setText(message);}
            public void failed(String message){if(valid(g))stopRoom(message);}
            public void peers(Collection<WifiP2pDevice> peers){
                if(!valid(g)||hosting||joining)return;
                devices.removeAllViews();
                if(peers.isEmpty())devices.addView(label("Searching · first open Host Wi-Fi Direct group on the other phone.",14,false));
                for(WifiP2pDevice device:peers){
                    if(device.status==WifiP2pDevice.UNAVAILABLE||device.status==WifiP2pDevice.FAILED)continue;
                    String n=device.deviceName==null?"Nearby device":device.deviceName;
                    devices.addView(button(n,()->{if(valid(g)&&wifi!=null&&!joining){joining=true;devices.removeAllViews();wifi.join(device);}}));
                }
            }
            public void connected(boolean owner,InetAddress address,String iface){
                if(!valid(g))return;
                status.setText(owner?"Wi-Fi Direct group ready · guests choose Join":"Wi-Fi Direct connected · authenticating");
                if(owner){io.execute(()->listenWifiGroup(g,address,iface));GroupVoiceMixer currentMixer=mixer;io.execute(()->mixLoop(g,currentMixer));}
                else io.execute(()->joinWifiGroup(g,address,iface));
            }
        });
        wifi.start();
    }
    private InetAddress waitWifiAddress(int g,String iface)throws Exception{
        for(int i=0;i<30&&valid(g);i++){InetAddress address=GroupWifiAddress.localAddress(iface);if(address!=null)return address;Thread.sleep(300);}
        throw new IOException("No local IPv4 address on Wi-Fi Direct interface");
    }
    private void listenWifiGroup(int g,InetAddress owner,String iface){
        ServerSocket listener=null;
        try{
            InetAddress local=waitWifiAddress(g,iface);
            if(!valid(g))return;
            if(!owner.equals(local)||!GroupWifiAddress.sameInterface(owner,iface))throw new IOException("Wi-Fi Direct owner address not on expected interface");
            listener=new ServerSocket();listener.setReuseAddress(true);listener.bind(new InetSocketAddress(local,GroupWifi.PORT),3);
            if(!valid(g)){listener.close();return;}server=listener;
            ui.post(()->{if(valid(g))status.setText("Hosting Wi-Fi Direct · choose Join group on guest phones");});
            while(valid(g)){
                Socket tcp=listener.accept();
                if(!valid(g)||guests.size()>=3){tcp.close();continue;}
                tcp.setKeepAlive(true);tcp.setTcpNoDelay(true);
                GroupWifiLink link=new GroupWifiLink(tcp);sockets.add(link);authenticateGuest(link,g);
            }
        }catch(Exception e){if(valid(g))ui.post(()->{if(valid(g))stopRoom("Wi-Fi Direct host: "+safe(e));});}
        finally{close(listener);}
    }
    private void joinWifiGroup(int g,InetAddress owner,String iface){
        Exception last=null;
        for(int i=0;i<15&&valid(g);i++){
            Socket tcp=new Socket();GroupWifiLink link=new GroupWifiLink(tcp);sockets.add(link);
            try{
                InetAddress local=waitWifiAddress(g,iface);
                if(!(owner instanceof Inet4Address)||owner.isLoopbackAddress()||owner.isLinkLocalAddress())throw new IOException("Invalid Wi-Fi Direct owner address");
                if(!valid(g)){close(link);sockets.remove(link);return;}
                tcp.bind(new InetSocketAddress(local,0));tcp.connect(new InetSocketAddress(owner,GroupWifi.PORT),2000);
                tcp.setKeepAlive(true);tcp.setTcpNoDelay(true);
                completeJoin(link,g);return;
            }catch(Exception e){last=e;close(link);sockets.remove(link);try{Thread.sleep(700);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();return;}}
        }
        if(valid(g)){String message=last==null?"Timed out":safe(last);ui.post(()->{if(valid(g))stopRoom("Wi-Fi Direct join: "+message);});}
    }
    private void enableBluetooth(){
        try{if(adapter.isEnabled()){Runnable next=afterPermission;afterPermission=null;if(next!=null)next.run();}else startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),ENABLE_BT);}
        catch(Exception e){afterPermission=null;status.setText("Unable to enable Bluetooth.");}
    }
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(req==ENABLE_BT){if(result==RESULT_OK)enableBluetooth();else{afterPermission=null;status.setText("Bluetooth must be enabled.");}}
        if(req==VISIBLE){makingVisible=false;if(result>0){startHost();}else status.setText("Allow Bluetooth visibility so guests can find your phone.");}
    }
    private void hostRoom(){
        if(running.get()||makingVisible)return;
        choosing=false;cancelScan();devices.removeAllViews();makingVisible=true;
        try{Intent i=new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);i.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION,300);startActivityForResult(i,VISIBLE);}
        catch(Exception e){makingVisible=false;status.setText("Cannot request Bluetooth visibility.");}
    }
    private void startHost(){
        stopRoom("");hosting=true;running.set(true);int g=++epoch;
        do{room=new java.security.SecureRandom().nextLong();}while(room==0);
        mixer.add(0);
        status.setText("Hosting · Guests choose Join group");showRoom();
        io.execute(()->{
            try{
                BluetoothServerSocket listener=adapter.listenUsingRfcommWithServiceRecord("Offline Connect Group Voice",UUID_GROUP);
                if(!valid(g)){listener.close();return;}server=listener;
                while(valid(g)){
                    BluetoothSocket socket=listener.accept();
                    if(!valid(g)||guests.size()>=3){socket.close();continue;}
                    GroupWifiLink link=new GroupWifiLink(socket);sockets.add(link);authenticateGuest(link,g);
                }
            }catch(Exception e){if(valid(g))ui.post(()->{if(valid(g))stopRoom("Host listener ended: "+safe(e));});}
        });
        GroupVoiceMixer currentMixer=mixer;io.execute(()->mixLoop(g,currentMixer));
    }
    private void scan(){
        stopRoom("");choosing=true;devices.removeAllViews();nearby.clear();
        try{
            for(BluetoothDevice d:adapter.getBondedDevices())nearby.put(d.getAddress(),d);
            drawDevices();status.setText("Choose a host who has opened Host group.");
            adapter.startDiscovery();
        }catch(Exception e){status.setText("Bluetooth discovery failed: "+safe(e));}
    }
    private final BroadcastReceiver receiver=new BroadcastReceiver(){public void onReceive(Context c,Intent i){
        if(!choosing)return;
        if(BluetoothDevice.ACTION_FOUND.equals(i.getAction()))try{BluetoothDevice d=i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);if(d!=null){nearby.put(d.getAddress(),d);drawDevices();}}catch(Exception ignored){}
    }};
    private void drawDevices(){
        devices.removeAllViews();
        if(nearby.isEmpty())devices.addView(label("Searching for nearby and paired phones…",14,false));
        for(BluetoothDevice d:nearby.values())try{String n=d.getName();devices.addView(button(n==null?"Bluetooth device":n,()->join(d)));}catch(Exception ignored){}
    }
    private void cancelScan(){try{if(adapter!=null)adapter.cancelDiscovery();}catch(Exception ignored){}}
    private void join(BluetoothDevice d){
        if(joining||running.get())return;
        choosing=false;joining=true;cancelScan();devices.removeAllViews();hosting=false;running.set(true);int g=++epoch;
        status.setText("Sending group join request…");showRoom();
        io.execute(()->{
            GroupWifiLink link=null;
            try{
                link=new GroupWifiLink(d.createRfcommSocketToServiceRecord(UUID_GROUP));sockets.add(link);deadline(link,g,100000);link.connect();
                completeJoin(link,g);
            }catch(Exception e){if(valid(g)){String message=safe(e);ui.post(()->{if(valid(g))stopRoom("Join ended: "+message);});}}
            finally{if(link!=null){close(link);sockets.remove(link);}}
        });
    }
    private void completeJoin(GroupWifiLink socket,int g){
        Peer peer=null;
        try{
            deadline(socket,g,100000);
            SecureChannel channel=secure(socket,true,g);
            SecureChannel.Event offer=channel.read();
            if(offer.type!=SecureChannel.CALL_OFFER||!valid(g))throw new IOException("Host did not offer a group");
            room=offer.callId;channel.sendCall(SecureChannel.CALL_ACCEPT,room,null);
            peer=new Peer(0,socket,channel,room);hostPeer=peer;
            if(!startAudio(g))throw new IOException("Microphone unavailable");
            joining=false;Peer p=peer;ui.post(()->{if(valid(g)){status.setText("Joined "+p.channel.peerName+"'s group");showRoom();}});
            writeAsync(peer,g);readGuest(peer,g);
            if(valid(g))ui.post(()->{if(valid(g))stopRoom("Host ended the group");});
        }catch(Exception e){if(valid(g)){String message=safe(e);ui.post(()->{if(valid(g))stopRoom("Join ended: "+message);});}}
        finally{if(peer!=null)peer.close();close(socket);sockets.remove(socket);Runnable timer=deadlines.remove(socket);if(timer!=null)ui.removeCallbacks(timer);}
    }
    private void authenticateGuest(GroupWifiLink socket,int g){
        Peer peer=null;
        try{
            deadline(socket,g,100000);
            SecureChannel c=secure(socket,false,g);
            if(!valid(g)||guests.size()>=3)throw new IOException("Room full");
            c.sendCall(SecureChannel.CALL_OFFER,room,null);
            SecureChannel.Event answer=c.read();
            if(answer.type!=SecureChannel.CALL_ACCEPT||answer.callId!=room||!valid(g))throw new IOException("Guest declined");
            int id=1;while(guests.containsKey(id)&&id<4)id++;
            if(id>=4||!mixer.add(id))throw new IOException("Room full");
            peer=new Peer(id,socket,c,room);guests.put(id,peer);
            if(!startAudio(g))throw new IOException("Microphone unavailable");
            publishCount();writeAsync(peer,g);final Peer p=peer;
            io.execute(()->{try{readHost(p,g);}catch(Exception ignored){}finally{drop(p,g);}});
        }catch(Exception e){if(peer!=null)drop(peer,g);else{close(socket);sockets.remove(socket);Runnable timer=deadlines.remove(socket);if(timer!=null)ui.removeCallbacks(timer);}if(valid(g))ui.post(()->{if(valid(g))status.setText("Join not completed · "+safe(e));});}
    }
    private SecureChannel secure(GroupWifiLink socket,boolean outgoing,int g)throws Exception{
        String code=PairRequest.negotiate(socket.getInputStream(),socket.getOutputStream(),outgoing,name,(remote,wantsToJoin)->askCode(remote,wantsToJoin,g));
        if(!valid(g))throw new IOException("Room closed");
        SecureChannel c=SecureChannel.openWithCode(socket.getInputStream(),socket.getOutputStream(),socket,outgoing,name,code);
        c.confirm();if(c.read().type!=SecureChannel.READY||!c.verified())throw new IOException("Verification failed");
        if(!valid(g)){c.close();throw new IOException("Room closed");}
        // Clear the pending deadline only after the room-level invitation is complete.
        return c;
    }
    private final ConcurrentHashMap<GroupWifiLink,Runnable> deadlines=new ConcurrentHashMap<>();
    private void deadline(GroupWifiLink s,int g,long millis){
        Runnable r=()->{if(valid(g)&&sockets.contains(s)){boolean active=hostPeer!=null&&hostPeer.socket==s;for(Peer p:guests.values())active|=p.socket==s;if(!active)close(s);}};
        deadlines.put(s,r);ui.postDelayed(r,millis);
    }
    private String askCode(String remote,boolean outgoing,int g)throws Exception{
        CompletableFuture<String> answer=new CompletableFuture<>();
        ui.post(()->{
            if(!valid(g)){answer.complete(null);return;}
            consent=answer;
            if(outgoing){
                EditText code=new EditText(this);code.setInputType(InputType.TYPE_CLASS_NUMBER);code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8)});code.setHint("8 digits");
                dialog=palette.dialog(this).setTitle("Enter group code").setMessage("Host: "+remote+"\nAsk the host for the eight-digit code. The host can hear and mix all guest audio.").setView(code)
                    .setNegativeButton("Cancel",(d,w)->answer.complete(null)).setPositiveButton("Join",null).setOnCancelListener(d->answer.complete(null)).create();
                dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{String value=code.getText().toString();if(!JoinCode.valid(value)){code.setError("Enter all 8 digits");return;}answer.complete(value);dialog.dismiss();}));
                dialog.show();
            }else{
                dialog=palette.dialog(this).setTitle("Group join request").setMessage(remote+" wants to join your voice group. Share a code only with someone you recognize.")
                    .setNegativeButton("Decline",(d,w)->answer.complete(null)).setPositiveButton("Accept",(d,w)->{
                        String code=JoinCode.create();
                        dialog=palette.dialog(this).setTitle("Share this code with "+remote).setMessage(code+"\nEnter this code on the guest phone.").setPositiveButton("OK",null).create();dialog.show();answer.complete(code);
                    }).setOnCancelListener(d->answer.complete(null)).create();dialog.show();
            }
        });
        try{return answer.get(65,TimeUnit.SECONDS);}catch(Exception e){answer.complete(null);ui.post(()->{if(consent==answer&&dialog!=null)dialog.dismiss();});throw e;}
        finally{ui.post(()->{if(consent==answer)consent=null;});}
    }
    private boolean startAudio(int g)throws Exception{
        CompletableFuture<Boolean> result=new CompletableFuture<>();
        ui.post(()->{
            if(!valid(g)){result.complete(false);return;}
            if(voice!=null){result.complete(true);return;}
            if(!foreground){result.complete(false);return;}
            if(!SessionService.begin(this,"Offline Connect group voice","Preparing voice room",()->stopRoom("Disconnected"),()->stopRoom("Left group"),()->{})){result.complete(false);return;}
            SessionService.enableMicrophone(this,()->foreground,ok->{
                if(!ok||!valid(g)||!foreground){SessionService.finish(this);result.complete(false);return;}
                if(voice!=null){result.complete(true);return;}
                try{
                    final boolean isHost=hosting;final GroupVoiceMixer currentMixer=mixer;final Peer currentHost=hostPeer;
                    VoiceAudio a=new VoiceAudio((AudioManager)getSystemService(AUDIO_SERVICE),frame->{
                        if(!valid(g)||muted)return;
                        if(isHost)currentMixer.offer(0,frame);
                        else if(currentHost!=null)currentHost.offer(frame);
                    },()->ui.post(()->{if(valid(g))stopRoom("Audio unavailable");}));
                    voice=a;a.start();groupStartedAt=SystemClock.elapsedRealtime();proximity.update(foreground,a.isSpeaker());
                    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);syncGroupNotification();result.complete(true);showRoom();
                }catch(RuntimeException ex){VoiceAudio a=voice;voice=null;if(a!=null)a.close();SessionService.finish(this);result.complete(false);}
            });
        });
        return result.get(10,TimeUnit.SECONDS);
    }
    private void mixLoop(int g,GroupVoiceMixer currentMixer){
        long next=System.nanoTime();
        while(valid(g)&&hosting){
            Map<Integer,byte[]> frames=currentMixer.mix();if(!valid(g))return;
            VoiceAudio audio=voice;if(audio!=null&&frames.get(0)!=null)audio.receive(frames.get(0));
            for(Peer p:guests.values()){byte[] frame=frames.get(p.id);if(frame!=null)p.offer(frame);}
            next+=TimeUnit.MILLISECONDS.toNanos(20);long wait=next-System.nanoTime();
            if(wait<=0){next=System.nanoTime();continue;}
            try{TimeUnit.NANOSECONDS.sleep(wait);}catch(InterruptedException e){Thread.currentThread().interrupt();return;}
        }
    }
    private void writeAsync(Peer p,int g){io.execute(()->{
        try{while(valid(g)&&!p.closed.get()){
            int count=p.count;if(count!=p.lastCount&&hosting){p.channel.sendText("group-count:"+count);p.lastCount=count;}
            byte[] frame=p.outgoing.poll(100,TimeUnit.MILLISECONDS);if(frame!=null)p.channel.sendCall(SecureChannel.CALL_AUDIO,p.room,frame);
        }}catch(Exception ignored){}finally{if(hosting)drop(p,g);else if(valid(g))ui.post(()->{if(valid(g))stopRoom("Connection to host ended");});}
    });}
    private void readHost(Peer p,int g)throws Exception{
        while(valid(g)&&!p.closed.get()){
            SecureChannel.Event e=p.channel.read();
            if(e.type==SecureChannel.CALL_AUDIO&&e.callId==p.room)mixer.offer(p.id,e.audio);
            else if(e.type==SecureChannel.CALL_END&&e.callId==p.room)return;
        }
    }
    private void readGuest(Peer p,int g)throws Exception{
        while(valid(g)&&!p.closed.get()){
            SecureChannel.Event e=p.channel.read();
            if(e.type==SecureChannel.CALL_AUDIO&&e.callId==p.room){VoiceAudio a=voice;if(a!=null)a.receive(e.audio);}
            else if(e.type==SecureChannel.CALL_END&&e.callId==p.room)return;
            else if(e.type==SecureChannel.TEXT&&e.text.matches("group-count:[1-4]")){
                int count=Integer.parseInt(e.text.substring(12));
                ui.post(()->{if(valid(g)){participants=count;showRoom();}});
            }
        }
        if(valid(g))ui.post(()->{if(valid(g))stopRoom("Host ended the group");});
    }
    private void drop(Peer p,int g){
        p.close();sockets.remove(p.socket);Runnable timer=deadlines.remove(p.socket);if(timer!=null)ui.removeCallbacks(timer);
        if(guests.remove(p.id,p)){mixer.remove(p.id);if(valid(g))publishCount();}
    }
    private void publishCount(){
        int count=guests.size()+1;
        for(Peer p:guests.values())p.count=count;
        ui.post(()->{if(running.get()&&hosting){participants=count;status.setText("Hosting · "+count+"/4 participants");showRoom();}});
    }
    private void showRoom(){
        boolean in=running.get();
        choices.setVisibility(in?View.GONE:View.VISIBLE);actions.setVisibility(in?View.VISIBLE:View.GONE);members.setVisibility(in?View.VISIBLE:View.GONE);backButton.setVisibility(in?View.GONE:View.VISIBLE);
        muteButton.setEnabled(voice!=null);muteButton.setAlpha(voice==null?.55f:1f);
        if(in){
            if(hosting){StringBuilder s=new StringBuilder("You (host)");for(Peer p:guests.values())s.append("\n").append(p.channel.peerName);members.setText(s.toString());}
            else members.setText(participants>0?participants+" participant"+(participants==1?"":"s"):"Joining…");
        }
    }
    private void toggleMute(){
        VoiceAudio a=voice;if(a==null)return;muted=!muted;a.setControls(muted,false,false);
        if(hosting)mixer.clear(0);else{Peer p=hostPeer;if(p!=null)p.outgoing.clear();}
        muteButton.setImageResource(muted?android.R.drawable.ic_lock_silent_mode:android.R.drawable.ic_btn_speak_now);muteButton.setColorFilter(muted?Color.WHITE:palette.onAccent);
        muteButton.setBackground(round(muted?0xffb4233c:accent,28));muteButton.setContentDescription(muted?"Unmute microphone":"Mute microphone");muteButton.setTooltipText(muted?"Unmute microphone":"Mute microphone");
    }
    private boolean valid(int g){return running.get()&&epoch==g&&!isFinishing();}
    private void stopRoom(String message){
        running.set(false);epoch++;joining=false;choosing=false;cancelScan();
        if(consent!=null)consent.complete(null);consent=null;if(dialog!=null){dialog.dismiss();dialog=null;}
        Closeable listener=server;server=null;close(listener);
        GroupWifi w=wifi;wifi=null;if(w!=null)w.close();
        for(GroupWifiLink s:sockets)close(s);sockets.clear();
        for(Runnable r:deadlines.values())ui.removeCallbacks(r);deadlines.clear();
        for(Peer p:guests.values()){p.close();mixer.remove(p.id);}guests.clear();mixer.remove(0);mixer=new GroupVoiceMixer();
        Peer p=hostPeer;hostPeer=null;if(p!=null)p.close();
        if(proximity!=null)proximity.close();
        VoiceAudio a=voice;voice=null;if(a!=null)a.close();
        groupStartedAt=0;SessionService.finish(this);hosting=false;participants=0;muted=false;getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if(devices!=null)devices.removeAllViews();
        if(status!=null&&!message.isEmpty())status.setText(message);if(choices!=null)showRoom();
        if(muteButton!=null){muteButton.setImageResource(android.R.drawable.ic_btn_speak_now);muteButton.setColorFilter(palette.onAccent);muteButton.setBackground(round(accent,28));muteButton.setContentDescription("Mute microphone");}
    }
    private void syncGroupNotification(){
        if(voice!=null&&SessionService.owns(this))SessionService.update(this,"Offline Connect group voice",(hosting?"Hosting":"Joined")+" • "+(wifi!=null?"Wi-Fi Direct":"Bluetooth")+" • Group call active",false,!foreground,room==0?1:room,groupStartedAt);
    }
    @Override protected void onStart(){super.onStart();foreground=true;if(voice!=null){proximity.update(true,voice.isSpeaker());syncGroupNotification();}}
    @Override public void onBackPressed(){if(voice!=null){moveTaskToBack(true);return;}super.onBackPressed();}
    @Override public boolean dispatchTouchEvent(MotionEvent e){if(proximity!=null&&proximity.shouldBlockTouch(e))return true;return super.dispatchTouchEvent(e);}
    @Override protected void onStop(){foreground=false;if(proximity!=null)proximity.close();syncGroupNotification();super.onStop();}
    @Override protected void onDestroy(){stopRoom("");if(receiverRegistered)try{unregisterReceiver(receiver);}catch(Exception ignored){}io.shutdownNow();super.onDestroy();}
    private static String safe(Exception e){String s=e.getMessage();return s==null?e.getClass().getSimpleName():s.replaceAll("[\\p{Cntrl}\\p{Cf}]","").substring(0,Math.min(100,s.replaceAll("[\\p{Cntrl}\\p{Cf}]","").length()));}
    private static void close(Closeable c){if(c!=null)try{c.close();}catch(Exception ignored){}}
    private static final class Peer{
        final int id;final GroupWifiLink socket;final SecureChannel channel;final long room;
        final AtomicBoolean closed=new AtomicBoolean();final ArrayBlockingQueue<byte[]> outgoing=new ArrayBlockingQueue<>(4);
        volatile int count=0;int lastCount=-1;
        Peer(int id,GroupWifiLink socket,SecureChannel c,long room){this.id=id;this.socket=socket;channel=c;this.room=room;}
        void offer(byte[] f){if(!closed.get()&&!outgoing.offer(f)){outgoing.poll();outgoing.offer(f);}}
        void close(){if(closed.compareAndSet(false,true)){channel.close();outgoing.clear();}}
    }
}
