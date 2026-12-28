const CACHE='offline-connect-web-v0.4.2';
const ASSETS=['./','./index.html','./style.css','./app.js','./icon.svg','./manifest.webmanifest','./vendor/qrcode.js','./vendor/jsQR.js','./Offline-Connect-Web-0.4.2.html'];
self.addEventListener('install',event=>event.waitUntil(caches.open(CACHE).then(cache=>cache.addAll(ASSETS)).then(()=>self.skipWaiting())));
self.addEventListener('activate',event=>event.waitUntil(caches.keys().then(keys=>Promise.all(keys.filter(k=>k.startsWith('offline-connect-web-')&&k!==CACHE).map(k=>caches.delete(k)))).then(()=>self.clients.claim())));
self.addEventListener('fetch',event=>{
 if(event.request.method!=='GET'||new URL(event.request.url).origin!==self.location.origin)return;
 let url=new URL(event.request.url);
 let base=new URL('./',self.location.href);
 // Installer downloads bypass the offline app shell and its cache.
 if(url.pathname.startsWith(new URL('downloads/',base).pathname))return;
 if(!ASSETS.some(path=>new URL(path,base).pathname===url.pathname)&&event.request.mode!=='navigate')return;
 event.respondWith(caches.open(CACHE).then(async cache=>{const cached=await cache.match(event.request,{ignoreSearch:true});if(cached)return cached;if(event.request.mode==='navigate')return (await cache.match('./index.html'))||fetch(event.request);return fetch(event.request);}));
});
