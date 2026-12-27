const assert=require('node:assert/strict'),vm=require('node:vm'),fs=require('node:fs'),{webcrypto}=require('node:crypto');
const source=fs.readFileSync('docs/app.js','utf8');
class Element{
 constructor(){this.children=[];this.textContent='';this.value='';this.hidden=false;this.disabled=false;this.style={};this.dataset={};this.className='';this.parent=null}
 append(...children){for(const c of children){this.children.push(c);c.parent=this}}
 replaceChildren(...children){this.children=[];this.append(...children)}
 querySelector(selector){return selector==='.empty'?this.children.find(c=>c.className==='empty')||null:null}
 remove(){if(this.parent)this.parent.children=this.parent.children.filter(c=>c!==this)}
 get firstElementChild(){return this.children[0]}
 click(){} focus(){} select(){}
 set innerHTML(value){this._html=value}
 get innerHTML(){return this._html||''}
}
function context(stubTimers=false){
 const elems=new Map();const get=id=>{if(!elems.has(id))elems.set(id,new Element());return elems.get(id)};
 const timers=[];const fakeSet=(fn,ms)=>{const t={fn,ms,cleared:false};timers.push(t);return t};const fakeClear=t=>{if(t)t.cleared=true};const ctx=vm.createContext({TextEncoder,TextDecoder,Blob,Uint8Array,ArrayBuffer,URL,CompressionStream,DecompressionStream,crypto:webcrypto,btoa,atob,matchMedia:()=>({matches:false}),localStorage:{getItem:()=>null,setItem:()=>{}},navigator:{},location:{protocol:'file:'},window:{addEventListener(){}},document:{getElementById:get,createElement:()=>new Element(),documentElement:new Element()},setTimeout:stubTimers?fakeSet:setTimeout,clearTimeout:stubTimers?fakeClear:clearTimeout,console});
 const modified=source.replace(/\}\)\(\);\s*$/, `globalThis.api={makeCode,parseCode,trimLocalCandidates,checkSDP,isLocalAddress,hash,makeFingerprint,shortFingerprint,validatedIPv4,addManualCandidates,candidateSummary,connectionReport,waitConnection,randomID,onData,chooseFile,allowFile,declineFile,accept,sendText,reset,bubble, get:()=>({ready,incoming,outgoing,peerName,localVerified,peerVerified}),setSession:(chan,fp,name)=>{dc=chan; fingerprint=fp; localName=name; localVerified=false;peerVerified=false;ready=false;},setDescriptions:(o,a)=>{offer=o;answer=a;},testPhase:(v)=>{phase=v;role="join";},lastReport:()=>lastReport,timeouts:()=>({OFFER_WAIT_MS,CONNECT_WAIT_MS,GATHER_WAIT_MS}),generation:()=>generation};})();`);
 vm.runInContext(modified,ctx);return{api:ctx.api,get,timers};
}
const test=(name,fn)=>Promise.resolve().then(fn).then(()=>console.log('PASS '+name));
function sdp(address='192.168.43.21',kind='host'){return 'v=0\r\nm=application 9 UDP/DTLS/SCTP webrtc-datachannel\r\na=fingerprint:sha-256 AA:BB\r\na=candidate:1 1 udp 123 '+address+' 12345 typ '+kind+'\r\n'}
(async()=>{
 const A=context(),B=context(),o={v:1,type:'offer',id:'a'.repeat(32),sdp:sdp()},a={v:1,type:'answer',id:o.id,sdp:sdp('device-13.local')};let count=0;
 async function run(n,fn){await test(n,fn);count++}
 await run('valid private and mDNS hosts',()=>{for(const a of ['10.1.2.3','172.16.0.9','192.168.1.5','169.254.1.3','fe80::1234','fd00::1','dev-123.local'])assert(A.api.isLocalAddress(a))});
 await run('public hosts rejected',()=>{for(const a of ['8.8.8.8','172.32.0.1','192.167.1.5','203.0.113.1','2001:db8::1','example.com'])assert(!A.api.isLocalAddress(a))});
 await run('relay and public candidates rejected',()=>{assert.throws(()=>A.api.checkSDP(sdp('192.168.1.1','relay')));assert.throws(()=>A.api.checkSDP(sdp('8.8.8.8')))});
 await run('manual fallback requires own private IPv4',()=>{assert.equal(A.api.validatedIPv4('192.168.43.2'),'192.168.43.2');assert.equal(A.api.validatedIPv4(''),'');for(const ip of ['8.8.8.8','127.0.0.1','example.local','::1','192.168.1.300'])assert.throws(()=>A.api.validatedIPv4(ip))});
 await run('manual fallback preserves mDNS and adds valid private host candidate',()=>{const src=sdp('dev-1.local')+'a=end-of-candidates\r\n';const fixed=A.api.addManualCandidates(src,'192.168.43.2');assert(fixed.includes('dev-1.local'));assert.match(fixed,/a=candidate:oc0 1 udp 123 192\.168\.43\.2 12345 typ host/);assert(fixed.indexOf('a=candidate:oc0')<fixed.indexOf('a=end-of-candidates'));assert(A.api.checkSDP(fixed));assert.equal(A.api.addManualCandidates(src,''),src);assert.equal(A.api.addManualCandidates(sdp(),'192.168.43.2'),sdp());assert.deepEqual(JSON.parse(JSON.stringify(A.api.candidateSummary(fixed))),{udp:2,tcp:0,mdns:1,ip:1})});
 await run('diagnostics omit actual pairing code and local addresses',()=>{const report=A.api.connectionReport('failed OC1Z.secret123 192.168.43.2 device-abc.local');assert(!report.includes('secret123'));assert(!report.includes('192.168.43.2'));assert(!report.includes('device-abc.local'))});
 await run('answer window and connection timeout are distinct and answer survives timeout',()=>{const C=context(true);const ms=C.api.timeouts();assert.equal(ms.OFFER_WAIT_MS,180000);assert.equal(ms.CONNECT_WAIT_MS,90000);assert.equal(ms.GATHER_WAIT_MS,15000);C.api.testPhase('answer-ready');C.get('outCode').value='example-answer';C.api.waitConnection(C.api.generation(),ms.OFFER_WAIT_MS);assert.equal(C.timers.at(-1).ms,180000);C.timers.at(-1).fn();assert.equal(C.get('outCode').value,'example-answer');assert.equal(C.get('status').textContent,'Connection timed out');assert.match(C.api.lastReport(),/local connection timeout/);});
 await run('no-candidate path fails safely',()=>assert.throws(()=>A.api.trimLocalCandidates('v=0\r\n')));
 await run('signaling code compression round trip',async()=>{const code=await A.api.makeCode(o);const parsed=await B.api.parseCode(code,'offer');assert.equal(JSON.stringify(parsed),JSON.stringify(o))});
 await run('wrong code type and malformed codes rejected', async()=>{const code=await A.api.makeCode(o);await assert.rejects(B.api.parseCode(code,'answer'));await assert.rejects(B.api.parseCode('bad','offer'))});
 await run('QR rendering supports real pairing payload',async()=>{const qrcode=require('../docs/vendor/qrcode.js');const code=await A.api.makeCode(o);const qr=qrcode(0,'M');qr.addData(code);qr.make();assert(qr.getModuleCount()>20);assert(qr.createSvgTag().includes('<svg'))});
 await run('both peers compute same transcript code',async()=>{A.api.setDescriptions(o,a);B.api.setDescriptions(o,a);const x=await A.api.makeFingerprint(),y=await B.api.makeFingerprint();assert.equal(x,y);assert.match(x,/^[A-F0-9]{4}( [A-F0-9]{4}){3}$/);B.api.setDescriptions(o,{...a,sdp:sdp('dev-2.local')});assert.notEqual(x,await B.api.makeFingerprint())});
 await run('short verification code is exactly eight unambiguous characters',()=>{const full='ABCD 1234 EF56 7890',short=A.api.shortFingerprint(full);assert.match(short,/^[0-9A-HJKMNP-TV-Z]{8}$/);assert.equal(short,B.api.shortFingerprint(full));assert.notEqual(short,A.api.shortFingerprint('ABCD 1234 EE56 7890'));assert.equal(A.api.shortFingerprint('0000 0000 0000 0000'),'00000000')});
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
 await run('disconnect clears ready state and disables send',()=>{A.api.reset();assert(!A.api.get().ready);assert(A.get('send').disabled)});
 console.log('TOTAL '+count+' checks passed (protocol logic with simulated data channel, not radio/WebRTC transport)');
})().catch(e=>{console.error(e);process.exitCode=1});
