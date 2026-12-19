#!/usr/bin/env python3
"""Print a binary XML (layout, manifest) with @7Fxxxxxx references resolved.

    python3 -I tools/research/axml_dump.py <res.tsv> <file.xml> [<file.xml>...]
res.tsv comes from res_ids.py.
"""
import re
import sys

from loguru import logger
logger.remove()
from androguard.core.axml import AXMLPrinter

res = {}
for line in open(sys.argv[1]):
    rid, typ, name = line.rstrip('\n').split('\t')
    res[int(rid, 16)] = typ + '/' + name
for f in sys.argv[2:]:
    s = AXMLPrinter(open(f, 'rb').read()).get_xml().decode()
    s = re.sub(r'([@?])([0-9A-Fa-f]{8})\b',
               lambda m: m.group(1) + res.get(int(m.group(2), 16), m.group(2)), s)
    print('#####', f)
    print(s)
