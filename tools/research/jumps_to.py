#!/usr/bin/env python3
"""List branch instructions in one method that jump to a given offset.

    python3 -I tools/research/jumps_to.py <ix.pkl> <Lcls;> <name> <hex-offset> [<hex-offset>...]
Offsets are in 16-bit code units, as printed by index_apk.py.
"""
import pickle, re, sys
ix = pickle.load(open(sys.argv[1], 'rb'))
want = {int(x, 16) for x in sys.argv[4:]}
for k, r in ix['methods'].items():
    if k[0] != sys.argv[2] or k[1] != sys.argv[3]:
        continue
    for a in r['asm']:
        off, op = a.split(' ', 2)[:2]
        m = re.search(r'([+-])([0-9a-f]+)h$', a)
        if (op.startswith('if-') or op.startswith('goto')) and m:
            tgt = int(off, 16) + (1 if m.group(1) == '+' else -1) * int(m.group(2), 16)
            if tgt in want:
                print(k[1], k[2], a, '->', hex(tgt))
