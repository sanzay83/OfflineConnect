package org.offlineconnect;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.RectF;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.NetworkInfo;
import android.net.wifi.WifiManager;
import android.location.LocationManager;
import android.media.AudioManager;
import android.net.wifi.p2p.*;
import android.net.wifi.WpsInfo;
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
    private static final UUID SERVICE_UUID=UUID.fromString("e716f471-6b43-48c2-b8aa-7c92853aef04");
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
    private boolean wifiInvitePending,wifiConfigured,btVisible;
    private volatile boolean requestOutgoing;
    private AlertDialog pairDialog;
    private volatile CompletableFuture<String> pairDecision;
    private volatile String selectedName="";
    private final HashSet<String> btSeen=new HashSet<>();
    private int scanCount;
    private long wifiInviteTime;
    private String lastBtAddress;
    private volatile BluetoothDevice connectingBt;
    private boolean foreground;
    private volatile byte[] resumeMaster;
    private volatile boolean recovering, deliberateClosing;
    private boolean recoverySender, autoRecovery=true;
    private String recoveryInitial="", peerBtAddress="", peerWifiAddress="", peerWifiName="", peerBtName="", localWifiName="";
    private String currentWifiAddress="", currentWifiName="";
    private long recoveryToken;
    private int recoveryRound;
    private final ArrayDeque<String> diagnosticLog=new ArrayDeque<>();
    private long sessionStart;
    private boolean hintsSent;
    private Switch autoSwitch;
    private long callId;
    private int callState; // 0 idle, 1 outgoing, 2 incoming, 3 active
    private volatile VoiceAudio voice;
    private CallProximityGuard proximity;
    private volatile long activeVoiceId;
    private ImageButton callButton, muteButton, holdButton, exitButton, speakerButton, volumeButton, walkieButton, talkButton;
    private LinearLayout callIcons, callPage;
    private ImageButton hangUpButton, pendingHangup, answerButton, callChatButton;
    private LinearLayout pendingActions;
    private android.media.Ringtone ring;
    private boolean answering;
    private TextView chatAvatar, callAvatar, callName, callTimer;
    private View callWave;
    private boolean chatDuringCall;
    private long callStartedAt;
    private float waveLevel;
    private final Runnable callUiTicker=new Runnable(){
        @Override public void run(){
            if(callState!=3||callPage==null||callPage.getVisibility()!=View.VISIBLE||!foreground)return;
            updateCallClock();
            VoiceAudio a=voice;waveLevel=a==null?0:a.visualLevel();
            if(callWave!=null)callWave.invalidate();
            ui.postDelayed(this,120);
        }
    };
    private LinearLayout discoveryHeader, chatHeader, callControls, discoveryContent;
    private TextView callStatus, peerSubheading;
    private boolean localMuted, localHeld, remoteHeld;
    private Runnable microphoneAction;
    private boolean dark, registered, wifiStarting;
    private int themeId;
    private ThemePalette palette;
    private Runnable permissionAction;
    private BluetoothAdapter bt;
    private WifiP2pManager p2p;
    private WifiP2pManager.Channel p2pChannel;
    private final LinkedHashMap<String,BluetoothDevice> btPeers=new LinkedHashMap<>();
    private final LinkedHashMap<String,WifiP2pDevice> wifiPeers=new LinkedHashMap<>();
    private TextView status, info, verifyCode, title, modeText;
    private EditText composer;
    private LinearLayout root, deviceList, chatList, verifyPanel, body, peerPanel, composerBar, discoveryTools, conversationPanel, profile;
    private TextView headerSubtitle, peerHeading;
    private Button wifiButton, bluetoothButton, disconnectButton, refreshButton;
    private String radarKey="";
    private ScrollView chatScroll;
    private ImageButton send;
    private Button confirm;
    private int bg,panel,fg,muted,accent,accentLight,outline;
    private final ArrayList<String[]> chat=new ArrayList<>();

    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        proximity=new CallProximityGuard(this,()->{
            VoiceAudio audio=voice;
            if(audio!=null)audio.setTalking(false);
            if(talkButton!=null){talkButton.setPressed(false);updateMediaIcons();}
        });
        lastBtAddress=getPreferences(MODE_PRIVATE).getString("lastBtPeer","");
        nickname=getPreferences(MODE_PRIVATE).getString("nickname","My device");
        autoRecovery=getPreferences(MODE_PRIVATE).getBoolean("autoRecovery",true);
        palette=ThemePalette.read(this);dark=palette.dark;themeId=palette.id;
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
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));t.setIncludeFontPadding(false);return t;
    }
    private LinearLayout vertical(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout horizontal(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private void padding(View v,int x,int y){v.setPadding(dp(x),dp(y),dp(x),dp(y));}
    private Button button(String label,boolean primary,Runnable action){
        Button b=new Button(this);b.setText(label);b.setTextSize(14);b.setAllCaps(false);b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));
        b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));b.setLetterSpacing(.01f);
        styleButton(b,primary?accent:panel,primary?palette.onAccent:fg,primary?0:outline);
        b.setOnClickListener(v->action.run());return b;
    }
    private void styleButton(Button b,int fill,int color,int border){
        b.setTextColor(color);b.setBackground(new RippleDrawable(ColorStateList.valueOf(palette.ripple()),round(fill,palette.buttonRadius,border),null));padding(b,12,10);
        b.setStateListAnimator(null);
    }
    private ImageButton iconButton(int icon,String label,Runnable action){
        ImageButton b=new ImageButton(this);b.setImageResource(icon);b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        b.setContentDescription(label);b.setTooltipText(label);b.setPadding(dp(14),dp(14),dp(14),dp(14));
        b.setOnClickListener(v->action.run());paintIcon(b,icon,label,false,false);
        return b;
    }
    private void paintIcon(ImageButton b,int icon,String label,boolean selected,boolean danger){
        b.setImageResource(icon);b.setContentDescription(label);b.setTooltipText(label);
        b.setImageTintList(ColorStateList.valueOf(danger?Color.WHITE:selected?palette.onAccent:fg));
        boolean large=Boolean.TRUE.equals(b.getTag());
        int fill=danger?0xFFE02435:selected?accent:accentLight;
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(palette.ripple()),round(fill,large?100:24,danger||selected?0:outline),null));
        b.setSelected(selected);
    }
    private void addIcon(LinearLayout l,ImageButton b){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(dp(48),dp(48));p.leftMargin=dp(5);l.addView(b,p);}
    private void addCallIcon(LinearLayout row,ImageButton b){
        b.setTag(Boolean.TRUE);b.setPadding(dp(18),dp(18),dp(18),dp(18));
        int size=Math.max(dp(56),Math.min(dp(72),(getResources().getDisplayMetrics().widthPixels-dp(68))/3));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(size,size);p.setMargins(dp(10),0,dp(10),0);row.addView(b,p);
    }
    private String initials(String name){
        String clean=safeName(name);
        return clean.isEmpty()?"?":new String(Character.toChars(clean.codePointAt(0))).toUpperCase(Locale.ROOT);
    }
    private GradientDrawable avatarBackground(){
        if(themeId==1||themeId==2||themeId==5){
            GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{accent,palette.radarEnd});d.setShape(GradientDrawable.OVAL);return d;
        }
        GradientDrawable d=new GradientDrawable();d.setColor(accent);d.setShape(GradientDrawable.OVAL);return d;
    }
    private void updateCallClock(){
        if(callTimer==null)return;
        String time=CallLayoutState.duration(callStartedAt==0?0:SystemClock.elapsedRealtime()-callStartedAt);
        callTimer.setText(callState==3?time:callState==1?"Calling…":"Incoming call");
    }
    private void showChatWhileCalling(){
        if(callState==0)return;
        chatDuringCall=true;refreshConnection();
    }
    private void returnToCall(){
        if(callState==0){callClicked();return;}
        chatDuringCall=false;refreshConnection();
    }
    private void gap(LinearLayout l,int d){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(1,dp(d)));}
    private void rowButton(LinearLayout l,Button b){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.setMargins(dp(3),0,dp(3),0);l.addView(b,p);}
    private void card(LinearLayout l,int radius){l.setBackground(round(panel,palette.cardRadius,outline));padding(l,16,14);}
    private TextView badge(String value){TextView t=text(value,11,palette.badgeFg(),true);t.setLetterSpacing(.08f);t.setBackground(round(accentLight,20,0));padding(t,10,7);return t;}
    private TextView avatar(String name,int size){
        String clean=safeName(name);String letter=clean.isEmpty()?"?":new String(Character.toChars(clean.codePointAt(0))).toUpperCase(Locale.ROOT);
        TextView a=text(letter,20,palette.onAccent,true);a.setGravity(Gravity.CENTER);a.setBackground(round(accent,size/2,0));a.setLayoutParams(new LinearLayout.LayoutParams(dp(size),dp(size)));return a;
    }
    private AlertDialog.Builder dialog(){return palette.dialog(this);}
    private void buildUi(){
        String previous=status==null?"Ready to connect":status.getText().toString();
        String draft=composer==null?"":composer.getText().toString();
        palette=ThemePalette.get(themeId,dark);
        bg=palette.bg;panel=palette.panel;fg=palette.fg;muted=palette.muted;
        accent=palette.accent;accentLight=palette.accentLight;outline=palette.outline;
        palette.applyWindow(this);
        root=vertical();root.setBackground(palette.background());padding(root,16,12);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            v.setPadding(dp(16)+insets.getSystemWindowInsetLeft(),dp(12)+insets.getSystemWindowInsetTop(),dp(16)+insets.getSystemWindowInsetRight(),dp(12)+insets.getSystemWindowInsetBottom());return insets;
        });
        LinearLayout head=horizontal();ImageView mark=new ImageView(this);mark.setImageResource(R.drawable.ic_launcher);
        mark.setBackground(round(accent,palette.buttonRadius,0));mark.setClipToOutline(true);head.addView(mark,new LinearLayout.LayoutParams(dp(46),dp(46)));
        LinearLayout labels=vertical();labels.setPadding(dp(11),0,dp(6),0);title=text("Offline Connect",22,fg,true);labels.addView(title);gap(labels,4);
        headerSubtitle=text("PRIVATE • NO INTERNET REQUIRED",10,muted,true);headerSubtitle.setLetterSpacing(.06f);labels.addView(headerSubtitle);
        head.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        ImageButton theme=iconButton(R.drawable.ic_settings,"Settings and appearance",this::showAppearance);addIcon(head,theme);
        discoveryHeader=vertical();discoveryHeader.addView(head);gap(discoveryHeader,12);root.addView(discoveryHeader);
        status=text(previous,13,fg,true);status.setBackground(round(accentLight,palette.buttonRadius,0));padding(status,13,10);root.addView(status);
        chatHeader=horizontal();chatHeader.setGravity(Gravity.CENTER_VERTICAL);
        if(themeId==4&&!dark)chatHeader.setBackground(round(0xFF082857,12,0));
        else if(themeId==1)chatHeader.setBackground(round(panel,12,outline));
        else if(themeId==2)chatHeader.setBackground(round(panel,26,outline));
        else chatHeader.setBackground(round(panel,palette.cardRadius,outline));
        padding(chatHeader,10,9);
        chatAvatar=avatar("?",44);chatAvatar.setBackground(avatarBackground());chatHeader.addView(chatAvatar,new LinearLayout.LayoutParams(dp(44),dp(44)));
        LinearLayout peerLabels=vertical();peerLabels.setPadding(dp(12),0,dp(5),0);
        int headerFg=themeId==4&&!dark?Color.WHITE:fg, headerMuted=themeId==4&&!dark?0xFFE3EFFF:muted;
        peerHeading=text("Conversation",19,headerFg,true);peerHeading.setMaxLines(1);peerHeading.setEllipsize(android.text.TextUtils.TruncateAt.END);
        peerLabels.addView(peerHeading);gap(peerLabels,6);
        LinearLayout indicator=horizontal();View dot=new View(this);dot.setBackground(round(0xFF25BA64,6,0));indicator.addView(dot,new LinearLayout.LayoutParams(dp(8),dp(8)));
        peerSubheading=text("Connected",12,headerMuted,false);LinearLayout.LayoutParams spStatus=new LinearLayout.LayoutParams(-2,-2);spStatus.leftMargin=dp(6);indicator.addView(peerSubheading,spStatus);peerLabels.addView(indicator);
        peerSubheading.setOnLongClickListener(v->{showDiagnostics();return true;});
        chatHeader.addView(peerLabels,new LinearLayout.LayoutParams(0,-2,1));
        callButton=iconButton(R.drawable.ic_call,"Voice call",this::returnToCall);addIcon(chatHeader,callButton);
        exitButton=iconButton(R.drawable.ic_disconnect,"Disconnect device",this::disconnectSession);addIcon(chatHeader,exitButton);root.addView(chatHeader);
        // The mockups use a dedicated call view: large identity, real elapsed time,
        // visual audio activity, and six icon-only controls in two rows.
        callPage=vertical();callPage.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout callTop=horizontal();callChatButton=iconButton(R.drawable.ic_chat,"Show chat during call",this::showChatWhileCalling);addIcon(callTop,callChatButton);
        View topFiller=new View(this);callTop.addView(topFiller,new LinearLayout.LayoutParams(0,1,1));callPage.addView(callTop,new LinearLayout.LayoutParams(-1,dp(50)));
        ScrollView callScroll=new ScrollView(this);callScroll.setFillViewport(true);callScroll.setVerticalScrollBarEnabled(false);
        callControls=vertical();callControls.setGravity(Gravity.CENTER);padding(callControls,8,20);
        FrameLayout profileCircle=new FrameLayout(this);profileCircle.setBackground(round(accentLight,100,themeId==1?accent:0));
        callAvatar=text("?",54,palette.onAccent,true);callAvatar.setGravity(Gravity.CENTER);callAvatar.setBackground(avatarBackground());
        FrameLayout.LayoutParams avatarLp=new FrameLayout.LayoutParams(dp(116),dp(116),Gravity.CENTER);profileCircle.addView(callAvatar,avatarLp);
        callControls.addView(profileCircle,new LinearLayout.LayoutParams(dp(136),dp(136)));gap(callControls,20);
        callName=text("Nearby device",30,fg,true);callName.setGravity(Gravity.CENTER);callName.setMaxLines(2);callName.setEllipsize(android.text.TextUtils.TruncateAt.END);callControls.addView(callName,new LinearLayout.LayoutParams(-1,-2));gap(callControls,8);
        callTimer=text("00:00",24,muted,true);callTimer.setGravity(Gravity.CENTER);callControls.addView(callTimer,new LinearLayout.LayoutParams(-1,-2));gap(callControls,10);
        callStatus=text("",13,muted,true);callStatus.setGravity(Gravity.CENTER);callControls.addView(callStatus,new LinearLayout.LayoutParams(-1,-2));
        callWave=new View(this){
            private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c){
                final int n=25;float step=getWidth()/(float)(n+1),mid=getHeight()/2f;
                paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeWidth(dp(3.6f));
                for(int i=0;i<n;i++){
                    float envelope=(float)Math.pow(Math.sin(Math.PI*(i+1)/(n+1)),1.4);
                    float h=dp(2)+envelope*(dp(5)+dp(25)*Math.min(1f,waveLevel*4f))*(.65f+.35f*(float)Math.abs(Math.sin(i*1.9)));
                    paint.setColor(ThemePalette.blend(accentLight,accent,.35f+envelope*.65f));
                    float x=step*(i+1);c.drawLine(x,mid-h,x,mid+h,paint);
                }
            }
        };callWave.setContentDescription("Voice activity");callControls.addView(callWave,new LinearLayout.LayoutParams(dp(205),dp(64)));gap(callControls,18);
        callIcons=vertical();callIcons.setGravity(Gravity.CENTER);
        LinearLayout rowOne=horizontal();rowOne.setGravity(Gravity.CENTER);
        muteButton=iconButton(R.drawable.ic_mic,"Mute microphone",this::toggleMute);addCallIcon(rowOne,muteButton);
        holdButton=iconButton(R.drawable.ic_hold,"Hold call",this::toggleHold);addCallIcon(rowOne,holdButton);
        speakerButton=iconButton(R.drawable.ic_speaker,"Speakerphone",this::toggleSpeaker);addCallIcon(rowOne,speakerButton);
        callIcons.addView(rowOne,new LinearLayout.LayoutParams(-1,-2));gap(callIcons,16);
        LinearLayout rowTwo=horizontal();rowTwo.setGravity(Gravity.CENTER);
        volumeButton=iconButton(R.drawable.ic_volume,"Call volume",this::showCallVolume);addCallIcon(rowTwo,volumeButton);
        walkieButton=iconButton(R.drawable.ic_walkie,"Walkie-talkie mode",this::toggleWalkie);addCallIcon(rowTwo,walkieButton);
        hangUpButton=iconButton(R.drawable.ic_hangup,"End call",()->endCall(true,"Call ended"));addCallIcon(rowTwo,hangUpButton);
        callIcons.addView(rowTwo,new LinearLayout.LayoutParams(-1,-2));callControls.addView(callIcons,new LinearLayout.LayoutParams(-1,-2));
        pendingHangup=iconButton(R.drawable.ic_hangup,"Cancel call",()->endCall(true,"Call ended"));pendingHangup.setTag(Boolean.TRUE);pendingHangup.setPadding(dp(18),dp(18),dp(18),dp(18));
        pendingActions=horizontal();pendingActions.setGravity(Gravity.CENTER);
        addCallIcon(pendingActions,pendingHangup);
        answerButton=iconButton(R.drawable.ic_call,"Answer call",this::answerCall);addCallIcon(pendingActions,answerButton);
        callControls.addView(pendingActions,new LinearLayout.LayoutParams(-1,-2));
        talkButton=iconButton(R.drawable.ic_mic,"Hold to talk",()->{});talkButton.setTag(Boolean.TRUE);
        talkButton.setOnTouchListener((v,event)->{
            VoiceAudio audio=voice;if(audio==null||!audio.isPushToTalk())return false;
            switch(event.getActionMasked()){
                case MotionEvent.ACTION_DOWN:audio.setTalking(true);talkButton.setPressed(true);updateMediaIcons();return true;
                case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:audio.setTalking(false);talkButton.setPressed(false);updateMediaIcons();return true;
                default:return true;
            }
        });
        LinearLayout.LayoutParams talkParams=new LinearLayout.LayoutParams(dp(70),dp(70));talkParams.topMargin=dp(16);callControls.addView(talkButton,talkParams);
        callScroll.addView(callControls,new ScrollView.LayoutParams(-1,-2));callPage.addView(callScroll,new LinearLayout.LayoutParams(-1,0,1));root.addView(callPage,new LinearLayout.LayoutParams(-1,0,1));
        body=vertical();LinearLayout.LayoutParams bodyParams=new LinearLayout.LayoutParams(-1,0,1);bodyParams.topMargin=dp(10);root.addView(body,bodyParams);
        ScrollView details=new ScrollView(this);details.setFillViewport(true);details.setClipToPadding(false);
        LinearLayout content=vertical();details.addView(content);
        discoveryContent=vertical();content.addView(discoveryContent);discoveryTools=vertical();discoveryContent.addView(discoveryTools);
        profile=horizontal();card(profile,18);profile.addView(avatar(nickname,44));
        LinearLayout profileLabel=vertical();profileLabel.setPadding(dp(12),0,dp(8),0);
        profileLabel.addView(text("YOUR DEVICE",10,muted,true));gap(profileLabel,4);
        TextView myName=text(nickname,16,fg,true);myName.setMaxLines(2);myName.setEllipsize(android.text.TextUtils.TruncateAt.END);profileLabel.addView(myName);
        profile.addView(profileLabel,new LinearLayout.LayoutParams(0,-2,1));profile.addView(button("Edit",false,this::editProfile));
        discoveryTools.addView(text("Connect nearby",24,fg,true));gap(discoveryTools,5);
        discoveryTools.addView(text("Pick the same connection type on both phones.",13,muted,false));gap(discoveryTools,12);
        LinearLayout actions=horizontal();
        wifiButton=button("Wi-Fi Direct",true,()->withPermission("wifi",()->choosePairing("wifi")));
        bluetoothButton=button("Bluetooth",false,()->withPermission("bt",()->choosePairing("bt")));
        rowButton(actions,wifiButton);rowButton(actions,bluetoothButton);discoveryTools.addView(actions);gap(discoveryTools,8);
        LinearLayout sub=horizontal();
        refreshButton=button("Refresh nearby",false,()->{if(channel!=null||connecting||wifiInvitePending){toast("Disconnect before refreshing.");return;}if(mode.isEmpty())toast("Choose Wi-Fi Direct or Bluetooth.");else if(mode.equals("wifi"))refreshWifi(generation);else scanBluetooth(generation);});
        disconnectButton=button("Disconnect",false,this::disconnectSession);
        rowButton(sub,refreshButton);rowButton(sub,disconnectButton);discoveryTools.addView(sub);gap(discoveryTools,8);
        autoSwitch=new Switch(this);autoSwitch.setText("Auto reconnect / switch");autoSwitch.setTextColor(fg);autoSwitch.setChecked(autoRecovery);autoSwitch.setOnCheckedChangeListener((v,on)->{
            autoRecovery=on;getPreferences(MODE_PRIVATE).edit().putBoolean("autoRecovery",on).apply();if(!on&&recovering){reset(true);setStatus("Auto recovery cancelled");}
        });
        autoSwitch.setMinHeight(dp(48));
        autoSwitch.setThumbTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{accent,muted}));
        autoSwitch.setTrackTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{accentLight,outline}));
        LinearLayout extra=horizontal();rowButton(extra,button("Connection diagnostics",false,this::showDiagnostics));
        rowButton(extra,button("Group voice",false,()->{if(channel!=null||connecting||wifiInvitePending||recovering){toast("Disconnect the current session first.");return;}reset(true);startActivity(new Intent(this,GroupActivity.class).putExtra("nickname",nickname));}));
        peerPanel=vertical();card(peerPanel,22);discoveryContent.addView(peerPanel);
        modeText=text("Nearby devices",18,fg,true);peerPanel.addView(modeText);gap(peerPanel,6);
        info=text("",13,muted,false);info.setLineSpacing(dp(2),1);peerPanel.addView(info);
        deviceList=vertical();peerPanel.addView(deviceList);gap(discoveryContent,12);
        discoveryContent.addView(extra);gap(discoveryContent,6);
        discoveryContent.addView(autoSwitch);gap(discoveryContent,8);
        discoveryContent.addView(profile);gap(discoveryContent,14);
        verifyPanel=vertical();card(verifyPanel,18);
        verifyPanel.addView(text("Verify your connection",17,fg,true));
        verifyPanel.addView(text("Compare every character of this code in person on both phones. If they differ, disconnect.",13,muted,false));
        verifyCode=text("",23,fg,true);verifyCode.setGravity(Gravity.CENTER);padding(verifyCode,2,12);verifyPanel.addView(verifyCode);
        confirm=button("Codes match — verify",true,this::confirmPeer);verifyPanel.addView(confirm);verifyPanel.addView(button("Reject connection",false,()->{reset(true);setStatus("Connection rejected");}));discoveryContent.addView(verifyPanel);
        conversationPanel=vertical();content.addView(conversationPanel);
        chatList=vertical();conversationPanel.addView(chatList,new LinearLayout.LayoutParams(-1,-2));
        if(chat.isEmpty())showEmptyChat();
        else for(String[] v:chat)addBubble(v[0],v[1],false,Boolean.parseBoolean(v[2]),v[3]);
        body.addView(details,new LinearLayout.LayoutParams(-1,-1));chatScroll=details;
        composerBar=horizontal();composer=new EditText(this);composer.setTextColor(fg);composer.setHintTextColor(muted);composer.setHint("Message…");composer.setTextSize(16);composer.setSingleLine(false);composer.setMaxLines(4);composer.setBackground(round(themeId==1?panel:accentLight,28,outline));padding(composer,16,12);composer.setText(draft);
        composerBar.addView(composer,new LinearLayout.LayoutParams(0,-2,1));
        send=iconButton(R.drawable.ic_send,"Send message",this::sendText);send.setTag(Boolean.TRUE);paintIcon(send,R.drawable.ic_send,"Send message",true,false);LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(dp(52),dp(52));sp.setMargins(dp(8),0,0,0);composerBar.addView(send,sp);
        root.addView(composerBar);
        setContentView(root);radarKey="";renderPeers();refreshConnection();
    }
    private void showAppearance(){
        // A tentative appearance can be previewed without disturbing an existing pairing request.
        final int[] choice={themeId};final boolean[] night={dark};
        LinearLayout box=vertical();padding(box,18,8);
        box.addView(text("Choose a design and display mode.",14,fg,false));gap(box,8);
        LinearLayout modes=horizontal();
        Button light=button("Light mode",!night[0],()->{}),darkMode=button("Dark mode",night[0],()->{});
        rowButton(modes,light);rowButton(modes,darkMode);box.addView(modes);gap(box,10);
        LinearLayout designs=vertical();box.addView(designs);
        class Preview {
            void draw(){
                styleButton(light,!night[0]?accent:panel,!night[0]?palette.onAccent:fg,!night[0]?0:outline);
                styleButton(darkMode,night[0]?accent:panel,night[0]?palette.onAccent:fg,night[0]?0:outline);
                light.setSelected(!night[0]);darkMode.setSelected(night[0]);
                designs.removeAllViews();
                for(int i=1;i<=ThemePalette.NAMES.length;i++){
                    final int id=i;ThemePalette sample=ThemePalette.get(id,night[0]);boolean selected=choice[0]==id;
                    LinearLayout row=horizontal();row.setMinimumHeight(dp(64));padding(row,10,7);
                    row.setBackground(new RippleDrawable(ColorStateList.valueOf(sample.ripple()),round(sample.panel,sample.cardRadius,selected?sample.accent:sample.outline),null));
                    TextView swatch=text("Aa",16,sample.onAccent,true);
                    swatch.setGravity(Gravity.CENTER);swatch.setBackground(round(sample.accent,18,0));
                    swatch.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                    row.addView(swatch,new LinearLayout.LayoutParams(dp(42),dp(42)));
                    LinearLayout textBox=vertical();textBox.setPadding(dp(10),0,dp(6),0);
                    textBox.addView(text(sample.name,16,sample.fg,true));gap(textBox,3);
                    textBox.addView(text(ThemePalette.DESCRIPTIONS[id-1],12,sample.muted,false));
                    row.addView(textBox,new LinearLayout.LayoutParams(0,-2,1));
                    TextView check=text(selected?"✓":"",20,sample.accent,true);check.setGravity(Gravity.CENTER);row.addView(check,new LinearLayout.LayoutParams(dp(24),dp(32)));
                    row.setContentDescription(sample.name+", "+ThemePalette.DESCRIPTIONS[id-1]+(selected?", selected":""));
                    row.setSelected(selected);row.setFocusable(true);row.setClickable(true);
                    row.setOnClickListener(v->{choice[0]=id;selectRows();});
                    designs.addView(row,new LinearLayout.LayoutParams(-1,-2));gap(designs,6);
                }
            }
            void selectRows(){
                for(int k=0;k<designs.getChildCount();k++){
                    View child=designs.getChildAt(k);if(!(child instanceof LinearLayout))continue;
                    int item=k/2+1;ThemePalette sample=ThemePalette.get(item,night[0]);boolean selected=item==choice[0];
                    child.setSelected(selected);
                    child.setBackground(new RippleDrawable(ColorStateList.valueOf(sample.ripple()),round(sample.panel,sample.cardRadius,selected?sample.accent:sample.outline),null));
                    child.setContentDescription(sample.name+", "+ThemePalette.DESCRIPTIONS[item-1]+(selected?", selected":""));
                    ((TextView)((LinearLayout)child).getChildAt(2)).setText(selected?"✓":"");
                }
            }
        }
        Preview preview=new Preview();
        light.setOnClickListener(v->{night[0]=false;preview.draw();});darkMode.setOnClickListener(v->{night[0]=true;preview.draw();});preview.draw();
        gap(box,8);
        box.addView(button("Notification settings",false,()->{
            try{startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,getPackageName()));}catch(RuntimeException ignored){}
        }));
        if(Build.VERSION.SDK_INT>=34)box.addView(button("Incoming call full-screen permission",false,()->{
            try{startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,android.net.Uri.parse("package:"+getPackageName())));}catch(RuntimeException ignored){}
        }));
        ScrollView scroll=new ScrollView(this);scroll.addView(box);scroll.setFillViewport(false);
        dialog().setTitle("Appearance").setView(scroll).setNegativeButton("Cancel",null).setPositiveButton("Apply",(d,w)->{
            themeId=choice[0];dark=night[0];
            ThemePalette.preferences(this).edit().putInt(ThemePalette.KEY_ID,themeId).putBoolean(ThemePalette.KEY_DARK,dark).apply();buildUi();
        }).show();
    }
    private void editProfile(){
        if(channel!=null||connecting){toast("Disconnect before editing your profile.");return;}
        EditText input=new EditText(dialog().getContext());input.setTextColor(fg);input.setBackgroundTintList(ColorStateList.valueOf(accent));input.setSingleLine(true);input.setText(nickname);input.setSelection(input.length());
        dialog()
          .setTitle("Your local nickname").setView(input).setNegativeButton("Cancel",null).setPositiveButton("Save",(d,w)->{
            String n=input.getText().toString().trim();if(n.isEmpty()||n.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>128){toast("Use a shorter non-empty name.");return;}
            nickname=n;getPreferences(MODE_PRIVATE).edit().putString("nickname",nickname).apply();buildUi();
          }).show();
    }
    private void setStatus(String s){ui.post(()->{if(!isFinishing()&&status!=null){status.setText(s);logStage(s);}});}
    private void logStage(String s){
        if(diagnosticLog.size()>0&&diagnosticLog.peekLast().endsWith("  "+s))return;
        diagnosticLog.addLast(new java.text.SimpleDateFormat("HH:mm:ss",Locale.ROOT).format(new Date())+"  "+s);
        while(diagnosticLog.size()>20)diagnosticLog.removeFirst();
    }
    private void showDiagnostics(){
        String wifi="unavailable",bluetooth="unavailable";
        try{WifiManager wm=(WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);if(wm!=null)wifi=wm.isWifiEnabled()?"on":"off";}catch(Exception ignored){}
        try{if(bt!=null)bluetooth=bt.isEnabled()?"on":"off";}catch(Exception ignored){}
        String report="Android API "+Build.VERSION.SDK_INT+"\nWi-Fi: "+wifi+" | Bluetooth: "+bluetooth+
            "\nTransport: "+(mode.isEmpty()?"none":mode.equals("wifi")?"Wi-Fi Direct":"Bluetooth")+
            "\nWi-Fi peers: "+wifiPeers.size()+" | Bluetooth peers: "+btPeers.size()+
            "\nAuto recovery: "+(autoRecovery?"on":"off")+(recovering?" (round "+(recoveryRound+1)+"/"+RecoveryPlan.ROUNDS+")":"")+
            "\nSession: "+(channel!=null&&channel.verified()?"authenticated":"not connected")+
            "\nVoice: "+(callState==3?"active":"inactive")+"\n\nRecent connection stages\n"+String.join("\n",diagnosticLog);
        dialog().setTitle("Connection diagnostics").setMessage(report).setNegativeButton("Close",null).setPositiveButton("Copy",(d,w)->{
            ((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Offline Connect diagnostics",report));toast("Diagnostics copied");
        }).show();
    }
    private void toast(String s){if(foreground)Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private void refreshConnection(){
        SecureChannel c=channel;boolean ready=c!=null&&c.verified();
        verifyPanel.setVisibility(View.GONE);
        if(c!=null){verifyCode.setText(c.verificationCode);confirm.setEnabled(!ready&&!confirmationSent);}
        boolean inCall=ready&&callState!=0;boolean callVisible=CallLayoutState.showCall(ready,callState,chatDuringCall);
        boolean chatVisible=CallLayoutState.showChat(ready,callState,chatDuringCall);
        boolean newlyReady=chatVisible&&chatHeader.getVisibility()!=View.VISIBLE;
        discoveryHeader.setVisibility(ready?View.GONE:View.VISIBLE);
        status.setVisibility(ready?View.GONE:View.VISIBLE);
        discoveryContent.setVisibility(ready?View.GONE:View.VISIBLE);
        chatHeader.setVisibility(chatVisible?View.VISIBLE:View.GONE);
        body.setVisibility(callVisible?View.GONE:View.VISIBLE);
        conversationPanel.setVisibility(chatVisible?View.VISIBLE:View.GONE);
        composerBar.setVisibility(chatVisible?View.VISIBLE:View.GONE);
        callPage.setVisibility(callVisible?View.VISIBLE:View.GONE);
        String peer=ready?safeName(c.peerName):"Conversation";
        peerHeading.setText(peer);chatAvatar.setText(initials(peer));callAvatar.setText(initials(peer));callName.setText(peer);
        peerSubheading.setText(inCall?"Call in progress":"Connected");
        peerSubheading.setContentDescription("Connected via "+(mode.equals("wifi")?"Wi-Fi Direct":"Bluetooth")+". Long press for diagnostics.");
        composer.setEnabled(ready);send.setEnabled(ready);
        boolean active=ready&&callState==3;
        callIcons.setVisibility(active?View.VISIBLE:View.GONE);
        pendingActions.setVisibility(inCall&&!active?View.VISIBLE:View.GONE);
        pendingHangup.setVisibility(inCall&&!active?View.VISIBLE:View.GONE);
        answerButton.setVisibility(CallLayoutState.showAnswer(ready,callState)?View.VISIBLE:View.GONE);
        answerButton.setEnabled(!answering);
        callChatButton.setVisibility(callState==2?View.INVISIBLE:View.VISIBLE);
        callWave.setVisibility(active?View.VISIBLE:View.INVISIBLE);
        callButton.setEnabled(ready);
        paintIcon(callButton,R.drawable.ic_call,inCall?"Return to call":"Voice call",inCall,false);
        paintIcon(hangUpButton,R.drawable.ic_hangup,"End call",false,true);
        paintIcon(pendingHangup,R.drawable.ic_hangup,callState==2?"Decline call":"Cancel call",false,true);
        answerButton.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33000000),round(0xFF169B56,100,0),null));
        answerButton.setImageTintList(ColorStateList.valueOf(Color.WHITE));
        syncForegroundSession();
        paintIcon(muteButton,localMuted?R.drawable.ic_mic_off:R.drawable.ic_mic,localMuted?"Unmute microphone":"Mute microphone",localMuted,false);
        paintIcon(holdButton,localHeld?R.drawable.ic_resume:R.drawable.ic_hold,localHeld?"Resume call":"Hold call",localHeld,false);
        updateMediaIcons();updateCallClock();
        ui.removeCallbacks(callUiTicker);if(active&&callVisible)ui.post(callUiTicker);
        if(newlyReady)chatScroll.post(()->chatScroll.fullScroll(View.FOCUS_DOWN));
        if(callVisible){
            android.view.inputmethod.InputMethodManager keyboard=(android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
            if(keyboard!=null)keyboard.hideSoftInputFromWindow(composer.getWindowToken(),0);
            composer.clearFocus();
        }
    }
    private boolean confirmationSent;
    private String safeName(String value){
        if(value==null||value.trim().isEmpty())return "Nearby device";
        return value.replaceAll("[\\p{Cntrl}\\p{Cf}]","").trim();
    }
    private static final class Nearby {
        final String key,name,detail;final Runnable action;
        Nearby(String k,String n,String d,Runnable a){key=k;name=n;detail=d;action=a;}
    }
    private void renderPeers(){
        if(deviceList==null)return;
        styleButton(wifiButton,mode.equals("wifi")?accent:panel,mode.equals("wifi")?palette.onAccent:fg,mode.equals("wifi")?0:outline);
        styleButton(bluetoothButton,mode.equals("bt")?accent:panel,mode.equals("bt")?palette.onAccent:fg,mode.equals("bt")?0:outline);
        refreshButton.setEnabled(!mode.isEmpty()&&channel==null&&!connecting&&!wifiInvitePending);
        disconnectButton.setEnabled(!mode.isEmpty());
        modeText.setText(mode.isEmpty()?"Connect nearby":mode.equals("wifi")?"Wi-Fi Direct":"Bluetooth");
        if(mode.isEmpty()){
            radarKey="";deviceList.removeAllViews();
            info.setText("Choose the same connection method on both phones. Tap the other phone, accept the request, then enter its 8-digit code. No internet or QR.");
            return;
        }
        if(channel!=null){
            radarKey="";deviceList.removeAllViews();
            info.setText("Private session with "+channel.peerName);return;
        }
        if(pairingCode!=null&&!requestOutgoing){
            radarKey="";deviceList.removeAllViews();
            modeText.setText("Share your pairing code");
            info.setText("Request accepted. Tell the other person this code in person. It is never sent over the connection.");
            TextView code=text(pairingCode,32,fg,true);code.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);code.setLetterSpacing(.10f);code.setGravity(Gravity.CENTER);code.setBackground(round(accentLight,16,0));padding(code,8,20);gap(deviceList,12);deviceList.addView(code);
            return;
        }
        if(connecting||wifiInvitePending){
            radarKey="";deviceList.removeAllViews();modeText.setText("Connecting…");
            info.setText("Connection request in progress"+(selectedName.isEmpty()?"":" • "+selectedName)+". Accept Android prompts and the app request. Code comes next.");return;
        }
        info.setText(recovering?(recoverySender?"Recovering the previously authenticated session. Tap the original phone if it is not selected automatically.":"Waiting for the original phone to reconnect. Do not send a new request."):"Tap a phone to request a connection. The radar shows discovered devices, not their real positions.");
        ArrayList<Nearby> peers=new ArrayList<>();
        if(mode.equals("wifi")){
            for(WifiP2pDevice d:wifiPeers.values()){
                if(d.status==WifiP2pDevice.UNAVAILABLE||d.status==WifiP2pDevice.FAILED)continue;
                peers.add(new Nearby(d.deviceAddress,safeName(d.deviceName),"Wi-Fi Direct",()->connectWifi(d)));
            }
        }else{
            // Recently discovered devices first; paired devices remain available for quick reconnect.
            ArrayList<BluetoothDevice> sorted=new ArrayList<>(btPeers.values());
            sorted.sort((a,b)->{int seen=Boolean.compare(btSeen.contains(b.getAddress()),btSeen.contains(a.getAddress()));return seen!=0?seen:Boolean.compare(lastBtAddress.equals(b.getAddress()),lastBtAddress.equals(a.getAddress()));});
            for(BluetoothDevice d:sorted)try{
                peers.add(new Nearby(d.getAddress(),safeName(d.getName()),btSeen.contains(d.getAddress())?"Discovered nearby":"Previously paired",()->connectBluetooth(d)));
            }catch(SecurityException ignored){}
        }
        int size=Math.max(dp(150),Math.min(getResources().getDisplayMetrics().widthPixels-dp(76),dp(themeId==6?220:themeId==4?260:300)));
        StringBuilder key=new StringBuilder(mode).append(size);
        for(Nearby peer:peers)key.append('|').append(peer.key).append('|').append(peer.name).append('|').append(peer.detail);
        if(key.toString().equals(radarKey))return;
        radarKey=key.toString();deviceList.removeAllViews();
        FrameLayout radar=new FrameLayout(this);
        radar.setBackground(round(palette.radarBg,palette.cardRadius,0));radar.setClipToOutline(true);
        radar.addView(new View(this){
            final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c){
                float cx=getWidth()/2f,cy=getHeight()/2f,r=Math.min(cx,cy)-dp(12);
                if(palette.radarStyle==2){
                    paint.setStyle(Paint.Style.FILL);
                    for(int i=3;i>0;i--){paint.setColor(ThemePalette.blend(palette.radarBg,palette.radarRing,(4-i)*.27f));c.drawCircle(cx,cy,r*i/3,paint);}
                }else{
                    paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(themeId==1?1.6f:1f));paint.setColor(palette.radarRing);
                    for(int i=1;i<=3;i++)c.drawCircle(cx,cy,r*i/3,paint);
                }
                paint.setStyle(Paint.Style.FILL);paint.setColor(accentLight);c.drawCircle(cx,cy,dp(38),paint);
                paint.setShader(new LinearGradient(cx-dp(26),cy-dp(26),cx+dp(26),cy+dp(26),accent,palette.radarEnd,Shader.TileMode.CLAMP));
                c.drawCircle(cx,cy,dp(29),paint);paint.setShader(null);
                paint.setColor(palette.onAccent);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(2));
                c.drawRoundRect(new RectF(cx-dp(8),cy-dp(19),cx+dp(8),cy+dp(2)),dp(4),dp(4),paint);
                paint.setStyle(Paint.Style.FILL);c.drawCircle(cx,cy-dp(2),dp(1),paint);
                paint.setTextAlign(Paint.Align.CENTER);paint.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));paint.setTextSize(dp(10));c.drawText("YOU",cx,cy+dp(16),paint);
            }
        },new FrameLayout.LayoutParams(-1,-1));
        int n=Math.min(size<dp(240)?3:5,peers.size());
        for(int i=0;i<n;i++){
            Nearby peer=peers.get(i);double angle=-Math.PI/2+Math.PI*2*i/n;
            int w=Math.min(dp(94),size/3),h=dp(54);float radius=size*.34f;
            Button b=button(peer.name,false,peer.action);b.setTextSize(11);b.setMaxLines(2);b.setEllipsize(android.text.TextUtils.TruncateAt.END);
            b.setContentDescription("Connect to "+peer.name);padding(b,5,4);
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(w,h);
            lp.leftMargin=Math.max(0,Math.min(size-w,(int)(size/2f+radius*Math.cos(angle)-w/2f)));
            lp.topMargin=Math.max(0,Math.min(size-h,(int)(size/2f+radius*Math.sin(angle)-h/2f)));
            radar.addView(b,lp);
        }
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(size,size);rp.gravity=Gravity.CENTER_HORIZONTAL;rp.topMargin=dp(12);deviceList.addView(radar,rp);
        gap(deviceList,12);
        TextView count=badge(peers.isEmpty()?"LOOKING FOR DEVICES":peers.size()+" DEVICE"+(peers.size()==1?"":"S")+" FOUND");deviceList.addView(count,new LinearLayout.LayoutParams(-2,-2));
        if(peers.isEmpty()){gap(deviceList,8);deviceList.addView(text("Keep both phones on this screen. Open Offline Connect on the other phone.",13,muted,false));}
        else {gap(deviceList,6);for(Nearby peer:peers)peerButton(peer.name+"  •  "+peer.detail,peer.action);}
    }
    private boolean maybeRecoverPeer(){
        if(!recovering||!recoverySender||connecting||wifiInvitePending||channel!=null)return false;
        if(mode.equals("bt")){
            BluetoothDevice d=RecoveryPlan.select(btPeers,peerBtAddress,peerBtName,x->{try{return x.getName();}catch(Exception denied){return null;}});
            if(d!=null){connectBluetooth(d);return true;}
        }else if(mode.equals("wifi")&&wifiConfigured){
            WifiP2pDevice d=RecoveryPlan.select(wifiPeers,peerWifiAddress,peerWifiName,x->x.deviceName);
            if(d!=null&&d.status!=WifiP2pDevice.FAILED&&d.status!=WifiP2pDevice.UNAVAILABLE){connectWifi(d);return true;}
        }
        return false;
    }
    private String transportLabel(){return mode.equals("wifi")?"Wi-Fi Direct":"Bluetooth";}
    private boolean ensureForegroundSession(){
        SecureChannel c=channel;
        if(c==null||!c.verified())return false;
        if(SessionService.owns(this))return true;
        if(!foreground)return false;
        return SessionService.begin(this,"Connected to "+safeName(c.peerName),transportLabel()+" • Offline Connect",
            ()->{reset(true);setStatus("Disconnected");},
            ()->endCall(true,"Call ended"),()->{if(callState==2)endCall(true,"Call declined");});
    }
    private void syncForegroundSession(){
        SecureChannel c=channel;
        if(c!=null&&c.verified()){
            if(!ensureForegroundSession())return;
            String peer=safeName(c.peerName),transport=transportLabel();
            String title=callState==2?"Incoming call from "+peer:callState==3?"Voice call with "+peer:callState==1?"Calling "+peer:"Connected to "+peer;
            SessionService.update(this,title,transport+" • "+(callState==0?"Connected":callState==2?"Incoming call":callState==1?"Calling":"Call in progress"),callState==2,!foreground,callId,callStartedAt);
        }else if(recovering&&SessionService.owns(this)){
            SessionService.update(this,"Offline Connect reconnecting",foreground?"Searching for verified peer":"Reopen app to reconnect",false,!foreground,0,0);
        }
    }
    private void stopRing(){
        if(ring!=null){try{ring.stop();}catch(RuntimeException ignored){}ring=null;}
    }
    private void ringIfVisible(){
        if(!foreground||callState!=2||ring!=null)return;
        try{ring=android.media.RingtoneManager.getRingtone(this,android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE));
            if(ring!=null){if(Build.VERSION.SDK_INT>=28)ring.setLooping(true);ring.play();}
        }catch(RuntimeException ignored){ring=null;}
    }
    private void answerCall(){
        if(callState!=2||!foreground||answering)return;
        final long expected=callId;answering=true;refreshConnection();
        microphone(()->{
            if(callState!=2||callId!=expected||!foreground){answering=false;refreshConnection();return;}
            if(!ensureForegroundSession()){endCall(true,"Background call service unavailable");return;}
            SessionService.enableMicrophone(this,()->foreground,ok->{
                answering=false;
                if(callState!=2||callId!=expected){if(callState==0)SessionService.disableMicrophone(this);return;}
                if(!ok||!foreground){endCall(true,"Microphone service unavailable");return;}
                stopRing();
                if(startVoice())signalCall(SecureChannel.CALL_ACCEPT,expected);
            });
        });
    }
    private void disconnectSession(){
        deliberateClosing=true;forgetRecovery();SecureChannel c=channel;long g=generation;
        if(c==null||!c.verified()){reset(true);setStatus("Disconnected • choose a connection");return;}
        Runnable finish=()->{if(g==generation){reset(true);setStatus("Disconnected • choose a connection");}};
        ui.postDelayed(finish,1000);
        control.execute(()->{try{c.sendEndSession();}catch(Exception ignored){}ui.post(finish);});
    }
    private void forgetRecovery(){
        recovering=false;recoveryToken++;byte[] old=resumeMaster;resumeMaster=null;if(old!=null)Arrays.fill(old,(byte)0);
        peerBtAddress="";peerWifiAddress="";peerBtName="";peerWifiName="";recoveryInitial="";
    }
    private void beginRecovery(String previous,String reason){
        boolean resumeExisting=recovering;
        if(!resumeExisting){recovering=true;recoveryInitial=previous;recoveryRound=0;long token=++recoveryToken;scheduleRecoveryRound(token);}
        stopTransport(true);
        long token=recoveryToken;
        setStatus(reason+" • reconnecting (round "+(recoveryRound+1)+")");
        ui.postDelayed(()->{if(token==recoveryToken&&recovering&&resumeMaster!=null)startRecoveryRadio(token);},1500);
    }
    private void scheduleRecoveryRound(long token){
        ui.postDelayed(()->{
            if(!recovering||token!=recoveryToken)return;
            if(!foreground&&mode.isEmpty()){scheduleRecoveryRound(token);return;}
            if(++recoveryRound>=RecoveryPlan.ROUNDS){reset(true);setStatus("Recovery timed out • connect manually");return;}
            stopTransport(true);setStatus("Switching transport • searching for the verified peer");
            scheduleRecoveryRound(token);ui.postDelayed(()->{if(token==recoveryToken&&recovering)startRecoveryRadio(token);},1500);
        },RecoveryPlan.ROUND_MS);
    }
    private void startRecoveryRadio(long token){
        if(token!=recoveryToken||!recovering||!mode.isEmpty())return;
        String transport=RecoveryPlan.transport(recoveryInitial,recoveryRound);
        // OS permission/visibility prompts are permitted only while foreground.
        if(!foreground){setStatus("Recovery paused • reopen Offline Connect");return;}
        mode=transport;renderPeers();setStatus("Recovering over "+(mode.equals("wifi")?"Wi-Fi Direct":"Bluetooth")+" • select original peer if needed");
        withPermission(transport,()->{if(token==recoveryToken&&recovering&&mode.equals(transport)){if(transport.equals("wifi"))startWifi();else startBluetooth();}});
    }
    private void sendRadioHints(SecureChannel c){
        if(hintsSent)return;hintsSent=true;
        String bluetooth="";try{if(bt!=null){String value=bt.getName();if(value!=null)bluetooth=safeName(value);}}catch(Exception ignored){}
        String wifi=localWifiName,btHint=bluetooth;long g=generation;
        control.execute(()->{try{if(g==generation&&channel==c)c.sendDeviceHints(wifi,btHint);}catch(Exception e){onFailure(g,"Connection hints",e);}});
    }
    private void choosePairing(String transport){
        if(recovering){toast("Cancel recovery with Disconnect before choosing manually.");return;}
        if(channel!=null||connecting||wifiInvitePending){toast("Disconnect the current session first.");return;}
        reset(true);mode=transport;renderPeers();if(transport.equals("wifi"))startWifi();else startBluetooth();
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
        if(req==44){Runnable a=microphoneAction;microphoneAction=null;if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED&&a!=null&&foreground)a.run();else{answering=false;toast("Microphone permission is required for voice calls.");if(callState==2)endCall(true,"Microphone permission denied");}return;}
        if(req!=REQ_PERMISSION)return;
        Runnable action=permissionAction;permissionAction=null;
        for(int r:results)if(r!=PackageManager.PERMISSION_GRANTED){setStatus("Nearby permission denied. Enable it in Android Settings to connect.");return;}
        if(results.length>0&&action!=null)action.run();
    }
    private void registerTransportReceiver(){
        IntentFilter f=new IntentFilter();
        f.addAction(BluetoothDevice.ACTION_FOUND);f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        f.addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION);f.addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION);
        f.addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION);
        f.addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(receiver,f,Context.RECEIVER_EXPORTED);else registerReceiver(receiver,f);registered=true;
    }
    private final BroadcastReceiver receiver=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){
            String a=i.getAction();
            if(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION.equals(a)){
                try{WifiP2pDevice local=i.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_DEVICE);if(local!=null)localWifiName=safeName(local.deviceName);}catch(RuntimeException ignored){}
                return;
            }
            if(BluetoothDevice.ACTION_FOUND.equals(a)&&mode.equals("bt")&&!connecting&&channel==null){
                try{BluetoothDevice d=i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);if(d!=null){btPeers.put(d.getAddress(),d);btSeen.add(d.getAddress());renderPeers();maybeRecoverPeer();}}catch(RuntimeException ignored){}
            }else if(BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(a)&&mode.equals("bt")&&!connecting&&channel==null){
                setStatus("Bluetooth nearby • tap a phone or refresh");renderPeers();maybeRecoverPeer();
            }else if(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION.equals(a)&&mode.equals("wifi"))requestWifiPeers();
            else if(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION.equals(a)&&mode.equals("wifi")){
                requestWifiInfo();
                NetworkInfo ni=i.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO);
                if(ni!=null&&!ni.isConnected()&&channel!=null){long g=generation;ui.postDelayed(()->{if(g==generation&&channel!=null&&p2p!=null)p2p.requestConnectionInfo(p2pChannel,ci->{if(g==generation&&!ci.groupFormed)onFailure(g,"Wi-Fi link",new IOException("Group lost"));});},1500);}
            }else if(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION.equals(a)&&mode.equals("wifi")&&i.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE,0)!=WifiP2pManager.WIFI_P2P_STATE_ENABLED)setStatus("Enable Wi-Fi in Android settings");
        }
    };
    private void startBluetooth(){
        if(bt==null){setStatus("Bluetooth is not supported");return;}
        try{
            if(!bt.isEnabled()){startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),REQ_ENABLE);return;}
            long g=generation;
            for(BluetoothDevice d:bt.getBondedDevices())btPeers.put(d.getAddress(),d);
            renderPeers();
            io.execute(()->listenBluetooth(g));
            if(recovering&&recoverySender&&maybeRecoverPeer())return;
            if(bt.getScanMode()!=BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE)makeVisible();
            else{btVisible=true;scanBluetooth(g);}
        }catch(SecurityException e){setStatus("Bluetooth permission needed");}
    }
    private void scanBluetooth(long g){
        if(g!=generation||!mode.equals("bt")||connecting||channel!=null)return;
        try{
            if(!btVisible||bt.getScanMode()!=BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE){makeVisible();return;}
            if(bt.isDiscovering())return;
            btSeen.clear();btPeers.clear();for(BluetoothDevice d:bt.getBondedDevices())btPeers.put(d.getAddress(),d);
            renderPeers();
            setStatus(bt.startDiscovery()?"Bluetooth • scanning and ready to receive":"Bluetooth • scan not started; paired phones still available");
        }catch(SecurityException e){setStatus("Bluetooth permission needed");}
    }
    private void makeVisible(){
        try{Intent i=new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);i.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION,300);startActivityForResult(i,REQ_VISIBLE);}
        catch(SecurityException e){setStatus("Bluetooth permission needed");}
    }
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(req==REQ_ENABLE&&mode.equals("bt")){if(result==RESULT_OK)startBluetooth();else{reset(true);setStatus("Bluetooth must be enabled");}}
        if(req==REQ_VISIBLE&&mode.equals("bt")){
            if(result>0){btVisible=true;scanBluetooth(generation);}
            else{btVisible=false;setStatus("Allow Bluetooth visibility to discover and receive requests");}
        }
    }
    private void listenBluetooth(long g){
        BluetoothServerSocket server=null;
        try{
            if(g!=generation)return;
            server=bt.listenUsingRfcommWithServiceRecord("Offline Connect v4",SERVICE_UUID);
            if(!installListener(g,server))return;
            BluetoothSocket sock=server.accept();
            if(!claim(g,sock)){sock.close();return;}
            connectingBt=sock.getRemoteDevice();requestOutgoing=false;
            closeQuiet(server);
            ui.post(()->{if(g==generation){try{bt.cancelDiscovery();}catch(Exception ignored){}setStatus("Incoming Bluetooth link • waiting for request");renderPeers();}});
            runChannel(g,sock,sock.getInputStream(),sock.getOutputStream(),false,"Bluetooth");
        }catch(Exception e){if(g==generation&&!requestOutgoing&&!connecting&&channel==null)onFailure(g,"Bluetooth listener",e);}
        finally{closeQuiet(server);}
    }
    private void connectBluetooth(BluetoothDevice d){
        if(!mode.equals("bt")||channel!=null||connecting||(recovering&&!recoverySender))return;
        long g; synchronized(lock){
            if(connecting)return;g=generation;requestOutgoing=true;connecting=true;connectingBt=d;closeQuiet(listener);listener=null;
        }
        selectedName=safeName(d.getName());
        try{bt.cancelDiscovery();}catch(SecurityException ignored){}
        setStatus("Sending Bluetooth request to "+selectedName+" • accept Android pairing if asked");renderPeers();
        io.execute(()->{
            BluetoothSocket sock=null;
            try{
                sock=d.createRfcommSocketToServiceRecord(SERVICE_UUID);
                if(!installPending(g,sock))return;
                BluetoothSocket attempt=sock;Runnable timeout=()->{if(g==generation&&pending==attempt&&channel==null)closeQuiet(attempt);};
                ui.postDelayed(timeout,35000);try{sock.connect();}finally{ui.removeCallbacks(timeout);}
                runChannel(g,sock,sock.getInputStream(),sock.getOutputStream(),true,"Bluetooth");
            }catch(Exception e){closeQuiet(sock);onFailure(g,"Bluetooth request",e);}
        });
    }
    private void rememberBt(BluetoothDevice peer){
        if(peer!=null){lastBtAddress=peer.getAddress();getPreferences(MODE_PRIVATE).edit().putString("lastBtPeer",lastBtAddress).apply();}
    }
    private void startWifi(){
        if(p2p==null||p2pChannel==null||!getPackageManager().hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)){setStatus("Wi-Fi Direct is unavailable on this phone");return;}
        WifiManager wm=(WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);
        if(wm!=null&&!wm.isWifiEnabled()){setStatus("Turn Wi-Fi on in Settings, then retry Wi-Fi Direct");return;}
        LocationManager lm=(LocationManager)getSystemService(LOCATION_SERVICE);
        if(Build.VERSION.SDK_INT>=28&&lm!=null&&!lm.isLocationEnabled()){setStatus("Turn Location on for Wi-Fi Direct discovery, then retry");return;}
        long g=generation;setStatus("Checking Wi-Fi Direct radio…");
        if(Build.VERSION.SDK_INT>=29)try{p2p.requestDeviceInfo(p2pChannel,device->{if(device!=null)localWifiName=safeName(device.deviceName);});}catch(RuntimeException ignored){}
        try{
            p2p.requestConnectionInfo(p2pChannel,ci->{
                if(g!=generation)return;
                if(ci.groupFormed)p2p.removeGroup(p2pChannel,new WifiP2pManager.ActionListener(){
                    public void onSuccess(){if(g==generation)ui.postDelayed(()->beginWifiDiscovery(g),700);}
                    public void onFailure(int reason){if(g==generation)setStatus("Existing Wi-Fi Direct group: "+wifiReason(reason)+". Disconnect in Settings and retry.");}
                });else beginWifiDiscovery(g);
            });
        }catch(RuntimeException e){setStatus("Wi-Fi Direct setup: "+e.getClass().getSimpleName());}
    }
    private void beginWifiDiscovery(long g){
        if(g!=generation||!mode.equals("wifi"))return;
        wifiConfigured=true;refreshWifi(g);pollWifi(g);
    }
    private String wifiReason(int c){return c==WifiP2pManager.BUSY?"radio busy":c==WifiP2pManager.P2P_UNSUPPORTED?"unsupported":c==WifiP2pManager.NO_SERVICE_REQUESTS?"no service requests":"error "+c;}
    private void refreshWifi(long g){
        if(g!=generation||!mode.equals("wifi")||connecting||wifiInvitePending||channel!=null)return;
        if(!wifiConfigured){startWifi();return;}
        try{
            // Standard Wi-Fi P2P device discovery, not DNS-SD. Both phones can receive invitations.
            p2p.discoverPeers(p2pChannel,new WifiP2pManager.ActionListener(){
                public void onSuccess(){if(g==generation&&!connecting&&!wifiInvitePending){setStatus("Wi-Fi Direct • scanning nearby phones");requestWifiPeers();}}
                public void onFailure(int reason){if(g==generation&&!connecting&&!wifiInvitePending){setStatus("Wi-Fi scan: "+wifiReason(reason)+" • retrying");ui.postDelayed(()->refreshWifi(g),2500);}}
            });
        }catch(RuntimeException e){setStatus("Wi-Fi scan: "+e.getClass().getSimpleName());}
    }
    private void requestWifiPeers(){
        long g=generation;
        try{p2p.requestPeers(p2pChannel,peers->{if(g!=generation||!mode.equals("wifi"))return;wifiPeers.clear();for(WifiP2pDevice d:peers.getDeviceList())wifiPeers.put(d.deviceAddress,d);if(!connecting&&!wifiInvitePending&&channel==null){renderPeers();maybeRecoverPeer();}});}
        catch(RuntimeException e){setStatus("Wi-Fi peers: "+e.getClass().getSimpleName());}
    }
    private void connectWifi(WifiP2pDevice device){
        if(!mode.equals("wifi")||!wifiConfigured||connecting||channel!=null||wifiInvitePending||(recovering&&!recoverySender))return;
        wifiInvitePending=true;requestOutgoing=true;wifiInviteTime=SystemClock.elapsedRealtime();selectedName=safeName(device.deviceName);currentWifiAddress=device.deviceAddress;currentWifiName=selectedName;long g=generation;
        WifiP2pConfig config=new WifiP2pConfig();config.deviceAddress=device.deviceAddress;config.wps.setup=WpsInfo.PBC;config.groupOwnerIntent=-1;
        setStatus("Wi-Fi request sent to "+selectedName+" • accept Android invitation");renderPeers();
        try{
            // connect() stops discovery itself. Avoid asynchronous stop/connect race.
            p2p.connect(p2pChannel,config,new WifiP2pManager.ActionListener(){
                public void onSuccess(){if(g==generation)requestWifiInfo();}
                public void onFailure(int code){if(g==generation&&!connecting){wifiInvitePending=false;requestOutgoing=false;setStatus("Wi-Fi invitation failed: "+wifiReason(code));renderPeers();ui.postDelayed(()->refreshWifi(g),1500);}}
            });
        }catch(RuntimeException e){wifiInvitePending=false;requestOutgoing=false;setStatus("Wi-Fi invitation: "+e.getClass().getSimpleName());renderPeers();}
    }
    private void pollWifi(long g){
        if(g!=generation||!mode.equals("wifi"))return;
        if(wifiInvitePending&&!connecting&&channel==null&&SystemClock.elapsedRealtime()-wifiInviteTime>45000){
            wifiInvitePending=false;requestOutgoing=false;p2p.cancelConnect(p2pChannel,null);setStatus("Wi-Fi invitation timed out • retry and accept the Android prompt");renderPeers();if(recovering){onFailure(g,"Wi-Fi invitation",new IOException("Timed out"));return;}ui.postDelayed(()->refreshWifi(g),1000);
        }
        requestWifiInfo();
        if(!connecting&&!wifiInvitePending&&channel==null){requestWifiPeers();if(++scanCount%12==0)refreshWifi(g);}
        ui.postDelayed(()->pollWifi(g),1500);
    }
    private void requestWifiInfo(){
        if(p2p==null||p2pChannel==null||!mode.equals("wifi")||!wifiConfigured)return;
        long g=generation;
        try{p2p.requestConnectionInfo(p2pChannel,info->{
            if(g!=generation||!info.groupFormed||wifiStarting||connecting||channel!=null)return;
            // Both sides can become group owner. The request sender is independent of socket role.
            if(!info.isGroupOwner&&info.groupOwnerAddress==null)return;
            wifiStarting=true;connecting=true;wifiInvitePending=false;
            p2p.requestGroupInfo(p2pChannel,group->{
                if(g!=generation)return;
                String iface=group==null?null:group.getInterface();
                if(group!=null){
                    WifiP2pDevice candidate=!info.isGroupOwner?group.getOwner():group.getClientList().size()==1?group.getClientList().iterator().next():null;
                    if(candidate!=null){currentWifiAddress=candidate.deviceAddress;currentWifiName=safeName(candidate.deviceName);}
                    if(info.isGroupOwner&&group.getOwner()!=null)localWifiName=safeName(group.getOwner().deviceName);
                }
                setStatus(info.isGroupOwner?"Wi-Fi group formed • waiting for peer socket":"Wi-Fi group formed • opening peer socket");renderPeers();
                if(info.isGroupOwner)io.execute(()->listenWifi(g,iface,info.groupOwnerAddress));
                else io.execute(()->connectWifiSocket(g,info.groupOwnerAddress,iface));
            });
        });}catch(RuntimeException e){setStatus("Wi-Fi group: "+e.getClass().getSimpleName());}
    }
    private InetAddress wifiLocal(String iface)throws SocketException{
        NetworkInterface nic=iface==null?null:NetworkInterface.getByName(iface);
        // Some Android builds omit group info briefly; inspect only P2P-named interfaces.
        if(nic==null){
            Enumeration<NetworkInterface> interfaces=NetworkInterface.getNetworkInterfaces();
            while(interfaces!=null&&interfaces.hasMoreElements()){
                NetworkInterface candidate=interfaces.nextElement();
                if(candidate.getName().toLowerCase(Locale.ROOT).contains("p2p")&&candidate.isUp()){
                    InetAddress address=ipv4(candidate);if(address!=null)return address;
                }
            }return null;
        }
        return ipv4(nic);
    }
    private InetAddress ipv4(NetworkInterface nic){
        for(Enumeration<InetAddress> e=nic.getInetAddresses();e.hasMoreElements();){
            InetAddress a=e.nextElement();if(a instanceof Inet4Address&&!a.isLoopbackAddress()&&!a.isLinkLocalAddress())return a;
        }return null;
    }
    private InetAddress waitWifiLocal(long g,String iface)throws Exception{
        // DHCP/interface setup may lag behind the group-formed callback on some phones.
        for(int i=0;i<20&&g==generation;i++){InetAddress a=wifiLocal(iface);if(a!=null)return a;Thread.sleep(300);}
        return null;
    }
    private void listenWifi(long g,String iface,InetAddress owner){
        ServerSocket server=null;
        try{
            InetAddress local=waitWifiLocal(g,iface);if(g!=generation)return;
            if(local==null&&owner instanceof Inet4Address&&!owner.isLoopbackAddress()&&NetworkInterface.getByInetAddress(owner)!=null)local=owner;
            if(local==null)throw new IOException("Wi-Fi group has no local IPv4 address; retry");
            server=new ServerSocket();server.setReuseAddress(true);server.bind(new InetSocketAddress(local,PORT));server.setSoTimeout(45000);
            if(!installListener(g,server))return;
            Socket sock=server.accept();if(!installPending(g,sock))return;
            closeQuiet(server);sock.setKeepAlive(true);sock.setTcpNoDelay(true);
            runChannel(g,sock,sock.getInputStream(),sock.getOutputStream(),false,"Wi-Fi Direct");
        }catch(Exception e){onFailure(g,"Wi-Fi group socket",e);}finally{closeQuiet(server);}
    }
    private void connectWifiSocket(long g,InetAddress address,String iface){
        Exception last=null;
        for(int i=0;i<15&&g==generation;i++){
            Socket sock=new Socket();
            try{
                if(!installPending(g,sock))return;
                InetAddress local=wifiLocal(iface);if(local!=null)sock.bind(new InetSocketAddress(local,0));
                sock.connect(new InetSocketAddress(address,PORT),2000);sock.setKeepAlive(true);sock.setTcpNoDelay(true);
                runChannel(g,sock,sock.getInputStream(),sock.getOutputStream(),true,"Wi-Fi Direct");return;
            }catch(Exception e){last=e;closeQuiet(sock);try{Thread.sleep(700);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();return;}}
        }
        if(last!=null)onFailure(g,"Wi-Fi peer socket",last);
    }
    private String consent(long g,String peer,boolean outgoing)throws Exception{
        CompletableFuture<String> decision=new CompletableFuture<>();pairDecision=decision;
        ui.post(()->{
            if(g!=generation||isFinishing()){decision.complete(null);return;}
            selectedName=peer;renderPeers();
            if(outgoing){
                setStatus("Request accepted • enter the other phone's 8-digit code");
                EditText input=new EditText(this);input.setSingleLine(true);input.setInputType(InputType.TYPE_CLASS_NUMBER);
                input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8)});input.setHint("00000000");input.setTextSize(28);input.setTypeface(Typeface.MONOSPACE);input.setGravity(Gravity.CENTER);input.setTextColor(fg);input.setHintTextColor(muted);input.setBackground(round(accentLight,16,0));padding(input,12,16);
                LinearLayout codeBox=vertical();padding(codeBox,24,12);codeBox.addView(input,new LinearLayout.LayoutParams(-1,-2));
                pairDialog=dialog().setTitle("Enter 8-digit code").setMessage(peer+" accepted your request. Ask them for the code displayed on their screen.")
                    .setView(codeBox).setNegativeButton("Cancel",(d,w)->decision.complete(null)).setPositiveButton("Connect",null).setOnCancelListener(d->decision.complete(null)).create();
                pairDialog.setOnShowListener(d->pairDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                    String code=input.getText().toString();if(!JoinCode.valid(code)){input.setError("Enter all 8 digits");return;}pairDialog.dismiss();decision.complete(code);
                }));pairDialog.show();
            }else{
                setStatus("Incoming connection request");
                pairDialog=dialog().setTitle("Connection request").setMessage(peer+" wants to connect. Accept only if this is the person you expect. Their name is not verified yet.")
                    .setNegativeButton("Decline",(d,w)->decision.complete(null)).setOnCancelListener(d->decision.complete(null))
                    .setPositiveButton("Accept",(d,w)->{if(g!=generation){decision.complete(null);return;}pairingCode=JoinCode.create();renderPeers();setStatus("Request accepted • share the code shown");decision.complete(pairingCode);}).create();pairDialog.show();
            }
        });
        try{return decision.get(65,TimeUnit.SECONDS);}finally{if(pairDecision==decision)pairDecision=null;}
    }
    private boolean installListener(long g,Closeable c){synchronized(lock){if(g!=generation||channel!=null||(mode.equals("bt")&&connecting)){closeQuiet(c);return false;}listener=c;return true;}}
    private boolean installPending(long g,Closeable c){synchronized(lock){if(g!=generation){closeQuiet(c);return false;}pending=c;return true;}}
    private boolean claim(long g,Closeable c){synchronized(lock){if(g!=generation||connecting||channel!=null)return false;connecting=true;pending=c;return true;}}
    private void runChannel(long g,Closeable socket,InputStream in,OutputStream out,boolean initiator,String label){
        SecureChannel session=null;
        // A stalled peer cannot hold an unverified connection indefinitely.
        Runnable timeout=()->{if(g==generation&&(channel==null||!channel.verified()))closeQuiet(socket);};
        ui.postDelayed(timeout,150000);
        try{
            if(g!=generation)throw new IOException("Connection cancelled");
            final boolean resuming=recovering;
            byte[] master=resuming?resumeMaster:null;
            if(resuming&&master==null)throw new IOException("Recovery cancelled");
            byte[] fresh=ResumeHandshake.negotiate(in,out,initiator,master==null?null:master.clone());
            if(g!=generation)throw new IOException("Connection cancelled");
            if(resuming){if(fresh==null)throw new IOException("Recovery authentication missing");session=SecureChannel.openWithSecret(in,out,socket,initiator,nickname,fresh);Arrays.fill(fresh,(byte)0);}
            else{
                String code=PairRequest.negotiate(in,out,requestOutgoing,nickname,(peer,outgoing)->consent(g,peer,outgoing));
                if(g!=generation||!JoinCode.valid(code))throw new IOException("Code unavailable");
                session=SecureChannel.openWithCode(in,out,socket,initiator,nickname,code);
            }
            session.confirm();
            synchronized(lock){if(g!=generation){session.close();return;}channel=session;pending=null;connecting=false;}
            SecureChannel current=session;
            ui.post(()->{if(g!=generation)return;confirmationSent=false;hintsSent=false;if(!resuming){chat.clear();chatList.removeAllViews();showEmptyChat();}
                status.setText(label+" connected • authenticating");renderPeers();refreshConnection();});
            while(g==generation){
                SecureChannel.Event e=session.read();
                if(e.type==SecureChannel.CALL_AUDIO){VoiceAudio audio=voice;if(g==generation&&channel==current&&activeVoiceId==e.callId&&audio!=null)audio.receive(e.audio);continue;}
                ui.post(()->{
                    if(g!=generation||channel!=current)return;
                    if(e.type==SecureChannel.READY){showVerified(current,label);}
                    else if(e.type==SecureChannel.TEXT){addBubble(current.peerName,e.text,true,false,messageTime());}
                    else if(e.type==SecureChannel.DEVICE_HINTS){String[] hints=e.text.split("\\n",-1);if(hints.length==2){if(!hints[0].isEmpty())peerWifiName=safeName(hints[0]);if(!hints[1].isEmpty())peerBtName=safeName(hints[1]);}}
                    else if(e.type==SecureChannel.SESSION_END){reset(true);setStatus("Peer disconnected");}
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
        if(c.verified()){
            boolean recovered=recovering;
            if(!recovered&&resumeMaster==null){resumeMaster=c.recoveryKey();recoverySender=requestOutgoing;sessionStart=SystemClock.elapsedRealtime();}
            if(mode.equals("bt")){
                rememberBt(connectingBt);
                if(connectingBt!=null)try{peerBtAddress=connectingBt.getAddress();peerBtName=safeName(connectingBt.getName());}catch(RuntimeException ignored){}
            }else{if(!currentWifiAddress.isEmpty())peerWifiAddress=currentWifiAddress;if(!currentWifiName.isEmpty())peerWifiName=currentWifiName;}
            recovering=false;recoveryToken++;pairingCode=null;sendRadioHints(c);
            String result=(recovered?"Reconnected":"Connected")+" • "+c.peerName+" • "+label;
            status.setText(result);logStage(result);if(recovered)toast("Reconnected. Start a new call if needed.");
            verifyPanel.setVisibility(View.GONE);renderPeers();
        }
        else status.setText("Authenticating join code…");
        refreshConnection();
    }
    private void sendText(){
        SecureChannel c=channel;if(c==null||!c.verified())return;
        final long g=generation;String msg=composer.getText().toString();if(!ChatText.hasContent(msg)){toast("Write a message first");return;}
        if(!ChatText.fits(msg)){toast("Message is too long");return;}
        composer.setText("");
        control.execute(()->{try{c.sendText(msg);ui.post(()->{if(g==generation&&channel==c)addBubble("You",msg,true,true,messageTime());});}
            catch(Exception e){ui.post(()->{if(g==generation&&composer.getText().length()==0)composer.setText(msg);});onFailure(g,"Message send",e);}});
    }
    private void microphone(Runnable action){
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED){action.run();return;}
        microphoneAction=action;requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},44);
    }
    private void callClicked(){
        if(callState!=0){endCall(true,"Call ended");return;}
        SecureChannel c=channel;if(c==null||!c.verified()||!foreground)return;
        if(answering)return;
        microphone(()->{
            if(channel!=c||!c.verified()||callState!=0||!foreground)return;
            if(!ensureForegroundSession()){toast("Background call service unavailable");return;}
            answering=true;
            SessionService.enableMicrophone(this,()->foreground,ok->{
                answering=false;
                if(channel!=c||!c.verified()||callState!=0||!foreground||!ok){if(callState==0)SessionService.disableMicrophone(this);if(!ok)toast("Microphone service unavailable");return;}
                long id;do{id=new java.security.SecureRandom().nextLong();}while(id==0);
                callId=id;callState=1;chatDuringCall=false;refreshConnection();setStatus("Calling "+c.peerName+"…");signalCall(SecureChannel.CALL_OFFER,id);
                long expected=id;ui.postDelayed(()->{if(callId==expected&&callState==1)endCall(true,"No answer");},30000);
            });
        });
    }
    private void updateMediaIcons(){
        VoiceAudio audio=voice;
        boolean active=channel!=null&&channel.verified()&&callState==3&&audio!=null;
        boolean speaker=active&&audio.isSpeaker(),ptt=active&&audio.isPushToTalk(),talking=ptt&&audio.isTalking();
        if(proximity!=null)proximity.update(active&&foreground,speaker);
        talkButton.setVisibility(ptt?View.VISIBLE:View.GONE);talkButton.setEnabled(ptt&&!localHeld&&!remoteHeld&&!localMuted);
        paintIcon(speakerButton,R.drawable.ic_speaker,speaker?"Turn speakerphone off":"Turn speakerphone on",speaker,false);
        paintIcon(volumeButton,R.drawable.ic_volume,"Call volume",false,false);
        paintIcon(walkieButton,R.drawable.ic_walkie,ptt?"Return to voice call":"Walkie-talkie mode",ptt,false);
        paintIcon(talkButton,R.drawable.ic_mic,"Hold to talk",talking,false);
        callStatus.setText(localHeld&&remoteHeld?"Both on hold":localHeld?"On hold":remoteHeld?"Peer put call on hold":localMuted?"Microphone muted":ptt?(talking?"Transmitting":"Hold microphone to talk"):"");callStatus.setVisibility(callStatus.getText().length()==0?View.GONE:View.VISIBLE);
    }
    private void toggleSpeaker(){
        VoiceAudio audio=voice;if(callState!=3||audio==null)return;
        if(!audio.setSpeaker(!audio.isSpeaker()))toast("Speaker route unavailable on this phone");
        updateMediaIcons();ui.postDelayed(()->{if(voice==audio)updateMediaIcons();},500);
    }
    private void showCallVolume(){
        VoiceAudio audio=voice;if(callState!=3||audio==null)return;
        LinearLayout box=vertical();padding(box,24,14);TextView pct=text(Math.round(audio.getVolume()*100)+"%",18,fg,true);pct.setGravity(Gravity.CENTER);box.addView(pct);
        SeekBar bar=new SeekBar(dialog().getContext());bar.setProgressTintList(ColorStateList.valueOf(accent));bar.setThumbTintList(ColorStateList.valueOf(accent));bar.setMax(100);bar.setProgress(Math.round(audio.getVolume()*100));box.addView(bar);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}public void onProgressChanged(SeekBar b,int value,boolean fromUser){pct.setText(value+"%");if(voice==audio)audio.setVolume(value/100f);}});
        dialog().setTitle("Call volume").setView(box).setPositiveButton("Done",null).show();
    }
    private void toggleWalkie(){
        VoiceAudio audio=voice;if(callState!=3||audio==null)return;
        boolean enable=!audio.isPushToTalk();audio.setTalking(false);audio.setPushToTalk(enable);
        if(enable)signalCall(SecureChannel.CALL_PTT_ON,callId);
        else toast("Voice call mode. Your peer can leave walkie-talkie mode separately.");
        updateMediaIcons();
    }
    private void toggleMute(){
        if(callState!=3||voice==null)return;
        localMuted=!localMuted;applyMediaControls();
    }
    private void toggleHold(){
        if(callState!=3||voice==null)return;
        localHeld=!localHeld;applyMediaControls();
        signalCall(localHeld?SecureChannel.CALL_HOLD:SecureChannel.CALL_RESUME,callId);
    }
    private void applyMediaControls(){
        VoiceAudio audio=voice;if(audio!=null)audio.setControls(localMuted,localHeld,remoteHeld);
        refreshConnection();
    }
    private void signalCall(int type,long id){
        SecureChannel c=channel;long g=generation;if(c==null||id==0)return;
        control.execute(()->{try{if(g==generation&&channel==c)c.sendCall(type,id,null);}catch(Exception e){onFailure(g,"Voice call",e);}});
    }
    private void handleCallEvent(SecureChannel.Event e){
        if(e.type==SecureChannel.CALL_OFFER){
            if(!CallLayoutState.acceptIncomingOffer(channel!=null&&channel.verified(),callState)){signalCall(SecureChannel.CALL_END,e.callId);return;}
            callId=e.callId;callState=2;chatDuringCall=false;answering=false;
            if(Build.VERSION.SDK_INT>=27){setShowWhenLocked(true);setTurnScreenOn(true);}
            refreshConnection();ringIfVisible();
            ui.postDelayed(()->{if(callId==e.callId&&callState==2)endCall(true,"Missed call");},30000);
        }else if(e.callId==callId&&callId!=0){
            if(e.type==SecureChannel.CALL_ACCEPT&&callState==1)startVoice();
            else if(e.type==SecureChannel.CALL_END)endCall(false,"Remote call ended");
            else if(callState==3&&e.type==SecureChannel.CALL_PTT_ON&&voice!=null){voice.setTalking(false);voice.setPushToTalk(true);updateMediaIcons();toast("Peer enabled walkie-talkie mode");}
            else if(callState==3&&(e.type==SecureChannel.CALL_HOLD||e.type==SecureChannel.CALL_RESUME)){
                remoteHeld=e.type==SecureChannel.CALL_HOLD;applyMediaControls();
            }
        }
    }
    private boolean startVoice(){
        SecureChannel c=channel;long id=callId,g=generation;
        if(!CallLayoutState.canStartAudio(c!=null&&c.verified(),SessionService.microphoneReady(this),checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)){endCall(true,"Call unavailable");return false;}
        try{
            VoiceAudio audio=new VoiceAudio((AudioManager)getSystemService(AUDIO_SERVICE),data->{
                if(g==generation&&activeVoiceId==id&&channel==c)c.sendCall(SecureChannel.CALL_AUDIO,id,data);
            },()->ui.post(()->{if(g==generation&&callId==id)endCall(true,"Audio unavailable");}));
            localMuted=false;localHeld=false;remoteHeld=false;voice=audio;activeVoiceId=id;audio.start();callState=3;callStartedAt=SystemClock.elapsedRealtime();chatDuringCall=false;
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);refreshConnection();setStatus("Voice call • "+c.peerName+" • "+(mode.equals("wifi")?"Wi-Fi Direct":"Bluetooth"));return true;
        }catch(RuntimeException error){endCall(true,"Could not start microphone or speaker");return false;}
    }
    private void endCall(boolean notifyPeer,String reason){
        long id=callId;callId=0;callState=0;callStartedAt=0;chatDuringCall=false;waveLevel=0;ui.removeCallbacks(callUiTicker);localMuted=false;localHeld=false;remoteHeld=false;microphoneAction=null;activeVoiceId=0;
        answering=false;stopRing();
        if(Build.VERSION.SDK_INT>=27){setShowWhenLocked(false);setTurnScreenOn(false);}
        if(proximity!=null)proximity.close();
        VoiceAudio audio=voice;voice=null;if(audio!=null)audio.close();
        SessionService.disableMicrophone(this);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if(notifyPeer&&id!=0)signalCall(SecureChannel.CALL_END,id);
        if(id!=0&&reason!=null){if(channel!=null&&channel.verified()){setStatus(reason+" • connected to "+channel.peerName);toast(reason);}else setStatus(reason);}
        if(callButton!=null)refreshConnection();
    }
    @Override public void onConfigurationChanged(Configuration config){super.onConfigurationChanged(config);buildUi();}
    @Override protected void onStart(){
        super.onStart();foreground=true;
        if(recovering&&mode.isEmpty())startRecoveryRadio(recoveryToken);
        if(callButton!=null)refreshConnection();ringIfVisible();
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED&&!getPreferences(MODE_PRIVATE).getBoolean("notificationAsked",false)){
            getPreferences(MODE_PRIVATE).edit().putBoolean("notificationAsked",true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},45);
        }
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);setIntent(intent);
        if(intent.getBooleanExtra("notificationCall",false)&&callState!=0&&intent.getLongExtra("notificationCallId",0)==callId){chatDuringCall=false;refreshConnection();}
    }
    @Override public void onWindowFocusChanged(boolean hasFocus){super.onWindowFocusChanged(hasFocus);if(!hasFocus&&voice!=null){voice.setTalking(false);if(talkButton!=null)updateMediaIcons();}}
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        if(proximity!=null&&proximity.shouldBlockTouch(event))return true;
        return super.dispatchTouchEvent(event);
    }
    @Override protected void onStop(){
        foreground=false;stopRing();ui.removeCallbacks(callUiTicker);
        if(proximity!=null)proximity.close();if(voice!=null)voice.setTalking(false);
        syncForegroundSession();super.onStop();
    }
    private static String messageTime(){return new java.text.SimpleDateFormat("HH:mm",Locale.getDefault()).format(new Date());}
    private void showEmptyChat(){
        TextView t=text("Messages stay in this private session",12,muted,false);t.setGravity(Gravity.CENTER);padding(t,8,12);chatList.addView(t,new LinearLayout.LayoutParams(-1,-2));
    }
    private GradientDrawable bubbleBackground(boolean mine){
        GradientDrawable d=new GradientDrawable();
        int color=mine?accent:(themeId==1?panel:accentLight);
        if(themeId==2)d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{color,ThemePalette.blend(color,panel,.13f)});
        else d.setColor(color);
        float r=dp(themeId==4||themeId==6?14:20),tail=dp(5);
        d.setCornerRadii(mine?new float[]{r,r,r,r,tail,tail,r,r}:new float[]{r,r,r,r,r,r,tail,tail});
        if(themeId==2)d.setStroke(dp(1),outline);
        return d;
    }
    private void addBubble(String who,String msg,boolean store,boolean mine,String time){
        if(msg==null)return;
        if(store){chat.add(new String[]{who,msg,Boolean.toString(mine),time});if(chat.size()==1)chatList.removeAllViews();if(chat.size()>200){chat.remove(0);if(chatList.getChildCount()>0)chatList.removeViewAt(0);}}
        int bodyColor=mine?palette.onAccent:fg;
        LinearLayout row=horizontal();row.setGravity(mine?Gravity.END:Gravity.START);
        LinearLayout bubble=vertical();bubble.setBackground(bubbleBackground(mine));padding(bubble,14,10);
        TextView content=text(msg,16,bodyColor,false);
        content.setVisibility(View.VISIBLE);content.setTextColor(bodyColor);content.setText(msg,TextView.BufferType.NORMAL);
        content.setSingleLine(false);content.setHorizontallyScrolling(false);content.setMaxLines(Integer.MAX_VALUE);
        content.setGravity(Gravity.START|Gravity.TOP);content.setIncludeFontPadding(true);content.setLineSpacing(dp(2),1f);content.setTextIsSelectable(false);content.setLongClickable(true);
        content.setOnLongClickListener(v->{
            android.content.ClipboardManager clips=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
            if(clips!=null){clips.setPrimaryClip(ClipData.newPlainText("Offline Connect message",msg));toast("Message copied");return true;}return false;
        });
        bubble.addView(content,new LinearLayout.LayoutParams(-1,-2));gap(bubble,3);
        TextView stamp=text(time,11,bodyColor,false);stamp.setGravity(Gravity.END);bubble.addView(stamp,new LinearLayout.LayoutParams(-1,-2));
        // Measure text, not the selectable TextView itself: fixed actual dimensions
        // retain the v0.8 blank-message repair, while short messages wrap snugly.
        int available=chatList.getWidth()-chatList.getPaddingLeft()-chatList.getPaddingRight();
        if(available<=0)available=getResources().getDisplayMetrics().widthPixels-dp(36);
        int max=Math.max(dp(108),Math.min(dp(420),(int)(available*.84f)));
        float target=0;for(String line:msg.split("\n",-1))target=Math.max(target,content.getPaint().measureText(line));
        int width=CallLayoutState.bubbleWidth(available,dp(96),max,target+dp(32));
        row.addView(bubble,new LinearLayout.LayoutParams(width,-2));
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);rp.topMargin=dp(9);rp.bottomMargin=dp(3);chatList.addView(row,rp);
        if(store&&chatScroll!=null&&chatHeader.getVisibility()==View.VISIBLE)chatScroll.post(()->chatScroll.fullScroll(View.FOCUS_DOWN));
    }
    @Override public void onBackPressed(){
        if(callState==2){moveTaskToBack(true);return;}
        if(callState!=0){if(chatDuringCall)moveTaskToBack(true);else showChatWhileCalling();return;}
        if(CallLayoutState.keepTask(channel!=null&&channel.verified(),recovering)){moveTaskToBack(true);return;}
        super.onBackPressed();
    }
    private void onFailure(long g,String where,Exception e){
        ui.post(()->{if(g!=generation||isFinishing())return;
            String problem=where+" ended ("+(e instanceof SecurityException?"permission needed":e instanceof java.security.GeneralSecurityException?"authentication failed":e instanceof java.net.SocketTimeoutException||e instanceof TimeoutException?"connection timed out":e instanceof IOException&&e.getMessage()!=null?safeName(e.getMessage()):e.getClass().getSimpleName())+")";
            logStage(problem);
            if(!deliberateClosing&&autoRecovery&&resumeMaster!=null&&!mode.isEmpty()){beginRecovery(mode,problem);return;}
            reset(true);setStatus(problem+" • scan again");renderPeers();refreshConnection();});
    }
    private void reset(boolean removeGroup){forgetRecovery();deliberateClosing=false;stopTransport(removeGroup);SessionService.finish(this);}
    private void stopTransport(boolean removeGroup){
        endCall(false,null);
        synchronized(lock){generation++;connecting=false;closeQuiet(channel);channel=null;closeQuiet(pending);pending=null;closeQuiet(listener);listener=null;}
        CompletableFuture<String> decision=pairDecision;pairDecision=null;if(decision!=null)decision.complete(null);
        if(pairDialog!=null){pairDialog.dismiss();pairDialog=null;}
        hintsSent=false;currentWifiAddress="";currentWifiName="";wifiStarting=false;wifiConfigured=false;btVisible=false;connectingBt=null;confirmationSent=false;wifiInvitePending=false;pairingCode=null;requestOutgoing=false;selectedName="";scanCount=0;btSeen.clear();
        if(bt!=null)try{bt.cancelDiscovery();}catch(Exception ignored){}
        if(p2p!=null&&p2pChannel!=null&&mode.equals("wifi"))try{p2p.stopPeerDiscovery(p2pChannel,null);p2p.clearLocalServices(p2pChannel,null);p2p.clearServiceRequests(p2pChannel,null);if(removeGroup){p2p.cancelConnect(p2pChannel,null);p2p.removeGroup(p2pChannel,null);}}catch(Exception ignored){}
        mode="";btPeers.clear();wifiPeers.clear();if(deviceList!=null){renderPeers();refreshConnection();}if(!recovering)SessionService.finish(this);
    }
    private static void closeQuiet(Closeable c){if(c!=null)try{c.close();}catch(Exception ignored){}}
    @Override protected void onDestroy(){reset(true);if(registered)try{unregisterReceiver(receiver);}catch(Exception ignored){};io.shutdownNow();control.shutdownNow();super.onDestroy();}
}
