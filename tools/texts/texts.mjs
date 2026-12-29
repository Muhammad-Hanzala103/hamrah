// Fetches the translations, the explanations and the Indo-Pak script that come with the app, into app/src/main/assets/texts/.
// Run: node tools/texts/texts.mjs <folder for the raw answers>   (what is already there is used as it is)
// QuranEnc.com allows this when nothing is changed and publisher, source and version are named: the first line of each file does that.
// Kanz ul Iman is not here on purpose: Tanzil.net does not allow its list of translations to be passed on.
import crypto from 'node:crypto'; import fs from 'node:fs'; import path from 'node:path';
const raw=process.argv[2]; if(!raw) throw Error('name a folder for the raw answers'); fs.mkdirSync(raw,{recursive:true});
const out=path.resolve(import.meta.dirname,'../../app/src/main/assets/texts'); fs.mkdirSync(out,{recursive:true});
const ENC=['urdu_junagarhi','english_rwwad','english_saheeh','arabic_moyassar','arabic_mokhtasar'], VERSES=6236;
const INDOPAK='https://cdn.jsdelivr.net/gh/fawazahmed0/quran-api@93e6f64925ae76273520d636fcaaf061129f2316/editions/ara-quranindopak.json';
const INDOPAK_SHA256='488c7768fb775348705c07715a553928163548506d388c4fe56207b95f5eceeb';

async function get(url,name,tries=0){ const file=path.join(raw,name); if(fs.existsSync(file)) return fs.readFileSync(file,'utf8');
  try{ const answer=await fetch(url,{signal:AbortSignal.timeout(60000)}); if(!answer.ok) throw Error(answer.status); const text=await answer.text(); if(name.endsWith('.json')) JSON.parse(text); fs.writeFileSync(file,text); return text; }
  catch(error){ if(tries>4) throw Error(url+' '+error.message); await new Promise(go=>setTimeout(go,900*(tries+1))); return get(url,name,tries+1); } }

/** The explanations are not in the list, but their pages say which version they are. */
async function about(id){ const listed=list.find(t=>t.key===id); if(listed?.version) return listed;
  const page=await get(`https://quranenc.com/en/browse/${id}`,id+'.html'), book=JSON.parse(page.match(/<script type="application\/ld\+json">([\s\S]*?)<\/script>/)[1])['@graph'].find(part=>part['@type']==='Book');
  if(!book?.version) throw Error('no version for '+id); return {version:book.version,title:book.name}; }

/** As QuranTexts.kt reads it: surah|ayah|text, then the footnotes behind U+001F; a break of the line is U+001E. */
function save(id,head,verses){ if(verses.length!==VERSES) throw Error(`${id}: ${verses.length} verses`);
  const lines=verses.map(([s,a,text,notes])=>{ if(/[\u001e\u001f]/.test(text+notes)) throw Error(`${id} ${s}:${a} has a sign of ours`); return `${s}|${a}|`+(text+(notes?'\u001f'+notes:'')).replace(/\r/g,'').replace(/\n/g,'\u001e'); });
  fs.writeFileSync(path.join(out,id+'.txt'),`#${head}\n`+lines.join('\n')+'\n'); console.log(id,head,(fs.statSync(path.join(out,id+'.txt')).size/1e6).toFixed(1)+' MB','empty:',verses.filter(v=>!v[2]).length); }

const list=JSON.parse(await get('https://quranenc.com/api/v1/translations/list','list.json')).translations;
for(const id of ENC){ const {version,title}=await about(id), verses=[];
  for(let first=1;first<=114;first+=16) { const some=[]; for(let s=first;s<Math.min(first+16,115);s++) some.push(get(`https://quranenc.com/api/v1/translation/sura/${id}/${s}`,`${id}-${s}.json`));
    for(const text of await Promise.all(some)) for(const v of JSON.parse(text).result) verses.push([+v.sura,+v.aya,(v.translation??'').trim(),(v.footnotes??'').trim()]); }
  save(id,`${version}|QuranEnc.com|${title}|https://quranenc.com/en/browse/${id}`,verses.sort((a,b)=>a[0]-b[0]||a[1]-b[1])); }

const script=await get(INDOPAK,'indopak.json'); if(crypto.createHash('sha256').update(script).digest('hex')!==INDOPAK_SHA256) throw Error('the Indo-Pak text is another one');
// The marks for the direction are for web pages; Android knows it by itself.
save('indopak','|fawazahmed0/quran-api|Quran, Indo-Pak script (Unlicense)|https://github.com/fawazahmed0/quran-api',JSON.parse(script).quran.map(v=>[v.chapter,v.verse,v.text.replace(/[\u200e\u200f]/g,'').trim(),'']));
