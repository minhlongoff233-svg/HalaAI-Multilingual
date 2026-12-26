import re, sys, pathlib, collections
root = pathlib.Path(__file__).resolve().parents[2] / 'android/app/src/main/java'
files = sorted(root.rglob('*.kt'))
declared = set()
decl_re = re.compile(r'\b(?:fun|class|object|interface|val|var|typealias)\s+(?:<[^>]*>\s*)?(?:[A-Za-z0-9_.<>?, ]+\.)?`?([A-Za-z_][A-Za-z0-9_]*)')
for f in files:
    t = f.read_text(encoding='utf-8')
    declared |= set(decl_re.findall(t))
    # enum entries and named params: crude – add every identifier directly before ':' in constructor params
    declared |= set(re.findall(r'\b([A-Za-z_][A-Za-z0-9_]*)\s*:\s*[A-Z]', t))
    for m in re.finditer(r'enum class \w+(?:\([^)]*\))?\s*\{([^;}]*)', t):
        declared |= set(re.findall(r'\b([A-Z][A-Z0-9_]*)\b', m.group(1)))
err_re = re.compile(r'^(\S+\.kt):(\d+):(\d+): error: (.*)$')
entries = []
for line in open(sys.argv[1], encoding='utf-8', errors='replace'):
    m = err_re.match(line.rstrip('\n'))
    if m:
        entries.append((m.group(1).split('/multilingual/')[-1], int(m.group(2)), int(m.group(3)), m.group(4)))
mode = sys.argv[2] if len(sys.argv) > 2 else 'summary'
unres = re.compile(r"unresolved reference '([^']*)'")
proj, lib, other = [], collections.Counter(), []
for f, l, c, msg in entries:
    m = unres.match(msg)
    if m:
        name = m.group(1)
        if name in declared:
            proj.append((f, l, c, msg))
        else:
            lib[name] += 1
    elif msg.startswith('cannot infer type for this parameter'):
        continue
    else:
        other.append((f, l, c, msg))
if mode == 'summary':
    print('total', len(entries), 'project-name unresolved', len(proj), 'lib-name unresolved kinds', len(lib), 'other', len(other))
elif mode == 'proj':
    seen = collections.Counter()
    for f, l, c, msg in proj:
        print(f'{f}:{l}:{c}: {msg}')
elif mode == 'projnames':
    cnt = collections.Counter(re.match(unres, m).group(1) for _, _, _, m in proj)
    for n, k in cnt.most_common():
        print(k, n)
elif mode == 'other':
    for f, l, c, msg in other:
        print(f'{f}:{l}:{c}: {msg[:230]}')
elif mode == 'lib':
    for n, k in lib.most_common(400):
        print(k, n)
