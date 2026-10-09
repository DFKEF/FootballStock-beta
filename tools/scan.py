import io, json, os, re, sys

ROOT = r"D:\BackendStudy\Project Files\FootballStock\src\main\java\com\dfkef\footballstock"

STEREO = [
    ("Controller",  re.compile(r"@RestController|@Controller")),
    ("Scheduler",   re.compile(r"@Scheduled")),
    ("Service",     re.compile(r"@Service")),
    ("Repository",  re.compile(r"@Repository|extends\s+JpaRepository")),
    ("Entity",      re.compile(r"@Entity")),
    ("Config",      re.compile(r"@Configuration")),
    ("Component",   re.compile(r"@Component")),
]

def stereotype(src, name):
    for label, pat in STEREO:
        if pat.search(src):
            return label
    if re.search(r"\binterface\s+" + re.escape(name) + r"\b", src):
        return "Interface"
    if re.search(r"\benum\s+" + re.escape(name) + r"\b", src):
        return "Enum"
    if re.search(r"\brecord\s+" + re.escape(name) + r"\b", src):
        return "Record"
    return "Class"

def strip_comments(s):
    s = re.sub(r"/\*.*?\*/", "", s, flags=re.S)
    s = re.sub(r"//[^\n]*", "", s)
    return s

def first_doc(src, name):
    """클래스 선언 바로 위 javadoc의 첫 문장."""
    m = re.search(r"/\*\*(.*?)\*/\s*(?:@[\w.]+(?:\([^)]*\))?\s*)*(?:public\s+)?(?:final\s+|abstract\s+)?"
                  r"(?:class|interface|enum|record)\s+" + re.escape(name) + r"\b", src, re.S)
    if not m:
        return ""
    body = m.group(1)
    body = re.sub(r"\n\s*\*\s?", "\n", body)
    body = re.sub(r"\{@code\s+([^}]*)\}", r"\1", body)
    body = re.sub(r"\{@link\s+([^}]*)\}", r"\1", body)
    body = re.sub(r"<[^>]+>", "", body)
    body = re.sub(r"&\w+;", " ", body)
    para = body.strip().split("\n\n")[0]
    para = " ".join(x.strip() for x in para.split("\n") if x.strip())
    return para[:400]

def public_methods(src, name):
    body = strip_comments(src)
    out = []
    for m in re.finditer(r"public\s+(?:static\s+|final\s+|synchronized\s+)*"
                         r"([\w.<>\[\], ?]+?)\s+(\w+)\s*\(([^)]*)\)", body):
        ret, mname, args = m.group(1).strip(), m.group(2), m.group(3)
        if mname == name or ret in ("class", "interface", "enum", "record"):
            continue
        args = re.sub(r"\s+", " ", args).strip()
        short = ", ".join(a.strip().split()[0].split(".")[-1] for a in args.split(",") if a.strip())
        out.append(f"{mname}({short}): {ret.split('.')[-1]}")
    seen, uniq = set(), []
    for x in out:
        if x not in seen:
            seen.add(x); uniq.append(x)
    return uniq[:14]

def injected(src, known):
    """생성자 주입 = private final 필드 + 생성자 파라미터."""
    body = strip_comments(src)
    deps = set()
    for m in re.finditer(r"private\s+final\s+([\w.]+)(?:<([^>]*)>)?\s+\w+\s*;", body):
        t = m.group(1).split(".")[-1]
        # ObjectProvider<T>로 주입받으면 실제 의존 대상은 T다
        if t == "ObjectProvider" and m.group(2):
            t = m.group(2).strip().split(".")[-1]
        if t in known:
            deps.add(t)
    for m in re.finditer(r"\b" + r"\w+" + r"\s*\(([^)]*)\)\s*\{", body):
        pass
    return sorted(deps)

def endpoints(src):
    out = []
    for m in re.finditer(r'\.uri\(\s*"([^"]+)"', src):
        out.append(m.group(1))
    for m in re.finditer(r'@(Get|Post|Put|Patch|Delete)Mapping\(\s*"?([^")]*)"?', src):
        out.append(m.group(1).upper() + " " + m.group(2))
    return out

files = []
for dirpath, _, names in os.walk(ROOT):
    for n in names:
        if n.endswith(".java"):
            files.append(os.path.join(dirpath, n))

raw = {}
for p in files:
    name = os.path.basename(p)[:-5]
    src = io.open(p, encoding="utf-8", errors="replace").read()
    rel = os.path.relpath(p, ROOT).replace("\\", "/")
    raw[name] = (src, rel)

known = set(raw)
nodes = []
for name, (src, rel) in sorted(raw.items()):
    pkg = rel.rsplit("/", 1)[0] if "/" in rel else ""
    nodes.append({
        "id": name,
        "pkg": pkg,
        "path": rel,
        "kind": stereotype(src, name),
        "doc": first_doc(src, name),
        "methods": public_methods(src, name),
        "deps": injected(src, known),
        "api": endpoints(src),
        "loc": src.count("\n") + 1,
    })

byid = {n["id"]: n for n in nodes}
for n in nodes:
    n["usedBy"] = sorted(m["id"] for m in nodes if n["id"] in m["deps"] and m["id"] != n["id"])

out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "graph.json")
io.open(out, "w", encoding="utf-8").write(json.dumps(nodes, ensure_ascii=False))
print("classes", len(nodes))
print("with deps", sum(1 for n in nodes if n["deps"]))
print("edges", sum(len(n["deps"]) for n in nodes))
from collections import Counter
print(Counter(n["kind"] for n in nodes).most_common())
print(Counter(n["pkg"].split("/")[0] for n in nodes).most_common())
