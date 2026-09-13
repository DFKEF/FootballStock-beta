import io, json, os, re, importlib.util

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = r"D:\BackendStudy\Project Files\FootballStock\src\main\java\com\dfkef\footballstock"
N = json.load(io.open(os.path.join(HERE, "graph2.json"), encoding="utf-8"))
REC = json.load(io.open(os.path.join(HERE, "records.json"), encoding="utf-8"))
BY = {n["id"]: n for n in N}

spec = importlib.util.spec_from_file_location("flows", os.path.join(HERE, "flows.py"))
fl = importlib.util.module_from_spec(spec); spec.loader.exec_module(fl)

for dp, _, ns in os.walk(ROOT):
    for f in ns:
        if not f.endswith(".java"): continue
        cid = f[:-5]
        if cid not in BY: continue
        src = io.open(os.path.join(dp, f), encoding="utf-8", errors="replace").read()
        m = re.search(r"\bclass\s+" + re.escape(cid) + r"\b[^{]*?\bimplements\s+([\w.,<>\s]+?)\{", src, re.S)
        BY[cid]["impls"] = [x.strip().split("<")[0].split(".")[-1]
                            for x in (m.group(1).split(",") if m else []) if x.strip()]

callers = {}
for n in N:
    for me in n.get("m", []):
        for c in me["calls"]:
            callers.setdefault(c, []).append(n["id"] + "." + me["name"])
for n in N:
    n["implBy"] = sorted(m["id"] for m in N if n["id"] in m.get("impls", []))
    n.setdefault("impls", [])
    for me in n.get("m", []):
        me["by"] = sorted(set(callers.get(n["id"] + "." + me["name"], [])))

HTML = r"""<!doctype html><html lang="ko"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>FootballStock 구조</title>
<style>
:root{--bg:#f5f6f8;--panel:#fff;--line:#e4e7eb;--ink:#16191d;--dim:#5f6672;--faint:#98a0aa;--ac:#2563eb;--acbg:#eef4ff;
 --Controller:#7c3aed;--Scheduler:#db2777;--Service:#2563eb;--Repository:#0891b2;--Entity:#16a34a;
 --Component:#ca8a04;--Config:#64748b;--Interface:#0d9488;--Enum:#94a3b8;--Record:#94a3b8;--Class:#64748b}
*{box-sizing:border-box}
body{margin:0;background:var(--bg);color:var(--ink);font:14px/1.6 "Pretendard Variable",Pretendard,-apple-system,"Segoe UI","Malgun Gothic",sans-serif}
.mono{font-family:"JetBrains Mono",Consolas,"D2Coding",monospace}
#app{display:grid;grid-template-columns:270px minmax(0,1fr);height:100vh}
#app.nosb{grid-template-columns:0 minmax(0,1fr)}
#app.nosb aside{overflow:hidden;border-right:0}
.sbbtn{border:1px solid var(--line);background:var(--panel);border-radius:7px;width:26px;height:26px;cursor:pointer;font-size:13px;line-height:1;color:var(--dim)}
.sbbtn:hover{border-color:var(--ac);color:var(--ac)}
#sbopen{position:fixed;left:10px;top:10px;z-index:50;display:none}
#app.nosb #sbopen{display:block}
aside{background:var(--panel);border-right:1px solid var(--line);display:flex;flex-direction:column;min-height:0}
main{overflow:auto;padding:20px 26px 80px}
.brand{padding:14px 14px 7px;display:flex;align-items:flex-start;justify-content:space-between;gap:8px}.brand b{font-size:15px}.brand span{display:block;font-size:11px;color:var(--faint)}
#q{width:calc(100% - 28px);margin:0 14px 9px;padding:7px 10px;border:1px solid var(--line);border-radius:8px;outline:none;font-size:13px}
#q:focus{border-color:var(--ac)}
.tabs{display:flex;gap:4px;padding:0 14px 9px}
.tab{flex:1;text-align:center;padding:5px;border-radius:7px;font-size:12px;cursor:pointer;border:1px solid var(--line)}
.tab.on{background:var(--ac);color:#fff;border-color:var(--ac)}
.sc{overflow:auto;flex:1;padding:0 8px 24px}
.sec{font-size:10px;font-weight:700;color:var(--faint);letter-spacing:.07em;padding:11px 8px 4px;text-transform:uppercase}
.it{display:flex;align-items:center;gap:7px;padding:4px 8px;border-radius:6px;cursor:pointer;font-size:12.5px}
.it:hover{background:#f0f2f5}.it.on{background:var(--acbg);color:var(--ac);font-weight:600}
.dot{width:6px;height:6px;border-radius:50%;flex:none}
.fl{padding:6px 9px;border-radius:7px;cursor:pointer;font-size:12.5px;line-height:1.35}
.fl:hover{background:#f0f2f5}.fl.on{background:var(--acbg)}.fl b{display:block;font-weight:600}
.fl i{font-style:normal;font-size:11px;color:var(--faint)}
.grp{margin:3px 0}.grp summary{cursor:pointer;list-style:none;font-size:11.5px;font-weight:700;color:#3d434b;background:#e9ecf0;border:1px solid #dde1e6;padding:6px 9px;border-radius:7px;display:flex;align-items:center;gap:6px;user-select:none}
.grp summary::-webkit-details-marker{display:none}.grp summary::before{content:'▸';font-size:10px;color:var(--faint);transition:transform .12s}
.grp[open] summary::before{transform:rotate(90deg)}.grp summary:hover{background:#dfe3e8}.grp[open] summary{border-bottom-left-radius:0;border-bottom-right-radius:0}.grp summary span{font-weight:500;color:var(--faint);font-size:11px}
.grp .fl{margin-left:6px}.grp[open]{border-left:2px solid #dde1e6;margin-left:4px}
.card{background:var(--panel);border:1px solid var(--line);border-radius:12px;padding:16px 19px;margin-bottom:14px}
h1{margin:0;font-size:21px;letter-spacing:-.02em;display:flex;align-items:center;gap:9px;flex-wrap:wrap}
.tag{font-size:10px;font-weight:700;padding:2px 7px;border-radius:999px;color:#fff}.tag.g{background:#475569}
.path{margin-top:5px;font-size:11.5px;color:var(--faint)}
.doc{margin-top:10px;font-size:13.5px;color:#333a45;white-space:pre-wrap}
.h{font-size:10.5px;font-weight:700;color:var(--faint);letter-spacing:.07em;margin:0 0 8px;text-transform:uppercase}
.cols{display:grid;grid-template-columns:1fr 1fr;gap:14px}@media(max-width:980px){.cols{grid-template-columns:1fr}}
.chip{display:inline-flex;align-items:center;gap:6px;background:#f3f4f6;border:1px solid var(--line);
 border-radius:7px;padding:3px 9px;margin:0 5px 5px 0;cursor:pointer;font-size:12.5px}
.chip:hover{background:var(--acbg);border-color:var(--ac);color:var(--ac)}
.mrow{border-top:1px solid #f0f1f3;padding:11px 0}.mrow:first-of-type{border-top:0}
.msig{font-size:13px;font-weight:600;cursor:pointer;display:flex;align-items:center;gap:8px;flex-wrap:wrap}
.msig:hover{color:var(--ac)}.msig .r{color:var(--faint);font-weight:400}
.badge{font-size:9.5px;font-weight:700;padding:1.5px 6px;border-radius:4px;background:#eef2f7;color:#475569}
.badge.tx{background:#fef3c7;color:#92400e}.badge.http{background:#ede9fe;color:#5b21b6}.badge.sch{background:#fce7f3;color:#9d174d}
.mdoc{font-size:12.5px;color:var(--dim);margin-top:5px;white-space:pre-wrap}
.mcalls{margin-top:7px;display:flex;flex-wrap:wrap;gap:4px}
.mc{font-size:11.5px;background:#f8f9fa;border:1px solid var(--line);border-radius:5px;padding:2px 7px;cursor:pointer}
.mc:hover{background:var(--acbg);border-color:var(--ac);color:var(--ac)}
.empty{color:var(--faint);font-size:12.5px}
.bar{display:flex;align-items:center;gap:8px;margin-bottom:12px;font-size:12.5px;color:var(--dim);min-height:26px}
.bar button{border:1px solid var(--line);background:#fff;border-radius:7px;padding:3px 10px;cursor:pointer;font-size:12.5px}
.bar button:hover{border-color:var(--ac);color:var(--ac)}
.flowwrap{width:max-content;min-width:100%;box-sizing:border-box}
.flowwrap .card{width:100%;box-sizing:border-box}
.stage{display:flex;flex-direction:column;align-items:center;width:max-content;margin:0 auto}
.row{display:flex;align-items:flex-start;gap:14px;width:max-content}
.mainwrap{display:flex;align-items:stretch;gap:14px}
.mainwrap .bx{width:fit-content;min-width:360px;flex:0 0 auto}
.spacer{flex:0 0 412px}
.bx{background:var(--panel);border-radius:12px;padding:11px 13px;border:1px solid}
.bx h3,.bx .sub{max-width:334px}
.bx h3{margin:0;font-size:15px;font-weight:600}
.bx .sub{font-size:12.5px;opacity:.72;margin-top:1px}
.bx .rec{max-width:334px;margin-top:8px;padding-top:7px;border-top:1px dashed;font-size:12px;line-height:1.5}
.bx .cd{max-width:334px;margin:8px 0 0;padding:8px 10px;border:1px dashed;border-radius:8px;font:11.5px/1.55 ui-monospace,SFMono-Regular,Consolas,monospace;white-space:pre;overflow-x:auto}
.bx .jmp{max-width:334px;margin-top:8px;font-size:12px;font-weight:600;cursor:pointer;text-decoration:underline;text-underline-offset:2px}
.cc{background:var(--panel);border:1px solid;border-radius:8px;padding:9px 10px;margin-top:9px}
.ch{font-size:11px;letter-spacing:-.01em;white-space:nowrap;cursor:pointer}
.ch:hover{text-decoration:underline}
.cm{margin-top:6px;display:flex;flex-direction:column;align-items:flex-start}
.tagm{font-size:11.5px;border:1px solid;border-radius:6px;padding:2px 8px;cursor:pointer;white-space:nowrap}
.tagm:hover{filter:brightness(.96)}
.arw{font-size:14px;line-height:1;margin:3px 0 3px 10px}
.dn{color:var(--faint);font-size:24px;line-height:1;padding:8px 0;display:flex;flex-direction:column;align-items:center;gap:3px}
.dn .dnl{font-size:11px;font-weight:600;letter-spacing:-.01em}
.dnx{height:14px}
.dgw{display:flex;flex-direction:column;align-items:center}
.dgw .dn{padding:6px 0}
.dg{background:#8EB8EC;clip-path:polygon(50% 0,100% 50%,50% 100%,0 50%);padding:1.5px}
.dgi{background:#EAF3FF;clip-path:polygon(50% 0,100% 50%,50% 100%,0 50%);padding:16px 62px;display:grid;place-items:center}
.dgi span{font-size:12.5px;font-weight:700;letter-spacing:-.01em;color:#123A6B;white-space:nowrap;line-height:1.3}
.col{display:flex;flex-direction:column;align-items:center;gap:7px;flex:0 0 auto}
.edge{font-size:11.5px;font-weight:700;letter-spacing:-.01em;color:#185FA5;background:#EAF3FF;border:1px solid #C0D8F6;border-radius:999px;padding:2px 11px;white-space:nowrap}
.edge.f{color:#A96C12;background:#FFF6E8;border-color:#F2CE95}
.fzw{display:flex;align-items:flex-start;gap:8px;flex:0 0 412px}
.fzw .lk{color:#B8842B;font-size:22px;line-height:1;padding-top:12px;width:24px;text-align:center}
.fzw .fup{color:#B8842B;font-size:22px;line-height:1;text-align:center;margin-bottom:4px}
.fz{border:1.5px dashed #E6A23C;border-radius:12px;padding:10px 12px;position:relative;display:flex;flex-direction:column;gap:10px;width:380px}
.fz .lb{position:absolute;top:-9px;left:12px;background:var(--panel);padding:0 6px;font-size:11px;color:#8C5A0B}
.tzw{display:flex;align-items:flex-start;gap:8px;flex:0 0 412px;justify-content:flex-end}
.tzw .lk{color:#7A4A08;font-size:22px;line-height:1;padding-top:12px;width:24px;text-align:center}
.tz{border:1.5px dashed #E6A23C;border-radius:12px;padding:10px 12px;position:relative;display:flex;flex-direction:column;gap:10px;width:380px}
.tz .lb{position:absolute;top:-9px;left:12px;background:var(--panel);padding:0 6px;font-size:11px;font-weight:700;color:#7A4A08}
#tip{position:fixed;display:none;z-index:99;width:370px;background:var(--panel);border:1px solid #cbd2da;
 border-radius:12px;padding:12px 14px;box-shadow:0 4px 16px rgba(0,0,0,.12);pointer-events:none}
#tip table{width:100%;border-collapse:collapse;margin-top:5px}
#tip td{padding:1.5px 8px 1.5px 0;vertical-align:top;font-size:11.5px}
</style></head><body>
<div id="app"><aside>
 <div class="brand"><div><b>FootballStock 구조</b><span id="cnt"></span></div><button class="sbbtn" onclick="sb()" title="사이드바 접기">◂</button></div>
 <input id="q" placeholder="클래스·메서드 검색…">
 <div class="tabs"><div class="tab on" data-t="fl" onclick="tab('fl')">흐름</div>
  <div class="tab" data-t="ep" onclick="tab('ep')">진입점</div>
  <div class="tab" data-t="cl" onclick="tab('cl')">클래스</div></div>
 <div class="sc" id="side"></div></aside><main id="main"></main></div>
<button id="sbopen" class="sbbtn" onclick="sb()" title="사이드바 펴기">▸</button>
<div id="tip"></div>
<script>
function sb(){const c=document.getElementById('app').classList.toggle('nosb');document.getElementById('sbopen').style.display=c?'block':'none'}
const N=__DATA__, REC=__REC__, FLOWS=__FLOWS__, GROUPS=__GROUPS__;
const BY=Object.fromEntries(N.map(n=>[n.id,n]));
const KINDS=["Controller","Scheduler","Service","Component","Repository","Entity","Interface","Config","Class","Enum","Record"];
const M=(c,m)=>(BY[c]?.m||[]).find(x=>x.name===m);
const MS=(c,m)=>(BY[c]?.m||[]).filter(x=>x.name===m);
/* 인터페이스로 부른 자리도 같은 메서드로 본다 — 구현체 쪽 화면에서 인터페이스 호출자를 함께 보여 준다 */
const ifaceCallers=(c,m)=>((BY[c]?.impls)||[]).flatMap(i=>(M(i,m)?.by)||[]);
const implTargets=(c,m)=>((BY[c]?.implBy)||[]).filter(x=>M(x,m)).map(x=>x+'.'+m);
const PAL={
 ext :["#EEEDFE","#AFA9EC","#CECBF6","#3C3489","#534AB7"],
 calc:["#E6F1FB","#85B7EB","#B5D4F4","#0C447C","#185FA5"],
 out :["#E1F5EE","#5DCAA5","#9FE1CB","#085041","#0F6E56"],
 nu  :["#F1EFE8","#B4B2A9","#D3D1C7","#2C2C2A","#5F5E5A"],
 live:["#FBEAF0","#ED93B1","#F4C0D1","#4B1528","#993556"],
 fail:["#F4F3EF","#C9C6BC","#DAD7CE","#2C2C2A","#5F5E5A"],
 adm :["#EAF3FF","#8EB8EC","#C0D8F6","#123A6B","#1E5DA8"],
 todo:["#FFF6E8","#E6A23C","#F2CE95","#7A4A08","#A96C12"],
 doc :["#FAF0FB","#C98FD4","#E6C6EC","#5B1F66","#8A3E97"]};
const hist=[]; let TAB='fl';
document.getElementById('cnt').textContent=N.length+'개 클래스 · '+N.reduce((a,n)=>a+(n.m||[]).length,0)+'개 메서드';
const esc=s=>(s||'').replace(/[&<>]/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;'}[c]));
const EP=[]; N.forEach(n=>(n.m||[]).forEach(m=>{if(m.http||m.scheduled)EP.push([n.id,m])}));
EP.sort((a,b)=>(a[1].http?0:1)-(b[1].http?0:1)||a[0].localeCompare(b[0]));

function tab(t){TAB=t;document.querySelectorAll('.tab').forEach(e=>e.classList.toggle('on',e.dataset.t===t));side()}
function side(){
 const f=(document.getElementById('q').value||'').toLowerCase(); let h='';
 if(f){ // 검색어가 있으면 탭과 무관하게 클래스·메서드를 한 목록으로 보여준다
  const cs=N.filter(n=>n.id.toLowerCase().includes(f));
  const ms=[]; N.forEach(n=>(n.m||[]).forEach(m=>{if(m.name.toLowerCase().includes(f))ms.push([n.id,m])}));
  ms.sort((a,b)=>a[1].name.localeCompare(b[1].name)||a[0].localeCompare(b[0]));
  h+=`<div class="sec">클래스 (${cs.length})</div>`+cs.map(n=>`<div class="it" onclick="show('${n.id}')"><i class="dot" style="background:var(--${n.kind})"></i>${esc(n.id)}</div>`).join('');
  h+=`<div class="sec">메서드 (${ms.length})</div>`+ms.map(([c,m])=>`<div class="fl" onclick="method('${c}','${m.name}')"><b>${esc(c)}.${esc(m.name)}</b><i class="mono">${esc(m.sig)}</i></div>`).join('');
  document.getElementById('side').innerHTML=h; return;
 }
 if(TAB==='fl'){
  const idx=new Map(FLOWS.map((x,i)=>[x[0],i]));
  const groups=GROUPS.map(([g,ts])=>[g,ts.map(t=>idx.get(t)).filter(i=>i!==undefined)]);
  const placed=new Set(groups.flatMap(([,is])=>is));
  const rest=FLOWS.map((x,i)=>i).filter(i=>!placed.has(i)); if(rest.length)groups.push(['기타',rest]);
  const item=i=>`<div class="fl" data-f="${i}" onclick="flow(${i})"><b>${esc(FLOWS[i][0])}</b><i>${esc(FLOWS[i][1])}</i></div>`;
  h='<div class="sec">주요 흐름</div>'+groups.map(([g,is])=>
   `<details class="grp" data-g="${esc(g)}"${grpOpen(g)?' open':''} ontoggle="grpToggle(this)"><summary>${esc(g)} <span>${is.length}</span></summary>${is.map(item).join('')}</details>`).join('');}
 else if(TAB==='ep'){let cur=null;
  EP.filter(([c,m])=>!f||c.toLowerCase().includes(f)||m.name.toLowerCase().includes(f)||(m.http||'').toLowerCase().includes(f))
   .forEach(([c,m])=>{const g=m.http?'HTTP':'스케줄러';
    if(g!==cur){h+=`<div class="sec">${g}</div>`;cur=g}
    h+=`<div class="fl" onclick="method('${c}','${m.name}')"><b>${esc(c)}.${esc(m.name)}</b><i class="mono">${esc(m.http||'@Scheduled')}</i></div>`});}
 else{const g={};
  N.filter(n=>!f||n.id.toLowerCase().includes(f)||(n.doc||'').toLowerCase().includes(f)||(n.m||[]).some(m=>m.name.toLowerCase().includes(f)))
   .forEach(n=>{(g[n.pkg]||=[]).push(n)});
  Object.keys(g).sort().forEach(p=>{h+=`<div class="sec">${esc(p||'root')}</div>`;
   g[p].sort((a,b)=>KINDS.indexOf(a.kind)-KINDS.indexOf(b.kind)||a.id.localeCompare(b.id))
    .forEach(n=>h+=`<div class="it" data-id="${n.id}" onclick="show('${n.id}')"><i class="dot" style="background:var(--${n.kind})"></i>${esc(n.id)}</div>`)});}
 document.getElementById('side').innerHTML=h;
}
const chips=(l,e)=>l.length?l.map(id=>`<span class="chip" onclick="show('${id}')"><i class="dot" style="background:var(--${BY[id]?.kind||'Class'})"></i>${esc(id)}</span>`).join(''):`<p class="empty">${e}</p>`;

const tip=document.getElementById('tip');
function recTable(t){
 const r=REC[t]; if(!r)return'';
 return `<div style="margin-top:9px;padding-top:9px;border-top:1px solid var(--line)">
  <div style="font-size:11.5px;color:var(--faint)">${esc(t)}${r.d?' — '+esc(r.d):''}</div>
  <table>${r.f.map(x=>`<tr><td class="mono" style="color:var(--faint);white-space:nowrap">${esc(x[0])}</td>
   <td class="mono" style="color:var(--ink);white-space:nowrap">${esc(x[1])}</td>
   <td style="color:var(--dim);line-height:1.5">${esc(x[2])}</td></tr>`).join('')}</table></div>`}
function tipFor(c,mn){
 const m=M(c,mn); if(!m)return '';
 const types=[...new Set([...(m.ret.match(/\w+/g)||[]),...(m.sig.match(/\w+/g)||[])])].filter(t=>REC[t]);
 return `<div class="mono" style="font-size:12.5px">${esc(m.sig)}</div>
  <div class="mono" style="font-size:11.5px;color:var(--faint);margin-top:2px">→ ${esc(m.ret)}</div>
  <div style="font-size:12.5px;color:var(--dim);margin-top:7px;line-height:1.6">${esc((m.doc||'설명 없음').split('\n\n')[0])}</div>
  ${types.slice(0,2).map(recTable).join('')}`}
function tipForClass(c){
 const n=BY[c]; if(!n)return '';
 const doc=(n.doc||'').replace(/^\*\s*/gm,'').split(/\n\n/)[0].replace(/\n/g,' ');
 return `<div class="mono" style="font-size:12.5px">${esc(c)}</div>
  <div style="font-size:11.5px;color:var(--faint);margin-top:2px">${esc(n.kind)} · ${esc(n.pkg)}</div>
  <div style="font-size:12.5px;color:var(--dim);margin-top:7px;line-height:1.6">${esc(doc||'설명 없음')}</div>
  ${n.deps.length?`<div style="font-size:11.5px;color:var(--faint);margin-top:7px">쓰는 것 → <span class="mono">${n.deps.map(esc).join(', ')}</span></div>`:''}
  ${n.usedBy.length?`<div style="font-size:11.5px;color:var(--faint);margin-top:3px">← 부르는 곳 <span class="mono">${n.usedBy.map(esc).join(', ')}</span></div>`:''}`}
function hoverClass(el,c){
 el.addEventListener('mouseenter',()=>{const h=tipForClass(c); if(!h)return;
  tip.innerHTML=h; tip.style.display='block';
  const r=el.getBoundingClientRect(), th=tip.getBoundingClientRect().height;
  tip.style.left=Math.max(6,Math.min(r.left,innerWidth-382))+'px';
  tip.style.top=(r.top-th-8<6?r.bottom+8:r.top-th-8)+'px'});
 el.addEventListener('mouseleave',()=>tip.style.display='none')}
function hover(el,c,mn){
 el.addEventListener('mouseenter',()=>{const h=tipFor(c,mn); if(!h)return;
  tip.innerHTML=h; tip.style.display='block';
  const r=el.getBoundingClientRect(), th=tip.getBoundingClientRect().height;
  tip.style.left=Math.max(6,Math.min(r.left,innerWidth-382))+'px';
  tip.style.top=(r.top-th-8<6?r.bottom+8:r.top-th-8)+'px'});
 el.addEventListener('mouseleave',()=>tip.style.display='none')}

function grpOpen(g){try{const v=localStorage.getItem('grp:'+g);return v==='1'}catch(e){return false}}
function grpToggle(d){try{localStorage.setItem('grp:'+d.dataset.g,d.open?'1':'0')}catch(e){}}
function flow(i){
 hist.length=0; tip.style.display='none';
 document.querySelectorAll('.fl').forEach(e=>e.classList.toggle('on',e.dataset.f==i));
 const cur=document.querySelector(`.fl[data-f="${i}"]`); if(cur){const d=cur.closest('details'); if(d&&!d.open)d.open=true;}
 const [title,desc,rows]=FLOWS[i];
 let h=`<div class="bar"><span>흐름</span></div><div class="flowwrap">
  <div class="card"><h1>${esc(title)}</h1><div class="doc">${esc(desc)}</div></div>
  <div class="card"><div class="stage">`;
 const jump=(t,tx)=>{const k=FLOWS.findIndex(f=>f[0]===t);
  return k<0?'':`<div class="jmp" style="color:${tx}" onclick="flow(${k})">→ ${esc(t)}</div>`};
 const CONN={back:['\u2193','',''],retry:['\u2193','',''],seq:['\u2193','','']};
 const conn=(a,q)=>{if(a==='none')return '<div class="dnx"></div>';
  if(a==='branch')return `<div class="dgw"><div class="dn">\u2193</div><div class="dg"><div class="dgi"><span>${esc(q||'어느 쪽인가?')}</span></div></div><div class="dn">\u2193</div></div>`;
  const [ic,lb,c]=CONN[a]||CONN.seq;
  return `<div class="dn"${c?` style="color:${c}"`:''}>${ic}${lb?`<span class="dnl">${lb}</span>`:''}</div>`};
 const box=b=>{const [bg,bd,cbd,tx,sub]=PAL[b.k];
  return `<div class="bx" style="background:${bg};border-color:${bd}">
    <h3 style="color:${tx}">${esc(b.t)}</h3>
    ${b.s?`<div class="sub" style="color:${sub}">${esc(b.s)}</div>`:''}
    ${b.x?`<pre class="cd" style="border-color:${cbd};color:${tx};background:var(--panel)">${esc(b.x)}</pre>`:''}
    ${b.r?`<div class="rec" style="border-color:${cbd};color:${sub}"><b style="color:${tx}">그다음</b> ${esc(b.r)}</div>`:''}
    ${b.j?jump(b.j,tx):''}`
   +(b.g||[]).map(([cls,ms,rel])=>`<div class="cc" style="border-color:${cbd}">
     <div class="ch mono" style="color:${sub}" data-cls="${cls}" onclick="show('${cls}')">${esc(cls)}</div>
     <div class="cm">`+ms.map((mn,j)=>`${j?`<span class="arw${rel==='seq'||!rel?'':' w'}" style="color:${bd}">${SEP[rel||'seq']}</span>`:''}
       <span class="tagm mono" style="background:${bg};border-color:${cbd};color:${tx}"
        data-c="${cls}" data-m="${mn}" onclick="method('${cls}','${mn}')">${esc(mn)}</span>`).join('')
     +`</div></div>`).join('')
   +`</div>`};
 const SEP={seq:'\u2193',alt:'\uB610\uB294',ind:'\u00B7'};
 const cell=b=>b.e?`<div class="col"><span class="edge${b.k==='fail'?' f':''}">${esc(b.e)}</span>${box(b)}</div>`:box(b);
 rows.forEach((row,ri)=>{
  const main=row.filter(b=>b.k!=='fail'&&b.k!=='todo');
  const fails=row.filter(b=>b.k==='fail'), todos=row.filter(b=>b.k==='todo');
  const cont=fails.some(b=>b.c);                      // 위 장애 영역에서 이어지는 갈래
  if(ri)h+=conn(row[0]&&row[0].a, row[0]&&row[0].q);
  /* 답은 가운데, 추가 구현은 왼쪽, 장애는 오른쪽.
     한쪽만 있으면 반대편에 같은 폭의 빈칸을 둬 답이 늘 가운데 온다 */
  h+=`<div class="row">`;
  if(todos.length){
   h+=`<div class="tzw"><div><div class="tz"><span class="lb">추가 구현 필요</span>`
     +todos.map(cell).join('')+`</div></div><span class="lk">→</span></div>`;
  }else if(fails.length){ h+=`<div class="spacer"></div>`; }
  h+=`<div class="mainwrap">`+main.map(cell).join('')+`</div>`;
  if(fails.length){
   h+=`<div class="fzw"><span class="lk">${cont?'':'→'}</span><div>${cont?'<div class="fup">↓</div>':''}
    <div class="fz"><span class="lb">장애</span>${fails.map(cell).join('')}</div></div></div>`;
  }else if(todos.length){ h+=`<div class="spacer"></div>`; }
  h+=`</div>`;
 });
 h+=`</div></div><div class="card" style="text-align:center;font-size:12px;color:var(--faint)">
  <span style="color:#7F77DD">■</span> 외부 데이터 &nbsp; <span style="color:#378ADD">■</span> 계산 &nbsp;
  <span style="color:#1D9E75">■</span> DB에 남는 것 &nbsp; <span style="color:#D4537E">■</span> 주기 실행 &nbsp;
  <span style="display:inline-block;width:11px;height:11px;border:1.5px dashed #E6A23C;border-radius:3px;vertical-align:-1px"></span> 장애 갈래 &nbsp;
  <span style="color:#8A3E97">■</span> 설계 문서와 현재 코드가 다른 곳 &nbsp;
  · 알약 호버 = 매개변수·반환·필드 · 클릭 = 그 메서드로<br>메서드 사이 ↓ 는 앞이 뒤를 부르는 순서, <b>또는</b> 은 갈라지는 경로, · 은 호출 순서가 아닌 관련 메서드</div></div>`;
 document.getElementById('main').innerHTML=h;
 document.querySelectorAll('.tagm[data-c]').forEach(el=>hover(el,el.dataset.c,el.dataset.m));
 document.querySelectorAll('.ch[data-cls]').forEach(el=>hoverClass(el,el.dataset.cls));
 scrollTo(0,0);
}

function mcard(cid,m){
 const b=[];
 if(m.http)b.push(`<span class="badge http">${esc(m.http)}</span>`);
 if(m.scheduled)b.push(`<span class="badge sch">@Scheduled</span>`);
 if(m.tx)b.push(`<span class="badge tx">@Transactional</span>`);
 if(m.vis!=='public')b.push(`<span class="badge">${m.vis}</span>`);
 return `<div class="mrow"><div class="msig mono" onclick="method('${cid}','${m.name}')">${esc(m.sig)}
   <span class="r">→ ${esc(m.ret)}</span>${b.join('')}</div>
  ${m.doc?`<div class="mdoc">${esc(m.doc)}</div>`:''}
  ${m.calls.length?`<div class="mcalls">${m.calls.map(c=>{const[a,z]=c.split('.');
    return `<span class="mc mono" onclick="event.stopPropagation();method('${a}','${z}')">${esc(c)}</span>`}).join('')}</div>`:''}</div>`}

function show(id,push=true){
 const n=BY[id]; if(!n)return; tip.style.display='none';
 if(push&&hist[hist.length-1]!=='C'+id)hist.push('C'+id);
 document.querySelectorAll('.it').forEach(e=>e.classList.toggle('on',e.dataset.id===id));
 const ms=(n.m||[]).slice().sort((a,b)=>(a.vis==='public'?0:1)-(b.vis==='public'?0:1));
 document.getElementById('main').innerHTML=`
  <div class="bar">${hist.length>1?'<button onclick="back()">← 뒤로</button>':''}<span>${esc(n.pkg)}</span></div>
  <div class="card"><h1>${esc(n.id)}<span class="tag" style="background:var(--${n.kind})">${n.kind}</span>
   ${(n.impls||[]).map(i=>`<span class="tag g">implements ${esc(i)}</span>`).join('')}</h1>
   <div class="path">${esc(n.path)} · ${n.loc}줄</div>${n.doc?`<div class="doc">${esc(n.doc)}</div>`:''}</div>
  ${REC[id]?`<div class="card"><p class="h">필드</p><table style="width:100%;border-collapse:collapse">
   ${REC[id].f.map(x=>`<tr><td class="mono" style="font-size:12px;color:var(--faint);padding:3px 10px 3px 0;white-space:nowrap;vertical-align:top">${esc(x[0])}</td>
   <td class="mono" style="font-size:12px;padding:3px 12px 3px 0;white-space:nowrap;vertical-align:top">${esc(x[1])}</td>
   <td style="font-size:12.5px;color:var(--dim);padding:3px 0">${esc(x[2])}</td></tr>`).join('')}</table></div>`:''}
  <div class="cols">
   <div class="card"><p class="h">← 이 클래스를 쓰는 곳 (${n.usedBy.length})</p>${chips(n.usedBy,'없음')}</div>
   <div class="card"><p class="h">이 클래스가 쓰는 것 → (${n.deps.length})</p>${chips(n.deps,'없음')}</div></div>
  ${(n.implBy||[]).length?`<div class="card"><p class="h">구현체</p>${chips(n.implBy,'')}</div>`:''}
  <div class="card"><p class="h">메서드 (${ms.length})</p>${ms.length?ms.map(m=>mcard(n.id,m)).join(''):'<p class="empty">없음</p>'}</div>`;
 scrollTo(0,0);
}

function method(cid,mn){
 const n=BY[cid], list=MS(cid,mn), m=list[0]; if(!n)return; if(!m)return show(cid);
 tip.style.display='none'; hist.push('M'+cid+'|'+mn);
 const extra=list.slice(1), ifc=ifaceCallers(cid,mn), impl=implTargets(cid,mn);
 const types=[...new Set([...(m.ret.match(/\w+/g)||[]),...(m.sig.match(/\w+/g)||[])])].filter(t=>REC[t]);
 document.getElementById('main').innerHTML=`
  <div class="bar"><button onclick="back()">← 뒤로</button>
   <span class="mono" style="cursor:pointer" onclick="show('${cid}')">${esc(cid)}</span></div>
  <div class="card"><h1 class="mono" style="font-size:18px">${esc(m.sig)}
   <span style="color:var(--faint);font-weight:400">→ ${esc(m.ret)}</span>
   ${m.http?`<span class="badge http">${esc(m.http)}</span>`:''}
   ${m.scheduled?'<span class="badge sch">@Scheduled</span>':''}
   ${m.tx?'<span class="badge tx">@Transactional</span>':''}</h1>
   <div class="path">${esc(n.path)}</div>
   ${m.doc?`<div class="doc">${esc(m.doc)}</div>`:'<p class="empty" style="margin-top:10px">javadoc 없음</p>'}</div>
  ${extra.map(x=>`<div class="card"><h1 class="mono" style="font-size:16px">${esc(x.sig)}
   <span style="color:var(--faint);font-weight:400">→ ${esc(x.ret)}</span>
   <span class="tag g">이름이 같은 다른 메서드</span></h1>
   ${x.doc?`<div class="doc">${esc(x.doc)}</div>`:'<p class="empty" style="margin-top:10px">javadoc 없음</p>'}
   ${x.calls.length?`<div class="mcalls">${x.calls.map(c=>{const[a,z]=c.split('.');
     return `<span class="mc mono" onclick="method('${a}','${z}')">${esc(c)}</span>`}).join('')}</div>`:''}</div>`).join('')}
  ${impl.length?`<div class="card"><p class="h">구현체의 같은 메서드 (${impl.length})</p>
   ${impl.map(c=>{const[a,z]=c.split('.');return `<span class="chip mono" onclick="method('${a}','${z}')">${esc(c)}</span>`}).join('')}</div>`:''}
  ${types.map(t=>`<div class="card"><p class="h">${esc(t)}</p>
   ${REC[t].d?`<div style="font-size:12.5px;color:var(--dim);margin-bottom:7px">${esc(REC[t].d)}</div>`:''}
   <table style="width:100%;border-collapse:collapse">${REC[t].f.map(x=>
    `<tr><td class="mono" style="font-size:12px;color:var(--faint);padding:3px 10px 3px 0;white-space:nowrap;vertical-align:top">${esc(x[0])}</td>
     <td class="mono" style="font-size:12px;padding:3px 12px 3px 0;white-space:nowrap;vertical-align:top">${esc(x[1])}</td>
     <td style="font-size:12.5px;color:var(--dim);padding:3px 0">${esc(x[2])}</td></tr>`).join('')}</table></div>`).join('')}
  <div class="cols">
   <div class="card"><p class="h">← 이 메서드를 부르는 곳 (${m.by.length+ifc.length})</p>
    ${(m.by.length+ifc.length)?[...m.by,...ifc].map(c=>{const[a,z]=c.split('.');return `<span class="chip mono" onclick="method('${a}','${z}')">${esc(c)}</span>`}).join(''):'<p class="empty">진입점이거나 외부에서만 호출</p>'}
    ${ifc.length?`<div class="empty" style="margin-top:6px">인터페이스로 부른 자리 ${ifc.length}곳 포함</div>`:''}</div>
   <div class="card"><p class="h">이 메서드가 부르는 것 → (${m.calls.length})</p>
    ${m.calls.length?m.calls.map(c=>{const[a,z]=c.split('.');return `<span class="chip mono" onclick="method('${a}','${z}')">${esc(c)}</span>`}).join(''):'<p class="empty">없음</p>'}</div></div>`;
 scrollTo(0,0);
}
function back(){hist.pop();const p=hist.pop();if(!p)return flow(0);
 p[0]==='C'?show(p.slice(1)):(()=>{const[a,z]=p.slice(1).split('|');method(a,z)})()}
document.getElementById('q').addEventListener('input',side);
side(); flow(0);
</script></body></html>"""

"""
    흐름에 적힌 메서드 목록을 실제 호출 관계와 대조한다.
    앞 메서드가 뒤 메서드를 부르는 짝만 ↓ 로 두고, 아닌 목록은 · 로 바꿔
    호출 순서가 아닌 것이 순서처럼 보이지 않게 한다.
"""
CALLS = {(n["id"], m["name"]): set(m["calls"]) for n in N for m in n.get("m", [])}
for _title, _desc, _rows in fl.FLOWS:
    for _row in _rows:
        for _box in _row:
            for _g in _box.get("g", []):
                if len(_g) > 2 or len(_g[1]) < 2:
                    continue
                cls, ms = _g[0], _g[1]
                chained = all(cls + "." + ms[i + 1] in CALLS.get((cls, ms[i]), set())
                              for i in range(len(ms) - 1))          # 호출 관계가 있는 짝만 ↓
                _g.append("seq" if chained else "ind")

payload = [{k: v for k, v in n.items() if k != "api"} for n in N]
out = (HTML.replace("__DATA__", json.dumps(payload, ensure_ascii=False))
           .replace("__REC__", json.dumps(REC, ensure_ascii=False))
           .replace("__FLOWS__", json.dumps(fl.FLOWS, ensure_ascii=False))
           .replace("__GROUPS__", json.dumps(fl.GROUPS, ensure_ascii=False)))
dest = r"D:\BackendStudy\Markdown\Project\FootballStock\structure-explorer.html"
io.open(dest, "w", encoding="utf-8").write(out)
print("wrote", dest, len(out), "bytes | flows", len(fl.FLOWS), "| records", len(REC))
