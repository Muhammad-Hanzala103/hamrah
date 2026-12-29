// Finds where the verses quoted in the six books stand in the Quran.
// Run: node tools/hadith/verses.mjs
// No text is changed. A verse quoted in braces gets its place in the Quran ("v"), only when every letter and
// vowel that both write agrees; the app then shows it from its own Quran text. Words count from 0, as the text
// of Tanzil divides them with spaces.
import fs from 'node:fs'; import path from 'node:path';
const A=path.resolve(import.meta.dirname,'../../app/src/main/assets')+'/', OUT=A+'hadith/';

const LETTER=/[\u0621-\u063a\u0641-\u064a\u066e\u0671-\u06d3\u06d5]/;
const base=c=>'ٱأإآ'.includes(c)?'ا':'کڪ'.includes(c)?'ك':'ھہەۀۃة'.includes(c)?'ه':'یىئۍے\u066e'.includes(c)?'ي':c==='ؤ'?'و':c;
const vowel=c=>'\u064e\u064b'.includes(c)?'a':'\u0650\u064d\u0656'.includes(c)?'i':'\u064f\u064c\u0657'.includes(c)?'u':'';
/** Letters with their vowel; a small alif is a letter that may be missing on the other side ("opt"). */
const known=new Map(); const letters=w=>{ let l=known.get(w); if(!l) known.set(w,l=lettersOf(w)); return l; };
function lettersOf(w){ const r=[]; w=w.normalize('NFC').replace(/ل[\u064b-\u0652]*ل([\u064b-\u0652]*يْ?ل)/,'ل$1'); /* الليل has one lam less in the Quran */ for(const c of w){ if(c==='\u0670'){ r.push({c:'ا',v:'',opt:true}); continue; }
  if(c==='ء'||c==='\u0654'||c==='\u0655'||c==='\u0640') continue; if(LETTER.test(c)){ r.push({c:base(c),v:'',dotless:c==='ى'||c==='ی'}); if(c==='آ') r.push({c:'ا',v:'',opt:true,soft:true}); } else { const v=vowel(c); if(v&&r.length&&!r.at(-1).v) r.at(-1).v=v; } } return r; }
const key=w=>letters(w).filter(l=>l.c!=='ا'&&l.c!=='و'&&l.c!=='ي').map(l=>l.c).join('');
const omitted={};
/** Does the word as printed in the book say the same as the word of the Quran? */
function same(h,q){ const H=letters(h),Q=letters(q); let ok=false; const plainH=H.map(l=>l.c).join('');
  (function go(i,j,left){ if(ok) return; if(i===H.length&&j===Q.length){ if(left){ omitted[plainH]=(omitted[plainH]||0)+1; } ok=!left||allow(plainH); return; }
    const a=H[i],b=Q[j];
    if(a&&b&&a.c===b.c&&(!a.v||!b.v||a.v===b.v)) go(i+1,j+1,left);
    if(ok) return;
    // A small alif the book does not write: nothing is missing in آ and before ى.
    if(b?.opt) go(i,j+1,left||!(b.soft||(a?.c==='ي'&&a.dotless&&i===H.length-1&&Q[j+1]?.c==='ي')));
    if(a?.opt) go(i+1,j,left);
    if(a&&b&&a.c==='ا'&&b.c==='و'&&!b.v&&Q[j+1]?.opt) go(i+1,j+2,left);   // الصلوٰة / الصلاة
    if(a&&b&&a.c==='ا'&&b.c==='ي'&&!b.v&&Q[j+1]?.opt) go(i+1,j+2,left);
    if(a&&b&&a.c==='ي'&&b.c==='ي'&&Q[j+1]?.opt) go(i+1,j+2,left);          // موسىٰ / موسى
    if(a&&!a.v&&a.c==='ا'&&i&&H[i-1].c==='و'&&i===H.length-1) go(i+1,j,left);  // و / وا at the end
  })(0,0,false); return ok; }
// Words that ordinary spelling writes without the alif the Quran marks with a small sign.
const STEMS=['الله','لله','اله','الهكم','الهه','الرحمن','رحمن','هذا','هذه','هذان','ذلك','ذلكم','كذلك','اوليك','اوليكم','لكن','هولا','السموات','سموات','ابراهيم','اسماعيل','اسحق','هرون','سليمن','الاله','الهين','اللهم','الهنا','الهك','طه','يس','لكم'];
const allow=w=>{ for(const pre of ['','و','ف','ب','ل','ك','ا','وب','ول','فل','فب','ول','ال','وال','بال','وا']) if(w.startsWith(pre)&&STEMS.includes(w.slice(pre.length))) return true; return false; };

const words=[]; // every word of the Quran with its place
const ayat=new Map(); for(const l of fs.readFileSync(A+'quran/quran-uthmani.txt','utf8').split(/\r?\n/)){ const m=l.match(/^(\d+)\|(\d+)\|(.*)$/); if(!m) continue; const w=m[3].split(' ').slice(m[2]==='1'&&m[1]!=='1'&&m[1]!=='9'?4:0); /* without the Bismillah that Tanzil writes before the first verse */ ayat.set(m[1]+':'+m[2],w); const real=w.map((t,i)=>[t,i]).filter(([t])=>LETTER.test(t)); real.forEach(([t,i],n)=>words.push({t,s:+m[1],a:+m[2],i,first:n===0,last:n===real.length-1,k:key(t)})); }
const byKey=new Map(); words.forEach((w,i)=>{ if(!byKey.has(w.k)) byKey.set(w.k,[]); byKey.get(w.k).push(i); });
const YA=w=>/^و?ي$/.test(letters(w).map(l=>l.c).join('').replace(/ا/g,''));
let quotes=0,found=0; const missed=[];
function placeOf(text){ let q=text.split(/[\s*]+/).filter(w=>LETTER.test(w)); if(!q.length) return null;
  // "يا أيها" is one word in the Quran
  const joined=[]; for(let i=0;i<q.length;i++){ if(YA(q[i])&&/ا/.test(letters(q[i]).map(l=>l.c).join(''))&&q[i+1]) joined.push(q[i]+q[++i]); else joined.push(q[i]); }
  for(const Q of joined.length===q.length?[q]:[joined,q]){ const hits=[]; for(const at of byKey.get(key(Q[0]))||[]){ let ok=true; for(let n=0;n<Q.length&&ok;n++){ const w=words[at+n]; ok=!!w&&w.s===words[at].s&&w.k===key(Q[n])&&same(Q[n],w.t); } if(ok) hits.push(at); }
    if(!hits.length) continue;
    // Exactly one place where the quoted words are whole verses goes before places inside of longer ones.
    const whole=hits.filter(h=>words[h].first&&words[h+Q.length-1].last); if(whole.length===1) hits.splice(0,hits.length,whole[0]);
    const show=at=>words.slice(at,at+Q.length).map(w=>w.t+(w.last?'#'+w.a:'')).join(' ');
    // Found in several places: only when it is a whole phrase that looks the same everywhere.
    if(new Set(hits.map(show)).size>1||(hits.length>1&&hits.some(h=>words.slice(h,h+Q.length).some(w=>w.last)))||(Q.length<2&&!whole.length)) return null;
    const a=words[hits[0]],b=words[hits[0]+Q.length-1]; return `${a.s}:${a.a}:${a.i}-${b.a}:${b.i}`; }
  return null; }
const versesOf=ar=>{ const v=[...ar.matchAll(/\{([^{}]*)\}/g)].map(m=>{ quotes++; const p=placeOf(m[1]); if(p) found++; else missed.push(m[1]); return p??''; }); return v.some(Boolean)?v:undefined; };

const changed={}; for(const book of ['bukhari','muslim','abudawud','tirmidhi','nasai','ibnmajah']) for(const name of fs.readdirSync(OUT+book)){ if(name==='index.json') continue;
  const at=`${OUT}${book}/${name}`, list=JSON.parse(fs.readFileSync(at,'utf8')).map(({v,...h})=>{ const places=versesOf(h.ar); return places?{...h,v:places}:h; });
  changed[book]=(changed[book]??0)+list.filter(h=>h.v).length; fs.writeFileSync(at,'['+list.map(h=>JSON.stringify(h)).join(',\n')+']\n'); }
console.log(`${found} of ${quotes} quotations found`,changed);
