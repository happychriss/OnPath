import fs from 'node:fs';
const pre=process.argv[2]; const zooms=[13,14,15,16]; const res={};
for(const f of fs.readdirSync('.'))if(f.startsWith(pre+'-')&&f.endsWith('.json'))Object.assign(res,JSON.parse(fs.readFileSync(f)));
const CITY=new Set(['MeranStadt','Muenchen','Koeln']);
const show=(t,f)=>{const ns=Object.keys(res).filter(f);if(!ns.length)return;const kinds=new Set();for(const n of ns)for(const k in res[n])Object.keys(res[n][k]).forEach(x=>kinds.add(x));
 console.log('\n'+t.padEnd(12),ns.join(),'\n'+' '.repeat(12),zooms.map(z=>`z${z} da/alt/neu`.padEnd(18)).join(''));const tot={};
 const rows=[...kinds].map(k=>[k,zooms.map(z=>{let a=0,b=0,c=0;for(const n of ns){const o=res[n][z+'alt']?.[k]??[0,0],w=res[n][z+'neu']?.[k]??[0,0];a+=o[0];b+=o[1];c+=w[1]}tot[z]??=[0,0,0];tot[z][0]+=a;tot[z][1]+=b;tot[z][2]+=c;return [a,b,c]})]).sort((p,q)=>q[1][0][0]-p[1][0][0]);
 for(const [k,v] of [...rows,['ALLE',zooms.map(z=>tot[z])]])console.log(k.padEnd(12),v.map(x=>x.join('/').padEnd(18)).join(''))};
show('BERG',n=>!CITY.has(n));for(const c of CITY)show(c,n=>n===c);
