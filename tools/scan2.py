import io, json, os, re

ROOT = r"D:\BackendStudy\Project Files\FootballStock\src\main\java\com\dfkef\footballstock"

def strip_str(s):
    """문자열 리터럴만 비운다 (주석은 유지)."""
    return re.sub(r'"(?:\\.|[^"\\])*"', '""', s)

def blank_noise(src):
    """
    문자열·문자 리터럴과 자바독이 아닌 주석의 속만 공백으로 바꾼다.
    길이와 줄바꿈을 그대로 두므로 본문 위치 계산이 어긋나지 않는다.
    이렇게 해야 "must be in (0, 1]" 같은 문장이나 한국어 주석이 메서드 선언으로 읽히지 않는다.
    """
    out = list(src)
    i, n = 0, len(src)
    def wipe(start, end):
        for k in range(start, end):
            if out[k] != "\n":
                out[k] = " "
    while i < n:
        c = src[i]
        if c == '"' or c == "'":
            j = i + 1
            while j < n and src[j] != c:
                if src[j] == "\\":
                    j += 1
                j += 1
            wipe(i + 1, min(j, n))
            i = j + 1
        elif c == "/" and i + 1 < n and src[i + 1] == "/":
            j = src.find("\n", i)
            j = n if j < 0 else j
            wipe(i, j)
            i = j
        elif c == "/" and i + 1 < n and src[i + 1] == "*":
            j = src.find("*/", i + 2)
            j = n if j < 0 else j + 2
            if not src.startswith("/**", i):
                wipe(i, j)
            i = j
        else:
            i += 1
    return "".join(out)

def clean_doc(body, limit=2400):
    body = re.sub(r"\n\s*\*\s?", "\n", body)
    body = re.sub(r"\{@code\s+([^}]*)\}", r"\1", body)
    body = re.sub(r"\{@link\s+([^}]*)\}", r"\1", body)
    body = re.sub(r"@param\s+\w+\s*", "", body)
    body = re.sub(r"@(return|throws\s+\w+)\s*", "", body)
    body = re.sub(r"<li>", "· ", body)
    body = re.sub(r"</?(p|ol|ul|li|b|i|em|pre|code)>", "", body)
    body = re.sub(r"<[^>]+>", "", body)
    lines = [x.strip() for x in body.split("\n")]
    out, blank = [], False
    for L in lines:
        if not L:
            blank = True; continue
        if out and blank: out.append("")
        out.append(L); blank = False
    return "\n".join(out).strip()[:limit]

def brace_body(src, open_idx):
    """open_idx의 '{' 부터 짝이 맞는 '}' 까지."""
    d = 0
    for i in range(open_idx, len(src)):
        if src[i] == "{": d += 1
        elif src[i] == "}":
            d -= 1
            if d == 0: return src[open_idx + 1:i]
    return src[open_idx + 1:]

MOD = r"(?:public|protected|private|static|final|synchronized|abstract|default)\s+"
SIG = re.compile(
    r"(?:(/\*\*(?:(?!\*/).)*\*/)\s*)?"             # 1 javadoc (자기 것만)
    r"((?:@\w+(?:\([^)]*\))?\s*)*)"                # 2 annotations
    r"((?:" + MOD + r")*)"                          # 3 modifiers
    r"([\w.<>\[\], ?]+?)\s+"                        # 4 return type
    r"(\w+)\s*\(((?:[^()]|\([^()]*\))*)\)\s*"                       # 5 name  6 args
    r"(?:throws [\w.,\s]+)?\s*([{;])",              # 7 body start or abstract ;
    re.S)

KEYWORDS = {"if","for","while","switch","catch","try","synchronized","return","new","else","do"}
KIND = {}

def receiver_types(src, known):
    """
    필드와 지역 변수 선언에서 "타입 이름"을 모은다.
    strategy처럼 이름과 타입이 다른 변수도 실제 타입으로 이어 주기 위해서다.
    인터페이스 타입이면 인터페이스로 잇고, 구현체 연결은 화면에서 따로 보여 준다.
    """
    typeByName = {}
    for m in re.finditer(r"\b([A-Z]\w*)(?:<[^<>;()]*>)?\s+([a-z]\w*)\s*[=;,)]", src):
        typeByName.setdefault(m.group(2), m.group(1))
    return {k: v for k, v in typeByName.items() if v in known}

def parse(src, cls, known):
    """클래스 안의 메서드들을 뽑는다."""
    src = blank_noise(src)
    fieldType = receiver_types(src, known)
    out = []
    # 자기 클래스 메서드 이름 — 수식어 없는 호출 foo(...) / this.foo(...)를 잡기 위해 먼저 모은다
    own = {mm.group(5) for mm in SIG.finditer(src)
           if mm.group(5)[0].islower() and mm.group(5) != cls
           and mm.group(5) not in KEYWORDS and mm.group(4).strip()}
    for m in SIG.finditer(src):
        doc, ann, mods, ret, name, args, term = m.groups()
        if name in KEYWORDS: continue
        if not ret.strip(): continue                 # 문장 호출 foo(...); 는 선언이 아니다
        if ret.strip().split()[-1] in ("class","interface","enum","record","new"): continue
        if name == cls: continue                     # 생성자
        body = brace_body(src, m.end() - 1) if term == '{' else ''
        sb = strip_str(body)
        calls = []
        for c in re.finditer(r"\b([a-z]\w*)\.(\w+)\s*\(", sb):
            recv, meth = c.group(1), c.group(2)
            if recv == "this":
                if meth in own: calls.append(cls + "." + meth)
                continue
            # 선언에서 본 타입을 먼저 쓰고, 없으면 필드명의 첫 글자를 대문자로 바꿔 추정한다
            cand = fieldType.get(recv) or (recv[0].upper() + recv[1:])
            if cand in known and cand != cls:
                calls.append(cand + "." + meth)
        # 수식어 없는 자기 클래스 호출: 앞에 . 이나 식별자가 없는 foo(
        for c in re.finditer(r"(?<![\w.])([a-z]\w*)\s*\(", sb):
            meth = c.group(1)
            if meth in own and meth != name:
                calls.append(cls + "." + meth)
        seen, uniq = set(), []
        for c in calls:
            t, mm = c.split(".", 1)
            if KIND.get(t) in ("Entity", "Record", "Enum") and re.match(r"(get|is|set)[A-Z]", mm):
                continue
            if c not in seen: seen.add(c); uniq.append(c)
        http = re.search(r"@(Get|Post|Put|Patch|Delete)Mapping\(\s*\"?([^\")]*)", ann or "")
        sched = "@Scheduled" in (ann or "")
        out.append({
            "name": name,
            "sig": f"{name}({', '.join(a.strip().split()[0].split('.')[-1] for a in args.split(',') if a.strip())})",
            "ret": ret.strip().split(".")[-1],
            "vis": "public" if "public" in (mods or "") else ("private" if "private" in (mods or "") else "pkg"),
            "doc": clean_doc(doc[3:-2]) if doc else "",
            "calls": uniq,
            "http": (http.group(1).upper() + " " + http.group(2)) if http else "",
            "scheduled": sched,
            "tx": "@Transactional" in (ann or ""),
        })
    return out

files = []
for dp, _, ns in os.walk(ROOT):
    for n in ns:
        if n.endswith(".java"): files.append(os.path.join(dp, n))

raw = {}
for p in files:
    nm = os.path.basename(p)[:-5]
    raw[nm] = (io.open(p, encoding="utf-8", errors="replace").read(),
               os.path.relpath(p, ROOT).replace("\\", "/"))
known = set(raw)
for n in json.load(io.open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "graph.json"), encoding="utf-8")):
    KIND[n["id"]] = n["kind"]

base = json.load(io.open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "graph.json"), encoding="utf-8"))
byid = {n["id"]: n for n in base}

for name, (src, rel) in raw.items():
    node = byid.get(name)
    if not node: continue
    ms = parse(src, name, known)
    node["m"] = ms
    node["doc"] = clean_doc(re.search(r"/\*\*(.*?)\*/\s*(?:@[\w.]+(?:\([^)]*\))?\s*)*(?:public\s+)?(?:final\s+|abstract\s+)?(?:class|interface|enum|record)\s+" + re.escape(name) + r"\b", src, re.S).group(1)) if re.search(r"/\*\*(.*?)\*/\s*(?:@[\w.]+(?:\([^)]*\))?\s*)*(?:public\s+)?(?:final\s+|abstract\s+)?(?:class|interface|enum|record)\s+" + re.escape(name) + r"\b", src, re.S) else ""
    node.pop("methods", None)


JPA = [("save","T entity","T","JpaRepository 상속 — 저장하거나 갱신한다."),
       ("saveAll","Iterable<T> entities","List<T>","JpaRepository 상속 — 여러 건을 한 번에 저장한다."),
       ("findById","ID id","Optional<T>","JpaRepository 상속 — 기본키로 한 건 조회."),
       ("findAll","","List<T>","JpaRepository 상속 — 전체 조회."),
       ("findAllById","Iterable<ID> ids","List<T>","JpaRepository 상속 — 기본키 목록으로 조회."),
       ("existsById","ID id","boolean","JpaRepository 상속 — 존재 여부."),
       ("delete","T entity","void","JpaRepository 상속 — 삭제."),
       ("count","","long","JpaRepository 상속 — 행 수.")]

for name, (src, rel) in raw.items():
    node = byid.get(name)
    if not node or node.get("kind") != "Repository": continue
    have = {x["name"] for x in node.get("m", [])}
    for mn, args, ret, doc in JPA:
        if mn in have: continue
        node.setdefault("m", []).append({"name": mn, "sig": f"{mn}({args})", "ret": ret,
            "vis": "public", "doc": doc, "calls": [], "http": "", "scheduled": False, "tx": False})

out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "graph2.json")
io.open(out, "w", encoding="utf-8").write(json.dumps(base, ensure_ascii=False))

tot = sum(len(n.get("m", [])) for n in base)
doc = sum(1 for n in base for x in n.get("m", []) if x["doc"])
call = sum(len(x["calls"]) for n in base for x in n.get("m", []))
ent = [(n["id"], x["sig"], x["http"] or ("@Scheduled" if x["scheduled"] else ""))
       for n in base for x in n.get("m", []) if x["http"] or x["scheduled"]]
print("methods", tot, "| with javadoc", doc, "| method->method calls", call)
print("entry points", len(ent))
for e in ent[:40]: print("  ", e)
