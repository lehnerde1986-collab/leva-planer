/* LeVa Pensionsplaner Service Worker – Version 202612261146: läuft offline, Updates beim nächsten Start */
const C='leva-202612261146',CORE=['./','index.html','manifest.webmanifest','icon2-192.png','icon2-512.png','icon2-m192.png','icon2-m512.png'];
self.addEventListener('install',e=>{e.waitUntil(caches.open(C).then(c=>c.addAll(CORE)).then(()=>self.skipWaiting()));});
self.addEventListener('activate',e=>{e.waitUntil(caches.keys().then(ks=>Promise.all(ks.filter(k=>k!==C).map(k=>caches.delete(k)))).then(()=>self.clients.claim()));});
self.addEventListener('fetch',e=>{const r=e.request;if(r.method!=='GET')return;const u=new URL(r.url);
  if(u.hostname.includes('firestore.googleapis.com')||u.hostname.includes('identitytoolkit')||u.hostname.includes('securetoken')||u.hostname.includes('firebasestorage')||u.pathname.includes('/__media/'))return;
  if(u.pathname.endsWith('version.json'))return;
  if(r.mode==='navigate'||u.pathname.endsWith('/index.html')){e.respondWith(fetch(r,{cache:'no-store'}).then(x=>{const cp=x.clone();caches.open(C).then(c=>c.put('index.html',cp));return x;}).catch(()=>caches.match('index.html')));return;}
  e.respondWith(caches.match(r).then(m=>m||fetch(r).then(x=>{if(x.ok||x.type==='opaque'){const cp=x.clone();caches.open(C).then(c=>c.put(r,cp));}return x;})));});
