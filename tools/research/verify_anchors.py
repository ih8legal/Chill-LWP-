#!/usr/bin/env python3
"""Uniqueness proof for the DexKit anchors in docs/research/anchors.md.

    python3 -I tools/research/verify_anchors.py <ix.pkl> <res.tsv>

Each query below mirrors one DexKit 2.x query from anchors.md, evaluated over
the whole-APK bytecode index built by index_apk.py. Resource ids are looked up
BY NAME in res.tsv, the same way the module will call Resources.getIdentifier
at runtime, so no id is hard-coded. A query passes when it matches exactly one
target. Semantics emulated:
  - usingStrings: checked both as Equals and as Contains (DexKit's
    StringMatcher default); both must give one hit.
  - usingNumbers: literals of const/const-wide instructions only (array
    payloads are NOT counted, as DexKit does not read fill-array-data).
  - invokes: owner + name + descriptor of invoke-* instructions.
  - paramTypes/returnType: exact descriptor match.
Exit status is non-zero if any required query is not unique.
"""
import pickle
import sys

ix = pickle.load(open(sys.argv[1], 'rb'))
M, C = ix['methods'], ix['classes']
RID = {}
for line in open(sys.argv[2]):
    rid, typ, name = line.rstrip('\n').split('\t')
    RID[(typ, name)] = int(rid, 16)


def rid(typ, name):
    return RID[(typ, name)]


def desc(params, ret):
    return '(' + ' '.join(params) + ')' + ret


def methods(declared=None, params=None, ret=None, name=None, strings=(), strings_contains=(),
            numbers=(), invokes=(), reads=(), access=None):
    out = []
    for (cls, mname, d), r in M.items():
        if declared is not None and cls != declared:
            continue
        if name is not None and mname != name:
            continue
        if params is not None or ret is not None:
            p, rt = d[1:].split(')')
            plist = p.split(' ') if p else []
            if params is not None and plist != list(params):
                continue
            if ret is not None and rt != ret:
                continue
        if access and access not in r['access']:
            continue
        if any(s not in r['strings'] for s in strings):
            continue
        if any(not any(s in x for x in r['strings']) for s in strings_contains):
            continue
        if any(n not in r['ints'] for n in numbers):
            continue
        inv = set(r['invokes'])
        if any(i not in inv for i in invokes):
            continue
        if any(f not in r['fget'] for f in reads):
            continue
        out.append((cls, mname, d))
    return out


def classes_using(strings=(), contains=False, interface=None):
    out = []
    for cls, c in C.items():
        if interface and interface not in c['interfaces']:
            continue
        ss = [s for m in c['methods'] for s in M[m]['strings']]
        if contains:
            ok = all(any(q in s for s in ss) for q in strings)
        else:
            ok = all(q in ss for q in strings)
        if ok:
            out.append(cls)
    return out


failures = []


def check(label, hits, required=True):
    status = 'OK (unique)' if len(hits) == 1 else ('FAIL' if required else 'WARN')
    print('[%s] %s -> %d match(es)' % (status, label, len(hits)))
    for h in hits[:6]:
        print('       ', h)
    if len(hits) != 1 and required:
        failures.append(label)
    return hits[0] if len(hits) == 1 else None


GLES = 'Landroid/opengl/GLES20;'
RENDERER = 'Landroid/opengl/GLSurfaceView$Renderer;'

print('== renderer ==')
check('classes implementing GLSurfaceView.Renderer (info)',
      [c for c, v in C.items() if RENDERER in v['interfaces']], required=False)
check('renderer: usingStrings Equals "uPumpkinTex" (any class)', classes_using(['uPumpkinTex']))
check('renderer: usingStrings Contains "uPumpkinTex" (any class)', classes_using(['uPumpkinTex'], contains=True))
renderer = check('renderer: implements Renderer + usingStrings "uPumpkinTex"',
                 classes_using(['uPumpkinTex'], interface=RENDERER))
check('renderer: also uses "shaders/north_star/north_star.vert" (secondary anchor)',
      classes_using(['shaders/north_star/north_star.vert'], interface=RENDERER), required=False)
for nm, ps in (('onSurfaceCreated', ['Ljavax/microedition/khronos/opengles/GL10;', 'Ljavax/microedition/khronos/egl/EGLConfig;']),
               ('onSurfaceChanged', ['Ljavax/microedition/khronos/opengles/GL10;', 'I', 'I']),
               ('onDrawFrame', ['Ljavax/microedition/khronos/opengles/GL10;'])):
    check('renderer.%s' % nm, methods(declared=renderer, name=nm, params=ps, ret='V'))

print('\n== landscape ==')
fuji, haven = rid('drawable', 'fuji_spring'), rid('drawable', 'celestial_haven0')
setup = check('landscapeSetup: (int,long)void usingNumbers fuji_spring+celestial_haven0',
              methods(params=['I', 'J'], ret='V', numbers=[fuji, haven]))
check('  same query without the param filter (robustness)', methods(numbers=[fuji, haven]), required=False)
check('landscapeSetup ALT (resource-free): (int,long)void invokes Calendar.getInstance+glGenBuffers+glDeleteBuffers',
      methods(params=['I', 'J'], ret='V',
              invokes=[('Ljava/util/Calendar;', 'getInstance', '()Ljava/util/Calendar;'),
                       (GLES, 'glGenBuffers', '(I [I I)V'), (GLES, 'glDeleteBuffers', '(I [I I)V')]))
land = setup[0] if setup else None
layer_bind = check('layerBind: in landscape class, (int,int,int,int)void invokes glBindBuffer+glVertexAttribPointer(IIIZII)',
                   methods(declared=land, params=['I', 'I', 'I', 'I'], ret='V',
                           invokes=[(GLES, 'glBindBuffer', '(I I)V'), (GLES, 'glVertexAttribPointer', '(I I I Z I I)V')]))
check('  layerBind query across ALL classes', methods(params=['I', 'I', 'I', 'I'], ret='V',
      invokes=[(GLES, 'glBindBuffer', '(I I)V'), (GLES, 'glVertexAttribPointer', '(I I I Z I I)V')]), required=False)
layer_draw = check('layerDraw: in landscape class, (float,float,int)void invokes glDrawElements(IIII)+Matrix.translateM',
                   methods(declared=land, params=['F', 'F', 'I'], ret='V',
                           invokes=[(GLES, 'glDrawElements', '(I I I I)V'),
                                    ('Landroid/opengl/Matrix;', 'translateM', '([F I F F F)V')]))
check('  layerDraw query across ALL classes', methods(params=['F', 'F', 'I'], ret='V',
      invokes=[(GLES, 'glDrawElements', '(I I I I)V'), ('Landroid/opengl/Matrix;', 'translateM', '([F I F F F)V')]),
      required=False)
if land and layer_bind and layer_draw:
    def callers(m):
        return [k for k, r in M.items() if any(o == land and n == m[1] and d == m[2] for o, n, d in r['invokes'])]
    # 2.1.2: a method of the landscape draws all tiles of a layer. 1.2.7.6 has none: the renderer's loop does.
    tiles = check('layerTiles (optional; none in 1.2.7.6): in landscape class, (float,float,float,int)void invokes layerDraw',
                  [k for k in callers(layer_draw) if k[0] == land and k[2] == '(F F F I)V'], required=False)
    bind_by = callers(layer_bind)
    check('layer loop: methods invoking layerBind (expect one)', bind_by)
    if bind_by:
        lp = bind_by[0]
        check('  it is declared in the renderer or the landscape', [lp] if lp[0] in (renderer, land) else [], required=True)
        draws = callers(tiles) if tiles else callers(layer_draw)
        check('  it also draws the tiles, and nothing else does', [lp] if draws == [lp] else [], required=True)
    lf = [f for f in C[renderer]['fields'] if f[1] == land] if renderer in C else []
    check('renderer field whose TYPE is the landscape class (reflection by type)', lf)

print('\n== effects screen ==')
eff = check('effectsInflate: (LayoutInflater,ViewGroup)View usingNumbers layout/effects_layout',
            methods(params=['Landroid/view/LayoutInflater;', 'Landroid/view/ViewGroup;'], ret='Landroid/view/View;',
                    numbers=[rid('layout', 'effects_layout')]))
check('  any method using layout/effects_layout literal', methods(numbers=[rid('layout', 'effects_layout')]))
if eff:
    check('effectsViewCreated: same class, (View)void usingNumbers id/contrail_switch',
          methods(declared=eff[0], params=['Landroid/view/View;'], ret='V', numbers=[rid('id', 'contrail_switch')]))
    check('  any method using id/contrail_switch literal', methods(numbers=[rid('id', 'contrail_switch')]))
    swf = [f for f in C[eff[0]]['fields'] if f[1] == '[Lcom/google/android/material/materialswitch/MaterialSwitch;']
    check('effects fragment field of type MaterialSwitch[] (reflection by type)', swf)
check('switchTint: ([MaterialSwitch)void (any class)',
      methods(params=['[Lcom/google/android/material/materialswitch/MaterialSwitch;'], ret='V'))

print('\n== prefs helpers (info) ==')
check('default prefs builder: usingStrings "_preferences" + getSharedPreferences(String,int)',
      methods(strings=['_preferences'], invokes=[('Landroid/content/Context;', 'getSharedPreferences', '(Ljava/lang/String; I)Landroid/content/SharedPreferences;')]),
      required=False)

print('\nRESULT:', 'ALL REQUIRED QUERIES UNIQUE' if not failures else 'FAILURES: %s' % failures)
sys.exit(1 if failures else 0)
