#!/usr/bin/env python3
"""Dump resource id <-> type/name for the app package of resources.arsc.

    python3 -I tools/research/res_ids.py <resources.arsc> <out.tsv>

Output lines: 0x7fXXXXXX<TAB>type<TAB>name. Pair with
`index_apk.py consts <pkl> <id>` to find the code that uses a resource.
"""
import sys

from loguru import logger
logger.remove()
from androguard.core.axml import ARSCParser

r = ARSCParser(open(sys.argv[1], 'rb').read())
pkg = r.get_packages_names()[0]
r.get_types(pkg)  # populates r.resource_keys (lazy in androguard 4.x)
with open(sys.argv[2], 'w') as f:
    for typ, names in r.resource_keys[pkg].items():
        for name, rid in names.items():
            f.write('0x%08x\t%s\t%s\n' % (rid, typ, name))
print(pkg)
