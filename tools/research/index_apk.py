#!/usr/bin/env python3
"""Build a pickle index of a DEX/APK for anchor research.

Usage (always isolated mode, paths as arguments, never run from inside the
extracted APK directory):

    python3 -I tools/research/index_apk.py build <base.apk|classes.dex> <out.pkl>
    python3 -I tools/research/index_apk.py strings <out.pkl> <regex>
    python3 -I tools/research/index_apk.py method <out.pkl> <class-regex> [<name-regex>]
    python3 -I tools/research/index_apk.py masm <out.pkl> <res.tsv> <class-regex> [<name-regex>]
    python3 -I tools/research/index_apk.py callers <out.pkl> <Lcls;> <name> [<desc>]
    python3 -I tools/research/index_apk.py consts <out.pkl> <int>      # methods using a literal
    python3 -I tools/research/index_apk.py cls <out.pkl> <Lcls;>       # super, interfaces, fields, methods

The index stores, per method: access flags, descriptor, const-strings,
const ints/wides, invokes (owner, name, desc), field gets/puts, and the full
disassembly (androguard get_instructions(), offsets included). Nothing is
decompiled: every claim in docs/research/anchors.md is read from these
instruction listings.
"""
import pickle
import re
import sys
import zipfile


def _load_dex_bytes(path):
    if path.endswith('.dex'):
        return [open(path, 'rb').read()]
    with zipfile.ZipFile(path) as z:
        names = sorted(n for n in z.namelist() if re.fullmatch(r'classes\d*\.dex', n))
        return [z.read(n) for n in names]


def build(src, out):
    from loguru import logger
    logger.remove()
    from androguard.core.dex import DEX

    classes = {}
    methods = {}
    for raw in _load_dex_bytes(src):
        d = DEX(raw)
        for c in d.get_classes():
            cn = c.get_name()
            classes[cn] = {
                'super': c.get_superclassname(),
                'interfaces': list(c.get_interfaces() or []),
                'access': c.get_access_flags_string(),
                'fields': [(f.get_name(), f.get_descriptor(), f.get_access_flags_string())
                           for f in c.get_fields()],
                'methods': [],
            }
            for m in c.get_methods():
                key = (cn, m.get_name(), m.get_descriptor())
                classes[cn]['methods'].append(key)
                rec = {'access': m.get_access_flags_string(), 'strings': [], 'ints': [], 'array_ints': [],
                       'invokes': [], 'fget': [], 'fput': [], 'asm': []}
                code = m.get_code()
                if code is not None:
                    off = 0
                    for ins in m.get_instructions():
                        op = ins.get_name()
                        out_s = ins.get_output()
                        rec['asm'].append('%04x %s %s' % (off // 2, op, out_s))
                        off += ins.get_length()
                        if op == 'fill-array-data-payload':
                            # int[] payloads hold resource-id tables (e.g. tree sprites)
                            try:
                                data, w = ins.get_data(), ins.element_width
                                if w == 4:
                                    rec['array_ints'].extend(int.from_bytes(data[i:i + 4], 'little', signed=True)
                                                       for i in range(0, len(data) - 3, 4))
                            except Exception:
                                pass
                        elif op.startswith('const-string'):
                            rec['strings'].append(ins.get_raw_string() if hasattr(ins, 'get_raw_string') else out_s.split(', ', 1)[1].strip("'"))
                        elif op.startswith('const') and not op.startswith('const-class'):
                            try:
                                rec['ints'].append(ins.get_literals()[-1])
                            except Exception:
                                pass
                        elif op.startswith('invoke'):
                            tgt = out_s.split(', ')[-1]
                            mm = re.match(r'(L[^;]+;|\[[^-]+)->([^(]+)(\(.*)', tgt)
                            if mm:
                                rec['invokes'].append(mm.groups())
                        elif op.startswith(('iget', 'sget')):
                            rec['fget'].append(out_s.split(', ')[-1])
                        elif op.startswith(('iput', 'sput')):
                            rec['fput'].append(out_s.split(', ')[-1])
                methods[key] = rec
    with open(out, 'wb') as f:
        pickle.dump({'classes': classes, 'methods': methods}, f)
    print('classes', len(classes), 'methods', len(methods))


def load(p):
    with open(p, 'rb') as f:
        return pickle.load(f)


def main(argv):
    cmd = argv[1]
    if cmd == 'build':
        return build(argv[2], argv[3])
    ix = load(argv[2])
    M, C = ix['methods'], ix['classes']
    if cmd == 'strings':
        pat = re.compile(argv[3])
        for k, r in M.items():
            hits = [s for s in r['strings'] if pat.search(s)]
            if hits:
                print(k[0], k[1], k[2], hits[:5])
    elif cmd == 'method':
        cp = re.compile(argv[3])
        npat = re.compile(argv[4]) if len(argv) > 4 else None
        for k, r in M.items():
            if cp.fullmatch(k[0]) and (npat is None or npat.fullmatch(k[1])):
                print('=== %s->%s%s [%s]' % (k[0], k[1], k[2], r['access']))
                print('\n'.join(r['asm']))
    elif cmd == 'masm':
        # like 'method' but annotates 0x7f resource-id literals using res.tsv
        res = {}
        for line in open(argv[3]):
            rid, typ, name = line.rstrip('\n').split('\t')
            res[int(rid, 16)] = typ + '/' + name
        cp = re.compile(argv[4])
        npat = re.compile(argv[5]) if len(argv) > 5 else None
        lit = re.compile(r'(?<![\w+-])(-?\d{6,})\b')
        for k, r in M.items():
            if cp.fullmatch(k[0]) and (npat is None or npat.fullmatch(k[1])):
                print('=== %s->%s%s [%s]' % (k[0], k[1], k[2], r['access']))
                for a in r['asm']:
                    names = [res[int(x)] for x in lit.findall(a) if int(x) in res]
                    print(a + ('    ; ' + ', '.join(names) if names else ''))
                ids = [res[i] for i in r['ints'] + r['array_ints'] if i in res]
                if ids:
                    print('    ; resource ids (incl. array payloads):', ', '.join(ids))
    elif cmd == 'callers':
        cls, name = argv[3], argv[4]
        desc = argv[5] if len(argv) > 5 else None
        for k, r in M.items():
            for o, n, d in r['invokes']:
                if o == cls and n == name and (desc is None or d == desc):
                    print(k[0], k[1], k[2])
                    break
    elif cmd == 'consts':
        v = int(argv[3], 0)
        for k, r in M.items():
            if v in r['ints']:
                print(k[0], k[1], k[2])
            elif v in r['array_ints']:
                print(k[0], k[1], k[2], '(array payload only)')
    elif cmd == 'cls':
        c = C[argv[3]]
        print('super', c['super'], 'ifaces', c['interfaces'], c['access'])
        for f in c['fields']:
            print('  F', f)
        for m in c['methods']:
            print('  M', m[1], m[2], M[m]['access'])
    else:
        raise SystemExit(__doc__)


if __name__ == '__main__':
    main(sys.argv)
