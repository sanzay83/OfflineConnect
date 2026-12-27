// Optional real WebRTC transport check. Requires @roamhq/wrtc@0.10.0 (Node).
// Uses peer connections and UDP on this machine, not a physical phone hotspot.
const assert=require('node:assert/strict'),vm=require('node:vm'),fs=require('node:fs'),{webcrypto}=require('node:crypto');
const {RTCPeerConnection}=require('@roamhq/wrtc');
const source=fs.readFileSync('docs/app.js','utf8');
class Element{
 constructor(){this.children=[];this.textContent='';this.value='';this.hidden=false;this.disabled=false;this.style={};this.dataset={};this.className='';this.parent=null}
 append(...children){for(const c of children){this.children.push(c);c.parent=this}}
 replaceChildren(...children){this.children=[];this.append(...children)}
 querySelector(selector){return selector==='.empty'?this.children.find(c=>c.className==='empty')||null:null}
 remove(){if(this.parent)this.parent.children=this.parent.children.filter(c=>c!==this)}
 get firstElementChild(){return this.children[0]}
 click(){}focus(){}select(){}
 set innerHTML(value){this._html=value}
 get innerHTML(){return this._html||''}
}
function context(){
 const elems=new Map(), get=id=>{if(!elems.has(id))elems.set(id,new Element());return elems.get(id)};
 const ctx=vm.createContext({TextEncoder,TextDecoder,Blob,Uint8Array,ArrayBuffer,URL,CompressionStream,DecompressionStream,crypto:webcrypto,btoa,atob,RTCPeerConnection,matchMedia:()=>({matches:false}),localStorage:{getItem:()=>null,setItem:()=>{}},navigator:{},location:{protocol:'file:'},window:{RTCPeerConnection,addEventListener(){}},document:{getElementById:get,createElement:()=>new Element(),documentElement:new Element()},setTimeout,clearTimeout,console});
 const code=source.replace(/\}\)\(\);\s*$/, 'globalThis.api={create,join,apply,accept,sendText,reset,get:()=>({ready,phase,fingerprint,connection:pc?.connectionState,channel:dc?.readyState}),connectionReport,lastReport:()=>lastReport};})();');
 vm.runInContext(code,ctx);return{api:ctx.api,get}
}
async function until(predicate,name,ms=25000){const end=Date.now()+ms;while(Date.now()<end){if(predicate())return;await new Promise(r=>setTimeout(r,50))}throw Error('Timed out: '+name)}
(async()=>{
 const A=context(),B=context();try{
  A.get('nickname').value='A';B.get('nickname').value='B';
  await A.api.create();if(!A.get('outCode').value)console.log('Offer failed:',A.get('statusDetail').textContent,A.api.lastReport());assert.match(A.get('outCode').value,/^OC1/);console.log('PASS real browser-compatible WebRTC offer gathered');
  await B.api.join();B.get('inCode').value=A.get('outCode').value;await B.api.apply();assert.match(B.get('outCode').value,/^OC1/);console.log('PASS real answer gathered');
  A.get('inCode').value=B.get('outCode').value;await A.api.apply();
  await until(()=>A.api.get().channel==='open'&&B.api.get().channel==='open','direct local RTC data channel');
  assert(A.api.get().connection==='connected');assert(B.api.get().connection==='connected');console.log('PASS real encrypted direct data channels opened');
  assert.match(A.get('fingerprint').textContent,/^[0-9A-HJKMNP-TV-Z]{8}$/);assert.equal(A.get('fingerprint').textContent,B.get('fingerprint').textContent);assert.equal(A.get('fullFingerprint').textContent,B.get('fullFingerprint').textContent);console.log('PASS eight-character display and full comparison match');
  A.api.accept();assert(!A.api.get().ready);B.api.accept();await until(()=>A.api.get().ready&&B.api.get().ready,'both verify');console.log('PASS both peer confirmations required');
  A.get('message').value='नमस्ते from A';A.api.sendText({preventDefault(){}});await until(()=>B.get('messages').children.some(b=>b.children.some(x=>x.textContent==='नमस्ते from A')),'A to B');console.log('PASS A to B text over real WebRTC');
  B.get('message').value='Hello from B';B.api.sendText({preventDefault(){}});await until(()=>A.get('messages').children.some(b=>b.children.some(x=>x.textContent==='Hello from B')),'B to A');console.log('PASS B to A text over real WebRTC');
  console.log('TOTAL 7 real local WebRTC checks passed; no physical device/hotspot tested');
 }finally{A.api.reset();B.api.reset()}
})().then(()=>setTimeout(()=>process.exit(0),100)).catch(e=>{console.error(e);setTimeout(()=>process.exit(1),100)});
