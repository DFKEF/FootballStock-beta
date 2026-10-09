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
/* 설명서 — 문단·목록·소제목·코드로 나눠 읽기 쉽게 */
.md{margin-top:12px;font-size:13.5px;line-height:1.8;color:#2b313a;word-break:keep-all;overflow-wrap:anywhere}
.md>:first-child{margin-top:0}
.md>:last-child{margin-bottom:0}
.md p{margin:0 0 12px}
.md h4{margin:20px 0 8px;padding-bottom:5px;border-bottom:1px solid var(--line);
 font-size:12.5px;font-weight:700;color:var(--ink);letter-spacing:.01em}
.md ol,.md ul{margin:0 0 12px;padding-left:22px}
.md li{margin:5px 0;padding-left:3px}
.md li::marker{color:var(--faint);font-weight:600}
.md b{color:var(--ink);font-weight:650}
.md code{font-family:"JetBrains Mono",Consolas,D2Coding,monospace;font-size:.86em;color:#1f2937;
 background:#f3f4f6;border:1px solid #e5e7eb;border-radius:4px;padding:0 4px}
.md pre{margin:0 0 12px;padding:10px 12px;background:#f7f8fa;border:1px solid var(--line);border-radius:8px;
 overflow-x:auto;font-size:12px;line-height:1.6}
.md pre code{background:none;border:0;padding:0;font-size:inherit;white-space:pre;word-break:normal;overflow-wrap:normal}
.md .dref{display:inline-block;margin:0 1px;padding:0 5px;border-radius:4px;background:#f1f2f4;
 color:#6b7280;font-size:.78em;line-height:1.55;vertical-align:1px;white-space:nowrap}
.md.sm{font-size:12.8px;line-height:1.72}
.md.sm h4{margin-top:16px;font-size:12px}
.diagwrap.full .diagpanel{width:min(520px,calc(100% - 24px))}   /* 전체 화면에서는 설명을 넓게 읽는다 */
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
.diagwrap{position:relative;border:1px solid var(--line);border-radius:10px;overflow:hidden;background:var(--panel)}
.diagwrap.full{position:fixed;inset:0;z-index:150;border-radius:0;border:0}
.diagstage{height:620px;cursor:grab;touch-action:none;overflow:hidden;user-select:none;-webkit-user-select:none;
 background:radial-gradient(circle at 1px 1px,#e6e9ee 1px,transparent 0) 0 0/24px 24px}
.diagwrap.full .diagstage{height:100vh}
.diagstage.grab{cursor:grabbing}
.diagstage svg{display:block;width:100%;height:100%}
.diagtools{position:absolute;right:10px;top:10px;display:flex;gap:5px;z-index:2}
.diagtools button{border:1px solid var(--line);background:rgba(255,255,255,.94);border-radius:7px;
 min-width:28px;height:28px;padding:0 9px;cursor:pointer;font-size:12px;color:var(--dim)}
.diagtools button:hover{border-color:var(--ac);color:var(--ac)}
.diaglegend{position:absolute;left:10px;bottom:10px;display:flex;flex-wrap:wrap;gap:9px;align-items:center;
 background:rgba(255,255,255,.92);border:1px solid var(--line);border-radius:8px;padding:4px 9px;font-size:11px;color:var(--dim)}
.diaglegend i{display:inline-block;width:11px;height:11px;border-radius:999px;border:1.4px solid;vertical-align:-2px;margin-right:4px}
.diagpanel{position:absolute;right:12px;top:46px;width:min(420px,calc(100% - 24px));max-height:calc(100% - 58px);
 overflow-y:auto;overflow-x:hidden;display:none;
 background:var(--panel);border:1px solid var(--line);border-radius:10px;box-shadow:0 6px 20px rgba(0,0,0,.10);z-index:3}
.diagpanel .ph{position:sticky;top:0;background:var(--panel);display:flex;align-items:center;justify-content:space-between;
 gap:8px;padding:9px 12px;border-bottom:1px solid var(--line)}
.diagpanel .ph b{font-size:13px;min-width:0;line-height:1.4;word-break:break-all}
.diagpanel .ph button{border:0;background:none;cursor:pointer;color:var(--faint);font-size:13px;line-height:1}
.diagpanel .pb{padding:10px 12px 14px}
.diagpanel .psig{font-size:12px;color:var(--dim);word-break:break-all}
.diagpanel .psig span{color:var(--faint)}
.diagpanel .pbadge{margin-top:6px;display:flex;gap:4px;flex-wrap:wrap}
.diagpanel .pdoc{margin-top:9px;font-size:12.5px;color:#333a45;white-space:pre-wrap}
.diagpanel .h{margin-top:12px}
.diagpanel .chip{font-size:11.5px}
.diagpanel .pgo{margin-top:12px;width:100%;border:1px solid var(--line);background:#fff;border-radius:7px;
 padding:6px;cursor:pointer;font-size:12.5px}
.diagpanel .pgo:hover{border-color:var(--ac);color:var(--ac)}
#dgroot path{transition:opacity .1s}
#dgroot.dgfocus path{opacity:.1}
#dgroot.dgfocus path.on{opacity:1}
#dgroot path[data-q].on{stroke:#3a414a;stroke-width:2;marker-end:url(#dgarr)}
#dgroot.dgfocus path.on.in{stroke:#1d4ed8;stroke-width:2.4;marker-end:url(#dgarrin)}
#dgroot.dgfocus path.on.out{stroke:#c2410c;stroke-width:2.4;marker-end:url(#dgarrout)}
#dgroot.dgfocus g[data-cls],#dgroot.dgfocus g[data-mm]{opacity:.25}
#dgroot.dgfocus g.on{opacity:1}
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
/* 설명서 그리기 — 스캐너가 javadoc을 가벼운 마크다운으로 바꿔 둔다.
   문단·번호 목록·글머리 목록·소제목(굵게만 있는 줄)·굵게·코드·코드 블록·결정 번호만 다룬다 */
const mdInline=t=>esc(t)
 .replace(/`([^`]+)`/g,'<code>$1</code>')
 .replace(/\*\*(.+?)\*\*/g,'<b>$1</b>')
 .replace(/\((D\d+(?:\/D\d+)*)\)/g,'<span class="dref">$1</span>')
 .replace(/§[\d.]*\d/g,x=>`<span class="dref">${x}</span>`);
function md(s,cls){
 const out=[]; let list=null, code=null;
 const close=()=>{if(list){out.push(`</${list}>`); list=null}};
 (s||'').split('\n').forEach(line=>{
  if(code){if(line.trim()==='```'){out.push(`<pre><code>${esc(code.join('\n'))}</code></pre>`); code=null} else code.push(line); return}
  const t=line.trim(); let m;
  if(t==='```'){close(); code=[]; return}
  if(!t){close(); return}
  if((m=t.match(/^(\d+)\.\s+(.*)$/))){if(list!=='ol'){close(); out.push(`<ol start="${m[1]}">`); list='ol'} out.push(`<li>${mdInline(m[2])}</li>`); return}
  if((m=t.match(/^[-·]\s+(.*)$/))){if(list!=='ul'){close(); out.push('<ul>'); list='ul'} out.push(`<li>${mdInline(m[1])}</li>`); return}
  close();
  if((m=t.match(/^\*\*([^*]+?):?\*\*:?$/))){out.push(`<h4>${mdInline(m[1])}</h4>`); return}
  out.push(`<p>${mdInline(t)}</p>`)});
 if(code)out.push(`<pre><code>${esc(code.join('\n'))}</code></pre>`);
 close(); return `<div class="md${cls?' '+cls:''}">${out.join('')}</div>`}
/* 말풍선처럼 한 줄로 보일 곳은 표시를 걷어 낸다 */
const plain=s=>(s||'').replace(/```[\s\S]*?```/g,'').replace(/\*\*|`/g,'');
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
    // HTTP는 주소를 제목으로, 메서드를 아래 줄에 · 스케줄러는 주소가 없으니 메서드가 제목이다
    h+=m.http
     ?`<div class="fl" onclick="method('${c}','${m.name}')"><b class="mono">${esc(m.http)}</b><i class="mono">${esc(c)}.${esc(m.name)}</i></div>`
     :`<div class="fl" onclick="method('${c}','${m.name}')"><b>${esc(c)}.${esc(m.name)}</b><i class="mono">@Scheduled</i></div>`});}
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
  <div style="font-size:12.5px;color:var(--dim);margin-top:7px;line-height:1.6">${esc(plain((m.doc||'설명 없음').split('\n\n')[0]))}</div>
  ${types.slice(0,2).map(recTable).join('')}`}
function tipForClass(c){
 const n=BY[c]; if(!n)return '';
 const doc=plain((n.doc||'').split(/\n\n/)[0]).replace(/\n/g,' ');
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
  ${m.doc?md(m.doc,'sm'):''}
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
   <div class="path">${esc(n.path)} · ${n.loc}줄</div>${n.doc?md(n.doc):''}</div>
  ${REC[id]?`<div class="card"><p class="h">필드</p><table style="width:100%;border-collapse:collapse">
   ${REC[id].f.map(x=>`<tr><td class="mono" style="font-size:12px;color:var(--faint);padding:3px 10px 3px 0;white-space:nowrap;vertical-align:top">${esc(x[0])}</td>
   <td class="mono" style="font-size:12px;padding:3px 12px 3px 0;white-space:nowrap;vertical-align:top">${esc(x[1])}</td>
   <td style="font-size:12.5px;color:var(--dim);padding:3px 0">${esc(x[2])}</td></tr>`).join('')}</table></div>`:''}
  <div class="card"><p class="h">연결 — 부르는 곳 ${n.usedBy.length} · 부르는 대상 ${n.deps.length}</p>
   <div class="diagwrap" id="dgwrap"><div class="diagstage" id="dgstage"></div>
    <div class="diagtools">
     <button onclick="dgZoom(1.25)" title="확대">+</button>
     <button onclick="dgZoom(.8)" title="축소">−</button>
     <button onclick="dgFit()" title="화면에 맞추기">맞춤</button>
     <button id="dgfull" onclick="dgFull()">⤢ 전체 화면</button></div>
    <div class="diaglegend"><span><i style="background:#fff;border-color:var(--${n.kind})"></i>공개</span>
     <span><i style="background:#FCE7F3;border-color:#DB2777"></i>@Scheduled</span>
     <span><i style="background:#FEF3C7;border-color:#CA8A04"></i>@Transactional</span>
     <span><i style="background:#fff;border-color:#C7CDD6;border-style:dashed"></i>비공개</span>
     <span>끌어서 이동 · 휠·두 번 클릭 확대 · 알약 클릭 고정</span></div></div></div>
  ${(n.implBy||[]).length?`<div class="card"><p class="h">구현체</p>${chips(n.implBy,'')}</div>`:''}
  <div class="card"><p class="h">메서드 (${ms.length})</p>${ms.length?ms.map(m=>mcard(n.id,m)).join(''):'<p class="empty">없음</p>'}</div>`;
 dgMount(n);
 scrollTo(0,0);
}

function method(cid,mn){
 const n=BY[cid], list=MS(cid,mn), m=list[0]; dgClose(); if(!n)return; if(!m)return show(cid);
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
   ${m.doc?md(m.doc):'<p class="empty" style="margin-top:10px">javadoc 없음</p>'}</div>
  ${extra.map(x=>`<div class="card"><h1 class="mono" style="font-size:16px">${esc(x.sig)}
   <span style="color:var(--faint);font-weight:400">→ ${esc(x.ret)}</span>
   <span class="tag g">이름이 같은 다른 메서드</span></h1>
   ${x.doc?md(x.doc):'<p class="empty" style="margin-top:10px">javadoc 없음</p>'}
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
/* 클래스 다이어그램 — 위: 부르는 클래스, 가운데: 이 클래스와 메서드, 아래: 이 클래스가 부르는 것 */
const DG={k:1,x:0,y:0,W:0,H:0,g:null,full:false};
const hx2=h=>[1,3,5].map(i=>parseInt(h.slice(i,i+2),16));
const rgb2=a=>'#'+a.map(v=>Math.round(Math.max(0,Math.min(255,v))).toString(16).padStart(2,'0')).join('');
const tint=(h,r)=>rgb2(hx2(h).map(v=>v+(255-v)*r));          /* 흰색과 섞어 연하게 */
const shade=(h,r)=>rgb2(hx2(h).map(v=>v*(1-r)));             /* 검정과 섞어 진하게 */
const kcol=k=>getComputedStyle(document.documentElement).getPropertyValue('--'+(k||'Class')).trim()||'#64748b';
const tw=(()=>{const c=document.createElement('canvas').getContext('2d');
 return (t,f)=>{c.font=f;return c.measureText(t||'').width}})();
const DGF={box:'600 12.5px Pretendard,-apple-system,"Segoe UI","Malgun Gothic",sans-serif',
 pill:'500 12px "JetBrains Mono",Consolas,"D2Coding",monospace',
};

/* 알약 색 — 예약 실행은 분홍, 트랜잭션은 노랑, 그냥 공개는 흰 바탕에 클래스 색, 비공개는 점선 회색 */
function dgPill(m,K){
 if(m.scheduled)return{f:'#FCE7F3',s:'#DB2777',t:'#9D174D'};
 if(m.tx)return{f:'#FEF3C7',s:'#CA8A04',t:'#92400E'};
 if(m.vis!=='public')return{f:'#FFFFFF',s:'#C7CDD6',t:'#6B7280'};
 return{f:'#FFFFFF',s:K,t:shade(K,.1)};
}
function dgBuild(n,gut=0){
 const K=kcol(n.kind), self=n.id;
 /* 이름이 같은 메서드는 알약 하나로 합친다 — 알약 자리를 이름으로 잡으므로 따로 두면 같은 자리에 겹쳐 그려진다 */
 const ms=[], seen={};
 (n.m||[]).forEach(m=>{const o=seen[m.name];
  if(!o){const c={...m,by:[...(m.by||[])],calls:[...(m.calls||[])],uses:[...(m.uses||[])]}; seen[m.name]=c; ms.push(c); return}
  o.by=[...new Set([...o.by,...(m.by||[])])];
  o.uses=[...new Set([...o.uses,...(m.uses||[])])];
  o.calls=[...new Set([...o.calls,...(m.calls||[])])];
  o.http=o.http||m.http; o.scheduled=o.scheduled||m.scheduled; o.tx=o.tx||m.tx;
  if(m.vis==='public')o.vis='public';
  if(!o.doc&&m.doc)o.doc=m.doc});
 const inc=new Map(), outg=new Map(), intern=[], pair={};
 const add=(mp,k,v)=>{if(!mp.has(k))mp.set(k,new Set()); if(v)mp.get(k).add(v)};
 ms.forEach(m=>{
  (m.by||[]).forEach(b=>{const c=b.slice(0,b.indexOf('.')); if(c!==self)add(inc,c,m.name)});
  (m.calls||[]).forEach(c=>{const i=c.indexOf('.'), cls=c.slice(0,i), mn=c.slice(i+1);
   if(cls!==self){add(outg,cls,m.name); return}
   const k=m.name+'>'+mn; if(pair[k])return;       // 같은 호출을 두 번 그리지 않는다
   pair[k]=1; intern.push([m.name,mn])});
  (m.uses||[]).forEach(c=>{if(c!==self)add(outg,c,m.name)})});   // 부르지 않고 꺼내 쓰기만 한 필드
 (n.usedBy||[]).forEach(c=>add(inc,c,null));
 (n.deps||[]).forEach(c=>add(outg,c,null));
 /* 같은 인터페이스의 구현체를 아래 줄에 두 개 이상 쓰면 그 인터페이스 상자 하나로 접는다 — 접은 수는 상자에 적는다.
    하나만 쓰면 접지 않고 그 구현체 상자로 선을 긋는다 */
 const fold={}, fam={};
 [...outg.keys()].forEach(c=>((BY[c]||{}).impls||[]).forEach(i=>{
  if(i!==self&&(BY[i]||{}).kind==='Interface')(fam[i]=fam[i]||[]).push(c)}));
 const foldOf={}, foldUse={};
 Object.entries(fam).forEach(([i,list])=>{if(list.length<2)return;
  add(outg,i,null); foldUse[i]=[];
  list.forEach(c=>{if(!outg.has(c))return; outg.get(c).forEach(v=>outg.get(i).add(v)); outg.delete(c); foldUse[i].push(c)});
  foldOf[i]=foldUse[i].slice(); fold[i]=foldOf[i].length});
 /* 구현체가 여럿인 인터페이스는 이 그림에 구현체 상자가 없어도 카드로 보인다 — 눌러서 어떤 구현체가 있는지 본다.
    위에서 접은 상자는 이 클래스가 실제로 쓰는 구현체 수를 그대로 둔다 */
 [...inc.keys(),...outg.keys()].forEach(i=>{const L=((BY[i]||{}).implBy)||[];
  if(L.length>1&&!foldUse[i]){fold[i]=L.length; foldOf[i]=L}});
 DG.foldOf=foldOf; DG.foldUse=foldUse;
 /* 상자마다 이 클래스의 어느 메서드와 이어지는지 — in: 그 상자가 부르는 메서드, out: 그 상자를 부르는 메서드 */
 DG.link={};
 inc.forEach((v,k)=>{(DG.link[k]=DG.link[k]||{in:[],out:[]}).in=[...v]});
 outg.forEach((v,k)=>{(DG.link[k]=DG.link[k]||{in:[],out:[]}).out=[...v]});

 /* 밖에서 부를 수 있으면 윗줄 — 비공개라도 다른 클래스가 부르거나 스케줄·HTTP 진입점이면 윗줄이다 */
 const outside=m=>m.vis==='public'||!!m.http||m.scheduled
  ||(m.by||[]).some(b=>b.slice(0,b.indexOf('.'))!==self);
 const upM=ms.filter(outside), loM=ms.filter(m=>!outside(m));

 const pillUp={}, pillDn={};
 ms.forEach(m=>{pillUp[m.name]=[...inc.entries()].filter(([,v])=>v.has(m.name)).map(([k])=>k);
  pillDn[m.name]=[...outg.entries()].filter(([,v])=>v.has(m.name)).map(([k])=>k)});
 let upIds=[...inc.keys()], dnIds=[...outg.keys()];
 const norm=(i,len)=>len>1?i/(len-1):.5;
 for(let it=0;it<4;it++){
  const ui=Object.fromEntries(upIds.map((id,i)=>[id,i])), di=Object.fromEntries(dnIds.map((id,i)=>[id,i]));
  const pb=nm=>{const v=[...(pillUp[nm]||[]).map(id=>norm(ui[id],upIds.length)),
    ...(pillDn[nm]||[]).map(id=>norm(di[id],dnIds.length))];
   return v.length?v.reduce((a,b)=>a+b,0)/v.length:.5};
  upM.sort((a,b)=>pb(a.name)-pb(b.name)); loM.sort((a,b)=>pb(a.name)-pb(b.name));
  const px={}; upM.forEach((m,i)=>px[m.name]=norm(i,upM.length));
  loM.forEach((m,i)=>px[m.name]=norm(i,loM.length));
  const bb=(id,map)=>{const v=[...(map.get(id)||[])].filter(nm=>px[nm]!==undefined).map(nm=>px[nm]);
   return v.length?v.reduce((a,b)=>a+b,0)/v.length:.5};
  upIds.sort((a,b)=>bb(a,inc)-bb(b,inc)); dnIds.sort((a,b)=>bb(a,outg)-bb(b,outg));
 }

 const PH=32, PG=96, PAD=44, RG=120, ROWMAX=2400, LANE=48, BH=38, BG=100, M=80, SP=48, VG=48;
 const PX=PAD+gut;                                  // 상자 좌우 안쪽 여백 — 통로가 모자라면 넓힌다
 /* 한 테두리에 닿는 선 수만큼 알약을 넓힌다 — 좁은 알약에 화살촉이 여럿 오면 한데 뭉친다 */
 const inN={}, outN={};
 intern.forEach(([a,z])=>{inN[z]=(inN[z]||0)+1; outN[a]=(outN[a]||0)+1});
 const ends=nm=>Math.max((pillUp[nm]||[]).length,(pillDn[nm]||[]).length)+(inN[nm]||0)+(outN[nm]||0);
 const cell=m=>({m,w:Math.max(84,Math.round(tw(m.name,DGF.pill))+30,(ends(m.name)+1)*VG)});
 const balance=list=>{if(!list.length)return [];
  const cs=list.map(cell), total=cs.reduce((a,c)=>a+c.w+PG,-PG);
  const cnt=Math.max(1,Math.ceil(total/ROWMAX)), target=total/cnt;
  const out=[]; let cur=[], w=0;
  cs.forEach(c=>{if(cur.length&&w+c.w>target&&out.length<cnt-1){out.push(cur); cur=[]; w=0}
   cur.push(c); w+=c.w+PG});
  if(cur.length)out.push(cur); return out};
 const rows=[...balance(upM).map(r=>[r,'up']),...balance(loM).map(r=>[r,'lo'])];
 const rw=r=>r.reduce((a,c)=>a+c.w+PG,-PG);
 const cw=Math.max(240,...rows.map(([r])=>rw(r)))+PX*2;
 /* 줄 사이 간격은 그 띠에 실제로 놓이는 선 수만큼 벌린다 — 아래에서 다시 잰다 */
 const gaps=rows.map(()=>RG);
 let padT=PAD, padB=PAD, ch=0;
 const calcCh=()=>{ch=rows.length?padT+padB+rows.length*PH+gaps.slice(1).reduce((a,b)=>a+b,0):PAD*2};
 calcCh();

 /* 들어오는 선 수만큼 상자를 넓힌다 — 좁은 상자에 화살촉이 여럿 오면 뭉친다 */
 const box=id=>({id,kind:(BY[id]||{}).kind||'Class',n:fold[id]||0,
  w:Math.max(112,Math.round(tw(id,DGF.box))+34+(fold[id]>1?30:0),((outg.get(id)||new Set()).size+1)*VG)});
 const ups=upIds.map(box), dns=dnIds.map(box);

 let classX=M;
 const P={};
 rows.forEach(([r],ri)=>{
  /* 줄 안에서 남는 폭을 알약 사이에 고르게 나눠 넓게 편다 */
  const extra=Math.max(0,(cw-PX*2)-rw(r)), gapAdd=r.length>1?extra/(r.length-1):0;
  let x=classX+PX+(r.length>1?0:extra/2);
  r.forEach(c=>{P[c.m.name]={x:Math.round(x),y:0,w:c.w,row:ri,m:c.m}; x+=c.w+PG+gapAdd})});

 /* 위 — 부르는 클래스는 한 줄, 잇는 알약 바로 위에 둔다 */
 const deg=nm=>(pillUp[nm]||[]).length+(pillDn[nm]||[]).length;
 ups.forEach(b=>{const t=[...(inc.get(b.id)||[])].filter(x=>P[x]);
  const a=t.length?t.slice().sort((x,y)=>deg(x)-deg(y)||P[x].x-P[y].x)[0]:null;
  b.cx=a?P[a].x+P[a].w/2:classX+cw/2});
 ups.sort((a,b)=>a.cx-b.cx);
 let prev=-1e9;
 ups.forEach(b=>{b.x=Math.round(Math.max(prev+BG,b.cx-b.w/2)); prev=b.x+b.w});
 for(let i=ups.length-2;i>=0;i--){const b=ups[i], nx=ups[i+1].x-BG-b.w;
  b.x=Math.round(Math.min(nx,Math.max(b.x,b.cx-b.w/2)))}

 /* 아래 — 부르는 알약마다 기둥 하나, 그 기둥에 대상 클래스를 세로로 쌓는다 (ERD의 빗살 모양) */
 const anchorOf={};
 dns.forEach(b=>{const t=[...(outg.get(b.id)||[])].filter(x=>P[x]);
  anchorOf[b.id]=t.length?t.slice().sort((x,y)=>deg(x)-deg(y)||P[x].x-P[y].x)[0]:null});
 dns.forEach(b=>{const a=anchorOf[b.id];
  b.cx=a?P[a].x+P[a].w/2:classX+cw/2});
 dns.sort((a,b)=>a.cx-b.cx);
 let cursor=-1e9;
 dns.forEach(b=>{b.x=Math.round(Math.max(cursor+BG,b.cx-b.w/2)); cursor=b.x+b.w});
 for(let i=dns.length-2;i>=0;i--){const b=dns[i], nx=dns[i+1].x-BG-b.w;
  b.x=Math.round(Math.min(nx,Math.max(b.x,b.cx-b.w/2)))}

 /* 줄 전체를 클래스 상자 가운데에 맞춘다 — 왼쪽부터 채우면 그림이 한쪽으로 쏠린다 */
 const center=classX+cw/2;
 const centerRow=list=>{if(!list.length)return;
  const lo=Math.min(...list.map(b=>b.x)), hi=Math.max(...list.map(b=>b.x+b.w));
  const d=Math.round(center-(lo+hi)/2);
  list.forEach(b=>{b.x+=d; b.cx+=d})};
 centerRow(ups); centerRow(dns);

 const sh=M-Math.min(classX,...ups.map(b=>b.x),...dns.map(b=>b.x));
 classX+=sh; Object.values(P).forEach(q=>q.x+=sh);
 ups.forEach(b=>b.x+=sh); dns.forEach(b=>{b.x+=sh; b.cx+=sh});

 /* 위쪽 가로줄 층 */
 /* 클래스마다 제 가로줄을 준다. 넓게 도는 흐름일수록 클래스 상자 가까이 붙여야 세로선이 덜 가로지른다 */
 const layers=(spans,up)=>{const wd=s=>s.hi-s.lo;
  spans.sort((a,b)=>up?wd(a)-wd(b):wd(b)-wd(a)).forEach((s,i)=>s.lane=i);
  return spans.length};
 const upSpans=ups.map(b=>{const t=[...(inc.get(b.id)||[])].filter(x=>P[x]).map(nm=>P[nm].x+P[nm].w/2);
  const xs=t.length?t:[classX+cw/2], sx=b.x+b.w/2;
  return {lo:Math.min(sx,...xs),hi:Math.max(sx,...xs),b}});
 let topLayers=layers(upSpans,true);

 const dnSpans=dns.map(b=>{const t=[...(outg.get(b.id)||[])].filter(x=>P[x]).map(nm=>P[nm].x+P[nm].w/2);
  const xs=t.length?t:[classX+cw/2], bx=b.x+b.w/2;
  return {lo:Math.min(bx,...xs),hi:Math.max(bx,...xs),b}});
 let botLayers=layers(dnSpans,false);
 const upY=M, rowY=[];
 let classY=0, dnY=0, H=0;
 /* 간격을 바꾼 뒤 줄·상자의 세로 위치를 다시 잡는다 */
 const layout=()=>{calcCh();
  classY=upY+BH+80+topLayers*LANE; dnY=classY+ch+80+botLayers*LANE;
  let y=classY+padT;
  rows.forEach(([r],ri)=>{rowY[ri]=y; r.forEach(c=>{P[c.m.name].y=y}); y+=PH+(gaps[ri+1]||0)});
  ups.forEach(b=>b.y=upY); dns.forEach(b=>b.y=dnY);
  H=dnY+BH+M; DG.H=H; DG.cy=classY+ch/2};
 layout();

 /* 인터페이스면 구현체를 상자 오른쪽 한 줄에 세운다 — 아래에 두면 부르는 대상처럼 보인다 */
 const impl=(n.implBy||[]).map(box), IG=150;
 const implW=impl.length?IG+Math.max(...impl.map(b=>b.w)):0;
 const W=Math.max(classX+cw+implW,...ups.map(b=>b.x+b.w),...dns.map(b=>b.x+b.w))+M;
 DG.W=W; DG.cx=classX+cw/2;

 const bandY=ri=>ri<=0?classY+padT/2:(ri>=rows.length?classY+ch-padB/2:(rowY[ri-1]+PH+rowY[ri])/2);
 let bandUse={}, extU={}, extD={};
 const bandN=[];
 const bandAt=(ri,lo,hi)=>{const u=(bandUse[ri]=bandUse[ri]||[]);
  let i=0; while(u[i]!==undefined&&u[i]>lo-40)i++; u[i]=hi;
  bandN[ri]=Math.max(bandN[ri]||0,i+1);
  return Math.round(bandY(ri)+(i-(bandN[ri]-1)/2)*SP)};
 const freeOf=ri=>{const ivs=[]; let x=classX+8;
  rows[ri][0].forEach(c=>{const q=P[c.m.name];
   if(q.x-10>x)ivs.push([x,q.x-10]); x=q.x+q.w+10});
  ivs.push([x,classX+cw-8]); return ivs};
 const inter=(a,b)=>{const out=[]; a.forEach(([l1,r1])=>b.forEach(([l2,r2])=>{
  const l=Math.max(l1,l2), r=Math.min(r1,r2); if(r-l>=14)out.push([l,r])})); return out};
 let colUse=[], jam=0;
 /* 같은 높이를 지나는 기둥이 이미 선 자리는 비켜 세운다 — x가 같으면 세로선이 통째로 겹친다 */
 /* 기둥은 제 줄들뿐 아니라 위아래로 붙은 띠까지 지나간다 — 줄 번호가 안 겹쳐도 한 줄 차이면 같은 띠에서 나란히 붙는다 */
 const taken=(x,a,b)=>colUse.some(u=>Math.abs(u.x-x)<VG&&u.a<=b+1&&u.b+1>=a);
 /* 알약 사이 통로가 다 찼으면 상자 양옆 여백에서 기둥끼리 VG씩 비켜 선 빈자리를 찾는다 — 한 자리에 몰아 세우면 선이 통째로 겹친다 */
 const sideSpot=(tx,a,z)=>{let best=null, bd=1e9;
  [[classX+8,classX+PX-8],[classX+cw-PX+8,classX+cw-8]].forEach(([l,r])=>{
   for(let x=l+VG/2;x<=r-VG/2;x+=VG){if(taken(x,a,z))continue;
    const d=Math.abs(x-tx); if(d<bd){bd=d; best=Math.round(x)}}});
  return best};
 const corridor=(tx,list,ext)=>{if(!list.length)return tx;
  let ivs=freeOf(list[0]);
  for(let i=1;i<list.length&&ivs.length;i++)ivs=inter(ivs,freeOf(list[i]));
  /* 상자 밖으로 이어지는 기둥은 그 구간까지 자리를 잡아 둔다 */
  const a=ext==='up'?-99:list[0], z=ext==='dn'?99:list[list.length-1];
  if(!ivs.length){const s=sideSpot(tx,a,z);
   if(s!==null){colUse.push({x:s,a,b:z}); return s}
   const l=classX+PX/2, r=classX+cw-PX/2; jam++;
   return Math.round(Math.abs(tx-l)<=Math.abs(tx-r)?l:r)}
  /* 통로마다 빈자리를 찾아 두고, 그중 가장 가까운 자리를 고른다 */
  let best=null, bd=1e9, alt=tx, ad=1e9;
  ivs.forEach(([l,r])=>{const x0=Math.min(r-7,Math.max(l+7,tx));
   let x=x0;
   if(taken(x0,a,z))for(let k=1;k<=40;k++){
    const u=x0+k*VG, v=x0-k*VG;
    if(u<=r-7&&!taken(u,a,z)){x=u; break}
    if(v>=l+7&&!taken(v,a,z)){x=v; break}
    if(u>r-7&&v<l+7){x=x0; break}}
   const d=Math.abs(x-tx);
   if(!taken(x,a,z)&&d<bd){bd=d; best=x}
   if(d<ad){ad=d; alt=x}});
  if(best===null){const s=sideSpot(tx,a,z); if(s!==null)best=s; else jam++}   // 통로에 빈자리가 없으면 양옆 여백으로, 거기도 없으면 겹쳐 세우고 여백을 넓혀 다시 그린다
  const x=Math.round(best===null?alt:best); colUse.push({x,a,b:z}); return x};
 const range=(a,b)=>{const out=[]; for(let i=a;i<=b;i++)out.push(i); return out};
 const freeAt=(x,list)=>list.every(ri=>freeOf(ri).some(([l,r])=>x>=l+6&&x<=r-6));

 const R=10, HOP=7;
 /* 몇 px짜리 꺾임은 펴고 같은 방향으로 이어진 점은 합친다 */
 const trim=pts0=>{
  const pts=pts0.map(p=>[Math.round(p[0]),Math.round(p[1])]);
  /* 14px 안쪽 짧은 꺾임을 펼 때 알약·상자에 닿는 끝 토막을 옮기고 가운데 토막은 지킨다.
     가운데 토막은 빈 통로·띠로 잡은 자리라서 옮기면 알약에 붙고, 끝 토막은 테두리 안에서 조금 밀려도 괜찮다 */
  for(let i=1;i+2<pts.length;i++){const a=pts[i], b=pts[i+1], p0=pts[i-1], p3=pts[i+2];
   const k=Math.abs(a[1]-b[1])<.5?0:1;                  // 짧은 가로 꺾임이면 x를, 짧은 세로 꺾임이면 y를 맞춘다
   if(Math.abs(a[1-k]-b[1-k])>.5||Math.abs(a[k]-b[k])>=14)continue;
   const endB=i+2===pts.length-1, endA=i-1===0;
   const keepA=endB?true:(endA?false:Math.abs(a[1-k]-p0[1-k])>=Math.abs(p3[1-k]-b[1-k]));
   if(keepA){b[k]=a[k]; p3[k]=a[k]} else {a[k]=b[k]; p0[k]=b[k]}}
  const q=[pts[0]];
  pts.slice(1).forEach(p=>{const l=q[q.length-1]; if(Math.abs(p[0]-l[0])>.5||Math.abs(p[1]-l[1])>.5)q.push(p)});
  for(let i=q.length-2;i>=1;i--){const a=q[i-1], b=q[i], c=q[i+1];
   if((Math.abs(a[0]-b[0])<.5&&Math.abs(b[0]-c[0])<.5)||(Math.abs(a[1]-b[1])<.5&&Math.abs(b[1]-c[1])<.5))q.splice(i,1)}
  return q};
 /* 가로로 가다 세로선을 만나면 반원으로 넘어간다 */
 const draw=(q,cross)=>{
  let d=`M${q[0][0]} ${q[0][1]}`, cur=q[0];
  for(let i=1;i<q.length;i++){
   const a=cur, b=q[i];
   const rIn=0, rOut=i<q.length-1?Math.min(R,Math.hypot(b[0]-a[0],b[1]-a[1])/2,
    Math.hypot(q[i+1][0]-b[0],q[i+1][1]-b[1])/2):0;
   const dx=Math.sign(b[0]-a[0]), dy=Math.sign(b[1]-a[1]);
   const ex=b[0]-dx*rOut, ey=b[1]-dy*rOut;
   if(dy===0&&cross){
    const lo=Math.min(a[0],ex)+HOP+2, hi=Math.max(a[0],ex)-HOP-2;
    const xs=cross.filter(v=>v.x>lo&&v.x<hi&&v.y1<a[1]-2&&v.y2>a[1]+2).map(v=>v.x);
    [...new Set(xs)].sort((m,k)=>dx>0?m-k:k-m).forEach(x=>{
     d+=` L${x-dx*HOP} ${a[1]} A${HOP} ${HOP} 0 0 ${dx>0?1:0} ${x+dx*HOP} ${a[1]}`})}
   d+=` L${ex} ${ey}`;
   if(rOut){const n=q[i+1], nx=Math.sign(n[0]-b[0]), ny=Math.sign(n[1]-b[1]);
    d+=` Q${b[0]} ${b[1]} ${b[0]+nx*rOut} ${b[1]+ny*rOut}`;
    cur=[b[0]+nx*rOut,b[1]+ny*rOut]}
   else cur=b}
  return d};
 const WIRES=[];
 const wire=(pts,b,nm,q,dash,soft,dir)=>WIRES.push({pts:trim(pts),b,nm,q,dash,soft,dir});

 /* 도착 지점을 나눠 둔다 — 한 알약·한 상자에 여러 선이 오면 화살표가 겹친다 */
 const slot=(x,w,i,n)=>Math.round(x+w*(i+1)/(n+1));
 /* 알약 위·아래 테두리마다 닿는 선을 모두 한 줄로 세워 자리를 나눈다 — 따로 나누면 서로 같은 자리를 받는다 */
 const topL={}, botL={};
 const put=(L,nm,key,x)=>{(L[nm]=L[nm]||[]).push({key,x})};
 ups.forEach(b=>[...(inc.get(b.id)||[])].filter(x=>P[x]).forEach(nm=>put(topL,nm,'u'+b.id,b.x+b.w/2)));
 dns.forEach(b=>[...(outg.get(b.id)||[])].filter(x=>P[x]).forEach(nm=>put(botL,nm,'d'+b.id,b.x+b.w/2)));
 intern.forEach(([a,z])=>{const s2=P[a], t2=P[z]; if(!s2||!t2||s2===t2)return;
  put(t2.row>=s2.row?botL:topL,a,'o'+z,t2.x+t2.w/2);   // 같은 줄·아래로 가면 아래 테두리에서, 위로 가면 위 테두리에서 나간다
  put(t2.row>s2.row?topL:botL,z,'i'+a,s2.x+s2.w/2)});  // 위에서 오면 위 테두리로, 같은 줄·아래에서 오면 아래 테두리로 들어온다
 const pos={};
 [topL,botL].forEach(L=>Object.entries(L).forEach(([nm,l])=>{const q=P[nm];
  l.sort((a,z)=>a.x-z.x).forEach((e,i)=>pos[nm+'|'+e.key]=slot(q.x,q.w,i,l.length))}));
 /* 위쪽 상자마다 줄기가 내려오는 x — 메서드 없이 들어오는 선을 둘 자리에서 피한다 */
 const upTrunk=ups.map(b=>({id:b.id,x:b.x+b.w/2}));
 const at=(nm,key)=>pos[nm+'|'+key];
 const upSlot={};
 ms.forEach(m=>{if(!P[m.name])return; upSlot[m.name]={};
  ups.filter(b=>(inc.get(b.id)||new Set()).has(m.name)).forEach(b=>upSlot[m.name][b.id]=at(m.name,'u'+b.id))});
 /* 어느 메서드인지 모르는 호출은 상자 가운데로 모이므로 가운데 둘레에 나눠 붙인다 */
 const bareU=ups.filter(b=>![...(inc.get(b.id)||[])].some(x=>P[x])).map(b=>b.id);
 const bareD=dns.filter(b=>![...(outg.get(b.id)||[])].some(x=>P[x])).map(b=>b.id);
 /* 위쪽 상자에서 메서드 없이 클래스로 들어오는 선은 다른 상자의 줄기와 VG/2 넘게 떨어진 가장 가까운 자리로 내린다 */
 const bareAt={};
 const bareX=(l,id)=>{const k=(l===bareU?'u':'d')+id; if(bareAt[k]!==undefined)return bareAt[k];
  const x0=Math.round(classX+cw/2+(l.indexOf(id)-(l.length-1)/2)*VG);
  const avoid=l===bareU?upTrunk.filter(u=>u.id!==id).map(u=>u.x):[];
  let best=x0;
  for(let s=0;s<=VG*2;s+=4){const x=[x0+s,x0-s].find(v=>avoid.every(a=>Math.abs(a-v)>=VG/2));
   if(x!==undefined){best=x; break}}
  return bareAt[k]=best};
 const dnSlot={};
 dns.forEach(b=>{const t=[...(outg.get(b.id)||[])].filter(x=>P[x]).sort((a,z)=>P[a].x-P[z].x);
  dnSlot[b.id]={}; t.forEach((nm,i)=>dnSlot[b.id][nm]=slot(b.x,b.w,i,t.length))});
 /* 한 알약이 여러 클래스를 부르면 내려가는 자리도 나눈다 — 같은 x면 세로선이 통째로 겹친다 */
 const outSlot={};
 ms.forEach(m=>{if(!P[m.name])return; outSlot[m.name]={};
  dns.filter(b=>(outg.get(b.id)||new Set()).has(m.name)).forEach(b=>outSlot[m.name][b.id]=at(m.name,'d'+b.id))});

 /* 같은 알약으로 들어오는 선끼리도 도착 지점을 나눈다 */
 const inSlot={};
 intern.forEach(([a,b])=>{(inSlot[b]=inSlot[b]||[]).push(a)});
 Object.values(inSlot).forEach(l=>l.sort((x,y)=>(P[x]?P[x].x:0)-(P[y]?P[y].x:0)));

 /* 길을 두 번 낸다 — 먼저 띠마다 필요한 층 수를 재고, 그만큼 벌린 뒤 다시 낸다 */
 const route=()=>{
 WIRES.length=0; bandUse={}; colUse=[]; jam=0; extU={}; extD={};
 const mk=(E,id,x)=>{const e=E[id]=E[id]||{lo:x,hi:x}; e.lo=Math.min(e.lo,x); e.hi=Math.max(e.hi,x)};
 const last=rows.length-1;
 /* 알약에 붙은 세로선은 자리를 옮길 수 없다 — 먼저 잡아 둬야 기둥이 그 옆으로 비켜선다 */
 dns.forEach(b=>[...(outg.get(b.id)||[])].filter(x=>P[x]).forEach(nm=>{
  const q=P[nm], px=outSlot[nm][b.id];
  colUse.push({x:px,a:q.row+1,b:(q.row===last||freeAt(px,range(q.row+1,last)))?99:q.row+1})}));
 ups.forEach(b=>[...(inc.get(b.id)||[])].filter(x=>P[x]).forEach(nm=>{
  const q=P[nm], px=upSlot[nm][b.id];
  colUse.push({x:px,a:(q.row===0||freeAt(px,range(0,q.row-1)))?-99:q.row,b:q.row})}));
 intern.forEach(([a,z])=>{const s2=P[a], t2=P[z]; if(!s2||!t2||s2===t2)return;
  colUse.push({x:at(a,'o'+z),a:s2.row,b:s2.row}); colUse.push({x:at(z,'i'+a),a:t2.row,b:t2.row})});

 /* 위 — 부르는 클래스에서 빈 통로를 타고 해당 알약 위로 */
 upSpans.forEach(s=>{const b=s.b, sx=b.x+b.w/2, ly=upY+BH+22+s.lane*LANE;
  const t=[...(inc.get(b.id)||[])].filter(x=>P[x]);
  if(!t.length){const cx0=bareX(bareU,b.id); mk(extU,b.id,sx); mk(extU,b.id,cx0);
   wire([[sx,upY+BH],[sx,ly],[cx0,ly],[cx0,classY]],b.id,'','',true,false,'up'); return}
  /* 곧장 내려가는 선이 있으면 이 상자의 줄기도 그 x에서 출발한다 — 줄기와 곧은 선이 몇 px 차이로 나란히 서지 않게 */
  const straight=t.map(nm=>upSlot[nm][b.id]).find(px=>Math.abs(sx-px)<14);
  const tx0=straight===undefined?sx:straight;
  t.forEach(nm=>{const q=P[nm], px=upSlot[nm][b.id], sx=tx0;
   if(Math.abs(sx-px)<14&&(q.row===0||freeAt(px,range(0,q.row-1)))){
    wire([[px,upY+BH],[px,q.y]],b.id,nm,'',false,false,'up'); return}
   mk(extU,b.id,sx);
   if(q.row===0){mk(extU,b.id,px);
    wire([[sx,upY+BH],[sx,ly],[px,ly],[px,q.y]],b.id,nm,'',false,false,'up'); return}
   const cx=corridor(px,range(0,q.row-1),'up'), by=bandAt(q.row,Math.min(cx,px),Math.max(cx,px));
   mk(extU,b.id,cx);
   wire([[sx,upY+BH],[sx,ly],[cx,ly],[cx,by],[px,by],[px,q.y]],b.id,nm,'',false,false,'up')})});

 /* 아래 — 알약에서 기둥으로 내려가 각 클래스의 왼쪽으로 빗살처럼 들어간다 */
 const exitOf=(nm,px)=>{const q=P[nm];
  if(q.row===last||freeAt(px,range(q.row+1,last)))return {x:px,y:q.y+PH,mid:null};
  const cx=corridor(px,range(q.row+1,last),'dn');
  return {x:cx,y:q.y+PH,mid:bandAt(q.row+1,Math.min(px,cx),Math.max(px,cx)),px};
 };
 dnSpans.forEach(s=>{const b=s.b, ly=classY+ch+22+s.lane*LANE;
  const feeders=[...(outg.get(b.id)||[])].filter(x=>P[x]);
  if(!feeders.length){const bx=b.x+b.w/2, cx0=bareX(bareD,b.id); mk(extD,b.id,cx0); mk(extD,b.id,bx);
   wire([[cx0,classY+ch],[cx0,ly],[bx,ly],[bx,dnY]],b.id,'','',true,false,'dn'); return}
  feeders.forEach(nm=>{const q=P[nm], px=outSlot[nm][b.id], ex=exitOf(nm,px), bx=dnSlot[b.id][nm];
   /* 곧장 내려갈 때도 상자에 나눠 둔 도착 자리(bx)로 내린다 — 알약 쪽 자리로 내리면 옆 화살촉과 붙는다 */
   if(Math.abs(bx-px)<14&&ex.mid===null&&(q.row===last||freeAt(bx,range(q.row+1,last)))){
    wire([[bx,q.y+PH],[bx,dnY]],b.id,nm,'',false,false,'dn'); return}
   mk(extD,b.id,ex.x); mk(extD,b.id,bx);
   const head=ex.mid===null?[[px,q.y+PH]]:[[px,q.y+PH],[px,ex.mid],[ex.x,ex.mid]];
   wire([...head,[ex.x,ly],[bx,ly],[bx,dnY]],b.id,nm,'',false,false,'dn')})});

 /* 클래스 안 호출 — 줄 사이 빈 띠를 타고 옆·아래 알약으로 */
 /* 옆면으로는 한 선만 들인다 — 32px 옆면에 여럿이 몰리면 화살촉이 한데 뭉친다. 나머지는 위·아래 테두리에 나눠 들인다 */
 const sideUsed={};
 const takeSide=(b,sd)=>{const u=sideUsed[b]=sideUsed[b]||{}; if(u[sd])return false; u[sd]=1; return true};
 intern.forEach(([a,b])=>{const s=P[a], t=P[b]; if(!s||!t||s===t)return;
  const list=inSlot[b], i=list.indexOf(a), n=list.length;
  const sx=at(a,'o'+b), tx=at(b,'i'+a), ty=t.y+PH/2;
  if(t.row===s.row){
   /* 사이에 다른 알약이 없으면 옆으로 곧장 잇는다 — 밑으로 돌면 돌아가는 꼴이 된다 */
   const between=rows[s.row][0].some(c=>{const q2=P[c.m.name];
    return q2!==s&&q2!==t&&q2.x+q2.w>Math.min(s.x+s.w,t.x+t.w)&&q2.x<Math.max(s.x,t.x)});
   if(!between&&takeSide(b,t.x>s.x?'L':'R')){const y=Math.round(s.y+PH/2);
    wire(t.x>s.x?[[s.x+s.w,y],[t.x,y]]:[[s.x,y],[t.x+t.w,y]],'',a,b,false,true); return}
   const by=bandAt(s.row+1,Math.min(sx,tx),Math.max(sx,tx));
   /* 오던 방향 그대로 옆구리로 들어간다 — 방향을 되돌리면 유턴처럼 보인다 */
   if(sx<t.x&&takeSide(b,'L'))wire([[sx,s.y+PH],[sx,by],[t.x-30,by],[t.x-30,ty],[t.x,ty]],'',a,b,false,true);
   else if(sx>t.x+t.w&&takeSide(b,'R'))wire([[sx,s.y+PH],[sx,by],[t.x+t.w+30,by],[t.x+t.w+30,ty],[t.x+t.w,ty]],'',a,b,false,true);
   else wire([[sx,s.y+PH],[sx,by],[tx,by],[tx,t.y+PH]],'',a,b,false,true);
   return}
  if(t.row===s.row+1){const by=bandAt(t.row,Math.min(sx,tx),Math.max(sx,tx));
   wire([[sx,s.y+PH],[sx,by],[tx,by],[tx,t.y]],'',a,b,false,true); return}
  if(t.row>s.row){const cx=corridor(tx,range(s.row+1,t.row-1));
   const b1=bandAt(s.row+1,Math.min(sx,cx),Math.max(sx,cx)), b2=bandAt(t.row,Math.min(cx,tx),Math.max(cx,tx));
   wire([[sx,s.y+PH],[sx,b1],[cx,b1],[cx,b2],[tx,b2],[tx,t.y]],'',a,b,false,true); return}
  const cx=corridor(sx,range(t.row,s.row-1));
  const b1=bandAt(s.row,Math.min(sx,cx),Math.max(sx,cx)), b2=bandAt(t.row+1,Math.min(cx,tx),Math.max(cx,tx));
  if(cx<t.x&&takeSide(b,'L'))wire([[sx,s.y],[sx,b1],[cx,b1],[cx,b2],[t.x-30,b2],[t.x-30,ty],[t.x,ty]],'',a,b,false,true);
  else if(cx>t.x+t.w&&takeSide(b,'R'))wire([[sx,s.y],[sx,b1],[cx,b1],[cx,b2],[t.x+t.w+30,b2],[t.x+t.w+30,ty],[t.x+t.w,ty]],'',a,b,false,true);
  else wire([[sx,s.y],[sx,b1],[cx,b1],[cx,b2],[tx,b2],[tx,t.y+PH]],'',a,b,false,true)});
 };

 route();
 /* 잰 층 수만큼 줄 사이와 상자 안쪽 여백을 벌리고 다시 낸다 */
 /* 가로줄이 실제로 차지한 폭으로 층을 다시 나눈다 — 어림한 폭으로 나누면 같은 높이에 겹쳐 놓인다 */
 const relane=(spans,E,up)=>{spans.forEach(s=>{const e=E[s.b.id]; if(e){s.lo=e.lo; s.hi=e.hi}});
  return layers(spans,up)};
 topLayers=relane(upSpans,extU,true); botLayers=relane(dnSpans,extD,false);
 for(let i=1;i<rows.length;i++)gaps[i]=Math.max(RG,(bandN[i]||0)*SP+56);
 /* 띠와 알약 줄 사이를 28px 넘게 띄운다 — 14px 안쪽이면 꺾임 정리가 선을 알약 테두리 위로 끌어붙인다 */
 padT=Math.max(PAD,((bandN[0]||1)-1)*SP+60);
 padB=Math.max(PAD,((bandN[rows.length]||1)-1)*SP+60);
 layout(); route();

 /* 다른 선의 세로 토막이 VG/2보다 가까이 나란히 가면 흐름을 따라가기 어렵다.
    양 끝이 꺾임인 가운데 토막만 옆으로 비켜 세운다 — 알약·상자에 닿은 끝 토막은 자리가 정해져 있어 옮기지 않는다 */
 /* 끝 토막이 닿은 알약·아래 상자의 테두리 폭 — 그 안에서만 도착·출발 자리를 옮길 수 있다.
    한 토막짜리 선은 양 끝이 모두 테두리에 닿으므로 두 폭이 겹치는 곳에서만 옮긴다 */
 const edgeOf=pt=>{const q=Object.values(P).find(q=>pt[0]>=q.x&&pt[0]<=q.x+q.w&&(Math.abs(pt[1]-q.y)<1||Math.abs(pt[1]-q.y-PH)<1));
  if(q)return {x:q.x+2,w:q.w-4};
  const b=dns.find(b=>pt[0]>=b.x&&pt[0]<=b.x+b.w&&Math.abs(pt[1]-dnY)<1)
   ||ups.find(b=>pt[0]>=b.x&&pt[0]<=b.x+b.w&&Math.abs(pt[1]-upY-BH)<1);
  if(b)return {x:b.x,w:b.w};
  /* 메서드 없이 클래스 상자 테두리에 바로 닿는 선은 그 테두리 안에서 옮긴다 */
  if(pt[0]>=classX&&pt[0]<=classX+cw&&(Math.abs(pt[1]-classY)<1||Math.abs(pt[1]-classY-ch)<1))return {x:classX+PX/2,w:cw-PX};
  return null};
 const endRange=(w,p,i)=>{const first=i===1, last=i===p.length-1; if(!first&&!last)return null;
  const r1=first?edgeOf(p[0]):null, r2=last?edgeOf(p[i]):null;
  if(first&&!r1||last&&!r2)return null;
  if(r1&&r2){const lo=Math.max(r1.x,r2.x), hi=Math.min(r1.x+r1.w,r2.x+r2.w); return hi>lo?{x:lo,w:hi-lo}:null}
  return r1||r2};
 const separate=()=>{const MIN=VG/2;
  const segs=()=>{const out=[]; WIRES.forEach((w,wi)=>{const p=w.pts;
   for(let i=1;i<p.length;i++){const a=p[i-1], b=p[i];
    if(Math.abs(a[0]-b[0])<.5&&Math.abs(a[1]-b[1])>1)
     out.push({wi,i,x:a[0],lo:Math.min(a[1],b[1]),hi:Math.max(a[1],b[1]),mov:i>=2&&i<=p.length-2,
      box:endRange(w,p,i)})}}); return out};
  /* 같은 상자에서 나오거나 같은 상자로 가는 선이 한 x에 겹친 것은 한 줄기라 비키지 않는다 */
  const trunk=(s,t)=>s.wi===t.wi||(!!WIRES[s.wi].b&&WIRES[s.wi].b===WIRES[t.wi].b
   &&WIRES[s.wi].dir===WIRES[t.wi].dir&&Math.abs(s.x-t.x)<.5);
  const lap=(s,t)=>Math.min(s.hi,t.hi)-Math.max(s.lo,t.lo)>2;
  const hitPill=(x,lo,hi)=>Object.values(P).some(q=>x>q.x-8&&x<q.x+q.w+8&&hi>q.y-2&&lo<q.y+PH+2);
  /* 한 번에 한 토막씩 옮기고 다시 잰다 — 선이 많은 클래스는 수백 번 옮겨야 해서 한도를 넉넉히 둔다 */
  for(let pass=0;pass<WIRES.length*4;pass++){const S=segs(); let moved=false;
   /* 아래 상자로 들어가는 마지막 토막은 그 상자 윗변 안에서라면 옮겨도 된다 — 도착 자리만 바뀐다 */
   for(const s of S){if(!s.mov&&!s.box)continue;
    const bad=x=>S.filter(t=>t!==s&&!trunk(s,t)&&Math.abs(t.x-x)<MIN&&lap(s,t)).length;
    const now=bad(s.x); if(!now)continue;
    let best=s.x, bb=now;
    for(let k=1;k<=VG/2&&bb>0;k++)for(const x of [s.x+k*4,s.x-k*4]){
     if(s.box?(x<s.box.x+10||x>s.box.x+s.box.w-10||(s.mov&&hitPill(x,s.lo,s.hi))):hitPill(x,s.lo,s.hi))continue;
     const b=bad(x); if(b<bb){bb=b; best=x}}
    if(best!==s.x){const p=WIRES[s.wi].pts; p[s.i-1][0]=best; p[s.i][0]=best; moved=true; break}}
   if(!moved)break}};
 separate();

 /* 메서드 없이 클래스 상자에 바로 닿는 선(점선)은 상자째 옮겨 곧게 내린다.
    상자와 클래스 사이 띠를 지나는 다른 세로선들 틈 중, 양옆과 VG/2 넘게 떨어지고 다른 상자와 겹치지 않는 틈의 한가운데 —
    원래 상자 자리에서 가장 가까운 틈을 고른다 */
 const centerBare=(list,boxes,dir,y0,y1,startY,endY)=>list.forEach(id=>{
  const b=boxes.find(x=>x.id===id), w=WIRES.find(x=>x.b===id&&x.dir===dir&&!x.nm); if(!b||!w)return;
  const xs=[classX+PX/2,classX+cw-PX/2];
  WIRES.forEach(o=>{if(o===w)return; const p=o.pts;
   for(let i=1;i<p.length;i++)if(Math.abs(p[i][0]-p[i-1][0])<.5&&Math.max(p[i][1],p[i-1][1])>y0+1&&Math.min(p[i][1],p[i-1][1])<y1-1)xs.push(p[i][0])});
  const cut=[...new Set(xs.map(Math.round))].sort((a,c)=>a-c);
  const free=m=>boxes.every(o=>o===b||m-b.w/2>=o.x+o.w+16||m+b.w/2<=o.x-16);
  const cx0=b.x+b.w/2; let best=null, bd=1e9;
  for(let i=1;i<cut.length;i++){const lo=cut[i-1], hi=cut[i]; if(hi-lo<VG)continue;
   const m=Math.round((lo+hi)/2), d=Math.abs(m-cx0); if(d<bd&&free(m)){bd=d; best=m}}
  if(best===null)return;
  b.x=best-b.w/2; w.pts=[[best,startY],[best,endY]]});
 centerBare(bareU,ups,'up',upY+BH,classY,upY+BH,classY);
 centerBare(bareD,dns,'dn',classY+ch,dnY,classY+ch,dnY);
 /* 빈 통로가 모자라 기둥을 겹쳐 세웠으면 상자 양옆을 그만큼 넓혀 처음부터 다시 그린다 */
 if(jam&&gut<800)return dgBuild(n,gut+Math.ceil(jam/2)*VG+VG);

 /* 구현 관계는 호출과 다른 모양 — 점선에 속 빈 삼각형이 인터페이스를 가리킨다. 여러 구현체는 줄기 하나로 모은다 */
 let IMP='';
 if(impl.length){
  const ix=classX+cw+IG, gap=26, colH=impl.length*BH+(impl.length-1)*gap, cy=Math.round(classY+ch/2);
  let y=Math.max(M,Math.round(cy-colH/2));
  impl.forEach(b=>{b.x=ix; b.y=y; y+=BH+gap});
  const tx=classX+cw+Math.round(IG/2), a0=impl[0].y+BH/2, a1=impl[impl.length-1].y+BH/2;
  const dash=' fill="none" stroke="#3a414a" stroke-width="1.6" stroke-dasharray="6 4"';
  IMP=impl.map(b=>`<path d="M${b.x} ${b.y+BH/2} L${tx} ${b.y+BH/2}"${dash}/>`).join('')
   +`<path d="M${tx} ${Math.min(a0,cy)} L${tx} ${Math.max(a1,cy)}"${dash}/>`
   +`<path d="M${tx} ${cy} L${classX+cw} ${cy}"${dash} marker-end="url(#dgreal)"/>`;
  H=Math.max(H,y-gap+M); DG.H=H}

 /* 세로선 목록을 만들어 두고, 가로선이 그 위를 지날 때만 반원을 넣는다 */
 const VS=[];
 WIRES.forEach((w,i)=>{for(let k=1;k<w.pts.length;k++){const a=w.pts[k-1], b=w.pts[k];
  if(Math.abs(a[0]-b[0])<.5)VS.push({x:a[0],y1:Math.min(a[1],b[1]),y2:Math.max(a[1],b[1]),i,soft:w.soft})}});
 const E=WIRES.map((w,i)=>{
  const own=new Set(VS.filter(v=>v.i===i).map(v=>v.x));
  const cross=VS.filter(v=>v.i!==i&&!own.has(v.x));
  return `<path d="${draw(w.pts,cross)}" data-b="${w.b||''}" data-p="${w.nm||''}" data-q="${w.q||''}"`
   +` fill="none" stroke="${w.soft?'#C3C9D2':'#3a414a'}" stroke-width="${w.soft?1.6:2}"`
   +` data-d="${w.dir||''}" marker-end="url(#${w.soft?'dgarrs':'dgarr'})"`
   +`${w.dash?' stroke-dasharray="5 4"':''}/>`}).join('');

 const outer=b=>{const c=kcol(b.kind);
  /* 구현체를 접은 상자는 카드를 겹쳐 그려 여럿임을 보인다 */
  const back=b.n>1?[8,4].map(o=>`<rect x="${b.x+o}" y="${b.y+o}" width="${b.w}" height="${BH}" rx="9" fill="#fff" stroke="${c}" stroke-width="1.2" opacity=".6"/>`).join(''):'';
  return `<g class="dgbox" data-cls="${b.id}"${b.n>1?' data-fold="1"':''} style="cursor:pointer">${back}
   <rect x="${b.x}" y="${b.y}" width="${b.w}" height="${BH}" rx="9" fill="#fff" stroke="${c}" stroke-width="1.6"/>
   <circle cx="${b.x+14}" cy="${b.y+BH/2}" r="3.4" fill="${c}"/>
   <text x="${b.x+24}" y="${b.y+BH/2+4.6}" font-family="Pretendard,-apple-system,Segoe UI,Malgun Gothic,sans-serif" font-size="12.5" font-weight="600" fill="${shade(c,.18)}">${esc(b.id)}${b.n>1?`<tspan dx="7" font-weight="500" fill="${c}">×${b.n}</tspan>`:''}</text></g>`};

 const pills=rows.flatMap(([r])=>r).map(c=>{const q=P[c.m.name], st=dgPill(c.m,K);
  return `<g class="dgpill" data-mm="${c.m.name}" style="cursor:pointer">
   <rect x="${q.x}" y="${q.y}" width="${q.w}" height="${PH}" rx="${PH/2}" fill="${st.f}" stroke="${st.s}" stroke-width="1.5"${c.m.vis!=='public'?' stroke-dasharray="5 3"':''}/>
   <text x="${q.x+q.w/2}" y="${q.y+PH/2+4.4}" text-anchor="middle" font-family="JetBrains Mono,Consolas,D2Coding,monospace" font-size="12" font-weight="500" fill="${st.t}">${esc(c.m.name)}</text></g>`}).join('');

 const arrow=(id,c)=>`<marker id="${id}" markerWidth="9" markerHeight="8" refX="8.6" refY="4"`
  +` orient="auto" markerUnits="userSpaceOnUse"><path d="M0 0 L9 4 L0 8 z" fill="${c}"/></marker>`;
 const arrows=arrow('dgarr','#3a414a')+arrow('dgarrs','#C3C9D2')
  +arrow('dgarrin','#1d4ed8')+arrow('dgarrout','#c2410c')
  +`<marker id="dgreal" markerWidth="15" markerHeight="14" refX="14" refY="7" orient="auto" markerUnits="userSpaceOnUse">`
  +`<path d="M1 1 L14 7 L1 13 z" fill="#fff" stroke="#3a414a" stroke-width="1.5"/></marker>`;
 /* viewBox를 두지 않는다 — 두면 그림이 판 크기에 맞춰 한 번 더 줄고 밀려서, 가운데 맞춤·끌기·확대가 전부 어긋난다 */
 return `<svg width="100%" height="100%">
  <defs>${arrows}</defs><g id="dgroot">
  <rect x="${classX}" y="${classY}" width="${cw}" height="${ch}" rx="14" fill="${tint(K,.93)}" stroke="${K}" stroke-width="2"/>
  ${E}${IMP}${pills}
  ${ups.map(outer).join('')}${dns.map(outer).join('')}${impl.map(outer).join('')}
 </g></svg>`;
}
/* 메서드를 누르면 다이어그램 옆에 설명 패널을 띄운다 — 화면을 떠나지 않는다 */
function dgPanel(cid,mn){
 const wrap=document.getElementById('dgwrap'), list=MS(cid,mn), m=list[0];
 if(!wrap||!m)return;
 let el=document.getElementById('dgpanel');
 if(!el){el=document.createElement('div'); el.id='dgpanel'; el.className='diagpanel'; wrap.appendChild(el)}
 const by=[...(m.by||[]),...ifaceCallers(cid,mn)];
 const chip=c=>{const[a,z]=c.split('.');
  return `<span class="chip mono" onclick="dgPanel('${a}','${z}')">${esc(c)}</span>`};
 if(cid===DG.cid&&DG.pinPill)DG.pinPill(m.name);
 el.innerHTML=`<div class="ph"><b class="mono">${esc(cid)}.${esc(m.name)}</b>
   <button onclick="dgPanelClose()" title="닫기">✕</button></div>
  <div class="pb">
   <div class="psig mono">${esc(m.sig)} <span>→ ${esc(m.ret)}</span></div>
   <div class="pbadge">${m.http?`<span class="badge http">${esc(m.http)}</span>`:''}
    ${m.scheduled?'<span class="badge sch">@Scheduled</span>':''}
    ${m.tx?'<span class="badge tx">@Transactional</span>':''}
    ${m.vis!=='public'?`<span class="badge">${esc(m.vis)}</span>`:''}</div>
   ${m.doc?md(m.doc,'sm'):'<p class="empty" style="margin-top:9px">javadoc 없음</p>'}
   <p class="h">이 메서드를 부르는 곳 (${by.length})</p>
   ${by.length?by.map(chip).join(''):'<p class="empty">진입점이거나 외부에서만 호출</p>'}
   <p class="h">이 메서드가 부르는 것 (${m.calls.length})</p>
   ${m.calls.length?m.calls.map(chip).join(''):'<p class="empty">없음</p>'}
   <button class="pgo" onclick="dgPanelClose();dgClose();method('${cid}','${esc(m.name)}')">메서드 문서 열기</button>
  </div>`;
 el.style.display='block'; el.scrollTop=0}
/* 다른 클래스로 넘어간다 — 전체 화면이면 전체 화면과 배율을 그대로 잇는다 */
function dgGo(id){dgPanelClose(); if(DG.full)DG.keep={k:DG.k}; else dgClose(); show(id)}
/* 상자를 누르면 그 클래스가 무엇인지 옆 패널에 띄운다 — 넘어가는 건 아래 단추로만 */
function dgClass(id){
 const wrap=document.getElementById('dgwrap'), c=BY[id]; if(!wrap||!c)return;
 let el=document.getElementById('dgpanel');
 if(!el){el=document.createElement('div'); el.id='dgpanel'; el.className='diagpanel'; wrap.appendChild(el)}
 const cur=DG.cid, L=(DG.link||{})[id]||{in:[],out:[]};
 const mchip=mn=>`<span class="chip mono" onclick="dgPanel('${cur}','${mn}')">${esc(cur)}.${esc(mn)}</span>`;
 const isImpl=(BY[cur]?.implBy||[]).includes(id);
 el.innerHTML=`<div class="ph"><b class="mono"><i class="dot" style="background:var(--${c.kind||'Class'})"></i> ${esc(id)}</b>
   <button onclick="dgPanelClose()" title="닫기">✕</button></div>
  <div class="pb">
   <div class="psig">${esc(c.kind||'')} · ${esc(c.path||'')}${c.loc?` · ${c.loc}줄`:''}</div>
   ${(c.impls||[]).length?`<div class="pbadge">${c.impls.map(i=>`<span class="badge">implements ${esc(i)}</span>`).join('')}</div>`:''}
   ${c.doc?md(c.doc,'sm'):'<p class="empty" style="margin-top:9px">javadoc 없음</p>'}
   ${isImpl?`<p class="h">${esc(cur)}를 구현한다</p>`:''}
   ${L.out.length?`<p class="h">이 클래스를 부르는 ${esc(cur)} 메서드 (${L.out.length})</p>${L.out.map(mchip).join('')}`:''}
   ${L.in.length?`<p class="h">이 클래스가 부르는 ${esc(cur)} 메서드 (${L.in.length})</p>${L.in.map(mchip).join('')}`:''}
   <button class="pgo" onclick="dgGo('${id}')">${esc(id)} 문서로 이동</button>
  </div>`;
 el.style.display='block'; el.scrollTop=0}
/* 접은 카드의 인터페이스와 구현체를 옆 패널에 늘어놓는다 */
function dgFold(iface){
 const wrap=document.getElementById('dgwrap'), list=(DG.foldOf||{})[iface]||[];
 const use=(DG.foldUse||{})[iface]||[], rest=list.filter(x=>!use.includes(x));
 if(!wrap)return;
 let el=document.getElementById('dgpanel');
 if(!el){el=document.createElement('div'); el.id='dgpanel'; el.className='diagpanel'; wrap.appendChild(el)}
 const chip=id=>`<span class="chip" onclick="dgClass('${id}')"><i class="dot" style="background:var(--${BY[id]?.kind||'Class'})"></i>${esc(id)}</span>`;
 el.innerHTML=`<div class="ph"><b class="mono">${esc(iface)} ×${list.length}</b>
   <button onclick="dgPanelClose()" title="닫기">✕</button></div>
  <div class="pb">
   <p class="h" style="margin-top:0">인터페이스</p>${chip(iface)}
   ${use.length?`<p class="h"><span style="text-transform:none">${esc(DG.cid)}</span>가 쓰는 구현체 (${use.length})</p>${use.map(chip).join('')}
   ${rest.length?`<p class="h">그 밖의 구현체 (${rest.length})</p>${rest.map(chip).join('')}`:''}`
    :`<p class="h">구현체 (${list.length})</p>${list.map(chip).join('')}`}
  </div>`;
 el.style.display='block'; el.scrollTop=0}
function dgPanelClose(){const el=document.getElementById('dgpanel'); if(el)el.style.display='none';
 if(DG.unpin)DG.unpin()}
function dgPanelOpen(){const el=document.getElementById('dgpanel'); return !!el&&el.style.display==='block'}
function dgApply(){if(DG.g)DG.g.setAttribute('transform','translate('+DG.x+','+DG.y+') scale('+DG.k+')')}
/* 실제로 그려진 범위 — 부르는 쪽·불리는 쪽이 없어도 그 줄 자리가 비어 남으므로 W·H 대신 이걸로 맞춘다 */
function dgBox(){const b=DG.g.getBBox(); return b.width?b:{x:0,y:0,width:DG.W,height:DG.H}}
function dgFit(){const st=document.getElementById('dgstage'); if(!st||!DG.g)return; DG.touched=false;
 const r=st.getBoundingClientRect();
 if(r.width<40||r.height<40)return;
 const b=dgBox(), k=Math.max(.15,Math.min((r.width-28)/b.width,(r.height-28)/b.height,1.25));
 DG.k=k; DG.x=r.width/2-(b.x+b.width/2)*k; DG.y=r.height/2-(b.y+b.height/2)*k; dgApply()}
function dgHome(){const st=document.getElementById('dgstage'); if(!st||!DG.g)return; DG.touched=false;
 const r=st.getBoundingClientRect(); if(r.width<40||r.height<40)return;
 const b=dgBox(), fit=Math.min((r.width-28)/b.width,(r.height-28)/b.height,1.15);
 const k=Math.max(fit,.82);                     /* 너무 줄이지 않는다 — 나머지는 끌어서 본다 */
 /* 다 들어오면 그림 전체를 가운데에, 안 들어오면 클래스 상자를 가운데에 둔다 */
 const cx=fit>=.82?b.x+b.width/2:DG.cx, cy=fit>=.82?b.y+b.height/2:DG.cy;
 DG.k=k; DG.x=r.width/2-cx*k; DG.y=r.height/2-cy*k; dgApply()}
function dgZoom(f){const st=document.getElementById('dgstage'); if(!st)return; DG.touched=true;
 const r=st.getBoundingClientRect(), k=Math.max(.15,Math.min(4,DG.k*f));
 DG.x=r.width/2-(r.width/2-DG.x)*(k/DG.k); DG.y=r.height/2-(r.height/2-DG.y)*(k/DG.k); DG.k=k; dgApply()}
function dgFull(){const w=document.getElementById('dgwrap'); if(!w)return;
 DG.full=w.classList.toggle('full');
 const b=document.getElementById('dgfull'); if(b)b.textContent=DG.full?'✕ 닫기':'⤢ 전체 화면';
 document.body.style.overflow=DG.full?'hidden':'';
 tip.style.display='none'; setTimeout(()=>DG.full?dgFit():dgHome(),20)}
function dgClose(){DG.full=false; DG.keep=null; document.body.style.overflow=''; dgPanelClose()}
function dgMount(n){
 const st=document.getElementById('dgstage'); if(!st)return;
 st.innerHTML=dgBuild(n); DG.g=st.querySelector('#dgroot'); DG.k=1; DG.x=0; DG.y=0;
 const keep=DG.keep; DG.keep=null;
 if(keep){/* 전체 화면에서 넘어왔으면 화면과 배율을 그대로 잇는다 */
  const w=document.getElementById('dgwrap');
  if(w&&!w.classList.contains('full')){w.classList.add('full'); DG.full=true;
   document.body.style.overflow='hidden';
   const b=document.getElementById('dgfull'); if(b)b.textContent='✕ 닫기'}}
 const root=DG.g, paths=[...root.querySelectorAll('path')], nodes=[...root.querySelectorAll('g[data-cls],g[data-mm]')];
 /* 'in'은 그 대상을 부르는 선, 'out'은 그 대상이 부르는 선이다 */
 const focus=hit=>{root.classList.add('dgfocus');
  const on=new Set();
  paths.forEach(p=>{const d=hit(p);
   p.classList.toggle('on',!!d); p.classList.toggle('in',d==='in'); p.classList.toggle('out',d==='out');
   if(d){if(p.dataset.b)on.add(p.dataset.b); (p.dataset.p||'').split(',').forEach(x=>x&&on.add(x)); if(p.dataset.q)on.add(p.dataset.q)}});
  nodes.forEach(g=>g.classList.toggle('on',on.has(g.dataset.cls||g.dataset.mm)))};
 const blur=()=>{root.classList.remove('dgfocus');
  paths.forEach(p=>p.classList.remove('on','in','out')); nodes.forEach(g=>g.classList.remove('on'))};
 /* 메서드를 누르면 그 흐름을 고정해 둔다. 고정 중에는 호버로 바뀌지 않는다 */
 const pillHit=mm=>p=>{
  if(p.dataset.q)return p.dataset.q===mm?'in':((p.dataset.p||'')===mm?'out':null);
  if(!(p.dataset.p||'').split(',').includes(mm))return null;
  return p.dataset.d==='up'?'in':'out'};
 DG.cid=n.id; DG.blur=blur;
 DG.pinPill=mm=>{DG.pin=mm; focus(pillHit(mm))};
 DG.pinBox=c=>{DG.pin=c; focus(p=>p.dataset.b!==c?null:(p.dataset.d==='up'?'in':'out'))};
 DG.unpin=()=>{DG.pin=null; blur()};
 st.querySelectorAll('[data-cls]').forEach(el=>{
  el.addEventListener('click',()=>{if(DG.dragged){DG.dragged=false; return}
   /* 접은 카드는 바로 넘어가지 않고 인터페이스·구현체 목록을 연다 */
   DG.pinBox(el.dataset.cls);
   if(el.dataset.fold)dgFold(el.dataset.cls); else dgClass(el.dataset.cls)});
  el.addEventListener('mouseenter',()=>{if(DG.pin)return;
   focus(p=>p.dataset.b!==el.dataset.cls?null:(p.dataset.d==='up'?'in':'out'))});
  el.addEventListener('mouseleave',()=>{if(!DG.pin)blur()})});
 st.querySelectorAll('[data-mm]').forEach(el=>{
  el.addEventListener('click',()=>{if(DG.dragged){DG.dragged=false; return}
   DG.pinPill(el.dataset.mm); dgPanel(n.id,el.dataset.mm)});
  el.addEventListener('mouseenter',()=>{if(!DG.pin)focus(pillHit(el.dataset.mm))});
  el.addEventListener('mouseleave',()=>{if(!DG.pin)blur()})});
 DG.touched=false;
 /* 크기가 잡힐 때마다 다시 맞춘다 — 사용자가 직접 움직이기 전까지만 */
 new ResizeObserver(()=>{if(!DG.touched)(DG.full?dgFit():dgHome())}).observe(st);
 if(keep){const r=st.getBoundingClientRect(); DG.touched=true; DG.k=keep.k;
  DG.x=r.width/2-DG.cx*DG.k; DG.y=r.height/2-DG.cy*DG.k; dgApply()}
 else dgHome();
 let drag=null, moved=false;
 st.addEventListener('pointerdown',e=>{if(e.button)return;
  drag={x:e.clientX,y:e.clientY,ox:DG.x,oy:DG.y,id:e.pointerId}; moved=false; DG.dragged=false});
 st.addEventListener('pointermove',e=>{if(!drag)return;
  const dx=e.clientX-drag.x, dy=e.clientY-drag.y;
  /* 4px 안쪽 움직임은 클릭으로 본다 — 바로 붙잡으면 알약 클릭이 먹지 않는다 */
  if(!moved&&Math.hypot(dx,dy)<4)return;
  if(!moved){moved=true; DG.touched=true; st.classList.add('grab');
   try{st.setPointerCapture(drag.id)}catch(e){}}
  DG.x=drag.ox+dx; DG.y=drag.oy+dy; dgApply()});
 const end=()=>{if(drag&&moved&&st.releasePointerCapture&&st.hasPointerCapture(drag.id))st.releasePointerCapture(drag.id);
  DG.dragged=moved; drag=null; moved=false; st.classList.remove('grab')};
 st.addEventListener('pointerup',end); st.addEventListener('pointercancel',end);
 st.addEventListener('wheel',e=>{e.preventDefault(); DG.touched=true;
  const r=st.getBoundingClientRect(), mx=e.clientX-r.left, my=e.clientY-r.top;
  /* 터치패드로 오므리고 펴면 ctrl+휠로 들어온다 — 값이 잘아서 따로 세게 잡는다 */
  const k=Math.max(.15,Math.min(4,DG.k*Math.exp(-e.deltaY*(e.ctrlKey?.014:.0016))));
  DG.x=mx-(mx-DG.x)*(k/DG.k); DG.y=my-(my-DG.y)*(k/DG.k); DG.k=k; dgApply()},{passive:false});
 st.addEventListener('dblclick',e=>{const r=st.getBoundingClientRect();
  const mx=e.clientX-r.left, my=e.clientY-r.top, k=Math.max(.15,Math.min(4,DG.k*1.6));
  DG.touched=true; DG.x=mx-(mx-DG.x)*(k/DG.k); DG.y=my-(my-DG.y)*(k/DG.k); DG.k=k; dgApply()});
}
addEventListener('keydown',e=>{if(e.key!=='Escape')return;
 if(dgPanelOpen())return dgPanelClose();
 if(DG.full)dgFull()});
addEventListener('resize',()=>{if(DG.g)dgFit()});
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
