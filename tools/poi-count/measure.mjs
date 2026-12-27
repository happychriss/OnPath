import fs from 'node:fs';
import { createRequire } from 'node:module';
const WT=new URL('../..',import.meta.url).pathname.replace(/\/$/,'');
const require=createRequire(WT+'/web/app/package.json');
const { chromium } = require('@playwright/test');
const S = await import(WT+'/web/app/src/poispread.ts');
const style = JSON.parse(fs.readFileSync(WT+'/app/src/main/assets/style/f2/onpath.json'));
const sortKeys = Object.fromEntries(style.layers.filter(l=>l.id.startsWith('poi-')).map(l=>[l.id,l.layout['symbol-sort-key']]));
const HID=new Set("shop parking toilets picnic info bike_shop charging hotel guest_house hostel".split(' '));
const PL={Vigiljoch:[11.105,46.617],Meran2000:[11.215,46.69],SeiserAlm:[11.62,46.54],Zermatt:[7.75,46.02],Oberstdorf:[10.28,47.41],Schmitten:[12.75,47.33],Garmisch:[11.06,47.45],
 MeranStadt:[11.16,46.671],Muenchen:[11.575,48.137],Koeln:[6.958,50.9413]};
const names=(process.argv[2]??Object.keys(PL).join()).split(',');
const shots=process.argv[3]; // dir
const zooms=(process.argv[4]??'13,14,15,16').split(',').map(Number);
const browser=await chromium.launch({args:(process.env.GPU_ARGS??'--use-angle=gl --ignore-gpu-blocklist --enable-gpu').split(' ')});
const page=await browser.newPage({viewport:shots?{width:900,height:900}:{width:1500,height:1000},deviceScaleFactor:shots?2:1});
await page.goto('https://plan-test.onpath.earth/');
await page.waitForFunction(()=>window.__map?.loaded(),null,{timeout:120000});
const OFF=style.layers.find(l=>l.id==='poi-tier1').layout['icon-offset'];
const mx=l=>(l+180)/360, my=l=>{const r=l*Math.PI/180;return (1-Math.log(Math.tan(r)+1/Math.cos(r))/Math.PI)/2};
const res={};
for(const n of names){
 await page.evaluate(c=>window.__map.jumpTo({center:c,zoom:13}),PL[n]);
 await page.waitForTimeout(4000);
 await page.waitForFunction(()=>window.__map.loaded(),null,{timeout:90000});
 const pts=await page.evaluate(([lo,la])=>{const m=window.__map;const f=m.getSource('pois').serialize().data.features.filter(x=>Math.abs(x.geometry.coordinates[0]-lo)<.16&&Math.abs(x.geometry.coordinates[1]-la)<.1);
  m.getSource('pois').setData=m.getSource('pois').setData; window.__set??=m.getSource('pois').setData.bind(m.getSource('pois')); m.getSource('pois').setData=()=>{}; window.__f=f;return f.map((x,i)=>{x.properties.__i=i;return [x.geometry.coordinates,x.properties]})},PL[n]);
 const vis=pts.map((p,i)=>i).filter(i=>!HID.has(pts[i][1].kind));
 const sp=vis.map(i=>{const [c,p]=pts[i];return S.sign(mx(c[0]),my(c[1]),{kind:p.kind,named:!!p.name,pr:+(p.pr??0),dz:+(p.dz??0),merged:!!p.merged,detail:!!p.detail})}); if(sp.includes(null))throw 'kind '+pts[vis[sp.indexOf(null)]][1].kind;
 const t0=performance.now(); const sh=S.shifts(sp); const ms=performance.now()-t0;
 const props={}; sh.forEach((m,k)=>m.forEach((v,j)=>{(props[vis[j]]??={})['x'+(13+k)]=v[0];props[vis[j]]['y'+(13+k)]=v[1]}));
 console.log(n,pts.length,'POIs',ms.toFixed(0),'ms, moved',sh.map(m=>m.size).join(' '));
 for(const v of ['alt','neu']){
  await page.evaluate(([v,props,OFF,sk])=>{const m=window.__map;const d={type:'FeatureCollection',features:window.__f};
   d.features.forEach((f,i)=>{for(const z of[13,14,15,16]){delete f.properties['x'+z];delete f.properties['y'+z]} if(v==='neu')Object.assign(f.properties,props[i]??{})});
   window.__set(d);
   for(const l of m.getStyle().layers)if(l.id.startsWith('poi-')){m.setLayoutProperty(l.id,'symbol-sort-key',sk[l.id]); if(!l.id.endsWith('-named')&&l.id!=='poi-station')m.setLayoutProperty(l.id,'icon-offset',OFF)}
  },[v,props,OFF,sortKeys]);
  for(const z of zooms){
   await page.evaluate(([c,z,b])=>window.__map.jumpTo({center:c,zoom:z,bearing:b}),[PL[n],z+0.02,+(process.env.BEARING??0)]);
   await page.waitForTimeout(500);
   for(let i=0;i<30&&!(await page.evaluate(()=>window.__map.areTilesLoaded()&&!window.__map.isMoving()));i++)await page.waitForTimeout(200);
   await page.waitForTimeout(900);
   const r=await page.evaluate(([H,z])=>{const m=window.__map,c=m.getContainer(),W=c.clientWidth,Hh=c.clientHeight;const hid=new Set(H);
    const ls=m.getStyle().layers.filter(l=>l.id.startsWith('poi-')&&l.layout?.visibility!=='none').map(l=>l.id);
    const drawn=new Set(m.queryRenderedFeatures({layers:ls}).map(f=>f.properties.__i));
    const out={};
    window.__f.forEach((f,i)=>{const p=f.properties;if(hid.has(p.kind)||(p.dz??0)>z)return;if(p.kind==='bus'&&(z<16?p.detail:p.merged))return;
     const s=m.project(f.geometry.coordinates);if(s.x<40||s.y<40||s.x>W-40||s.y>Hh-40)return;
     const o=out[p.kind]??=[0,0];o[0]++;if(drawn.has(i))o[1]++});return out},[[...HID],z]);
   (res[n]??={})[z+v]=r;
   if(shots)await page.screenshot({path:`${shots}/${n}-${z}-${v}.png`});
  }}
}
await browser.close();
fs.writeFileSync(WT+'/tools/poi-count/'+(process.env.OUT??'res')+'.json',JSON.stringify(res));
const CITY=new Set(['MeranStadt','Muenchen','Koeln']);
for(const [t,f] of [['BERG',n=>!CITY.has(n)],['STADT',n=>CITY.has(n)]]){
 const kinds=new Set();for(const n in res)if(f(n))for(const k in res[n])Object.keys(res[n][k]).forEach(x=>kinds.add(x));
 console.log(t.padEnd(12),zooms.map(z=>`z${z} da/alt/neu`.padEnd(18)).join(''));
 const tot={};
 for(const k of [...kinds,'ALLE']){console.log(k.padEnd(12),zooms.map(z=>{let a=0,b=0,c=0;for(const n in res)if(f(n)){if(k==='ALLE'){[a,b,c]=tot[z];break}const o=res[n][z+'alt'][k]??[0,0],w=res[n][z+'neu'][k]??[0,0];a+=o[0];b+=o[1];c+=w[1]}
  if(k!=='ALLE'){tot[z]??=[0,0,0];tot[z][0]+=a;tot[z][1]+=b;tot[z][2]+=c}
  return `${a}/${b}/${c}`.padEnd(18)}).join(''))}
}
