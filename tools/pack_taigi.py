"""Pack selected Ministry dictionary fields verbatim for offline lookup."""
import gzip
from pathlib import Path
import sys
import xml.etree.ElementTree as ET
import zipfile

# Table name -> columns in the official kautian.ods
FIELDS = {"詞目": (0, 2, 3, 5), "義項": (0, 3), "詞彙比較": (1, 3), "例句": (3, 4, 5)}


def attr(element, name, default=""):
    return next((v for k, v in element.attrib.items() if k.endswith("}" + name)), default)


def rows(source):
    for event, node in ET.iterparse(source, events=("start", "end")):
        if event == "start" and node.tag.endswith("}table"):
            table = attr(node, "name")
            header = True
        if event == "end" and node.tag.endswith("}table-row"):
            if table in FIELDS and not header:
                values = []
                for cell in node:
                    value = "".join(cell.itertext()) or attr(cell, "value")
                    values.extend([value] * min(7, int(attr(cell, "number-columns-repeated", "1"))))
                if any(values):
                    yield [table, *(values[i] for i in FIELDS[table])]
            header = False
            node.clear()


target = Path(__file__).resolve().parents[1] / "app/src/main/assets/taigi.dat"
with zipfile.ZipFile(sys.argv[1]) as ods, ods.open("content.xml") as source, \
        gzip.GzipFile(target, "wb", mtime=0) as output:
    for row in rows(source):
        if any(c in field for field in row for c in "\t\r\n"):
            raise ValueError(row)
        output.write(("\t".join(row) + "\n").encode())
