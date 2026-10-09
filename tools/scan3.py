import io, json, os, re

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = r"D:\BackendStudy\Project Files\FootballStock\src\main\java\com\dfkef\footballstock"

def clean(s, limit=300):
    s = re.sub(r"\{@code\s+([^}]*)\}", r"\1", s)
    s = re.sub(r"\{@link\s+([^}]*)\}", r"\1", s)
    s = re.sub(r"<[^>]+>", "", s)
    s = re.sub(r"\s+", " ", s)
    return s.strip()[:limit]

# ── record / enum 사전
REC = {}
for dp, _, ns in os.walk(ROOT):
    for f in ns:
        if not f.endswith(".java"): continue
        src = io.open(os.path.join(dp, f), encoding="utf-8", errors="replace").read()

        for m in re.finditer(r"(?:(/\*\*(?:(?!\*/).)*\*/)\s*)?"
                             r"(?:public\s+|static\s+|final\s+)*record\s+(\w+)\s*\(([^)]*)\)", src, re.S):
            doc, name, params = m.group(1), m.group(2), m.group(3)
            pdoc = {}
            head = ""
            if doc:
                body = re.sub(r"\n\s*\*\s?", "\n", doc[3:-2])
                head = clean(body.split("@param")[0].split("\n\n")[0], 200)
                for pm in re.finditer(r"@param\s+(\w+)\s+([^@]*)", body, re.S):
                    pdoc[pm.group(1)] = clean(pm.group(2), 160)
            fields = []
            for p in re.split(r",(?![^<>]*>)", params):
                p = re.sub(r"\s+", " ", p).strip()
                if not p: continue
                parts = p.rsplit(" ", 1)
                if len(parts) != 2: continue
                t, n = parts[0].split(".")[-1], parts[1]
                fields.append([t, n, pdoc.get(n, "")])
            if fields: REC[name] = {"d": head, "f": fields, "kind": "record"}

        for m in re.finditer(r"(?:(/\*\*(?:(?!\*/).)*\*/)\s*)?public\s+enum\s+(\w+)\s*\{([^}]*)\}", src, re.S):
            doc, name, body = m.group(1), m.group(2), m.group(3)
            head = clean(re.sub(r"\n\s*\*\s?", "\n", doc[3:-2]).split("\n\n")[0], 200) if doc else ""
            vals = []
            for vm in re.finditer(r"(?:/\*\*((?:(?!\*/).)*)\*/\s*)?\b([A-Z][A-Z0-9_]{1,})\b\s*(?:,|;|\})", body, re.S):
                vd = clean(re.sub(r"\n\s*\*\s?", "\n", vm.group(1)), 120) if vm.group(1) else ""
                vals.append(["", vm.group(2), vd])
            if vals: REC[name] = {"d": head, "f": vals[:20], "kind": "enum"}

io.open(os.path.join(HERE, "records.json"), "w", encoding="utf-8").write(json.dumps(REC, ensure_ascii=False))
print("records/enums", len(REC))
print("with field docs", sum(1 for r in REC.values() if any(f[2] for f in r["f"])))
for k in ("SeasonCompetitionStats", "TransferRecord", "TeamSeasonFixture", "FixtureSnapshot",
          "TeamCandidate", "StatLine", "CompetitionType", "OrderResponse"):
    r = REC.get(k)
    print(" ", k, "→", len(r["f"]) if r else "없음", "필드", "| doc" if r and r["d"] else "")
