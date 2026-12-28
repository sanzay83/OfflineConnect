(() => {
'use strict';
const $=id=>document.getElementById(id), enc=new TextEncoder(), dec=new TextDecoder(), MAX_FILE=10*1024*1024, CHUNK=16384, MAX_CODE=65536, OFFER_WAIT_MS=180000, CONNECT_WAIT_MS=90000, GATHER_WAIT_MS=15000;
const visible=(id,yes)=>$(id).hidden=!yes;
let pc=null, dc=null, generation=0, role='', offer=null, answer=null, localVerified=false, peerVerified=false, peerName='Peer', localName='My device', fingerprint='', currentOutput='', incoming=null, outgoing=null, connectionTimer=null, objectURLs=[], messageChain=Promise.resolve(), ready=false, lastReport='', localIPv4='', phase='idle';
function getPref(key,fallback){try{return localStorage.getItem('oc-web-'+key)||fallback}catch{return fallback}}
function setPref(key,value){try{localStorage.setItem('oc-web-'+key,value)}catch{}}
let dark=getPref('theme',matchMedia('(prefers-color-scheme: dark)').matches?'dark':'light')==='dark';
const palettes=['material','neon','glass','ocean','sunset','slate'];
let palette=getPref('palette','material');if(!palettes.includes(palette))palette='material';
$('palette').value=palette;
$('palette').onchange=()=>{palette=$('palette').value;if(!palettes.includes(palette))palette='material';setPref('palette',palette);theme()};
function theme(){document.documentElement.dataset.theme=dark?'dark':'light';document.documentElement.dataset.palette=palette;$('theme').textContent=dark?'Light':'Dark'}
$('theme').onclick=()=>{dark=!dark;setPref('theme',dark?'dark':'light');theme()};theme();
$('nickname').value=getPref('nickname','My device');
$('nickname').onchange=()=>setPref('nickname',$('nickname').value.trim().slice(0,40)||'My device');
function status(main,detail='',kind=''){$('status').textContent=main;if(ready){$('chatSubtitle').textContent=kind==='error'?main+' · '+detail:main==='Verified connection'?'● Connected · Local Wi-Fi':main+' · '+detail;$('chatSubtitle').title=detail;}$('statusDetail').textContent=detail;$('statusDot').className='statusdot'+(kind?' '+kind:'')}
function error(message){status('Connection issue',message,'error')}
function friendly(e){const msg=e instanceof Error?e.message:String(e);return /network is down/i.test(msg)?'This browser does not allow WebRTC while the network is down. Connect both devices to the same Wi-Fi or hotspot, keep Wi-Fi enabled, and try Chrome or Edge.':msg}
function candidateSummary(sdp){const out={udp:0,tcp:0,mdns:0,ip:0};for(const line of (sdp||'').split(/\r?\n/)){if(!line.startsWith('a=candidate:'))continue;const a=line.trim().split(/\s+/);if(a[2]==='udp')out.udp++;if(a[2]==='tcp')out.tcp++;if(/\.local\.?$/i.test(a[4]||''))out.mdns++;else out.ip++;}return out}
function reportReason(reason){const r=String(reason).toLowerCase();if(!r)return 'none';if(r.includes('candidate'))return 'local candidate issue';if(r.includes('timed out')||r.includes('could not open'))return 'local connection timeout';if(r.includes('failed')||r.includes('interrupted'))return 'connection failure';if(r.includes('code')||r.includes('description'))return 'pairing code issue';if(r.includes('permission')||r.includes('browser'))return 'browser or permission issue';return 'other status'}
function connectionReport(reason=''){return JSON.stringify({version:'0.4.2',phase,role:role||'none',iceGathering:pc?.iceGatheringState||'none',iceConnection:pc?.iceConnectionState||'none',connection:pc?.connectionState||'none',local: candidateSummary((role==='create'?offer:answer)?.sdp||pc?.localDescription?.sdp),remote:candidateSummary((role==='create'?answer:offer)?.sdp),manualLocalAddress:!!localIPv4,channel:dc?.readyState||'none',reason:reportReason(reason)},null,2)}
function newFatal(message){lastReport=connectionReport(message);reset(false);error(message)}
function base64(bytes){let text='';for(let i=0;i<bytes.length;i+=16384)text+=String.fromCharCode(...bytes.subarray(i,i+16384));return btoa(text).replace(/=/g,'').replace(/\+/g,'-').replace(/\//g,'_')}
function unbase64(s){if(!/^[a-zA-Z0-9_-]+$/.test(s))throw Error('Invalid code characters');return Uint8Array.from(atob(s.replace(/-/g,'+').replace(/_/g,'/')),c=>c.charCodeAt(0))}
async function transform(bytes,klass,max){const stream=new Blob([bytes]).stream().pipeThrough(new klass('deflate'));const reader=stream.getReader(),parts=[];let size=0;try{while(true){const {done,value}=await reader.read();if(done)break;size+=value.length;if(size>max){await reader.cancel();throw Error('Pairing code is too large')}parts.push(value)}}finally{reader.releaseLock()}const out=new Uint8Array(size);let p=0;for(const part of parts){out.set(part,p);p+=part.length}return out}
async function makeCode(obj){const raw=enc.encode(JSON.stringify(obj));if(raw.length>MAX_CODE)throw Error('Pairing description too large');if(typeof CompressionStream!=='undefined'){try{const packed=await transform(raw,CompressionStream,MAX_CODE);if(packed.length<raw.length)return 'OC1Z.'+base64(packed)}catch{}}return 'OC1.'+base64(raw)}
function isLocalAddress(a){
 if(/^[a-z0-9][a-z0-9-]{0,110}\.local\.?$/i.test(a))return true;
 if(a.includes(':'))return /^::1$|^fe[89ab][0-9a-f]:|^f[cd][0-9a-f]{2}:/i.test(a);
 const q=a.split('.');if(q.length!==4||q.some(x=>!/^[0-9]{1,3}$/.test(x)||Number(x)>255))return false;
 const [x,y]=q.map(Number);return x===10||x===127||x===192&&y===168||x===172&&y>=16&&y<=31||x===169&&y===254;
}
function trimLocalCandidates(sdp){
 let hosts=0,total=0;
 const s=sdp.split(/\r?\n/).filter(line=>{
  if(!line.startsWith('a=candidate:'))return true;
  total++;const p=line.trim().split(/\s+/);const ok=p.length>=8&&p[6]==='typ'&&p[7]==='host'&&isLocalAddress(p[4]);
  if(ok)hosts++;return ok;
 }).join('\r\n');
 if(hosts===0)throw Error(total===0?'The browser supplied no WebRTC network candidates. Check local-network permissions, Wi-Fi/hotspot and browser settings.':'No permitted private/local WebRTC candidates. Try a private Wi-Fi hotspot or network.');
 return s;
}
function validatedIPv4(raw){
 const value=raw.trim();
 if(!value)return '';
 if(!/^\d{1,3}(\.\d{1,3}){3}$/.test(value)||!isLocalAddress(value)||value.startsWith('127.'))throw Error('Enter this device’s private Wi-Fi IPv4 address, such as 192.168.x.x. No public or loopback address.');
 return value.split('.').map(Number).join('.');
}
function addManualCandidates(sdp,address){
 if(!address)return sdp;
 const addr=validatedIPv4(address),sections=sdp.split(/(?=^m=)/m);
 return sections.map(section=>{
 const lines=section.split(/\r?\n/),extra=[],seen=new Set();
 for(const line of lines){if(!line.startsWith('a=candidate:'))continue;const p=line.trim().split(/\s+/);if(p.length<8||p[6]!=='typ'||p[7]!=='host'||!/\.local\.?$/i.test(p[4]))continue;
 const key=[p[1],p[2],p[5],p.includes('tcptype')?p[p.indexOf('tcptype')+1]:''].join(':');if(seen.has(key)||extra.length>=12)continue;seen.add(key);
 const clone=p.slice();clone[0]='a=candidate:oc'+extra.length;clone[4]=addr;extra.push(clone.join(' '));}
 if(extra.length){let at=lines.indexOf('a=end-of-candidates');if(at<0)at=lines.at(-1)===''?lines.length-1:lines.length;lines.splice(at,0,...extra)}
 return lines.join('\r\n');
 }).join('');
}
function checkSDP(sdp){
 const lines=sdp.split(/\r?\n/);
 if(!lines.some(l=>l.startsWith('a=fingerprint:sha-256 '))||!lines.some(l=>l.startsWith('m=application ')))throw Error('Not an Offline Connect WebRTC description');
 let count=0;
 for(const l of lines){if(l.startsWith('a=candidate:')){const p=l.trim().split(/\s+/);if(p.length<8||p[6]!=='typ'||p[7]!=='host'||!isLocalAddress(p[4]))throw Error('Only local host candidates are permitted');count++}}
 if(!count)throw Error('The other device has no usable local connection candidates');
 return true;
}
async function parseCode(value,expected){
 const s=value.trim().replace(/\s+/g,'');if(!s||s.length>MAX_CODE)throw Error('Invalid or missing pairing code');
 let bytes;if(s.startsWith('OC1Z.')){if(typeof DecompressionStream==='undefined')throw Error('This browser cannot read compressed pairing codes');bytes=await transform(unbase64(s.slice(5)),DecompressionStream,MAX_CODE)}else if(s.startsWith('OC1.'))bytes=unbase64(s.slice(4));else throw Error('This is not an Offline Connect pairing code');
 let o;try{o=JSON.parse(dec.decode(bytes))}catch{throw Error('The code could not be read')}
 if(!o||o.v!==3||o.type!==expected||typeof o.sdp!=='string'||o.sdp.length>MAX_CODE||typeof o.id!=='string'||!/^[0-9a-f]{32}$/.test(o.id))throw Error('Wrong pairing code type or version. Open web 0.4.2 on both devices.');
 checkSDP(o.sdp);return {v:3,type:o.type,id:o.id,sdp:o.sdp};
}
function hex(bytes){return Array.from(bytes,x=>x.toString(16).padStart(2,'0')).join('')}
function randomID(){return hex(crypto.getRandomValues(new Uint8Array(16)))}
async function hash(bytes){return hex(new Uint8Array(await crypto.subtle.digest('SHA-256',bytes)))}
async function makeFingerprint(){const digest=await hash(enc.encode(JSON.stringify([offer,answer])));return digest.slice(0,16).toUpperCase().match(/.{4}/g).join(' ')}
function shortFingerprint(full){return String(Number(BigInt('0x'+full.replace(/\s/g,''))%100000000n)).padStart(8,'0')}
function support(){if(!window.RTCPeerConnection)throw Error('This browser lacks WebRTC. Try current Chrome, Edge, Firefox or Safari.');if(!globalThis.crypto?.subtle)throw Error('Open the HTTPS app or a supported local file for secure verification.')}
function current(g){if(g!==generation)throw Error('Connection was cancelled')}
function clearMessages(){for(const url of objectURLs)URL.revokeObjectURL(url);objectURLs=[];$('messages').replaceChildren();const empty=document.createElement('div');empty.className='empty';empty.innerHTML='<div class="empty-icon">◎</div><strong>No messages yet</strong><p>Pair with someone on your local network to start chatting.</p>';$('messages').append(empty)}
function reset(clear=true){
 stopScan();applying=false;$('qr').replaceChildren();$('qr').classList.remove('large');visible('enlargeQR',false);qrFacing='environment';$('qrHelp').textContent='';$('scanStatus').textContent='';visible('useQR',false);$('manualIn').open=false;$('manualOut').open=false;finishCall(false);peerCalls=false;generation++;phase='idle';localIPv4='';ready=false;localVerified=peerVerified=false;role='';offer=answer=null;fingerprint='';peerName='Peer';incoming=outgoing=null;messageChain=Promise.resolve();
 if(connectionTimer)clearTimeout(connectionTimer);connectionTimer=null;
 const oldDC=dc,oldPC=pc;dc=pc=null;try{if(oldDC)oldDC.close()}catch{}try{if(oldPC)oldPC.close()}catch{}
 $('nickname').disabled=false;$('localIP').disabled=false;$('inCode').value='';$('outCode').value='';currentOutput='';$('accept').disabled=false;$('apply').disabled=false;$('useQR').disabled=false;
 for(const id of ['exchange','outBlock','inBlock','verification','paired','filePanel','disconnect'])visible(id,false);visible('roles',true);
 document.body.classList.remove('connected');$('avatar').textContent='OC';$('chatTitle').textContent='Conversation';for(const id of ['voiceCall','videoCall','returnCall','chatDisconnect'])visible(id,false);$('chatSubtitle').textContent='Waiting for verified connection';$('connectionType').textContent='Offline';$('message').disabled=$('send').disabled=$('attach').disabled=true;
 if(clear)clearMessages();status('Ready to pair','Both devices must open Offline Connect.');
}
function begin(kind){support();const ip=validatedIPv4($('localIP').value);reset();lastReport='';localIPv4=ip;role=kind;phase='starting';$('localIP').disabled=true;localName=$('nickname').value.trim().slice(0,40)||'My device';$('nickname').value=localName;setPref('nickname',localName);$('nickname').disabled=true;visible('roles',false);visible('exchange',true);visible('disconnect',true);return generation}
function createPeer(g){
 pc=new RTCPeerConnection({iceServers:[],iceTransportPolicy:'all',bundlePolicy:'max-bundle'});
 pc.onconnectionstatechange=()=>{
  if(g!==generation||!pc)return;
  if(pc.connectionState==='closed')newFatal('The direct local connection closed. Start a new pairing.');
  else if(pc.connectionState==='failed'){lastReport=connectionReport('ICE connection failed');if(phase==='answer-ready'){status('Return answer promptly','The browser stopped trying before the creator connected. Return the answer code now; if it fails, start a fresh pairing.','error')}else newFatal('The local route failed. Make sure both devices are on the same hotspot. If the hotspot blocks masked local addresses, try the optional manual local IPv4 fallback.');}
  else if(pc.connectionState==='disconnected'){status('Connection interrupted','Waiting for the local link to recover.','error')}
  else if(pc.connectionState==='connected'&&ready)status('Verified connection','Direct local browser link.','active');
 };
 pc.onicecandidateerror=()=>{};
 pc.ondatachannel=event=>{if(g!==generation)return;if(role!=='join'||dc||event.channel.label!=='offline-connect-v1'){event.channel.close();return}bindChannel(event.channel,g)};
}
function bindChannel(ch,g){
 dc=ch;ch.binaryType='arraybuffer';ch.bufferedAmountLowThreshold=65536;
 ch.onopen=()=>{if(g===generation)maybeVerify()};
 ch.onmessage=e=>{if(g!==generation)return;messageChain=messageChain.then(()=>{current(g);return onData(e.data,g)}).catch(e=>{if(g===generation)newFatal(friendly(e))})};
 ch.onerror=()=>{if(g===generation)newFatal('Local data channel failed.')};
 ch.onclose=()=>{if(g===generation)newFatal('The other device disconnected. Pair again to reconnect.')};
}
async function gather(description,g){
 const active=pc;
 await active.setLocalDescription(description);current(g);
 if(active.iceGatheringState!=='complete'){
  await new Promise(resolve=>{let done=false;const finish=()=>{if(done)return;done=true;active.removeEventListener('icegatheringstatechange',watch);clearTimeout(timer);resolve()};const watch=()=>{if(active.iceGatheringState==='complete')finish()};const timer=setTimeout(finish,GATHER_WAIT_MS);active.addEventListener('icegatheringstatechange',watch);watch()});
 }
 current(g);
 const raw=active.localDescription;
 return {type:raw.type,sdp:addManualCandidates(trimLocalCandidates(raw.sdp),localIPv4)};
}
function step(label,title,help,incomingLabel){$('stepLabel').textContent=label;$('stepTitle').textContent=title;$('stepHelp').textContent=help;if(incomingLabel){$('inLabel').textContent=incomingLabel;$('scanTitle').textContent=role==='create'?'Scan answer QR':'Scan offer QR'}}
// QR transport uses the exact same locally generated offer/answer as the text fallback.
let qrStream=null, qrLoop=0, scanEpoch=0, applying=false, qrFacing='environment';
const QR_ALPHABET='0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ$%*+-./:';
function makeQR(code){
 if(typeof qrcode!=='function')throw Error('QR generator unavailable');
 for(const level of ['M','L']){try{const qr=qrcode(0,level);qr.addData(code,'Byte');qr.make();return qr}catch{}}
 throw Error('Connection code is too large for one QR. Use the saved code file.');
}
// QR alphanumeric encoding uses the already compressed bytes directly rather
// than wrapping them in a base64 byte-mode QR. The text fallback is unchanged.
function compactQRText(code){
 const compressed=code.startsWith('OC1Z.'),raw=code.startsWith('OC1.');
 if(!compressed&&!raw)throw Error('Not a pairing code');
 const bytes=unbase64(code.slice(compressed?5:4));let out=compressed?'OCQZ:':'OCQR:';
 for(let i=0;i<bytes.length;i+=2){
  if(i+1===bytes.length){const n=bytes[i];out+=QR_ALPHABET[n%44]+QR_ALPHABET[Math.floor(n/44)]}
  else{const n=bytes[i]*256+bytes[i+1];out+=QR_ALPHABET[n%44]+QR_ALPHABET[Math.floor(n/44)%44]+QR_ALPHABET[Math.floor(n/1936)]}
 }
 return out;
}
function expandQRText(value){
 if(typeof value!=='string'||value.length>MAX_CODE)return null;
 if(/^OC1Z?\.[a-zA-Z0-9_-]+$/.test(value))return value;
 const prefix=value.slice(0,5);if(prefix!=='OCQZ:'&&prefix!=='OCQR:')return null;
 const data=value.slice(5);if(!data||data.length%3===1)return null;
 const bytes=[];
 for(let i=0;i<data.length;i+=3){
  const a=QR_ALPHABET.indexOf(data[i]),b=QR_ALPHABET.indexOf(data[i+1]);
  if(a<0||b<0)return null;
  if(i+2===data.length){const n=a+44*b;if(n>255)return null;bytes.push(n)}
  else{const c=QR_ALPHABET.indexOf(data[i+2]),n=a+44*b+1936*c;if(c<0||n>65535)return null;bytes.push(n>>8,n&255)}
 }
 const code=(prefix==='OCQZ:'?'OC1Z.':'OC1.')+base64(Uint8Array.from(bytes));return code.length<=MAX_CODE?code:null;
}
function makePairQR(code){
 const payload=compactQRText(code);
 for(const level of ['M','L']){try{const qr=qrcode(0,level);qr.addData(payload,'Alphanumeric');qr.make();return qr}catch{}}
 throw Error('Connection code is too large for one QR. Use the saved code file.');
}
function renderQR(code,type){
 $('qr').replaceChildren();$('qr').classList.remove('large');$('qrHelp').textContent='';$('qrTitle').textContent=type==='offer'?'Scan this offer QR':'Scan this answer QR';$('enlargeQR').textContent='Enlarge QR';visible('enlargeQR',false);
 try{const qr=makePairQR(code);$('qr').innerHTML=qr.createSvgTag({cellSize:5,margin:25,scalable:true});visible('qr',true);visible('enlargeQR',true);$('qrHelp').textContent='Single compact QR · '+qr.getModuleCount()+' × '+qr.getModuleCount()+' squares.'}
 catch(e){visible('qr',false);$('qrHelp').textContent=friendly(e);$('manualOut').open=true}
}
function makeNativeDetector(){
 try{if(typeof globalThis.BarcodeDetector==='function')return new BarcodeDetector({formats:['qr_code']})}catch{}
 return null;
}
function decodePixels(source,w,h,canvas,ctx,center=false,invert=false){
 const side=Math.min(w,h),sw=center?Math.round(side*.85):w,sh=center?Math.round(side*.85):h,sx=Math.floor((w-sw)/2),sy=Math.floor((h-sh)/2);
 // Center crop retains original pixels for a small/dense QR; full view catches misplaced codes.
 const scale=Math.min(1,1600/Math.max(sw,sh));
 canvas.width=Math.max(1,Math.round(sw*scale));canvas.height=Math.max(1,Math.round(sh*scale));
 ctx.drawImage(source,sx,sy,sw,sh,0,0,canvas.width,canvas.height);
 const img=ctx.getImageData(0,0,canvas.width,canvas.height);
 return jsQR(img.data,img.width,img.height,{inversionAttempts:invert?'attemptBoth':'dontInvert'})?.data||'';
}
function stopScan(){
 scanEpoch++;if(qrStream){qrStream.getTracks().forEach(t=>t.stop());qrStream=null}
 if(qrLoop){cancelAnimationFrame(qrLoop);qrLoop=0}
 $('camera').srcObject=null;visible('cameraPanel',false);$('scan').disabled=false;
}
function scanInput(value){
 const code=expandQRText(value);if(!code)return false;
 $('inCode').value=code;visible('useQR',true);$('scanStatus').textContent='QR captured. Select Use scanned code to continue.';return true;
}
async function scan(){
 if(qrStream||applying||$('inBlock').hidden)return;
 stopScan();const epoch=scanEpoch,g=generation;$('scan').disabled=true;visible('useQR',false);$('scanStatus').textContent='Requesting camera…';
 try{
  if(!navigator.mediaDevices?.getUserMedia||typeof jsQR!=='function')throw Error('Camera scanning is unavailable. Paste or open the saved code instead.');
  const stream=await navigator.mediaDevices.getUserMedia({video:{facingMode:{ideal:qrFacing},width:{ideal:1920},height:{ideal:1080}},audio:false});
  if(epoch!==scanEpoch||g!==generation||$('inBlock').hidden){stream.getTracks().forEach(t=>t.stop());return}
  qrStream=stream;const track=stream.getVideoTracks()[0];try{if(track?.getCapabilities?.().focusMode?.includes('continuous'))await track.applyConstraints({advanced:[{focusMode:'continuous'}]})}catch{}if(epoch!==scanEpoch||g!==generation)return;$('camera').srcObject=stream;visible('cameraPanel',true);await $('camera').play();
  if(epoch!==scanEpoch||g!==generation)return;
  $('scanStatus').textContent='Scanning…';
  const canvas=document.createElement('canvas'),ctx=canvas.getContext('2d',{willReadFrequently:true});
  let last=0,frame=0,detector=makeNativeDetector(),started=Date.now();
  if(!ctx)throw Error('QR scanner could not start.');
  const loop=async t=>{
   if(epoch!==scanEpoch||g!==generation||!qrStream)return;
   try{const v=$('camera');if(t-last>180&&v.videoWidth&&v.videoHeight){
    last=t;frame++;let result='';
    if(detector){try{const found=await detector.detect(v);result=found.find(x=>expandQRText(x.rawValue))?.rawValue||''}catch{detector=null}}
    if(epoch!==scanEpoch||g!==generation)return;
    if(!result){
     // Alternate a high-detail center crop with the whole frame, and try inverted contrast.
     result=decodePixels(v,v.videoWidth,v.videoHeight,canvas,ctx,frame%2===1,frame%4===0);
    }
    if(result&&scanInput(result)){stopScan();return}
    if(result)$('scanStatus').textContent='Not an Offline Connect pairing QR. Make sure both devices use the newest web version.';
    else if(Date.now()-started>4000)$('scanStatus').textContent='Looking for QR… Center the code, move closer, or enlarge it on the other screen.';
   }qrLoop=requestAnimationFrame(loop)}catch(e){if(epoch===scanEpoch){stopScan();$('scanStatus').textContent='Scanner error: '+friendly(e)}}
  };qrLoop=requestAnimationFrame(loop);
 }catch(e){if(epoch===scanEpoch&&g===generation){stopScan();$('scanStatus').textContent='Camera unavailable: '+friendly(e);$('manualIn').open=true}}
}
async function scanPhoto(file){
 if(!file||$('inBlock').hidden||applying)return;
 if(file.size>20*1024*1024){$('scanStatus').textContent='Image is too large. Choose a photo under 20 MB.';return}
 stopScan();const epoch=scanEpoch,g=generation;let source=null,url=null;
 $('scanStatus').textContent='Reading photo locally…';
 try{
  if(typeof createImageBitmap==='function')try{source=await createImageBitmap(file)}catch{}
  if(!source){url=URL.createObjectURL(file);source=await new Promise((resolve,reject)=>{const img=new Image();img.onload=()=>resolve(img);img.onerror=()=>reject(Error('Could not open image'));img.src=url})}
  if(epoch!==scanEpoch||g!==generation)return;
  const canvas=document.createElement('canvas'),ctx=canvas.getContext('2d',{willReadFrequently:true});if(!ctx)throw Error('QR scanner unavailable');
  const w=source.width||source.naturalWidth,h=source.height||source.naturalHeight,detector=makeNativeDetector();let value='';
  if(detector)try{const found=await detector.detect(source);value=found.find(x=>expandQRText(x.rawValue))?.rawValue||''}catch{}
  if(epoch!==scanEpoch||g!==generation)return;
  value=value||decodePixels(source,w,h,canvas,ctx,false,true)||decodePixels(source,w,h,canvas,ctx,true,true);
  if(!scanInput(value))$('scanStatus').textContent='No QR recognized. Photograph the entire QR in focus or use the live scanner.';
 }catch(e){if(epoch===scanEpoch&&g===generation)$('scanStatus').textContent=friendly(e)}
 finally{source?.close?.();if(url)URL.revokeObjectURL(url);$('qrImage').value=''}
}
async function output(obj,g){const code=await makeCode(obj);current(g);currentOutput=code;$('outCode').value=code;visible('outBlock',true);renderQR(code,obj.type)}
async function create(){
 let g;try{g=begin('create');createPeer(g);bindChannel(pc.createDataChannel('offline-connect-v1',{ordered:true}),g);if(pc.addTransceiver){pc.addTransceiver('audio',{direction:'sendrecv'});pc.addTransceiver('video',{direction:'sendrecv'});}
 phase='gathering-offer';step('Step 1 of 2','Creating your offer','Wait for local network discovery.');status('Finding local network','Generating a connection offer…');
 const desc=await gather(await pc.createOffer(),g);offer={v:3,type:'offer',id:randomID(),sdp:desc.sdp};await output(offer,g);
 phase='offer-ready';step('Step 1 of 2','Send this offer to device B','On device B, select Join connection and scan this offer QR. Then scan B’s answer QR below.','Paste the answer from the other device');visible('inBlock',true);
 status('Offer ready','Show this QR to your intended peer. Keep both tabs open.');
 }catch(e){if(g===undefined||g===generation)newFatal(friendly(e))}
}
async function join(){
 try{begin('join');phase='waiting-offer';step('Step 1 of 2','Scan the offer','Scan the offer QR from the device that selected Create connection.','Offer code');visible('inBlock',true);status('Waiting for offer','Scan the other device’s QR.')}
 catch(e){newFatal(friendly(e))}
}
async function apply(){
 if(applying)return;stopScan();applying=true;const g=generation;$('apply').disabled=true;$('useQR').disabled=true;$('scan').disabled=true;
 try{
  if(role==='join'&&!offer){
   const input=await parseCode($('inCode').value,'offer');current(g);offer=input;createPeer(g);await pc.setRemoteDescription({type:offer.type,sdp:offer.sdp});current(g);for(const t of pc.getTransceivers?.()||[]){if(['audio','video'].includes(t.receiver.track.kind))t.direction='sendrecv'}
   phase='gathering-answer';status('Preparing answer','Generating this device’s local candidates…');const desc=await gather(await pc.createAnswer(),g);
   answer={v:3,type:'answer',id:offer.id,sdp:desc.sdp};await output(answer,g);fingerprint=await makeFingerprint();current(g);
   visible('inBlock',false);phase='answer-ready';step('Step 2 of 2','Return this answer to device A','On device A, scan this answer QR. Do not close either tab.');status('Answer ready','Show the answer QR to device A.');waitConnection(g,OFFER_WAIT_MS);maybeVerify();
  }else if(role==='create'&&offer&&!answer){
   const input=await parseCode($('inCode').value,'answer');current(g);if(input.id!==offer.id)throw Error('This answer belongs to a different offer');
   answer=input;fingerprint=await makeFingerprint();current(g);await pc.setRemoteDescription({type:answer.type,sdp:answer.sdp});current(g);
   visible('inBlock',false);visible('outBlock',false);phase='connecting';step('Step 2 of 2','Connecting','Waiting for the direct local link.');status('Connecting','Keep both devices on the same hotspot.');waitConnection(g,CONNECT_WAIT_MS);maybeVerify();
  }else throw Error('Start a new connection first');
 }catch(e){if(g!==generation)return;if(pc&&(pc.signalingState==='stable'||role==='join'&&offer)){newFatal(friendly(e))}else{error(friendly(e));if(role==='create')answer=null}}
 finally{if(g===generation){applying=false;$('apply').disabled=false;$('useQR').disabled=false;$('scan').disabled=false}}
}
function waitConnection(g,ms=CONNECT_WAIT_MS){if(connectionTimer)clearTimeout(connectionTimer);connectionTimer=setTimeout(()=>{if(g===generation&&!ready&&(!dc||dc.readyState!=='open')){const msg='Could not open a direct local link. Verify the same hotspot and local-network permissions. If it uses masked local addresses, try the optional manual IPv4 fallback or native Android.';lastReport=connectionReport(msg);if(phase==='answer-ready')status('Connection timed out',msg,'error');else newFatal(msg)}},ms)}
function maybeVerify(){if(ready||!dc||dc.readyState!=='open'||!fingerprint)return;if(connectionTimer){clearTimeout(connectionTimer);connectionTimer=null}stopScan();$('qr').replaceChildren();visible('exchange',false);visible('verification',true);$('fingerprint').textContent=shortFingerprint(fingerprint);$('fullFingerprint').textContent=fingerprint;phase='verifying';$('accept').disabled=localVerified;status('Verify your peer','Compare the 8-digit code in person.','active');if(localVerified&&peerVerified)markReady()}
function sendJSON(obj){if(!dc||dc.readyState!=='open')throw Error('The connection is not open');dc.send(JSON.stringify(obj))}
function accept(){if(!fingerprint||!dc||dc.readyState!=='open'||localVerified)return;localVerified=true;$('accept').disabled=true;try{sendJSON({t:'ready',name:localName,code:fingerprint,calls:mediaReady()});status('Verification accepted','Waiting for your peer to approve.','active');if(peerVerified)markReady()}catch(e){newFatal(friendly(e))}}
function markReady(){if(ready||!localVerified||!peerVerified)return;ready=true;phase='ready';visible('verification',false);visible('paired',true);$('peerLabel').textContent='Verified: '+peerName;$('chatSubtitle').textContent='Chatting with '+peerName;$('connectionType').textContent='Local Wi-Fi';document.body.classList.add('connected');$('chatTitle').textContent=peerName;$('avatar').textContent=initials(peerName);visible('chatDisconnect',true);visible('voiceCall',peerCalls&&mediaReady());visible('videoCall',peerCalls&&mediaReady());$('message').disabled=$('send').disabled=$('attach').disabled=false;status('Verified connection','Local encrypted WebRTC channel.','active');if(!peerCalls||!mediaReady())bubble('System','Messaging is ready. Calls require web 0.4.2 on both devices and a browser with microphone/camera support.')}
function normalizeName(name){return typeof name==='string'?(name.replace(/[\u0000-\u001f\u007f]/g,'').trim().slice(0,40)||'Peer'):'Peer'}
function bubble(who,value,own=false,download=null){
 const list=$('messages');const empty=list.querySelector('.empty');if(empty)empty.remove();const box=document.createElement('div');box.className='bubble'+(own?' mine':'');const meta=document.createElement('div');meta.className='meta';meta.textContent=who+' · '+new Date().toLocaleTimeString([], {hour:'2-digit',minute:'2-digit'});box.append(meta);
 const body=document.createElement('div');body.textContent=value;box.append(body);
 if(download){const a=document.createElement('a');a.href=download.url;a.download=download.name;a.textContent='Download file';box.append(a)}
 list.append(box);while(list.children.length>200)list.firstElementChild.remove();list.scrollTop=list.scrollHeight;
}
async function onData(data,g){
 if(data instanceof Blob)data=await data.arrayBuffer();current(g);
 if(data instanceof ArrayBuffer){
  if(!ready||!incoming||!incoming.accepted||data.byteLength<1||data.byteLength>CHUNK||incoming.received+data.byteLength>incoming.size)throw Error('Unexpected file data');
  incoming.parts.push(data);incoming.received+=data.byteLength;$('filePrompt').textContent='Receiving '+incoming.name+' · '+Math.floor(100*incoming.received/Math.max(incoming.size,1))+'%';return;
 }
 if(typeof data!=='string'||enc.encode(data).length>12000)throw Error('Invalid peer message');
 let m;try{m=JSON.parse(data)}catch{throw Error('Invalid peer message')};if(!m||typeof m.t!=='string')throw Error('Invalid peer message');
 if(m.t==='ready'){
  if(peerVerified||!fingerprint||m.code!==fingerprint)throw Error('Verification mismatch');
  peerName=normalizeName(m.name);peerCalls=m.calls===true;peerVerified=true;if(localVerified)markReady();return;
 }
 if(!ready)throw Error('Peer sent unverified content');
 if(m.t.startsWith('call-')){await callMessage(m);return;}
 if(m.t==='text'){
  if(typeof m.text!=='string'||!m.text||enc.encode(m.text).length>8192)throw Error('Invalid text message');bubble(peerName,m.text);return;
 }
 if(m.t==='file-offer'){
  if(incoming||!validFileMeta(m)){sendJSON({t:'file-decline',id:typeof m.id==='string'?m.id.slice(0,32):''});return}
  incoming={id:m.id,name:cleanFileName(m.name),size:m.size,sha:m.sha,parts:[],received:0,accepted:false};
  $('filePrompt').textContent=peerName+' wants to send '+incoming.name+' ('+Math.round(incoming.size/1024)+' KB). Accept?';visible('filePanel',true);visible('fileAccept',true);visible('fileDecline',true);return;
 }
 if(m.t==='file-accept'&&outgoing&&m.id===outgoing.id&&!outgoing.started){outgoing.started=true;void transfer(outgoing,g);return}
 if(m.t==='file-decline'&&outgoing&&m.id===outgoing.id){bubble('System','File declined by '+peerName);outgoing=null;$('attach').disabled=false;return}
 if(m.t==='file-end'&&incoming&&incoming.accepted&&m.id===incoming.id){
  const file=incoming;incoming=null;visible('filePanel',false);
  if(file.received!==file.size)throw Error('Incomplete file');
  const blob=new Blob(file.parts,{type:'application/octet-stream'});const digest=await hash(await blob.arrayBuffer());current(g);
  if(digest!==file.sha)throw Error('File integrity check failed');
  const url=URL.createObjectURL(blob);objectURLs.push(url);if(objectURLs.length>20)URL.revokeObjectURL(objectURLs.shift());
  bubble(peerName,file.name+' · '+Math.round(file.size/1024)+' KB',false,{name:file.name,url});sendJSON({t:'file-received',id:file.id});return;
 }
 if(m.t==='file-received'&&outgoing&&m.id===outgoing.id&&outgoing.started){bubble('You','Delivered: '+outgoing.name,true);outgoing=null;$('attach').disabled=false;return}
 throw Error('Unknown or out-of-order peer message');
}
function validFileMeta(m){return typeof m.id==='string'&&/^[0-9a-f]{32}$/.test(m.id)&&typeof m.name==='string'&&m.name.length>0&&m.name.length<=200&&Number.isSafeInteger(m.size)&&m.size>=0&&m.size<=MAX_FILE&&typeof m.sha==='string'&&/^[0-9a-f]{64}$/.test(m.sha)}
function cleanFileName(name){return name.replace(/[\\/\u0000-\u001f\u007f]/g,'_').slice(0,200)||'received-file'}
async function chooseFile(file){if(!ready||outgoing||!file)return;if(file.size>MAX_FILE){error('Files are limited to 10 MB in this prototype.');return}
 const g=generation;$('attach').disabled=true;const item={id:randomID(),name:cleanFileName(file.name),size:file.size,file,started:false};outgoing=item;
 try{item.sha=await hash(await file.arrayBuffer());current(g);sendJSON({t:'file-offer',id:item.id,name:item.name,size:item.size,sha:item.sha});bubble('You','Waiting for acceptance: '+item.name,true)}
 catch(e){if(g===generation){outgoing=null;$('attach').disabled=false;error(friendly(e))}}
}
function allowFile(){if(!ready||!incoming||incoming.accepted)return;incoming.accepted=true;visible('fileAccept',false);visible('fileDecline',false);$('filePrompt').textContent='Receiving '+incoming.name;try{sendJSON({t:'file-accept',id:incoming.id})}catch(e){newFatal(friendly(e))}}
function declineFile(){if(!incoming||incoming.accepted)return;try{sendJSON({t:'file-decline',id:incoming.id});incoming=null;visible('filePanel',false)}catch(e){newFatal(friendly(e))}}
async function transfer(item,g){
 try{for(let at=0;at<item.size;at+=CHUNK){current(g);if(!dc||dc.readyState!=='open'||outgoing!==item)throw Error('Transfer interrupted');while(dc.bufferedAmount>262144){await new Promise(r=>setTimeout(r,40));current(g);if(dc.readyState!=='open')throw Error('Transfer interrupted')}
 const bytes=await item.file.slice(at,at+CHUNK).arrayBuffer();current(g);dc.send(bytes);}$('statusDetail').textContent='Waiting for file integrity confirmation.';sendJSON({t:'file-end',id:item.id})}catch(e){if(g===generation)newFatal(friendly(e))}
}
function sendText(e){e.preventDefault();if(!ready)return;const value=$('message').value.trim();if(!value)return;if(enc.encode(value).length>8192){error('Message too long.');return}try{sendJSON({t:'text',text:value});bubble('You',value,true);$('message').value=''}catch(e){newFatal(friendly(e))}}
function downloadText(name,value){const url=URL.createObjectURL(new Blob([value],{type:'text/plain'}));const a=document.createElement('a');a.href=url;a.download=name;a.click();setTimeout(()=>URL.revokeObjectURL(url),1000)}
// Calls use the already verified, locally negotiated WebRTC media tracks.
let peerCalls=false,call=null,callTick=null,ringTimer=null,mediaCleanup=Promise.resolve();
const iconPaths={
 phone:'<path d="M7 3H4a1 1 0 0 0-1 1c0 9 8 17 17 17a1 1 0 0 0 1-1v-3l-5-2-2 2c-4-2-5-3-7-7l2-2-2-5Z"/>',
 video:'<rect x="3" y="5" width="12" height="14" rx="3"/><path d="m15 10 6-4v12l-6-4"/>',
 hangup:'<path d="M3 16v-4c5-5 13-5 18 0v4l-5 1-1-4H9l-1 4z"/>',
 mic:'<rect x="9" y="2" width="6" height="13" rx="3"/><path d="M5 10v2a7 7 0 0 0 14 0v-2M12 19v3m-4 0h8"/>',
 pause:'<path d="M8 5v14m8-14v14"/>',
 chat:'<path d="M4 4h16v13H9l-5 4zM8 9h8m-8 4h5"/>',
 disconnect:'<path d="m10 8 4 4-4 4m4-4H3M15 3h5v18h-5"/>',
 attach:'<path d="m8 13 6-6a3 3 0 0 1 4 4l-8 8a5 5 0 0 1-7-7l9-9"/>',
 send:'<path d="m3 3 18 9-18 9 3-9-3-9Zm3 9h15"/>'
};
for(const [id,key] of Object.entries({voiceCall:'phone',videoCall:'video',returnCall:'phone',chatDisconnect:'disconnect',callChat:'chat',answerCall:'phone',declineCall:'hangup',endCall:'hangup',muteCall:'mic',holdCall:'pause',cameraCall:'video',attach:'attach',send:'send'})){
 $(id).innerHTML='<svg viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">'+iconPaths[key]+'</svg>';
 $(id).classList.add('icon');
}
function initials(name){return [...name.trim()].slice(0,2).join('').toUpperCase()||'OC'}
function mediaReady(){return !!(navigator.mediaDevices?.getUserMedia&&pc?.getTransceivers?.().some(t=>t.receiver.track.kind==='audio'&&t.currentDirection==='sendrecv')&&pc?.getTransceivers?.().some(t=>t.receiver.track.kind==='video'&&t.currentDirection==='sendrecv'))}
function callUI(show=true){visible('callPanel',show);$('chat').classList.toggle('in-call',show);visible('returnCall',!!call&&!show)}
function renderCall(){
 if(!call){callUI(false);return}
 const c=call,active=c.state==='active';
 $('callName').textContent=peerName;$('callAvatar').textContent=initials(peerName);
 $('callStatus').textContent=c.state==='incoming'?'Incoming '+c.kind+' call':c.state==='preparing'?'Preparing '+c.kind+' call…':c.state==='outgoing'?'Calling…':c.state==='answering'?'Connecting…':c.localHold?'On hold':c.remoteHold?'Peer is on hold':c.kind==='video'?'Video call':'Voice call';
 visible('incomingControls',c.state==='incoming');visible('activeControls',c.state!=='incoming');visible('callTimer',active);visible('videoStage',active&&c.kind==='video');visible('cameraCall',active&&c.kind==='video');
 for(const id of ['muteCall','holdCall','cameraCall'])$(id).disabled=!active;
 $('muteCall').classList.toggle('selected',c.muted);$('holdCall').classList.toggle('selected',c.localHold);$('cameraCall').classList.toggle('selected',c.cameraOff);
 $('muteCall').setAttribute('aria-pressed',String(c.muted));$('holdCall').setAttribute('aria-pressed',String(c.localHold));$('cameraCall').setAttribute('aria-pressed',String(c.cameraOff));
 $('muteCall').setAttribute('aria-label',c.muted?'Unmute microphone':'Mute microphone');$('holdCall').setAttribute('aria-label',c.localHold?'Resume call':'Hold call');$('cameraCall').setAttribute('aria-label',c.cameraOff?'Turn camera on':'Turn camera off');
 $('callChat').disabled=!active;visible('voiceCall',false);visible('videoCall',false);
}
function newCall(id,kind,state){const c={id,kind,state,stream:null,muted:false,localHold:false,remoteHold:false,cameraOff:false,started:0};call=c;callUI(true);renderCall();return c}
function ringTimeout(c){clearTimeout(ringTimer);ringTimer=setTimeout(()=>{if(call===c&&c.state!=='active')finishCall(true,'Call timed out')},30000)}
async function acquire(c){
 const stream=await navigator.mediaDevices.getUserMedia({audio:{echoCancellation:true,noiseSuppression:true,autoGainControl:true},video:c.kind==='video'?{width:{ideal:640,max:1280},height:{ideal:360,max:720},frameRate:{ideal:24,max:30},facingMode:'user'}:false});
 if(call!==c){stream.getTracks().forEach(t=>t.stop());return false}
 c.stream=stream;for(const track of stream.getTracks()){track.enabled=false;track.onended=()=>{if(call===c)finishCall(true,'Microphone or camera disconnected')}}
 return true;
}
async function attachMedia(c){
 await mediaCleanup;if(call!==c||!pc)return false;
 for(const t of pc.getTransceivers()){const track=c.stream?.getTracks().find(x=>x.kind===t.receiver.track.kind);if(track){await t.sender.replaceTrack(track);if(call!==c)return false}}
 return true;
}
function applyMedia(c){
 if(call!==c)return;const paused=c.localHold||c.remoteHold;
 for(const t of c.stream?.getTracks()||[])t.enabled=c.state==='active'&&!paused&&(t.kind==='audio'?!c.muted:!c.cameraOff);
 $('remoteAudio').muted=c.state!=='active'||paused;$('remoteVideo').style.visibility=paused?'hidden':'visible';
}
function timer(){if(!call?.started)return;const n=Math.floor((Date.now()-call.started)/1000);$('callTimer').textContent=String(Math.floor(n/60)).padStart(2,'0')+':'+String(n%60).padStart(2,'0')}
function startMedia(c){
 if(call!==c)return;c.state='active';c.started=Date.now();clearTimeout(ringTimer);renderCall();applyMedia(c);
 const rx=pc.getReceivers().map(r=>r.track);$('remoteAudio').srcObject=new MediaStream(rx.filter(t=>t.kind==='audio'));$('remoteVideo').srcObject=new MediaStream(rx.filter(t=>t.kind==='video'));$('localVideo').srcObject=c.stream;
 $('remoteAudio').play().then(()=>visible('playAudio',false)).catch(()=>{if(call===c)visible('playAudio',true)});if(c.kind==='video'){$('remoteVideo').play().catch(()=>{});$('localVideo').play().catch(()=>{})}
 clearInterval(callTick);timer();callTick=setInterval(timer,500);
}
function finishCall(notify=false,reason=''){
 const c=call;if(!c)return;call=null;clearTimeout(ringTimer);clearInterval(callTick);ringTimer=callTick=null;
 if(notify&&dc?.readyState==='open'&&ready){try{sendJSON({t:'call-end',id:c.id})}catch{}}
 c.stream?.getTracks().forEach(t=>t.stop());
 const senders=pc?.getSenders?.()||[];mediaCleanup=mediaCleanup.catch(()=>{}).then(()=>Promise.allSettled(senders.map(s=>s.replaceTrack(null))));
 for(const id of ['localVideo','remoteVideo','remoteAudio']){$(id).pause();$(id).srcObject=null}visible('playAudio',false);
 callUI(false);visible('voiceCall',ready&&peerCalls&&mediaReady());visible('videoCall',ready&&peerCalls&&mediaReady());
 if(reason&&ready)bubble('System',reason);
}
async function dial(kind){
 if(!ready||!peerCalls||!mediaReady()||call)return;const c=newCall(randomID(),kind,'preparing');ringTimeout(c);
 try{if(!await acquire(c))return;c.state='outgoing';renderCall();sendJSON({t:'call-offer',id:c.id,kind});ringTimeout(c)}
 catch(e){if(call===c)finishCall(false,'Call could not start: '+friendly(e))}
}
async function answerIncoming(){
 const c=call;if(!c||c.state!=='incoming')return;c.state='answering';renderCall();
 try{if(!await acquire(c)||!await attachMedia(c))return;sendJSON({t:'call-answer',id:c.id});startMedia(c)}
 catch(e){if(call===c)finishCall(true,'Call could not start: '+friendly(e))}
}
async function callMessage(m){
 if(typeof m.id!=='string'||!/^[0-9a-f]{32}$/.test(m.id))return;
 if(m.t==='call-offer'){
  if(!peerCalls||!mediaReady()||call||!['voice','video'].includes(m.kind)){sendJSON({t:'call-end',id:m.id});return}
  const c=newCall(m.id,m.kind,'incoming');ringTimeout(c);return;
 }
 const c=call;if(!c||m.id!==c.id)return;
 if(m.t==='call-end'){finishCall(false,c.state==='active'?'Call ended':'Call declined or cancelled');return}
 if(m.t==='call-answer'&&c.state==='outgoing'){
  c.state='answering';renderCall();try{if(await attachMedia(c))startMedia(c)}catch(e){if(call===c)finishCall(true,'Call could not start: '+friendly(e))}return;
 }
 if(m.t==='call-hold'&&c.state==='active'&&typeof m.held==='boolean'){c.remoteHold=m.held;applyMedia(c);renderCall()}
}
$('voiceCall').onclick=()=>dial('voice');$('videoCall').onclick=()=>dial('video');$('answerCall').onclick=answerIncoming;$('declineCall').onclick=()=>finishCall(true,'Call declined');$('endCall').onclick=()=>finishCall(true,'Call ended');
$('muteCall').onclick=()=>{if(call?.state==='active'){call.muted=!call.muted;applyMedia(call);renderCall()}};
$('holdCall').onclick=()=>{if(call?.state==='active'){call.localHold=!call.localHold;applyMedia(call);renderCall();try{sendJSON({t:'call-hold',id:call.id,held:call.localHold})}catch{finishCall(false,'Connection interrupted')}}};
$('cameraCall').onclick=()=>{if(call?.state==='active'){call.cameraOff=!call.cameraOff;applyMedia(call);renderCall()}};
$('playAudio').onclick=()=>$('remoteAudio').play().then(()=>visible('playAudio',false)).catch(()=>{});
$('callChat').onclick=()=>{if(call?.state==='active')callUI(false)};$('returnCall').onclick=()=>{if(call){callUI(true);renderCall()}};$('chatDisconnect').onclick=()=>reset(false);
$('enlargeQR').onclick=()=>{const large=$('qr').classList.toggle('large');$('enlargeQR').textContent=large?'Reduce QR':'Enlarge QR'};$('switchCamera').onclick=()=>{qrFacing=qrFacing==='environment'?'user':'environment';stopScan();scan()};$('scanImage').onclick=()=>$('qrImage').click();$('qrImage').onchange=()=>scanPhoto($('qrImage').files[0]);$('scan').onclick=scan;$('stopCamera').onclick=()=>{stopScan();$('scanStatus').textContent='Camera stopped.'};$('useQR').onclick=apply;$('create').onclick=create;$('join').onclick=join;$('apply').onclick=apply;$('disconnect').onclick=()=>reset(false);$('reject').onclick=()=>{reset(false);status('Connection rejected','No messages were released.','error')};$('accept').onclick=accept;
$('copy').onclick=async()=>{try{await navigator.clipboard.writeText(currentOutput);status('Code copied','Paste it on the other device.')}catch{$('outCode').focus();$('outCode').select();status('Code selected','Copy it manually.')}};$('saveCode').onclick=()=>downloadText('offline-connect-'+(role==='create'?'offer':'answer')+'.txt',currentOutput);
$('loadCode').onclick=()=>$('codeFile').click();$('codeFile').onchange=async()=>{const file=$('codeFile').files[0];if(file&&file.size<=MAX_CODE){$('inCode').value=await file.text();status('Code loaded','Select Use code to continue.')}else if(file)error('Code file is too large.');$('codeFile').value=''};
$('report').onclick=async()=>{const value=lastReport||connectionReport($('statusDetail').textContent);$('reportText').value=value;visible('reportText',true);try{await navigator.clipboard.writeText(value);$('report').textContent='Report copied'}catch{$('reportText').select();$('report').textContent='Select and copy report'}}; $('compose').onsubmit=sendText;$('attach').onclick=()=>$('fileInput').click();$('fileInput').onchange=()=>{const file=$('fileInput').files[0];$('fileInput').value='';void chooseFile(file)};$('fileAccept').onclick=allowFile;$('fileDecline').onclick=declineFile;
window.addEventListener('pagehide',()=>{stopScan();finishCall(false);try{if(pc)pc.close()}catch{}});
if('serviceWorker' in navigator&&/^https?:$/.test(location.protocol)&&window.isSecureContext){navigator.serviceWorker.register('./sw.js',{updateViaCache:'none'}).then(()=>navigator.serviceWorker.ready).then(()=>{$('cacheStatus').textContent='Offline shell ready'}).catch(()=>{$('cacheStatus').textContent='Cache unavailable — keep tab open'})}else {$('cacheStatus').textContent=location.protocol==='file:'?'Standalone HTML':'Use HTTPS / offline HTML'}
})();
