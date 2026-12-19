#!/usr/bin/env python3
"""Print the attributes of style resources from resources.arsc.

    python3 -I tools/research/style_dump.py <resources.arsc> <res.tsv> <style-name> [...]
"""
import sys

from loguru import logger
logger.remove()
from androguard.core.axml import ARSCParser

r = ARSCParser(open(sys.argv[1], 'rb').read())
pkg = r.get_packages_names()[0]
res = {}
for line in open(sys.argv[2]):
    rid, typ, name = line.rstrip('\n').split('\t')
    res[int(rid, 16)] = typ + '/' + name
byname = {v: k for k, v in res.items()}


def fmt(ref):
    return res.get(ref, '0x%08x' % ref)


for name in sys.argv[3:]:
    rid = byname['style/' + name]
    for cfg, entry in r.get_res_configs(rid):
        print('== style/%s 0x%08x cfg=%s' % (name, rid, cfg.get_qualifier() or 'default'))
        if entry.is_complex():
            parent = entry.item.id_parent
            print('   parent:', fmt(parent) if parent else '-')
            for attr_id, val in entry.item.items:
                # val is ARSCResStringPoolRef-like: data_type + data
                dt, data = val.get_data_type(), val.get_data()
                shown = fmt(data) if dt in (1, 2) else ('%s (type %d)' % (val.format_value() if hasattr(val, 'format_value') else data, dt))
                print('   %-45s %s' % (fmt(attr_id), shown))
