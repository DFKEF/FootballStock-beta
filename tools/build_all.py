# 코드를 고친 뒤 이것 하나만 돌리면 된다: 스캔 셋 → HTML
#   python build_all.py
# 흐름 문구(flows.py)만 고쳤을 때는 build3.py 하나면 충분하다.
import os, subprocess, sys

HERE = os.path.dirname(os.path.abspath(__file__))

# 순서가 중요하다 — scan2는 scan이 만든 graph.json을 읽는다
for step in ("scan.py", "scan2.py", "scan3.py", "build3.py"):
    print(f"── {step}", flush=True)   # 자식 출력보다 먼저 찍히도록
    result = subprocess.run([sys.executable, os.path.join(HERE, step)], cwd=HERE)
    if result.returncode != 0:
        print(f"{step} failed (exit {result.returncode}) — stopped here")
        sys.exit(result.returncode)
