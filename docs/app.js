(() => {
'use strict';
const $=id=>document.getElementById(id), enc=new TextEncoder(), dec=new TextDecoder(), MAX_FILE=10*1024*1024, CHUNK=16384, MAX_CODE=65536, OFFER_WAIT_MS=180000, CONNECT_WAIT_MS=90000, GATHER_WAIT_MS=15000;
const visible=(id,yes)=>$(id).hidden=!yes;
let pc=null, dc=null, generation=0, role='', offer=null, answer=null, localVerified=false, peerVerified=false, peerName='Peer', localName='My device', fingerprint='', currentOutput='', incoming=null, outgoing=null, connectionTimer=null, camera=null, cameraLoop=0, objectURLs=[], messageChain=Promise.resolve(), ready=false, lastReport='', localIPv4='', phase='idle';
function getPref(key,fallback){try{return localStorage.getItem('oc-web-'+key)||fallback}catch{return fallback}}
function setPref(key,value){try{localStorage.setItem('oc-web-'+key,value)}catch{}}
let dark=getPref('theme',matchMedia('(prefers-color-scheme: dark)').matches?'dark':'light')==='dark';
function theme(){document.documentElement.dataset.theme=dark?'dark':'light';$('theme').textContent=dark?'Light':'Dark'}
$('theme').onclick=()=>{dark=!dark;setPref('theme',dark?'dark':'light');theme()};theme();
$('nickname').value=getPref('nickname','My device');
$('nickname').onchange=()=>setPref('nickname',$('nickname').value.trim().slice(0,40)||'My device');
function status(main,detail='',kind=''){$('status').textContent=main;$('statusDetail').textContent=detail;$('statusDot').className='statusdot'+(kind?' '+kind:'')}
function error(message){status('Connection issue',message,'error')}
function friendly(e){return e instanceof Error?e.message:String(e)}
function candidateSummary(sdp){const out={udp:0,tcp:0,mdns:0,ip:0};for(const line of (sdp||'').split(/\r?\n/)){if(!line.startsWith('a=candidate:'))continue;const a=line.trim().split(/\s+/);if(a[2]==='udp')out.udp++;if(a[2]==='tcp')out.tcp++;if(/\.local\.?$/i.test(a[4]||''))out.mdns++;else out.ip++;}return out}
function reportReason(reason){const r=String(reason).toLowerCase();if(!r)return 'none';if(r.includes('candidate'))return 'local candidate issue';if(r.includes('timed out')||r.includes('could not open'))return 'local connection timeout';if(r.includes('failed')||r.includes('interrupted'))return 'connection failure';if(r.includes('code')||r.includes('description'))return 'pairing code issue';if(r.includes('permission')||r.includes('browser'))return 'browser or permission issue';return 'other status'}
function connectionReport(reason=''){return JSON.stringify({version:'0.2.0',phase,role:role||'none',iceGathering:pc?.iceGatheringState||'none',iceConnection:pc?.iceConnectionState||'none',connection:pc?.connectionState||'none',local: candidateSummary((role==='create'?offer:answer)?.sdp||pc?.localDescription?.sdp),remote:candidateSummary((role==='create'?answer:offer)?.sdp),manualLocalAddress:!!localIPv4,channel:dc?.readyState||'none',reason:reportReason(reason)},null,2)}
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
 const addr=validatedIPv4(address),lines=sdp.split(/\r?\n/),extra=[],seen=new Set();
 for(const line of lines){if(!line.startsWith('a=candidate:'))continue;const p=line.trim().split(/\s+/);if(p.length<8||p[6]!=='typ'||p[7]!=='host'||!/\.local\.?$/i.test(p[4]))continue;
  const key=[p[1],p[2],p[5],p.includes('tcptype')?p[p.indexOf('tcptype')+1]:''].join(':');
  if(seen.has(key)||extra.length>=12)continue;seen.add(key);
  const clone=p.slice();clone[0]='a=candidate:oc'+extra.length;clone[4]=addr;extra.push(clone.join(' '));
 }
 if(!extra.length)return sdp;
 const index=lines.findIndex(l=>l==='a=end-of-candidates');if(index!==-1)lines.splice(index,0,...extra);else {const pos=lines.at(-1)===''?lines.length-1:lines.length;lines.splice(pos,0,...extra)}
 return lines.join('\r\n');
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
 if(!o||o.v!==1||o.type!==expected||typeof o.sdp!=='string'||o.sdp.length>MAX_CODE||typeof o.id!=='string'||!/^[0-9a-f]{32}$/.test(o.id))throw Error('Wrong pairing code type or version');
 checkSDP(o.sdp);return {v:1,type:o.type,id:o.id,sdp:o.sdp};
}
function hex(bytes){return Array.from(bytes,x=>x.toString(16).padStart(2,'0')).join('')}
function randomID(){return hex(crypto.getRandomValues(new Uint8Array(16)))}
async function hash(bytes){return hex(new Uint8Array(await crypto.subtle.digest('SHA-256',bytes)))}
async function makeFingerprint(){const digest=await hash(enc.encode(JSON.stringify([offer,answer])));return digest.slice(0,16).toUpperCase().match(/.{4}/g).join(' ')}
function shortFingerprint(full){const alphabet='0123456789ABCDEFGHJKMNPQRSTVWXYZ';let n=parseInt(full.replace(/\s/g,'').slice(0,10),16),out='';for(let i=0;i<8;i++){out=alphabet[n%32]+out;n=Math.floor(n/32)}return out}
function support(){if(!window.RTCPeerConnection)throw Error('This browser lacks WebRTC. Try current Chrome, Edge, Firefox or Safari.');if(!crypto||!crypto.subtle)throw Error('Open the HTTPS app or a supported local file for secure verification.')}
function current(g){if(g!==generation)throw Error('Connection was cancelled')}
function clearMessages(){for(const url of objectURLs)URL.revokeObjectURL(url);objectURLs=[];$('messages').replaceChildren();const empty=document.createElement('div');empty.className='empty';empty.innerHTML='<div class="empty-icon">◎</div><strong>No messages yet</strong><p>Pair with someone on your local network to start chatting.</p>';$('messages').append(empty)}
function reset(clear=true){
 generation++;phase='idle';localIPv4='';ready=false;localVerified=peerVerified=false;role='';offer=answer=null;fingerprint='';peerName='Peer';incoming=outgoing=null;messageChain=Promise.resolve();
 if(connectionTimer)clearTimeout(connectionTimer);connectionTimer=null;stopScan();
 const oldDC=dc,oldPC=pc;dc=pc=null;try{if(oldDC)oldDC.close()}catch{}try{if(oldPC)oldPC.close()}catch{}
 $('nickname').disabled=false;$('localIP').disabled=false;$('inCode').value='';$('outCode').value='';currentOutput='';$('qr').replaceChildren();$('accept').disabled=false;$('apply').disabled=false;
 for(const id of ['exchange','outBlock','inBlock','verification','paired','filePanel','disconnect'])visible(id,false);visible('roles',true);
 $('chatSubtitle').textContent='Waiting for verified connection';$('connectionType').textContent='Offline';$('message').disabled=$('send').disabled=$('attach').disabled=true;
 if(clear)clearMessages();status('Ready to pair','Both devices must open Offline Connect.');
}
function begin(kind){support();const ip=validatedIPv4($('localIP').value);reset();lastReport='';localIPv4=ip;role=kind;phase='starting';$('localIP').disabled=true;localName=$('nickname').value.trim().slice(0,40)||'My device';$('nickname').value=localName;setPref('nickname',localName);$('nickname').disabled=true;visible('roles',false);visible('exchange',true);visible('disconnect',true);return generation}
function createPeer(g){
 pc=new RTCPeerConnection({iceServers:[],iceTransportPolicy:'all',bundlePolicy:'max-bundle'});
 pc.onconnectionstatechange=()=>{
  if(g!==generation||!pc)return;
  if(pc.connectionState==='closed')newFatal('The direct local connection closed. Start a new pairing.');
  else if(pc.connectionState==='failed'){lastReport=connectionReport('ICE connection failed');if(phase==='answer-ready'){status('Return answer promptly','The browser stopped trying before the creator connected. Return the QR now; if it fails, start again and scan both QR codes promptly.','error')}else newFatal('The local route failed. Make sure both devices are on the same hotspot. If the hotspot blocks masked local addresses, try the optional manual local IPv4 fallback.');}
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
function step(label,title,help,incomingLabel){$('stepLabel').textContent=label;$('stepTitle').textContent=title;$('stepHelp').textContent=help;if(incomingLabel)$('inLabel').textContent=incomingLabel}
async function output(obj,g){const code=await makeCode(obj);current(g);currentOutput=code;$('outCode').value=code;visible('outBlock',true);$('qr').replaceChildren();try{if(typeof qrcode==='function'){const qr=qrcode(0,'M');qr.addData(code);qr.make();$('qr').innerHTML=qr.createSvgTag(3,12)}else $('qr').textContent='QR unavailable. Copy or save the code instead.'}catch{$('qr').textContent='Code is too large for QR. Copy or save it instead.'}}
async function create(){
 let g;try{g=begin('create');createPeer(g);bindChannel(pc.createDataChannel('offline-connect-v1',{ordered:true}),g);
 phase='gathering-offer';step('Step 1 of 2','Creating your offer','Wait for local network discovery.');status('Finding local network','Generating a connection offer…');
 const desc=await gather(await pc.createOffer(),g);offer={v:1,type:'offer',id:randomID(),sdp:desc.sdp};await output(offer,g);
 phase='offer-ready';step('Step 1 of 2','Scan this QR on device B','On device B, select Join connection and Scan QR. Device B will display an answer QR; scan it here.','Paste the answer from the other device');visible('inBlock',true);
 status('Offer ready','Scan the QR with your intended peer. Keep both tabs open.');
 }catch(e){if(g===undefined||g===generation)newFatal(friendly(e))}
}
async function join(){
 try{begin('join');phase='waiting-offer';step('Step 1 of 2','Scan the offer QR','Scan the QR on the device that selected Create connection. Or paste its long pairing code.','Offer code');visible('inBlock',true);status('Waiting for offer','Paste or scan the other device’s code.')}
 catch(e){newFatal(friendly(e))}
}
async function apply(){
 const g=generation;$('apply').disabled=true;
 try{
  if(role==='join'&&!offer){
   const input=await parseCode($('inCode').value,'offer');current(g);offer=input;createPeer(g);await pc.setRemoteDescription({type:offer.type,sdp:offer.sdp});current(g);
   phase='gathering-answer';status('Preparing answer','Generating this device’s local candidates…');const desc=await gather(await pc.createAnswer(),g);
   answer={v:1,type:'answer',id:offer.id,sdp:desc.sdp};await output(answer,g);fingerprint=await makeFingerprint();current(g);
   visible('inBlock',false);stopScan();phase='answer-ready';step('Step 2 of 2','Scan this QR on device A','Return to device A, tap Scan QR below its offer, and scan this answer. Do not close either tab.');status('Answer ready','Return the answer QR to device A.');waitConnection(g,OFFER_WAIT_MS);maybeVerify();
  }else if(role==='create'&&offer&&!answer){
   const input=await parseCode($('inCode').value,'answer');current(g);if(input.id!==offer.id)throw Error('This answer belongs to a different offer');
   answer=input;fingerprint=await makeFingerprint();current(g);await pc.setRemoteDescription({type:answer.type,sdp:answer.sdp});current(g);
   visible('inBlock',false);visible('outBlock',false);stopScan();phase='connecting';step('Step 2 of 2','Connecting','Waiting for the direct local link.');status('Connecting','Keep both devices on the same hotspot.');waitConnection(g,CONNECT_WAIT_MS);maybeVerify();
  }else throw Error('Start a new connection first');
 }catch(e){if(g!==generation)return;if(pc&&(pc.signalingState==='stable'||role==='join'&&offer)){newFatal(friendly(e))}else{error(friendly(e));if(role==='create')answer=null}}
 finally{if(g===generation)$('apply').disabled=false}
}
function waitConnection(g,ms=CONNECT_WAIT_MS){if(connectionTimer)clearTimeout(connectionTimer);connectionTimer=setTimeout(()=>{if(g===generation&&!ready&&(!dc||dc.readyState!=='open')){const msg='Could not open a direct local link. Verify the same hotspot and local-network permissions. If it uses masked local addresses, try the optional manual IPv4 fallback or native Android.';lastReport=connectionReport(msg);if(phase==='answer-ready')status('Connection timed out',msg,'error');else newFatal(msg)}},ms)}
function maybeVerify(){if(ready||!dc||dc.readyState!=='open'||!fingerprint)return;if(connectionTimer){clearTimeout(connectionTimer);connectionTimer=null}visible('exchange',false);visible('verification',true);$('fingerprint').textContent=shortFingerprint(fingerprint);$('fullFingerprint').textContent=fingerprint;phase='verifying';$('accept').disabled=localVerified;status('Verify your peer','Compare the 8-character code in person.','active');if(localVerified&&peerVerified)markReady()}
function sendJSON(obj){if(!dc||dc.readyState!=='open')throw Error('The connection is not open');dc.send(JSON.stringify(obj))}
function accept(){if(!fingerprint||!dc||dc.readyState!=='open'||localVerified)return;localVerified=true;$('accept').disabled=true;try{sendJSON({t:'ready',name:localName,code:fingerprint});status('Verification accepted','Waiting for your peer to approve.','active');if(peerVerified)markReady()}catch(e){newFatal(friendly(e))}}
function markReady(){if(ready||!localVerified||!peerVerified)return;ready=true;phase='ready';visible('verification',false);visible('paired',true);$('peerLabel').textContent='Verified: '+peerName;$('chatSubtitle').textContent='Chatting with '+peerName;$('connectionType').textContent='Direct Wi-Fi';$('message').disabled=$('send').disabled=$('attach').disabled=false;status('Verified connection','Local encrypted WebRTC channel.','active')}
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
  peerName=normalizeName(m.name);peerVerified=true;if(localVerified)markReady();return;
 }
 if(!ready)throw Error('Peer sent unverified content');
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
async function scan(){
 if(camera)return;const g=generation;
 try{if(!navigator.mediaDevices?.getUserMedia||typeof jsQR!=='function')throw Error('Camera QR scanning is unavailable here; paste or open the code file instead.');
 const stream=await navigator.mediaDevices.getUserMedia({video:{facingMode:{ideal:'environment'}},audio:false});if(g!==generation||$('inBlock').hidden){stream.getTracks().forEach(t=>t.stop());return}camera=stream;$('camera').srcObject=stream;visible('cameraPanel',true);await $('camera').play();
 const canvas=document.createElement('canvas'),ctx=canvas.getContext('2d',{willReadFrequently:true});let last=0;
 const loop=t=>{if(!camera||g!==generation)return;if(t-last>160&&$('camera').videoWidth){last=t;const v=$('camera'),scale=Math.min(1,850/v.videoWidth);canvas.width=Math.round(v.videoWidth*scale);canvas.height=Math.round(v.videoHeight*scale);ctx.drawImage(v,0,0,canvas.width,canvas.height);const img=ctx.getImageData(0,0,canvas.width,canvas.height);const result=jsQR(img.data,img.width,img.height,{inversionAttempts:'attemptBoth'});if(result?.data?.startsWith('OC1')){$('inCode').value=result.data;stopScan();status('QR code captured','Checking the pairing code…');void apply();return}}
 cameraLoop=requestAnimationFrame(loop)};cameraLoop=requestAnimationFrame(loop);
 }catch(e){stopScan();error(friendly(e))}
}
function stopScan(){if(camera){camera.getTracks().forEach(t=>t.stop());camera=null}if(cameraLoop){cancelAnimationFrame(cameraLoop);cameraLoop=0}$('camera').srcObject=null;visible('cameraPanel',false)}
function downloadText(name,value){const url=URL.createObjectURL(new Blob([value],{type:'text/plain'}));const a=document.createElement('a');a.href=url;a.download=name;a.click();setTimeout(()=>URL.revokeObjectURL(url),1000)}
$('create').onclick=create;$('join').onclick=join;$('apply').onclick=apply;$('disconnect').onclick=()=>reset(false);$('reject').onclick=()=>{reset(false);status('Connection rejected','No messages were released.','error')};$('accept').onclick=accept;$('scan').onclick=scan;$('stopCamera').onclick=stopScan;
$('copy').onclick=async()=>{try{await navigator.clipboard.writeText(currentOutput);status('Code copied','Paste it on the other device.')}catch{$('outCode').focus();$('outCode').select();status('Code selected','Copy it manually.')}};$('saveCode').onclick=()=>downloadText('offline-connect-'+(role==='create'?'offer':'answer')+'.txt',currentOutput);
$('loadCode').onclick=()=>$('codeFile').click();$('codeFile').onchange=async()=>{const file=$('codeFile').files[0];if(file&&file.size<=MAX_CODE){$('inCode').value=await file.text();status('Code loaded','Select Use code to continue.')}else if(file)error('Code file is too large.');$('codeFile').value=''};
$('report').onclick=async()=>{const value=lastReport||connectionReport($('statusDetail').textContent);$('reportText').value=value;visible('reportText',true);try{await navigator.clipboard.writeText(value);$('report').textContent='Report copied'}catch{$('reportText').select();$('report').textContent='Select and copy report'}}; $('compose').onsubmit=sendText;$('attach').onclick=()=>$('fileInput').click();$('fileInput').onchange=()=>{const file=$('fileInput').files[0];$('fileInput').value='';void chooseFile(file)};$('fileAccept').onclick=allowFile;$('fileDecline').onclick=declineFile;
window.addEventListener('pagehide',()=>{stopScan();try{if(pc)pc.close()}catch{}});
if('serviceWorker' in navigator&&/^https?:$/.test(location.protocol)&&window.isSecureContext){navigator.serviceWorker.register('./sw.js',{updateViaCache:'none'}).then(()=>navigator.serviceWorker.ready).then(()=>{$('cacheStatus').textContent='Offline shell ready'}).catch(()=>{$('cacheStatus').textContent='Cache unavailable — keep tab open'})}else {$('cacheStatus').textContent=location.protocol==='file:'?'Standalone HTML':'Use HTTPS / offline HTML'}
})();
