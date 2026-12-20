#!/usr/bin/env python3
"""List SharedPreferences reads/writes with their keys resolved, per method.

    python3 -I tools/research/prefs_keys.py <ix.pkl> <res.tsv> <class-regex> [<key-regex>]

Key registers are traced back (straight-line, best effort) to:
  - const-string "literal"                       -> "literal"
  - Context/Resources/Fragment getString(R.string.x) -> @x=<value-from-strs?>
  - iget-object <String field>                    -> field:<Lcls;->f>, then resolved
    through every `iput-object` of that field that follows a getString/const-string.
Default values are printed when they come from a const in the same block.
This is a reading aid: confirm any surprising line in the disassembly.
"""
import pickle
import re
import sys

ix = pickle.load(open(sys.argv[1], 'rb'))
M = ix['methods']
res = {}
for line in open(sys.argv[2]):
    rid, typ, name = line.rstrip('\n').split('\t')
    res[int(rid, 16)] = (typ, name)
cls_pat = re.compile(sys.argv[3])
key_pat = re.compile(sys.argv[4]) if len(sys.argv) > 4 else None

REG = r'v\d+'
GET_STRING = ('getString(I)Ljava/lang/String;',)


def walk(asm):
    """Yield (offset, op, args, regs-state-before) with a tiny value tracker."""
    val = {}
    last_result = None
    for a in asm:
        parts = a.split(' ', 2)
        off, op = parts[0], parts[1]
        rest = parts[2] if len(parts) > 2 else ''
        yield off, op, rest, val
        regs = re.findall(REG, rest.split(', L')[0]) if rest else []
        if op.startswith('const-string'):
            m = re.match(r'(v\d+), (.*)$', rest, re.S)
            val[m.group(1)] = ('str', m.group(2).strip('"\''))
        elif op.startswith('const') and not op.startswith('const-class'):
            m = re.match(r'(v\d+), (-?\d+)', rest)
            if m:
                val[m.group(1)] = ('int', int(m.group(2)))
        elif op.startswith('invoke'):
            last_result = None
            if rest.endswith(GET_STRING) and len(regs) >= 2 and val.get(regs[1], (None,))[0] == 'int':
                rid = val[regs[1]][1]
                if rid in res:
                    last_result = ('str', '@string/' + res[rid][1])
        elif op.startswith('move-result'):
            if last_result:
                val[regs[0]] = last_result
            elif regs:
                val.pop(regs[0], None)
        elif op.startswith('iget-object') and rest.endswith('Ljava/lang/String;'):
            f = rest.split(', ')[-1]
            val[regs[0]] = ('field', f.split(' ')[0])
        elif op.startswith('move-object') or op.startswith('move/') or op == 'move':
            if len(regs) == 2 and regs[1] in val:
                val[regs[0]] = val[regs[1]]
            elif regs:
                val.pop(regs[0], None)  # untracked source: the destination no longer holds a known value
        elif regs and not op.startswith(('if-', 'iput', 'sput', 'aput', 'return', 'goto', 'check-cast')):
            val.pop(regs[0], None)


# field -> key mapping from iput-object after getString/const-string
field_key = {}
for k, r in M.items():
    for off, op, rest, val in walk(r['asm']):
        if op.startswith('iput-object') and rest.endswith('Ljava/lang/String;'):
            src = rest.split(', ')[0]
            f = rest.split(', ')[-1].split(' ')[0]
            if val.get(src, (None,))[0] == 'str':
                field_key.setdefault(f, set()).add(val[src][1])

pref_call = re.compile(r'Landroid/content/SharedPreferences(\$Editor)?;->(get|put)(Boolean|Int|Float|Long|String|StringSet)\(')
helper_call = re.compile(r'Lav1;->(i|j)\(')  # app helpers seen in vb0.c0 (resolved by caller as needed)
for k, r in M.items():
    if not cls_pat.fullmatch(k[0]):
        continue
    for off, op, rest, val in walk(r['asm']):
        m = pref_call.search(rest)
        if not m:
            continue
        regs = re.findall(REG, rest.split(', L')[0])
        if op.endswith('/range'):
            continue
        key_reg = regs[1] if len(regs) > 1 else None
        kv = val.get(key_reg)
        if kv is None:
            key = '?'
        elif kv[0] == 'field':
            key = kv[1] + ' = ' + '|'.join(sorted(field_key.get(kv[1], {'?'})))
        else:
            key = str(kv[1])
        dflt = ''
        if len(regs) > 2 and regs[2] in val:
            label = 'value' if m.group(2).startswith('put') else 'default'
            dflt = ' %s=%s' % (label, val[regs[2]][1])
        if key_pat and not key_pat.search(key):
            continue
        print('%s->%s %s %s%s %s%s' % (k[0], k[1], off, m.group(2), m.group(3), key, dflt))
