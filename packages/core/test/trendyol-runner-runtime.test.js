import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
const source=readFileSync(new URL('../../../apps/android/app/src/main/assets/scanner/trendyol-runner.js',import.meta.url),'utf8');
class N{
 constructor(tag,attrs={},text=''){this.tagName=tag;this.attributes=attrs;this.className=attrs.class||'';this.ownText=text;this.children=[];this.parentElement=null;this.hidden=false;this.currentSrc=attrs.src||'';this.src=attrs.src||'';this.href=attrs.href||'';}
 append(n){n.parentElement=this;this.children.push(n);return n;}
 get innerText(){return [this.ownText,...this.children.map(x=>x.innerText)].filter(Boolean).join(' ');}
 get textContent(){return this.innerText;} getAttribute(k){return this.attributes[k]??null;} hasAttribute(k){return Object.hasOwn(this.attributes,k);}
 matches(s){return s.split(',').some(x=>match(this,x.trim()));}
 querySelectorAll(s){const sels=s.split(',').map(x=>x.trim()),out=[];const walk=n=>n.children.forEach(c=>{if(sels.some(x=>match(c,x)))out.push(c);walk(c);});walk(this);return out;}
 querySelector(s){return this.querySelectorAll(s)[0]||null;}
}
function match(n,s){const b=s.split(/\s+/).filter(Boolean);if(b.length>1){let c=n;if(!match(c,b.at(-1)))return false;for(let i=b.length-2;i>=0;i--){c=c.parentElement;while(c&&!match(c,b[i]))c=c.parentElement;if(!c)return false;}return true;}const q=b[0],tag=q.match(/^[a-z][a-z0-9-]*/i)?.[0];if(tag&&n.tagName!==tag.toLowerCase())return false;for(const x of q.matchAll(/\.([a-zA-Z0-9_-]+)/g))if(!String(n.className).split(/\s+/).includes(x[1]))return false;for(const x of q.matchAll(/\[([^\]=~*^$|]+)(?:([*^$~|]?=)["']?([^\]"']*)["']?)?\]/g)){const v=n.getAttribute(x[1].trim());if(v==null)return false;if(x[2]==='='&&v!==x[3])return false;if(x[2]==='*='&&!v.includes(x[3]))return false;if(x[2]==='^='&&!v.startsWith(x[3]))return false;if(x[2]==='$='&&!v.endsWith(x[3]))return false;}return true;}
function card(id='123456789',price=true,badge=80,current=129990,original=649950){const w=new N('div',{class:'p-card-wrppr with-campaign-view'}),inner=w.append(new N('div',{class:'p-card-chldrn-cntnr card-border'})),a=inner.append(new N('a',{href:'https://www.trendyol.com/ornek-p-'+id}));a.append(new N('img',{src:'https://cdn.dsmcdn.com/product.jpg'}));a.append(new N('span',{class:'prdct-desc-cntnr-name hasRatings'},'Örnek ürün başlığı'));if(price){const p=a.append(new N('div',{class:'price-promotion-container'}));p.append(new N('div',{class:'prc-box-dscntd'},(current/100).toFixed(2).replace('.',',')+' TL'));p.append(new N('div',{class:'prc-box-orgnl'},(original/100).toFixed(2).replace('.',',')+' TL'));}if(badge!=null)w.append(new N('div',{class:'product-flash-badge'},'-%'+badge));return w;}
function productDetail(id='1205987790',badge=80,current=129990,original=649950){const root=new N('body');const scope=root.append(new N('section',{class:'product-detail-container'}));scope.append(new N('h1',{},'Çizgili İp Tül Perde Kalın Gramajlı'));const price=scope.append(new N('div',{class:'product-price-container'}));price.append(new N('div',{class:'prc-box-dscntd'},(current/100).toFixed(2).replace('.',',')+' TL'));price.append(new N('div',{class:'prc-box-orgnl'},(original/100).toFixed(2).replace('.',',')+' TL'));scope.append(new N('span',{class:'product-discount-badge'},'-%'+badge));scope.append(new N('img',{src:'https://cdn.dsmcdn.com/product-detail.jpg',alt:'Çizgili İp Tül Perde'}));return root;}
function env(root,onScroll,pageUrl='https://www.trendyol.com/sr?q=fixture',storage=new Map()){let visibility='visible';const parsedUrl=new URL(pageUrl),listeners=new Map(),events=[],batches=[];const localStore={getItem(k){return storage.has(k)?storage.get(k):null;},setItem(k,v){storage.set(k,String(v));},removeItem(k){storage.delete(k);}};const doc={body:root,documentElement:{scrollHeight:5000},get visibilityState(){return visibility;},addEventListener(k,f){if(!listeners.has(k))listeners.set(k,new Set());listeners.get(k).add(f);},removeEventListener(k,f){listeners.get(k)?.delete(f);},dispatchEvent(k){for(const f of listeners.get(k)||[])f();},querySelectorAll(s){return root.querySelectorAll(s);},querySelector(){return null;}};const win={innerHeight:800,scrollY:0,pageYOffset:0,localStorage:localStore,getComputedStyle(node,pseudo){return{display:'block',visibility:'visible',contentVisibility:'visible',opacity:'1',content:node?.getAttribute(pseudo==='::before'?'beforeContent':'afterContent')||'none'};},scrollTo(x,y){this.scrollY=Number(y)||0;this.pageYOffset=this.scrollY;},scrollBy({top}){this.scrollY+=top;this.pageYOffset=this.scrollY;onScroll?.();}};win.Trend2NativeScanner={onEvent(raw){events.push(JSON.parse(raw));},onBatch(raw){const b=JSON.parse(raw);batches.push(b);win.Trend2TrendyolScanner.ackBatch(b.batchId,{ok:true,stored:b.items.length,serverStored:0,newlyDiscovered:b.items.length,enqueued:b.items.length});return true;}};vm.runInNewContext(source,{window:win,document:doc,location:{hostname:parsedUrl.hostname,pathname:parsedUrl.pathname,href:parsedUrl.href},localStorage:localStore,URL,Set,Map,Math,Date,Number,String,RegExp,Promise,Array,Object,JSON,Error,setTimeout,clearTimeout});return{window:win,events,batches,storage,visibility(v){visibility=v;doc.dispatchEvent('visibilitychange');}};}
function done(e){const old=e.events.find(x=>x.type==='finished');if(old)return Promise.resolve(old);return new Promise((resolve,reject)=>{const start=Date.now();const poll=()=>{const x=e.events.find(y=>y.type==='finished');if(x)return resolve(x);if(Date.now()-start>15000)return reject(Error('scanner finished timeout'));setTimeout(poll,25);};poll();});}

test('UTF-8 byte measurement matches the native byte representation',()=>{
 const e=env(new N('body'));
 const sample='Trend2 منتج عربي Türkçe 🛍️';
 assert.equal(e.window.Trend2TrendyolScanner.utf8ByteLengthForTest(sample),Buffer.byteLength(sample,'utf8'));
 assert.equal(e.window.Trend2TrendyolScanner.maxBatchWireBytesForTest,28*1024);
});

test('splits large multi-image batches using complete UTF-8 payload bytes',async()=>{
 const root=new N('body');
 const imageAttributes=['data-zoom-image','data-original','data-src','data-lazy-src',
   'data-image','data-original-src','data-product-image','data-t2-gate-src'];
 for(let i=0;i<7;i++){
   const product=card(String(800000000+i),true,80);
   const img=product.querySelector('img');
   imageAttributes.forEach((key,j)=>{
     img.attributes[key]='https://cdn.dsmcdn.com/mnresize/600/-/ty1/product/media/'+i+'-'+j+'-'+('x'.repeat(900))+'.jpg';
   });
   root.append(product);
 }
 const e=env(root);
 assert.equal(e.window.Trend2TrendyolScanner.start({
   speedLevel:10,maxScrollSteps:1,maxDurationMs:10000,
   minimumDiscountPercent:70,applyDiscountThreshold:true
 }).ok,true);
 const result=await done(e);
 assert.equal(result.extracted,7);
 assert.equal(e.batches.flatMap(batch=>batch.items).length,7);
 assert.ok(e.batches.length>1,'large payload should be split into smaller native batches');
 for(const batch of e.batches){
   assert.ok(Buffer.byteLength(JSON.stringify(batch),'utf8')<=e.window.Trend2TrendyolScanner.maxBatchWireBytesForTest,
     'native payload must stay below the safe UTF-8 byte limit');
 }
});

test('resumes the same long listing session from a durable checkpoint without re-saving completed products',async()=>{
 const url='https://www.trendyol.com/sr?q=long-listing&prc=0-10000&dcr=70';
 const storage=new Map();
 const root1=new N('body');root1.append(card('111111111',true,80,49900,249900));
 const first=env(root1,null,url,storage);
 assert.equal(first.window.Trend2TrendyolScanner.start({
   speedLevel:10,maxScrollSteps:1,maxDurationMs:10000,backgroundMode:true,
   checkpointKey:'saved-link-17',sessionId:'logical-session-17',minimumDiscountPercent:70,applyDiscountThreshold:true
 }).ok,true);
 const firstResult=await done(first);
 assert.equal(firstResult.reason,'SCROLL_BUDGET_REACHED');
 assert.equal(first.batches.flatMap(b=>b.items).length,1);
 const checkpointEntry=Array.from(storage.entries()).find(([k])=>k.startsWith('trend2.scan.session.v4:'));
 assert.ok(checkpointEntry);
 const checkpoint=JSON.parse(checkpointEntry[1]);
 assert.deepEqual(checkpoint.completed,['111111111|seller=unknown']);
 assert.equal(checkpoint.sessionId,'logical-session-17');

 const root2=new N('body');
 root2.append(card('111111111',true,80,49900,249900));
 root2.append(card('222222222',true,85,39900,249900));
 const second=env(root2,null,url,storage);
 assert.equal(second.window.Trend2TrendyolScanner.start({
   speedLevel:10,maxScrollSteps:1,maxDurationMs:10000,backgroundMode:true,
   checkpointKey:'saved-link-17',sessionId:'logical-session-17',minimumDiscountPercent:70,applyDiscountThreshold:true
 }).ok,true);
 const secondResult=await done(second);
 assert.equal(secondResult.reason,'SCROLL_BUDGET_REACHED');
 assert.equal(secondResult.scanned,2);
 assert.deepEqual(second.batches.flatMap(b=>b.items).map(x=>x.listingId),['222222222']);
 assert.ok(second.events.some(x=>x.type==='checkpoint-resumed'));
});
test('scans the same product ID separately when seller merchantId differs',async()=>{
 const root=new N('body');
 const first=card('555555555',true,80);
 const second=card('555555555',true,82);
 const firstAnchor=first.querySelector('a');
 const secondAnchor=second.querySelector('a');
 firstAnchor.href='https://www.trendyol.com/ornek-p-555555555?merchantId=merchant-101';
 firstAnchor.attributes.href=firstAnchor.href;
 secondAnchor.href='https://www.trendyol.com/ornek-p-555555555?merchantId=merchant-202';
 secondAnchor.attributes.href=secondAnchor.href;
 root.append(first);
 root.append(second);
 const e=env(root);
 assert.equal(e.window.Trend2TrendyolScanner.start({
   speedLevel:10,maxScrollSteps:1,maxDurationMs:10000,minimumDiscountPercent:70,applyDiscountThreshold:true
 }).ok,true);
 const result=await done(e);
 const items=e.batches.flatMap(batch=>batch.items);
 assert.equal(result.extracted,2);
 assert.equal(items.length,2);
 assert.deepEqual(items.map(item=>item.sellerKey).sort(),['merchant-101','merchant-202']);
 assert.equal(items[0].listingId,items[1].listingId);
});

test('migrates v3 checkpoints into v4 seller-aware keys without losing scan progress',()=>{
 const storage=new Map();
 const savedLink='legacy-saved-link';
 storage.set('trend2.scan.session.v3:'+encodeURIComponent(savedLink),JSON.stringify({
   version:3,sessionId:'legacy-session',startedAt:123,scrollY:900,
   completed:['111111111'],ignored:['222222222'],scanned:14,steps:9
 }));
 const root=new N('body');
 const e=env(root,null,'https://www.trendyol.com/sr?q=legacy',storage);
 assert.equal(e.window.Trend2TrendyolScanner.start({
   speedLevel:3,maxScrollSteps:1,maxDurationMs:10000,backgroundMode:true,
   checkpointKey:savedLink,sessionId:'legacy-session',initialContentGraceMs:5000
 }).ok,true);
 const migrated=JSON.parse(storage.get('trend2.scan.session.v4:'+encodeURIComponent(savedLink)));
 assert.equal(migrated.version,4);
 assert.equal(migrated.sessionId,'legacy-session');
 assert.equal(migrated.scrollY,900);
 assert.equal(migrated.scanned,14);
 assert.deepEqual(migrated.completed,['111111111|seller=unknown']);
 assert.deepEqual(migrated.ignored,['222222222|seller=unknown']);
 assert.equal(storage.has('trend2.scan.session.v3:'+encodeURIComponent(savedLink)),false);
});

test('hidden CAPTCHA helper elements do not stop a normal Trendyol search page',async()=>{
 const root=new N('body');
 const hiddenCaptcha=root.append(new N('iframe',{src:'https://captcha.example/widget'}));
 hiddenCaptcha.hidden=true;
 root.append(card('987654320',true,80,10000,50000));
 const e=env(root);
 assert.equal(e.window.Trend2TrendyolScanner.start({backgroundMode:true,speedLevel:10,maxScrollSteps:1,maxDurationMs:10000}).ok,true);
 const result=await done(e);
 assert.notEqual(result.reason,'CHALLENGE_DETECTED');
 assert.equal(result.extracted,1);
});
test('visible CAPTCHA challenge elements are rejected before scanning starts',()=>{
 const root=new N('body');
 root.append(new N('iframe',{src:'https://captcha.example/verify'}));
 const e=env(root);
 const started=e.window.Trend2TrendyolScanner.start({backgroundMode:true,speedLevel:10,maxScrollSteps:1,maxDurationMs:10000});
 assert.equal(started.ok,false);
 assert.equal(started.error,'CHALLENGE_DETECTED');
});
test('continues scanning newly appended infinite-scroll products instead of ending after the first loaded batch',async()=>{
 const root=new N('body');
 for(let i=0;i<225;i++)root.append(card(String(700000000+i),true,80,49900,249900));
 let appended=false;
 const e=env(root,()=>{
   if(appended)return;
   appended=true;
   for(let i=225;i<500;i++)root.append(card(String(700000000+i),true,80,49900,249900));
 });
 assert.equal(e.window.Trend2TrendyolScanner.start({
   backgroundMode:true,speedLevel:10,maxScrollSteps:2,maxDurationMs:10000,
   minimumDiscountPercent:70,applyDiscountThreshold:true
 }).ok,true);
 const result=await done(e);
 const items=e.batches.flatMap(batch=>batch.items);
 assert.equal(appended,true);
 assert.equal(result.reason,'SCROLL_BUDGET_REACHED');
 assert.equal(result.scanned,500);
 assert.equal(result.extracted,500);
 assert.equal(result.stored,500);
 assert.equal(items.length,500);
 assert.equal(new Set(items.map(item=>item.listingId)).size,500);
});

test('background scanning waits longer than the visible manual WebView before confirming page end',()=>{
 const e=env(new N('body'));
 const quiet=e.window.Trend2TrendyolScanner.pageEndQuietWindowForTest;
 assert.equal(quiet({backgroundMode:false}),9000);
 assert.equal(quiet({backgroundMode:true}),45000);
});
test('reads Trendyol discount badges from 1 through 100 percent',()=>{
 const root=new N('body');const e=env(root);const parse=e.window.Trend2TrendyolScanner.parseDiscountBadgeForTest;
 assert.equal(parse('-%70'),70);assert.equal(parse('78%'),78);assert.equal(parse('90 %'),90);
 assert.equal(parse('−91%'),91);assert.equal(parse('% 80'),80);assert.equal(parse('Kupon ile %80'),null);
 assert.equal(parse('-%100'),100);assert.equal(parse('100%'),100);assert.equal(parse('% 100'),100);
 assert.equal(parse('1000%'),null);
});
test('diagnoses the standard p-card wrapper and reads its sibling discount badge',()=>{
 const root=new N('body');
 const wrapper=card('123456789',true,80,129990,649950);
 root.append(wrapper);
 const e=env(root);
 const anchor=root.querySelector('a[href*="-p-"]');
 const found=e.window.Trend2TrendyolScanner.findProductCardForTest(anchor,'123456789');
 assert.equal(found,wrapper);
 assert.equal(e.window.Trend2TrendyolScanner.readDiscountBadgeForTest(found),80,JSON.stringify(e.window.Trend2TrendyolScanner.extractProductCardForTest(anchor,'123456789')));
 assert.equal(found,wrapper);
 const extracted=e.window.Trend2TrendyolScanner.extractProductCardForTest(anchor,'123456789');
 assert.equal(extracted.item.advertisedDiscountPercent,80);
});
test('extracts exactly one product from a visible Trendyol product detail page',async()=>{
 const url='https://www.trendyol.com/fiens/cizgili-ip-tul-perde-p-1205987790?boutiqueId=61&merchantId=675777';
 const root=productDetail('1205987790',80,129990,649950);
 // Add a recommendation to prove single-product mode does not scan nearby product cards.
 root.append(card('1205987791',true,95,10000,20000));
 const e=env(root,null,url);
 const started=e.window.Trend2TrendyolScanner.start({speedLevel:10,maxScrollSteps:1,maxDurationMs:10000,minimumDiscountPercent:70,applyDiscountThreshold:true});
 assert.equal(started.ok,true,JSON.stringify(started));
 const result=await done(e);
 assert.equal(result.scanned,1);
 assert.equal(result.extracted,1);
 assert.equal(result.steps,0);
 assert.equal(result.reason,'PRODUCT_DETAIL_COMPLETED');
 assert.equal(e.batches.length,1);
 assert.equal(e.batches[0].items.length,1);
 assert.equal(e.batches[0].items[0].listingId,'1205987790');
 assert.equal(e.batches[0].items[0].currentPriceMinor,129990);
 assert.equal(e.batches[0].items[0].referencePriceMinor,649950);
 assert.equal(e.batches[0].items[0].advertisedDiscountPercent,80);
 assert.equal(e.batches[0].items[0].sellerKey,'675777');
});
test('product detail mode rejects a page with no identifiable product price scope',async()=>{
 const url='https://www.trendyol.com/fiens/urun-p-1205987790?merchantId=675777';
 const root=new N('body');
 const e=env(root,null,url);
 const started=e.window.Trend2TrendyolScanner.start({speedLevel:10,maxDurationMs:10000});
 assert.equal(started.ok,true);
 const result=await done(e);
 assert.equal(result.scanned,1);
 assert.equal(result.extracted,0);
 assert.equal(result.cardNotFound,0);
 assert.equal(result.otherRejected,1);
 assert.equal(e.batches.length,0);
});
test('keeps image URLs from lazy DOM attributes while browser image requests are disabled',()=>{
 const root=new N('body');
 const wrapper=card('123456789',true,80,129990,649950);
 const anchorNode=wrapper.querySelector('a');
 const image=anchorNode.querySelector('img');
 image.attributes.src='';
 image.src='';
 image.currentSrc='';
 image.attributes['data-zoom-image']='https://cdn.dsmcdn.com/mnresize/600/-/ty1/product/media/large.webp';
 image.attributes['data-srcset']='https://cdn.dsmcdn.com/mnresize/400/-/ty1/product/media/medium.jpg 1x';
 image.attributes['data-src']='https://cdn.dsmcdn.com/mnresize/128/192/ty1/product/media/tiny.jpg';
 root.append(wrapper);
 const e=env(root);
 const extracted=e.window.Trend2TrendyolScanner.extractProductCardForTest(
   root.querySelector('a[href*="-p-"]'),'123456789'
 );
 const resized='https://cdn.dsmcdn.com/mnresize/600/-/ty1/product/media/large.webp';
 const medium='https://cdn.dsmcdn.com/mnresize/400/-/ty1/product/media/medium.jpg';
 assert.equal(extracted.item.imageUrl,resized);
 assert.deepEqual(Array.from(extracted.item.imageUrls),[resized,medium,'https://cdn.dsmcdn.com/mnresize/128/192/ty1/product/media/tiny.jpg']);
 assert.equal(extracted.diagnostic.imageFound,true);
 assert.equal(extracted.diagnostic.imageSourceCount,3);
 assert.equal(extracted.diagnostic.imageSourceKind,'resized_cdn');
});


test('ignores promotional product-card artwork and keeps the actual product image',()=>{
 const root=new N('body');
 const wrapper=card('123456787',true,80,129990,649950);
 const anchor=wrapper.querySelector('a');
 anchor.append(new N('img',{src:'https://cdn.dsmcdn.com/mnresize/600/-/ty1/product/media/avantajli-urun-badge.png',alt:'AVANTAJLI ÜRÜN',class:'product-badge'}));
 root.append(wrapper);
 const e=env(root);
 const extracted=e.window.Trend2TrendyolScanner.extractProductCardForTest(
   root.querySelector('a[href*="-p-"]'),'123456787'
 );
 assert.equal(extracted.item.imageUrl,'https://cdn.dsmcdn.com/product.jpg');
 assert.equal(extracted.item.imageUrls.includes('https://cdn.dsmcdn.com/mnresize/600/-/ty1/product/media/avantajli-urun-badge.png'),false);
});

test('keeps product photos when ancestor card metadata contains discount, star, shipping or logo',()=>{
 const root=new N('body');
 const wrapper=card('123456786',true,80,129990,649950);
 const anchor=wrapper.querySelector('a');
 anchor.attributes.class='product-link discount star shipping logo';
 anchor.className=anchor.attributes.class;
 const photoUrl='https://cdn.dsmcdn.com/mnresize/800/-/ty1/product/media/real-shirt-photo.webp';
 const actual=anchor.append(new N('img',{src:photoUrl,alt:'Product photo'}));
 root.append(wrapper);
 const e=env(root);
 const extracted=e.window.Trend2TrendyolScanner.extractProductCardForTest(
   root.querySelector('a[href*="-p-"]'),'123456786'
 );
 assert.equal(extracted.item.imageUrls.includes(photoUrl),true);
 assert.equal(extracted.diagnostic.imageFound,true);
});

test('uses the middle visible price candidate and rejects a conflicting badge percentage',async()=>{
 const root=new N('body');
 const wrapper=card('123456788',false,null);
 wrapper.append(new N('span',{class:'legacy-amount'},'14.00 TL'));
 wrapper.append(new N('span',{class:'legacy-amount'},'149.99 TL'));
 wrapper.append(new N('span',{class:'legacy-amount'},'599.99 TL'));
 wrapper.append(new N('span',{class:'discount-badge'},'-%98'));
 root.append(wrapper);
 const e=env(root);
 assert.equal(e.window.Trend2TrendyolScanner.start({
   speedLevel:10,maxScrollSteps:1,maxDurationMs:10000,minimumDiscountPercent:70,applyDiscountThreshold:true
 }).ok,true);
 const result=await done(e);
 assert.equal(result.extracted,1);
 const item=e.batches.flatMap(batch=>batch.items)[0];
 assert.equal(item.currentPriceMinor,14999);
 assert.equal(item.referencePriceMinor,59999);
 assert.equal(item.advertisedDiscountPercent,null);
 assert.equal(result.thresholdMatched,1);
 assert.equal(e.events.find(event=>event.type==='product-extracted').badgePriceMismatch,true);
});

test('rejects ambiguous product-card discount percentages instead of taking the largest',()=>{
 const root=new N('body');
 const wrapper=new N('div',{class:'product-card'});
 wrapper.append(new N('span',{class:'discount-badge'},'-%98'));
 wrapper.append(new N('span',{class:'discount-badge'},'75%'));
 root.append(wrapper);
 const e=env(root);
 assert.equal(e.window.Trend2TrendyolScanner.readDiscountBadgeForTest(wrapper),null);
 assert.equal(e.window.Trend2TrendyolScanner.parseDiscountBadgeForTest('98% / 75%'),null);
});

test('extracts a product from current p-card Trendyol DOM',async()=>{
 const root=new N('body');
 root.append(card());
 const e=env(root);
 assert.equal(e.window.Trend2TrendyolScanner.start({speedLevel:10,maxScrollSteps:1,maxDurationMs:10000}).ok,true);
 const result=await done(e);
 assert.equal(result.extracted,1);
 assert.equal(result.pendingRetry,0);
 assert.equal(result.priceNotFound,0);
 assert.equal(e.batches.length,1);
 assert.equal(e.batches[0].items[0].listingId,'123456789');
 assert.equal(e.batches[0].items[0].currentPriceMinor,129990);
 assert.equal(e.batches[0].items[0].referencePriceMinor,649950);
 const extractedEvent=e.events.find(x=>x.type==='product-extracted');
 assert.equal(extractedEvent.advertisedDiscountPercent,80,JSON.stringify(extractedEvent));
 assert.equal(e.batches[0].items[0].advertisedDiscountPercent,80);
});
test('reads wrapper-level discount attributes after card wrapper class changes',async()=>{
 const root=new N('body');
 const wrapper=card('765432101',true,null,142989,649950);
 wrapper.className='campaign-product-shell';
 wrapper.attributes['data-discount-percent']='78';
 root.append(wrapper);
 const e=env(root);
 assert.equal(e.window.Trend2TrendyolScanner.start({speedLevel:10,maxScrollSteps:1,maxDurationMs:10000,minimumDiscountPercent:70,applyDiscountThreshold:true}).ok,true);
 const result=await done(e);
 assert.equal(result.extracted,1);
 assert.equal(result.thresholdMatched,1);
 assert.equal(e.batches[0].items[0].advertisedDiscountPercent,78,JSON.stringify({events:e.events,batches:e.batches}));
});
test('does not mistake shipping badge text for the product title',async()=>{
 const root=new N('body');
 const wrapper=card('765432199',true,78);
 const anchor=wrapper.querySelector('a');
 anchor.append(new N('div',{class:'shipping-badge-title'},'Bugün Kargoda'));
 root.append(wrapper);
 const e=env(root);
 assert.equal(e.window.Trend2TrendyolScanner.start({speedLevel:10,maxScrollSteps:1,maxDurationMs:10000}).ok,true);
 const result=await done(e);
 assert.equal(result.extracted,1);
 assert.equal(e.batches[0].items[0].title,'Örnek ürün başlığı');
});

test('strips shipping badge phrases embedded in accessible product titles',async()=>{
  const root=new N('body');
  const wrapper=card('765432198',true,80);
  const anchor=wrapper.querySelector('a');
  anchor.attributes['aria-label']='اسم المنتج Bugün Kargoda';
  const titleNode=anchor.querySelector('.prdct-desc-cntnr-name');
  anchor.children=anchor.children.filter(node=>node!==titleNode);
  root.append(wrapper);
  const e=env(root);
  assert.equal(e.window.Trend2TrendyolScanner.start({speedLevel:10,maxScrollSteps:1,maxDurationMs:10000}).ok,true);
  const result=await done(e);
  assert.equal(result.extracted,1);
  assert.equal(e.batches[0].items[0].title,'اسم المنتج');
});
test('falls back to a product URL slug when every visible title candidate is a shipping badge',async()=>{
  const root=new N('body');
  const wrapper=card('765432197',true,80);
  const anchor=wrapper.querySelector('a');
  anchor.href='https://www.trendyol.com/ornek-urun-basligi-p-765432197';
  anchor.attributes.href=anchor.href;
  anchor.attributes.title='Bugün Kargoda';
  const titleNode=anchor.querySelector('.prdct-desc-cntnr-name');
  anchor.children=anchor.children.filter(node=>node!==titleNode);
  const img=anchor.querySelector('img');img.attributes.alt='Bugün Kargoda';
  root.append(wrapper);
  const e=env(root);
  assert.equal(e.window.Trend2TrendyolScanner.start({speedLevel:10,maxScrollSteps:1,maxDurationMs:10000}).ok,true);
  const result=await done(e);
  assert.equal(result.extracted,1);
  assert.equal(e.batches[0].items[0].title,'ornek urun basligi');
});
test('normalizes legacy 700 threshold to 70 before filtering the scan',async()=>{
  const root=new N('body');
  root.append(card('765432196',true,80,20000,100000));
  root.append(card('765432195',true,69,31000,100000));
  const e=env(root);
  assert.equal(e.window.Trend2TrendyolScanner.start({speedLevel:10,maxScrollSteps:1,maxDurationMs:10000,minimumDiscountPercent:700,applyDiscountThreshold:true}).ok,true);
  const result=await done(e);
  assert.equal(result.minimumDiscountPercent,70);
  assert.equal(result.thresholdMatched,1);
  assert.equal(result.belowThreshold,1);
  assert.equal(e.batches.flatMap(x=>x.items).length,1);
});
test('continues extracting more than five threshold-matching products in one session',async()=>{
 const root=new N('body');
 for(let i=0;i<25;i++) root.append(card(String(910000000+i),true,80,20000,100000));
 const e=env(root);
 assert.equal(e.window.Trend2TrendyolScanner.start({speedLevel:10,maxScrollSteps:1,maxDurationMs:10000,minimumDiscountPercent:70,applyDiscountThreshold:true}).ok,true);
 const result=await done(e);
 assert.equal(result.thresholdMatched,25);
 assert.equal(e.batches.flatMap(x=>x.items).length,25);
 assert.equal(result.reason,'SCROLL_BUDGET_REACHED');
});
test('reads visible percentage text on an unknown badge class but ignores material composition',()=>{
 const root=new N('body');
 const wrapper=card('765432102',true,null);
 wrapper.className='campaign-product-shell';
 wrapper.append(new N('span',{class:'promo-label-unknown'},'-%91'));
 const e=env(root);
 assert.equal(e.window.Trend2TrendyolScanner.readDiscountBadgeForTest(wrapper),91);
 const material=new N('div',{class:'campaign-product-shell'});
 material.append(new N('span',{class:'prdct-desc-cntnr-name'},'Tişört 90% pamuk'));
 assert.equal(e.window.Trend2TrendyolScanner.readDiscountBadgeForTest(material),null);
});
test('accepts every Trendyol discount from the configured minimum through 100 percent',async()=>{
 const products=Array.from({length:31},(_,i)=>[70+i,Math.max(1000,Math.round(100000*(100-(70+i))/100))]).concat([[69,31000]]);
 async function scan(minimumDiscountPercent){
  const root=new N('body');products.forEach(([badge,price],i)=>root.append(card(String(700000000+i),true,badge,price,100000)));
  const e=env(root);assert.equal(e.window.Trend2TrendyolScanner.start({speedLevel:10,maxScrollSteps:1,maxDurationMs:10000,minimumDiscountPercent,applyDiscountThreshold:true}).ok,true);
  return {env:e,result:await done(e)};
 }
 const allFrom70=Array.from({length:31},(_,i)=>70+i);
 const at70=await scan(70);assert.equal(at70.result.thresholdMatched,31);assert.equal(at70.result.belowThreshold,1);
 assert.deepEqual(at70.env.batches.flatMap(x=>x.items.map(y=>y.advertisedDiscountPercent)).sort((a,b)=>a-b),allFrom70);
 const at80=await scan(80);assert.equal(at80.result.thresholdMatched,21);assert.equal(at80.result.belowThreshold,11);
 assert.deepEqual(at80.env.batches.flatMap(x=>x.items.map(y=>y.advertisedDiscountPercent)).sort((a,b)=>a-b),allFrom70.filter(x=>x>=80));
 const at100=await scan(100);assert.equal(at100.result.thresholdMatched,1);assert.equal(at100.result.belowThreshold,31);
 assert.deepEqual(at100.env.batches.flatMap(x=>x.items.map(y=>y.advertisedDiscountPercent)),[100]);
});
test('scans more than 100 products in one visible-page session',async()=>{
 const root=new N('body');
 for(let i=0;i<125;i++) root.append(card(String(800000000+i),true,70,30000,100000));
 const e=env(root);
 assert.equal(e.window.Trend2TrendyolScanner.start({speedLevel:10,maxScrollSteps:1,maxDurationMs:120000,minimumDiscountPercent:70,applyDiscountThreshold:true}).ok,true);
 const result=await done(e);
 assert.equal(result.scanned,125);
 assert.equal(result.extracted,125);
 assert.equal(result.thresholdMatched,125);
 assert.equal(result.reason,'SCROLL_BUDGET_REACHED');
 const submitted=e.batches.flatMap(batch=>batch.items);
 assert.equal(submitted.length,125);
 assert.deepEqual(e.batches.map(batch=>batch.items.length),[20,20,20,20,20,20,5]);
});
test('background worker scans while its dedicated WebView is hidden',async()=>{
  const root=new N('body');root.append(card('987654321',true,80,10000,50000));
  const e=env(root);
  e.visibility('hidden');
  const started=e.window.Trend2TrendyolScanner.start({backgroundMode:true,backgroundIntervalMinutes:15,speedLevel:10,maxScrollSteps:1,maxDurationMs:10000});
  assert.equal(started.ok,true,JSON.stringify(started));
  const result=await done(e);
  assert.equal(result.reason,'SCROLL_BUDGET_REACHED');
  assert.equal(result.extracted,1);
  assert.equal(e.batches.length,1);
  assert.equal(e.batches[0].mode,'background_periodic');
  assert.equal(e.batches[0].pageVisible,false);
  assert.equal(e.batches[0].backgroundIntervalMinutes,15);
 });
test('pauses hidden WebView then resumes pending extraction',async()=>{let e,hidden=false;e=env(new N('body').append(card('987654321',false)),()=>{if(hidden)return;hidden=true;e.visibility('hidden');setTimeout(()=>e.visibility('visible'),850);});assert.equal(e.window.Trend2TrendyolScanner.start({speedLevel:10,maxScrollSteps:1,maxDurationMs:120000}).ok,true);await new Promise(r=>setTimeout(r,600));const s=e.window.Trend2TrendyolScanner.snapshot();assert.equal(s.running,true);assert.equal(s.paused,true);assert.equal(s.pauseReason,'PAGE_HIDDEN');const r=await done(e);assert.equal(r.reason,'SCROLL_BUDGET_REACHED');assert.equal(r.attempted,5);assert.equal(r.pendingRetry,0);assert.equal(r.priceNotFound,1);assert.equal(r.extracted,0);assert.ok(e.events.some(x=>x.type==='paused'&&x.pauseReason==='PAGE_HIDDEN'));assert.ok(e.events.some(x=>x.type==='resumed'));});


test('finds renamed Trendyol product cards without counting hidden nested product links',async()=>{
 const root=new N('body');
 const wrapper=card('765432188',true,82,18000,100000);
 wrapper.className='campaign-product-shell';
 const hiddenRail=wrapper.append(new N('div',{class:'hidden-recommendations'}));
 hiddenRail.hidden=true;
 hiddenRail.append(new N('a',{href:'https://www.trendyol.com/recommended-p-765432189'}));
 root.append(wrapper);
 const e=env(root);
 assert.equal(e.window.Trend2TrendyolScanner.start({speedLevel:10,maxScrollSteps:1,maxDurationMs:10000}).ok,true);
 const result=await done(e);
 assert.equal(result.extracted,1);
 assert.equal(result.cardNotFound,0);
 assert.equal(e.batches.flatMap(x=>x.items)[0].advertisedDiscountPercent,82,JSON.stringify({events:e.events,batches:e.batches}));
});

test('recognizes a product anchor that is itself the card wrapper',async()=>{
 const root=new N('body');
 const anchor=new N('a',{href:'https://www.trendyol.com/ornek-p-765432187',class:'product-card'});
 anchor.append(new N('img',{src:'https://cdn.dsmcdn.com/product.jpg'}));
 anchor.append(new N('span',{class:'prdct-desc-cntnr-name'},'Ürün başlığı'));
 anchor.append(new N('div',{class:'prc-box-dscntd'},'200 TL'));
 anchor.append(new N('div',{class:'prc-box-orgnl'},'1.000 TL'));
 anchor.append(new N('span',{class:'discount-label'},'-%80'));
 root.append(anchor);
 const e=env(root);
 assert.equal(e.window.Trend2TrendyolScanner.start({speedLevel:10,maxScrollSteps:1,maxDurationMs:10000}).ok,true);
 const result=await done(e);
 assert.equal(result.extracted,1);
 assert.equal(e.batches.flatMap(x=>x.items)[0].listingId,'765432187');
 assert.equal(e.batches.flatMap(x=>x.items)[0].advertisedDiscountPercent,80);
});

test('flushes a partial batch of fewer than ten items before scrolling',async()=>{
 const root=new N('body');
 for(let i=0;i<8;i++) root.append(card(String(765432170+i),true,80,20000,100000));
 let e;
 let batchesAtFirstScroll=-1;
 e=env(root,()=>{if(batchesAtFirstScroll<0)batchesAtFirstScroll=e.batches.length;});
 assert.equal(e.window.Trend2TrendyolScanner.start({speedLevel:10,maxScrollSteps:1,maxDurationMs:10000}).ok,true);
 await new Promise(resolve=>setTimeout(resolve,100));
 assert.ok(batchesAtFirstScroll>0,'the 8 discovered products must be submitted before the first scroll');
 assert.equal(e.batches[0].items.length,8);
 const result=await done(e);
 assert.equal(result.stored,8);
});

test('reads a 70–99 percent badge from title text beside a long product name',()=>{
 const wrapper=card('765432166',true,null);
 wrapper.className='campaign-product-shell';
 wrapper.append(new N('span',{class:'product-title-extra',title:'خصم خاص -%97'},'اسم منتج طويل مع وصف إضافي'));
 const e=env(new N('body'));
 assert.equal(e.window.Trend2TrendyolScanner.readDiscountBadgeForTest(wrapper),97);
});


test('reads discount values rendered by Trendyol badge pseudo-elements',()=>{
 const wrapper=card('765432165',true,null,7500,75000);
 wrapper.append(new N('span',{class:'product-flash-badge',beforeContent:'"−90%"'},'Süper Fırsat Ürünü'));
 const e=env(new N('body'));
 assert.equal(e.window.Trend2TrendyolScanner.readDiscountBadgeForTest(wrapper),90);
});

test('extracts the visible 90 percent offer when the campaign badge is CSS-generated',async()=>{
 const root=new N('body');
 const wrapper=card('765432164',true,null,7500,75000);
 wrapper.append(new N('span',{class:'product-flash-badge',afterContent:'"−90%"'},'Süper Fırsat Ürünü'));
 root.append(wrapper);
 const e=env(root);
 assert.equal(e.window.Trend2TrendyolScanner.start({speedLevel:10,maxScrollSteps:1,maxDurationMs:10000,minimumDiscountPercent:90,applyDiscountThreshold:true}).ok,true);
 const result=await done(e);
 const item=e.batches.flatMap(batch=>batch.items)[0];
 assert.equal(result.extracted,1);
 assert.equal(result.thresholdMatched,1);
 assert.equal(item.advertisedDiscountPercent,90);
 assert.equal(item.calculatedDiscountPercent,90);
 assert.equal(item.currentPriceMinor,7500);
 assert.equal(item.referencePriceMinor,75000);
});

test('keeps the cart price and does not parse the 80 percent basket label as 80 TRY',async()=>{
 const root=new N('body');
 const scope=root.append(new N('section',{class:'product-detail-container'}));
 scope.append(new N('h1',{},'Ojo Spirit Animal Tiger Temperst Kokulu Mum 650 gr'));
 const price=scope.append(new N('div',{class:'product-price-container'}));
 // Some Trendyol templates expose the basket-discount label inside a price-like wrapper.
 // It must not win the current-price selector just because its class contains "prc".
 price.append(new N('div',{class:'prc-box-dscntd',itemprop:'price',content:'80'},'Sepette %80 İndirim'));
 price.append(new N('div',{class:'prc-box-dscntd'},'Sepette 499,80 TL'));
 price.append(new N('div',{class:'prc-box-orgnl'},'2.499 TL'));
 scope.append(new N('span',{class:'product-discount-badge'},'-%80'));
 scope.append(new N('img',{src:'https://cdn.dsmcdn.com/product-detail.jpg',alt:'Ojo Spirit Animal Tiger Temperst'}));
 const e=env(root,null,'https://www.trendyol.com/ojo/tiger-temperst-p-1205987790?merchantId=675777');
 assert.equal(e.window.Trend2TrendyolScanner.start({speedLevel:10,maxScrollSteps:1,maxDurationMs:10000,minimumDiscountPercent:70,applyDiscountThreshold:true}).ok,true);
 const result=await done(e);
 assert.equal(result.extracted,1);
 assert.equal(e.batches.length,1);
 const item=e.batches[0].items[0];
 assert.equal(item.currentPriceMinor,49980);
 assert.equal(item.referencePriceMinor,249900);
 assert.equal(item.advertisedDiscountPercent,80);
 assert.equal(item.priceBasis,'CART_CONDITIONAL');
 assert.match(item.priceContextText,/Sepette/i);
 assert.match(item.priceLabelContextText,/%80/);
 assert.equal(result.thresholdMatched,1);
});

test('does not accept numeric itemprop content when its parent contains a basket discount and a real currency price',async()=>{
 const root=new N('body');
 const scope=root.append(new N('section',{class:'product-detail-container'}));
 scope.append(new N('h1',{},'Ojo Language Of Flowers Blissful Magnolia Kokulu Mum 650 gr'));
 const price=scope.append(new N('div',{class:'product-price-container'}));
 const currentWrap=price.append(new N('div',{class:'current-price-wrap'}));
 currentWrap.append(new N('span',{class:'prc-box-dscntd',itemprop:'price',content:'80'},'80'));
 currentWrap.append(new N('span',{class:'prc-box-dscntd'},'499.80 TL'));
 price.append(new N('span',{class:'basket-discount-label'},'Sepette %80 İndirim'));
 price.append(new N('span',{class:'prc-box-orgnl'},'2499 TL'));
 const e=env(root,null,'https://www.trendyol.com/ojo/blissful-magnolia-p-1205987791?merchantId=675777');
 assert.equal(e.window.Trend2TrendyolScanner.start({speedLevel:10,maxScrollSteps:1,maxDurationMs:10000,minimumDiscountPercent:70,applyDiscountThreshold:true}).ok,true);
 const result=await done(e);
 assert.equal(result.extracted,1);
 const item=e.batches[0].items[0];
 assert.equal(item.currentPriceMinor,49980);
 assert.equal(item.referencePriceMinor,249900);
 assert.equal(item.advertisedDiscountPercent,80);
 assert.equal(item.priceBasis,'CART_CONDITIONAL');
 assert.match(item.priceLabelContextText,/%80/);
});
