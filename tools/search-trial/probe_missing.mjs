// Not for main: why a place of the question list is not in the index (missing, another name, another position).
import { readFileSync, writeFileSync } from "node:fs"; import { gunzipSync } from "node:zlib";
import { Names, queryWords } from "./src/names.js";
import { KIND } from "./src/search.js";
import * as N from "./src/names.js";
const un = gunzipSync(readFileSync(process.argv[2]));
const T = new Names(un.buffer.slice(un.byteOffset, un.byteOffset+un.length));
const n = T.lat.length, grid = new Map(), K=(a,b)=>Math.floor(a)*1000+Math.floor(b);
const nameOf = i => T.name(i);
const alts=new Map(readFileSync(process.argv[4],"utf8").split("\n").map(l=>l.split("\t")).filter(f=>f.length>14).map(f=>[f[1]+"|"+(+f[4]).toFixed(5)+"|"+(+f[5]).toFixed(5),[f[2],...f[3].split(",")]]));
for (let i=0;i<n;i++){const k=K(T.lat[i]/2.5e4,T.lon[i]/2.5e4);(grid.get(k)??grid.set(k,[]).get(k)).push(i);}
const km=(a,b,c,d)=>Math.hypot((a-c)*111.3,(b-d)*111.3*Math.cos(a*Math.PI/180));
function near(la,lo,r){const o=[],d=r/111.3,e=d/Math.cos(la*Math.PI/180);
 for(let a=Math.floor((la-d)*4);a<=Math.floor((la+d)*4);a++)for(let b=Math.floor((lo-e)*4);b<=Math.floor((lo+e)*4);b++)for(const i of grid.get(a*1000+b)??[]){const x=km(la,lo,T.lat[i]/1e5,T.lon[i]/1e5);if(x<r)o.push([x,i]);}return o.sort((x,y)=>x[0]-y[0]);}
const lev=(a,b)=>{let p=[...Array(b.length+1).keys()];for(let i=1;i<=a.length;i++){const q=[i];for(let j=1;j<=b.length;j++)q[j]=Math.min(p[j]+1,q[j-1]+1,p[j-1]+(a[i-1]!==b[j-1]));p=q;}return p[b.length];};
function has(name){let left=null;const ws=queryWords(name).filter(w=>w.length>2),core=ws.filter(w=>!KIND.has(w));for(const q of core.length?core:ws){const s=new Set();for(const w of T.match(q,false,true).keys())for(let k=T.postOff[w];k<T.postOff[w+1];k++)s.add(T.post[k]);left=left?left.intersection(s):s;}return left??new Set();}
const words=i=>N.tokens(nameOf(i));
const out=[],C={};
for(const l of readFileSync(process.argv[3],"utf8").trim().split("\n")){
 const [g,half,text,la,lo]=l.split("\t"),kind=g.split(",")[0],cc=g.slice(-2),lat=+la,lon=+lo,R=kind==="town"?5:3;
 const same=has(text);let d=1e9,w=-1;for(const i of same){const x=km(lat,lon,T.lat[i]/1e5,T.lon[i]/1e5);if(x<d){d=x;w=i;}}
 let c;
 if(d<R)c="in";else if(d<15)c="moved";else{
  let other=-1;for(const a of alts.get(text+"|"+lat.toFixed(5)+"|"+lon.toFixed(5))??[]){if(a.length<3)continue;for(const i of has(a))if(km(lat,lon,T.lat[i]/1e5,T.lon[i]/1e5)<10){other=i;break;}if(other>=0)break;}
  const q=N.tokens(text).join("");let best=0,bi=-1;const nb=near(lat,lon,10);
  for(const [x,i] of nb.slice(0,400)){const m=words(i).join("");for(const s of new Set([m,...nameOf(i).split(" / ").map(y=>N.tokens(y).join(""))])){const r=1-lev(q,s)/Math.max(q.length,s.length);if(r>best){best=r;bi=i;}}}
  if(other>=0){c="other name known";bi=other;}else if(best>=.7)c="spelled";else c=nb.length&&nb[0][0]<1.5?"other name there":"missing";
  if(bi>=0)w=bi;}
 (C[cc]??={n:0})[c]=(C[cc][c]??0)+1;C[cc].n++;
 if(half==="dev"&&c!=="in")out.push([c,cc,kind,text,la,lo,d<30?d.toFixed(1):"",w>=0?nameOf(w):""].join("\t"));}
const S={};for(const c of Object.values(C))for(const k in c)S[k]=(S[k]??0)+c[k];console.log("ALL "+JSON.stringify(S));
for(const cc of Object.keys(C).sort())console.log("CC "+cc+" "+JSON.stringify(C[cc]));
for(const o of out)console.log("DEV\t"+o);
