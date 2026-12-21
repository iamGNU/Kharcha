import json, sys
S = sys.argv[1]
def flat(x, pre=""):
    out = {}
    if isinstance(x, dict):
        for k, v in x.items(): out.update(flat(v, f"{pre}.{k}" if pre else k))
    elif isinstance(x, list):
        for i, v in enumerate(x): out.update(flat(v, f"{pre}[{i}]"))
    else:
        out[pre] = str(x).lower() if isinstance(x, bool) else str(x)
    return out
for s in ("s1", "s2", "s3", "s4", "s5", "s6", "s7", "s8", "s9"):
    try:
        py, jv = flat(json.load(open(f"{S}/{s}/py.json"))), flat(json.load(open(f"{S}/{s}/java.json")))
    except Exception as e:
        print(s, "could not compare:", e); continue
    diffs = []
    for k in sorted(set(py) | set(jv)):
        a, b = py.get(k), jv.get(k)
        if a == b: continue
        try:
            if abs(float(a) - float(b)) <= 1: continue     # rupee rounding of float goal maths
        except (TypeError, ValueError): pass
        diffs.append((k, a, b))
    print(f"{s}: {len(py)} values, {len(diffs)} differ")
    for d in diffs[:15]: print("   ", d)
