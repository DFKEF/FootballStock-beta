import html, io, json, os, re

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

def clean_doc(body, limit=8000):
    """
    javadoc을 가벼운 마크다운으로 바꾼다. 화면에서 문단·목록·굵게·코드를 살려 보여 주기 위해서다.
    - <p> → 문단, <ol>/<ul><li> → "1. " / "- " 목록, <b> → **굵게**, {@code x} → `x`
    - <pre>{@code ...}</pre> → ``` 코드 블록 (줄바꿈·들여쓰기 유지)
    - 소스에서 줄바꿈으로 끊긴 문장과 목록 항목은 한 줄로 잇는다
    - @param·@return·@throws는 끝에 매개변수·반환·예외 묶음으로 모은다
    """
    body = re.sub(r"\n[ \t]*\*[ \t]?", "\n", body)
    body = re.sub(r"^\s*\*\s?", "", body)
    # 코드 블록은 먼저 떼어 둔다 — 안쪽 중괄호와 줄바꿈을 건드리지 않게
    blocks = []
    def keep(m):
        blocks.append(m.group(1).strip("\n"))
        return "\n\n\u0000%d\u0000\n\n" % (len(blocks) - 1)
    body = re.sub(r"<pre>\s*\{@code(.*?)\}\s*</pre>", keep, body, flags=re.S)
    body = re.sub(r"<pre>(.*?)</pre>", keep, body, flags=re.S)
    # @param 등 태그 묶음은 따로 떼어 둔다
    tags = re.split(r"\n(?=@\w)", body)
    text, tagpart = tags[0], tags[1:]
    def inline(t):
        t = re.sub(r"\{@code\s+([^}]*)\}", lambda m: "`" + m.group(1).strip() + "`", t)
        t = re.sub(r"\{@literal\s+([^}]*)\}", r"\1", t)
        t = re.sub(r"\{@link(?:plain)?\s+([^}\s]+)(?:\s+([^}]+))?\}",
                   lambda m: m.group(2).strip() if m.group(2) else "`" + m.group(1).lstrip("#") + "`", t)
        t = re.sub(r"\{@\w+[^}]*\}", "", t)
        return t
    text = inline(text)
    # HTML 태그를 마크다운 표시로 바꾼다
    out, stack, pos = [], [], 0
    for m in re.finditer(r"<(/?)(p|ol|ul|li|br|b|strong|i|em|code|h\d)\b[^>]*>", text, re.I):
        out.append(text[pos:m.start()]); pos = m.end()
        close, tag = m.group(1) == "/", m.group(2).lower()
        if tag == "p" or tag.startswith("h"):
            out.append("\n\n")
        elif tag in ("ol", "ul"):
            if close:
                if stack: stack.pop()
            else:
                stack.append([tag, 0])
            out.append("\n\n")
        elif tag == "li" and not close:
            if stack and stack[-1][0] == "ol":
                stack[-1][1] += 1; out.append("\n%d. " % stack[-1][1])
            else:
                out.append("\n- ")
        elif tag in ("b", "strong"):
            out.append("**")
        elif tag == "code":
            out.append("`")
        elif tag == "br":
            out.append("\n")
    out.append(text[pos:])
    text = html.unescape(re.sub(r"<[^>]+>", "", "".join(out)))
    # 문단과 목록 항목 안에서 끊긴 줄을 잇는다
    ITEM = re.compile(r"(\d+\.|-)\s")
    paras = []
    for blk in re.split(r"\n\s*\n", text):
        cur = []
        for L in (x.strip() for x in blk.split("\n")):
            if not L: continue
            if not cur or ITEM.match(L) or L.startswith("\u0000"):
                cur.append(L)
            else:
                cur[-1] += " " + L
        if not cur: continue
        # 앞 문단과 같은 종류의 목록이면 한 목록으로 합친다 — <li> 사이 빈 줄 때문에 항목마다 쪼개지지 않게
        kind = lambda x: "ol" if re.match(r"\d+\.\s", x) else ("ul" if x.startswith("- ") else "")
        if paras and kind(cur[0]) and kind(paras[-1].split("\n")[-1]) == kind(cur[0]):
            paras[-1] += "\n" + "\n".join(cur)
        else:
            paras.append("\n".join(cur))
    # @param·@return·@throws 묶음
    params, ret, throws = [], "", []
    for t in tagpart:
        t = inline(" ".join(x.strip() for x in t.split("\n")))
        t = html.unescape(re.sub(r"<[^>]+>", "", t)).strip()
        m = re.match(r"@param\s+(\S+)\s*(.*)", t, re.S)
        if m: params.append("- `%s` %s" % (m.group(1), m.group(2).strip())); continue
        m = re.match(r"@return\s*(.*)", t, re.S)
        if m: ret = m.group(1).strip(); continue
        m = re.match(r"@throws\s+(\S+)\s*(.*)", t, re.S)
        if m: throws.append("- `%s` %s" % (m.group(1), m.group(2).strip()))
    if params: paras.append("**매개변수**\n\n" + "\n".join(params))
    if ret: paras.append("**반환**\n\n" + ret)
    if throws: paras.append("**예외**\n\n" + "\n".join(throws))
    doc = "\n\n".join(paras)
    # 떼어 둔 코드 블록을 되돌린다
    doc = re.sub(r"\x00(\d+)\x00", lambda m: "```\n" + html.unescape(blocks[int(m.group(1))]) + "\n```", doc)
    return doc.strip()[:limit]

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
    r"((?:@\w+(?:\((?:[^()]|\([^()]*\))*\))?\s*)*)"  # 2 annotations — @Operation(security = @X(...))처럼 괄호 한 겹 중첩까지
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
    # ObjectProvider<T> 필드·변수는 T를 부르는 통로다 — getObject() 뒤 호출을 T로 잇는다
    for m in re.finditer(r"\bObjectProvider<\s*([A-Z]\w*)\s*>\s+([a-z]\w*)", src):
        typeByName.setdefault(m.group(2), m.group(1))
    for m in re.finditer(r"\b([A-Z]\w*)(?:<[^<>;()]*>)?\s+([a-z]\w*)\s*[=;,)]", src):
        typeByName.setdefault(m.group(2), m.group(1))
    return {k: v for k, v in typeByName.items() if v in known}

def field_types(src, known):
    """
    클래스 필드(private 선언)의 이름 → 타입.
    메서드가 필드를 부르지 않고 꺼내 쓰기만 하는 경우(예: switch로 전략 필드를 돌려주기)를 잡기 위해서다.
    """
    out = {}
    for m in re.finditer(r"\bprivate\s+(?:static\s+)?(?:final\s+)?ObjectProvider<\s*([A-Z]\w*)\s*>\s+([a-z]\w*)\s*[;=]", src):
        if m.group(1) in known:
            out.setdefault(m.group(2), m.group(1))
    for m in re.finditer(r"\bprivate\s+(?:static\s+)?(?:final\s+)?([A-Z]\w*)(?:<[^<>;()]*>)?\s+([a-z]\w*)\s*[;=]", src):
        if m.group(1) in known:
            out.setdefault(m.group(2), m.group(1))
    return out

def mapping_path(args):
    """@XxxMapping(...) 괄호 안에서 경로를 꺼낸다. "..." · value = "..." · path = "..." 모두 받고, 없으면 빈 문자열."""
    if not args:
        return ""
    named = re.search(r"\b(?:value|path)\s*=\s*\{?\s*\"([^\"]*)\"", args)
    if named:
        return named.group(1)
    bare = re.match(r"\s*\{?\s*\"([^\"]*)\"", args)
    return bare.group(1) if bare else ""

def class_prefix(raw):
    """
    클래스에 붙은 @RequestMapping 경로. 메서드 경로 앞에 붙여야 실제 주소가 된다.
    class 선언보다 앞에 있는 것만 본다(메서드에 붙은 @RequestMapping과 섞지 않기 위해).
    """
    decl = re.search(r"\b(class|interface|record|enum)\s+\w+", blank_noise(raw))
    if not decl:
        return ""
    m = re.search(r"@RequestMapping\s*\(([^)]*)\)", raw[:decl.start()])
    return mapping_path(m.group(1)) if m else ""

def parse(src, cls, known):
    """클래스 안의 메서드들을 뽑는다."""
    # 경로 문자열은 원문에서 읽는다 — blank_noise가 문자열 리터럴을 공백으로 비우기 때문이다(길이는 같다)
    raw = src
    prefix = class_prefix(raw)
    src = blank_noise(src)
    fieldType = receiver_types(src, known)
    fields = field_types(src, known)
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
        # ObjectProvider 통로: provider.getObject().foo( 는 T.foo 호출이다
        for c in re.finditer(r"\b([a-z]\w*)\.(?:getObject|getIfAvailable|getIfUnique)\(\)\s*\.(\w+)\s*\(", sb):
            cand = fieldType.get(c.group(1))
            if cand in known and cand != cls:
                calls.append(cand + "." + c.group(2))
        for c in re.finditer(r"\b([a-z]\w*)\.(\w+)\s*\(", sb):
            recv, meth = c.group(1), c.group(2)
            if meth in ("getObject", "getIfAvailable", "getIfUnique"):
                continue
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
        # 메서드 참조도 호출이다: this::foo, 필드::foo, 타입::foo — 괄호가 없어 위 두 검색에 안 걸린다
        for c in re.finditer(r"\b(\w+)::(\w+)\b", sb):
            recv, meth = c.group(1), c.group(2)
            if meth == "new":
                continue
            if recv in ("this", cls):
                if meth in own and meth != name:
                    calls.append(cls + "." + meth)
                continue
            cand = fieldType.get(recv) or (recv if recv[0].isupper() else recv[0].upper() + recv[1:])
            if cand in known and cand != cls:
                calls.append(cand + "." + meth)
        seen, uniq = set(), []
        for c in calls:
            t, mm = c.split(".", 1)
            if KIND.get(t) in ("Entity", "Record", "Enum") and re.match(r"(get|is|set)[A-Z]", mm):
                continue
            if c not in seen: seen.add(c); uniq.append(c)
        # 부르지 않고 꺼내 쓰기만 한 필드의 타입 — 이미 호출로 잡힌 타입은 뺀다
        called = {c.split(".", 1)[0] for c in uniq}
        uses = sorted({t for f, t in fields.items()
                       if t != cls and t not in called
                       and re.search(r"(?:(?<![\w.])|(?<=this\.))" + f + r"\b(?!\s*[.(])", sb)})
        http = re.search(r"@(Get|Post|Put|Patch|Delete)Mapping\b(?:\s*\(([^)]*)\))?", raw[m.start(2):m.end(2)])
        sched = "@Scheduled" in (ann or "")
        out.append({
            "name": name,
            "sig": f"{name}({', '.join(a.strip().split()[0].split('.')[-1] for a in args.split(',') if a.strip())})",
            "ret": ret.strip().split(".")[-1],
            "vis": "public" if "public" in (mods or "") else ("private" if "private" in (mods or "") else "pkg"),
            "doc": clean_doc(doc[3:-2]) if doc else "",
            "calls": uniq,
            "uses": uses,
            "http": (http.group(1).upper() + " " + ((prefix + mapping_path(http.group(2))) or "/")) if http else "",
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
