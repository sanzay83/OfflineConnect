const assert=require('node:assert/strict'),vm=require('node:vm'),fs=require('node:fs'),{webcrypto}=require('node:crypto');
const path=require('path'),vendor=fs.existsSync(path.join(__dirname,'vendor'))?path.join(__dirname,'vendor'):path.join(__dirname,'../docs/vendor');
const qrcode=require(path.join(vendor,'qrcode.js')),jsQR=require(path.join(vendor,'jsQR.js'));
const source=fs.readFileSync(require('path').join(__dirname,fs.existsSync(require('path').join(__dirname,'app.js'))?'app.js':'../docs/app.js'),'utf8');
class Track{constructor(kind){this.kind=kind;this.enabled=true;this.stopped=false}stop(){this.stopped=true}}
class MediaStream{constructor(tracks){this.tracks=tracks}getTracks(){return this.tracks}}
class Element{
 constructor(){this.children=[];this.textContent='';this.value='';this.hidden=false;this.disabled=false;this.style={};this.dataset={};this.className='';this.parent=null;this.classList={add(){},remove(){},toggle(){}};this.srcObject=null}
 append(...children){for(const c of children){this.children.push(c);c.parent=this}}
 replaceChildren(...children){this.children=[];this.append(...children)}
 querySelector(selector){return selector==='.empty'?this.children.find(c=>c.className==='empty')||null:null}
 remove(){if(this.parent)this.parent.children=this.parent.children.filter(c=>c!==this)}
 get firstElementChild(){return this.children[0]}
 click(){} focus(){} select(){} setAttribute(){} pause(){} play(){return Promise.resolve()}
 set innerHTML(value){this._html=value}
 get innerHTML(){return this._html||''}
}
function context(){
 const elems=new Map();const get=id=>{if(!elems.has(id))elems.set(id,new Element());return elems.get(id)};
 const ctx=vm.createContext({TextEncoder,TextDecoder,Blob,Uint8Array,ArrayBuffer,URL,qrcode,jsQR,CompressionStream,DecompressionStream,crypto:webcrypto,btoa,atob,matchMedia:()=>({matches:false}),localStorage:{getItem:()=>null,setItem:()=>{}},navigator:{mediaDevices:{getUserMedia:async(q)=>{const tracks=[new Track('audio'),...(q.video?[new Track('video')]:[])];return new MediaStream(tracks)}}},Track,MediaStream,location:{protocol:'file:'},window:{addEventListener(){}},document:{getElementById:get,createElement:()=>new Element(),documentElement:new Element(),body:new Element()},setTimeout,clearTimeout,setInterval,clearInterval,console});
 const modified=source.replace(/\}\)\(\);\s*$/, `globalThis.api={makeQR,makePairQR,compactQRText,expandQRText,scanInput,stopScan,makeCode,parseCode,trimLocalCandidates,checkSDP,isLocalAddress,hash,makeFingerprint,randomID,shortFingerprint,addManualCandidates,onData,chooseFile,allowFile,declineFile,accept,sendText,reset,bubble, dial,answerIncoming,finishCall,callMessage,mediaReady,get:()=>({ready,incoming,outgoing,peerName,localVerified,peerVerified,call,peerCalls}),setSession:(chan,fp,name)=>{dc=chan;const ts=['audio','video'].map(kind=>{const sender={track:null,replaceTrack:async(t)=>{sender.track=t}};return {receiver:{track:new Track(kind)},sender,currentDirection:'sendrecv'}});pc={getTransceivers:()=>ts,getSenders:()=>ts.map(t=>t.sender),getReceivers:()=>ts.map(t=>t.receiver),close(){}}; fingerprint=fp; localName=name; localVerified=false;peerVerified=false;ready=false;},setDescriptions:(o,a)=>{offer=o;answer=a;},generation:()=>generation};})();`);
 vm.runInContext(modified,ctx);return{api:ctx.api,get};
}
const test=(name,fn)=>Promise.resolve().then(fn).then(()=>console.log('PASS '+name));
function sdp(address='192.168.43.21',kind='host'){return 'v=0\r\nm=application 9 UDP/DTLS/SCTP webrtc-datachannel\r\na=fingerprint:sha-256 AA:BB\r\na=candidate:1 1 udp 123 '+address+' 12345 typ '+kind+'\r\n'}
(async()=>{
 const A=context(),B=context(),o={v:3,type:'offer',id:'a'.repeat(32),sdp:sdp()},a={v:3,type:'answer',id:o.id,sdp:sdp('device-13.local')};let count=0;
 async function run(n,fn){await test(n,fn);count++}
 await run('valid private and mDNS hosts',()=>{for(const a of ['10.1.2.3','172.16.0.9','192.168.1.5','169.254.1.3','fe80::1234','fd00::1','dev-123.local'])assert(A.api.isLocalAddress(a))});
 await run('public hosts rejected',()=>{for(const a of ['8.8.8.8','172.32.0.1','192.167.1.5','203.0.113.1','2001:db8::1','example.com'])assert(!A.api.isLocalAddress(a))});
 await run('relay and public candidates rejected',()=>{assert.throws(()=>A.api.checkSDP(sdp('192.168.1.1','relay')));assert.throws(()=>A.api.checkSDP(sdp('8.8.8.8')))});
 await run('no-candidate path fails safely',()=>assert.throws(()=>A.api.trimLocalCandidates('v=0\r\n')));
 await run('signaling code compression round trip',async()=>{const code=await A.api.makeCode(o);const parsed=await B.api.parseCode(code,'offer');assert.equal(JSON.stringify(parsed),JSON.stringify(o))});
 function decodeQR(qr){
  const modules=qr.getModuleCount(),scale=4,margin=4,size=(modules+2*margin)*scale,rgba=new Uint8ClampedArray(size*size*4).fill(255);
  for(let row=0;row<modules;row++)for(let col=0;col<modules;col++)if(qr.isDark(row,col))for(let y=0;y<scale;y++)for(let x=0;x<scale;x++){const i=(((row+margin)*scale+y)*size+(col+margin)*scale+x)*4;rgba[i]=rgba[i+1]=rgba[i+2]=0}
  return jsQR(rgba,size,size,{inversionAttempts:'dontInvert'})?.data;
 }
 await run('offer and answer QR round trip via bundled decoder',async()=>{for(const obj of [o,a]){const code=await A.api.makeCode(obj);const qr=A.api.makeQR(code);const decoded=decodeQR(qr);assert.equal(decoded,code);assert.equal(JSON.stringify(await B.api.parseCode(decoded,obj.type)),JSON.stringify(obj))}});
 await run('dense QR and low-error-correction fallback round trip',()=>{const code='OC1Z.'+'abcXYZ012_-'.repeat(235);assert.equal(decodeQR(A.api.makeQR(code)),code)});
 await run('compact alphanumeric QR reversibly encodes even and odd byte lengths',()=>{
  for(const n of [1,2,3,255,256,257,1250]){const bytes=Uint8Array.from({length:n},(_,i)=>(i*71+13)%256),code='OC1Z.'+Buffer.from(bytes).toString('base64url');assert.equal(A.api.expandQRText(A.api.compactQRText(code)),code)}
  assert.equal(A.api.expandQRText('OCQZ:ZZZZ'),null);assert.equal(A.api.expandQRText('OCQZ:~~~'),null);
 });
 await run('single compact QR offer and answer decode to exact original signaling',async()=>{
  for(const obj of [o,a]){const code=await A.api.makeCode(obj),qr=A.api.makePairQR(code),decoded=decodeQR(qr);assert.equal(A.api.expandQRText(decoded),code);assert(B.api.scanInput(decoded));assert.equal(B.get('inCode').value,code);assert.equal(JSON.stringify(await B.api.parseCode(code,obj.type)),JSON.stringify(obj))}
 });
 await run('single QR smaller for realistic-length encoded payload',()=>{
  const bytes=Uint8Array.from({length:1350},(_,i)=>(i*53+11)%256),code='OC1Z.'+Buffer.from(bytes).toString('base64url');
  const ordinary=A.api.makeQR(code),packed=A.api.makePairQR(code);assert(packed.getModuleCount()<ordinary.getModuleCount());console.log('QR module side: '+ordinary.getModuleCount()+' → '+packed.getModuleCount());assert.equal(A.api.expandQRText(decodeQR(packed)),code);
 });
 await run('oversize QR falls back rather than corrupting payload',()=>{assert.throws(()=>A.api.makeQR('OC1.'+'x'.repeat(4000)),/too large/)});
 await run('scanner accepts only Offline Connect code shape',()=>{assert(!A.api.scanInput('https://example.com'));assert(!A.api.scanInput('OC1Z.bad!'));assert(A.api.scanInput('OC1Z.abcXYZ_012'));assert.equal(A.get('inCode').value,'OC1Z.abcXYZ_012');assert(!A.get('useQR').hidden)});
 await run('wrong code type and malformed codes rejected', async()=>{const code=await A.api.makeCode(o);await assert.rejects(B.api.parseCode(code,'answer'));await assert.rejects(B.api.parseCode('bad','offer'))});
 await run('eight numeric digits including leading zero',()=>{assert.equal(A.api.shortFingerprint('0000 0000 0000 0001'),'00000001');assert.match(A.api.shortFingerprint('FFFF FFFF FFFF FFFF'),/^\d{8}$/)});
 await run('manual host fallback preserves SDP media sections',()=>{const multi=sdp('device.local')+'m=audio 9 UDP/TLS/RTP/SAVPF 111\r\n'+ 'a=candidate:2 1 udp 123 other.local 45678 typ host\r\n';const result=A.api.addManualCandidates(multi,'192.168.1.40');const sections=result.split('m=audio');assert.match(sections[0],/192\.168\.1\.40 12345/);assert.match(sections[1],/192\.168\.1\.40 45678/)});
 await run('both peers compute same transcript code',async()=>{A.api.setDescriptions(o,a);B.api.setDescriptions(o,a);const x=await A.api.makeFingerprint(),y=await B.api.makeFingerprint();assert.equal(x,y);assert.match(x,/^[A-F0-9]{4}( [A-F0-9]{4}){3}$/);B.api.setDescriptions(o,{...a,sdp:sdp('dev-2.local')});assert.notEqual(x,await B.api.makeFingerprint())});
 const fingerprint=await A.api.makeFingerprint(),queueA=[],queueB=[];const chanA={readyState:'open',bufferedAmount:0,send:x=>queueB.push(x)},chanB={readyState:'open',bufferedAmount:0,send:x=>queueA.push(x)};
 A.api.setSession(chanA,fingerprint,'Alice');B.api.setSession(chanB,fingerprint,'Bob');
 const drain=async()=>{while(queueA.length||queueB.length){while(queueA.length)await A.api.onData(queueA.shift(),A.api.generation());while(queueB.length)await B.api.onData(queueB.shift(),B.api.generation())}};
 await run('unverified text rejected',()=>assert.rejects(A.api.onData(JSON.stringify({t:'text',text:'test'}),A.api.generation())));
 await run('one-sided acceptance insufficient',async()=>{A.api.accept();await drain();assert(!A.api.get().ready&&!B.api.get().ready)});
 await run('both sides must accept before sending',async()=>{B.api.accept();await drain();assert(A.api.get().ready&&B.api.get().ready);assert.equal(A.api.get().peerName,'Bob');assert.equal(B.api.get().peerName,'Alice')});
 await run('verified Unicode messages through data handler',async()=>{A.get('message').value='नमस्ते 👋';A.api.sendText({preventDefault(){}});await drain();const b=B.get('messages').children.at(-1);assert(b.children.some(x=>x.textContent==='नमस्ते 👋'))});
 await run('reverse text handled',async()=>{B.get('message').value='Reply';B.api.sendText({preventDefault(){}});await drain();assert(A.get('messages').children.at(-1).children.some(x=>x.textContent==='Reply'))});
 const file=new Blob(['test file bytes — नेपाली'.repeat(2000)]);Object.defineProperty(file,'name',{value:'test.txt'});
 await run('file offer waits for acceptance',async()=>{await A.api.chooseFile(file);await drain();assert(B.api.get().incoming);assert.equal(B.api.get().incoming.received,0);assert(!B.api.get().incoming.accepted)});
 await run('file transferred in chunks and SHA-256 checked',async()=>{B.api.allowFile();await drain();for(let i=0;i<100;i++){await new Promise(r=>setTimeout(r,5));await drain();if(!A.api.get().outgoing)break}assert(!A.api.get().outgoing);assert(!B.api.get().incoming);const received=B.get('messages').children.at(-1);assert(received.children.some(x=>x.textContent==='Download file'));assert(A.get('messages').children.at(-1).children.some(x=>x.textContent==='Delivered: test.txt'))});
 await run('verified call capability exchanged',()=>{assert(A.api.get().peerCalls&&B.api.get().peerCalls)});
 await run('incoming voice call waits for explicit answer',async()=>{await A.api.dial('voice');await drain();assert.equal(A.api.get().call.state,'outgoing');assert.equal(B.api.get().call.state,'incoming');assert.equal(B.api.get().call.stream,null);assert(A.api.get().call.stream.getTracks().every(t=>!t.enabled))});
 await run('decline returns both to chat and stops capture',async()=>{const tracks=A.api.get().call.stream.getTracks();B.api.finishCall(true,'Call declined');await drain();assert(!A.api.get().call&&!B.api.get().call);assert(tracks.every(t=>t.stopped))});
 await run('answer starts two-way media and voice-only capture',async()=>{await A.api.dial('voice');await drain();await B.api.answerIncoming();await drain();assert.equal(A.api.get().call.state,'active');assert.equal(B.api.get().call.state,'active');assert(A.api.get().call.stream.getTracks().every(t=>t.enabled&&t.kind==='audio'));assert(B.api.get().call.stream.getTracks().every(t=>t.enabled))});
 await run('mute and hold preserve connection',async()=>{A.get('muteCall').onclick();assert(!A.api.get().call.stream.getTracks()[0].enabled);A.get('holdCall').onclick();await drain();assert(B.api.get().call.remoteHold);assert(!B.api.get().call.stream.getTracks()[0].enabled);A.get('holdCall').onclick();await drain();assert(B.api.get().call.stream.getTracks()[0].enabled);A.get('muteCall').onclick();assert(A.api.get().call.stream.getTracks()[0].enabled);A.api.finishCall(true);await drain();assert(A.api.get().ready&&B.api.get().ready)});
 await run('video call camera switch and disconnect cleanup',async()=>{await B.api.dial('video');await drain();await A.api.answerIncoming();await drain();assert(A.api.get().call.stream.getTracks().some(t=>t.kind==='video'&&t.enabled));A.get('cameraCall').onclick();assert(A.api.get().call.stream.getTracks().some(t=>t.kind==='video'&&!t.enabled));const tracks=A.api.get().call.stream.getTracks();A.api.finishCall(true);await drain();assert(tracks.every(t=>t.stopped));assert(!B.api.get().call)});
 await run('disconnect clears ready state and disables send',()=>{A.api.reset();assert(!A.api.get().ready);assert(A.get('send').disabled)});
 console.log('TOTAL '+count+' checks passed (protocol logic with simulated data channel, not radio/WebRTC transport)');
})().catch(e=>{console.error(e);process.exitCode=1});
