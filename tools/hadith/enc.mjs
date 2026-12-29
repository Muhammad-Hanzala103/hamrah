// Fetches the collection of HadeethEnc.com and puts it into app/src/main/assets/hadith/enc/.
// Run: node tools/hadith/enc.mjs <folder for the raw answers>   (a folder that is already filled is used as it is)
// HadeethEnc allows this use when it is named as the source and no text is changed. Nothing is changed or shortened here.
import fs from 'node:fs'; import path from 'node:path';
const raw=process.argv[2]; if(!raw) throw Error('name a folder for the raw answers'); fs.mkdirSync(raw,{recursive:true});
const root=path.resolve(import.meta.dirname,'../..'), assets=path.join(root,'app/src/main/assets/hadith'), out=path.join(assets,'enc');
const file=name=>path.join(raw,name), read=name=>JSON.parse(fs.readFileSync(file(name),'utf8'));
const LANGUAGES=['ar','en','ur'];

async function get(what,tries=0){ try{ const answer=await fetch('https://hadeethenc.com/api/v1/'+what,{signal:AbortSignal.timeout(40000)}); if(!answer.ok) throw Error(answer.status); return await answer.json(); }
  catch(error){ if(tries>4) throw Error(what.slice(0,90)+' '+error.message); await new Promise(go=>setTimeout(go,800*(tries+1))); return get(what,tries+1); } }
async function each(items,atOnce,work){ let next=0; await Promise.all(Array.from({length:atOnce},async()=>{ while(next<items.length) await work(items[next++]); })); }
if(!fs.existsSync(file('ur.json'))){
  const cats={}; for(const l of LANGUAGES) cats[l]=await get(`categories/list/?language=${l}`); fs.writeFileSync(file('cats.json'),JSON.stringify(cats));
  const ids=new Set(); for(const c of cats.ar.filter(c=>c.parent_id===null||cats.ar.find(p=>p.id===c.parent_id)?.parent_id===null)) for(let page=1;;page++){ const list=await get(`hadeeths/list/?language=ar&category_id=${c.id}&page=${page}&per_page=500`); list.data.forEach(h=>ids.add(h.id)); if(page>=Number(list.meta.last_page)) break; }
  const parts=[]; for(let i=0,all=[...ids];i<all.length;i+=25) parts.push(all.slice(i,i+25));
  for(const l of LANGUAGES){ const found={}; await each(parts,6,async part=>{ for(const h of await get(`hadeeths/multiple/?language=${l}&ids=${part.join(',')}`)) found[h.id]=h; }); fs.writeFileSync(file(l+'.json'),JSON.stringify(found)); }
}

const cats=read('cats.json'), [ar,en,ur]=LANGUAGES.map(l=>read(l+'.json')), parent=new Map(cats.ar.map(c=>[c.id,c.parent_id]));
// The sections, in this order, with their names in Roman Urdu; the other names are those of the source.
const SECTIONS={134:'Namaz',133:'Taharat',137:'Roza',136:'Zakat',138:'Hajj aur umrah',135:'Janaza',268:'Duain aur azkaar',267:'Islami aadaab',266:'Akhlaq',269:'Dil ko naram karne wali batein aur naseehatein',265:'Fazail',12:'Quran ke fazail',10:'Quran ki tafseer',9:'Qiraat aur tajweed',8:'Nuzool e Quran aur us ki tadween',11:'Quran ke umoomi mabahis',59:'Allah par imaan',60:'Farishton par imaan',61:'Aasmani kitabon par imaan',62:'Rasoolon par imaan',63:'Aakhirat ke din par imaan',64:'Taqdeer par imaan',65:'Asma aur ahkaam',66:'Sahaba',67:'Ahl e bait',68:'Wala aur bara',69:'Ahl us sunnah wal jamaah',71:'Firqay aur mazahib',3:'Aqeedah',124:'Khandan ke masail',122:'Muamlaat',123:'Meeras',125:'Tibb, ilaaj aur dam',126:'Khana aur peena',127:'Jurm',128:'Hudood',129:'Adalat aur faisla',132:'Usool e fiqh',44:'Sunnat ke umoomi mabahis',2:'Hadith aur uloom e hadith',325:'Allah ki taraf dawat',326:'Neki ka hukm dena aur burai se rokna',327:'Shari siyasat',328:'Islami saqafat',139:'Jihad',367:'Seerat e nabvi',368:'Tareekh',5:'Fazail aur aadaab',1:'Quran aur uloom e Quran',4:'Fiqh aur usool e fiqh',121:'Ibadaat',6:'Dawat aur hisbah',7:'Seerat aur tareekh'};
const order=['134','133','137','136','138','135','268','267','266','269','265','12','10','9','8','11','59','60','61','62','63','64','65','66','67','68','69','71','3','124','122','123','125','126','127','128','129','132','44','2','325','326','327','328','139','367','368','5','1','4','121','6','7'];
const sectionOf=h=>{ for(const c of h.categories) for(let at=c;at;at=parent.get(at)) if(SECTIONS[at]) return at; return '7'; };
const title=(l,id)=>cats[l].find(c=>c.id===id)?.title.trim();

/** The grade as the app sorts it; only what the source says plainly. The words of the source are kept beside it. */
function grade(text){ const t=(text??'').replace(/[\u064b-\u0652]/g,'').trim(); const bad=/ضعيف/.test(t), hasan=/حسن/.test(t), sahih=/صحيح|صحاح|صححه|صحيحة/.test(t);
  const word=/لم نجد|رجاله|نقل/.test(t)||(bad&&(hasan||sahih))?null:bad?'Daif':hasan?'Hasan':sahih?'Sahih':null; return word?[word+' · HadeethEnc.com']:[]; }
const clean=o=>Object.fromEntries(Object.entries(o).filter(([,v])=>v!==''&&v!=null&&!(Array.isArray(v)&&!v.some(x=>x&&x.length))));
const text=s=>(s??'').replace(/\r\n?/g,'\n').trim();
const books=new Map(order.map(id=>[id,[]]));
for(const h of Object.values(ar).sort((a,b)=>a.id-b.id)){ const e=en[h.id],u=ur[h.id];
  books.get(sectionOf(h)).push(clean({n:h.id,ar:text(h.hadeeth),ur:text(u?.hadeeth),en:text(e?.hadeeth),grades:grade(h.grade),
    from:[text(e?.attribution),text(u?.attribution),text(h.attribution)],
    about:[text(e?.explanation),text(u?.explanation),text(h.explanation)],
    points:[(e?.hints??[]).map(text),(u?.hints??[]).map(text),(h.hints??[]).map(text)]})); }
fs.rmSync(out,{recursive:true,force:true}); fs.mkdirSync(out,{recursive:true});
const VERDICTS=['Sahih','Hasan','Daif'], filled=order.filter(id=>books.get(id).length), index={books:[],daily:[],counts:null}, names={};
for(const id of filled){ const list=books.get(id); fs.writeFileSync(path.join(out,id+'.json'),'['+list.map(h=>JSON.stringify(h)).join(',\n')+']\n');
  const of=word=>list.filter(h=>h.grades?.[0].startsWith(word)).length, [s,h,w]=VERDICTS.map(of);
  index.books.push({id:+id,name:title('en',id)??title('ar',id),count:list.length,grades:[s,h,w,0,0,list.length-s-h-w]});
  names[id]=[title('ur',id)??title('ar',id),SECTIONS[id],title('ar',id)];
  // One for every day: short, accepted, and there in all three languages.
  for(const h of list) if(h.en&&h.ur&&h.ar.length<=420&&h.en.length<=520&&/^(Sahih|Hasan)/.test(h.grades?.[0]??'')) index.daily.push({book:+id,n:h.n}); }
const all=filled.flatMap(id=>books.get(id)); index.counts={all:all.length,arabic:all.filter(h=>h.ar).length,english:all.filter(h=>h.en).length,urdu:all.filter(h=>h.ur).length};
fs.writeFileSync(path.join(out,'index.json'),JSON.stringify(index)+'\n');
const namesFile=path.join(assets,'names.json'); fs.writeFileSync(namesFile,JSON.stringify({...JSON.parse(fs.readFileSync(namesFile,'utf8')),enc:names})+'\n');
console.log(index.books.length,'sections',index.counts,'for the days',index.daily.length);
