#!/usr/bin/env python3
"""Lit un export uiautomator et répond à une question simple pour le test du glisser-déposer.

Usage : ui_probe.py ui.xml first|second|labels|bar|debug
  first, second : centre (x y) de la première et de la deuxième appli de la grille
  labels        : noms des deux premières applis, séparés par |
  bar           : nombre de boutons cliquables dans la barre de gauche
  debug         : résumé de ce qui a été vu (pour comprendre un échec)
"""
import re
import sys

xml = open(sys.argv[1], encoding="utf-8").read()
what = sys.argv[2]

BOUNDS = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")

nodes = []
for tag in re.findall(r"<node [^>]*>", xml):
    attrs = dict(re.findall(r'([\w-]+)="([^"]*)"', tag))
    m = BOUNDS.search(attrs.get("bounds", ""))
    if not m:
        continue
    left, top, right, bottom = (int(m.group(i)) for i in range(1, 5))
    nodes.append({
        "text": attrs.get("text", "") or attrs.get("content-desc", ""),
        "click": attrs.get("clickable") == "true",
        "box": (left, top, right, bottom),
    })


def inside(inner, outer):
    return inner[0] >= outer[0] - 2 and inner[1] >= outer[1] - 2 and inner[2] <= outer[2] + 2 and inner[3] <= outer[3] + 2


def label_of(node):
    if node["text"]:
        return node["text"]
    for other in nodes:
        if other["text"] and inside(other["box"], node["box"]):
            return other["text"]
    return ""


cells = []
for n in nodes:
    l, t, r, b = n["box"]
    if n["click"] and l >= 96 and 60 <= r - l <= 220 and 60 <= b - t <= 220:
        cells.append(n)
cells.sort(key=lambda n: (n["box"][1] // 40, n["box"][0]))
bar = [n for n in nodes if n["click"] and n["box"][2] <= 110]


def center(n):
    l, t, r, b = n["box"]
    return "%d %d" % ((l + r) // 2, (t + b) // 2)


if what == "first" and len(cells) > 0:
    print(center(cells[0]))
elif what == "second" and len(cells) > 1:
    print(center(cells[1]))
elif what == "labels" and len(cells) > 1:
    print(label_of(cells[0]) + "|" + label_of(cells[1]))
elif what == "bar":
    print(len(bar))
elif what == "debug":
    clicks = [n for n in nodes if n["click"]]
    print("%d noeuds, %d cliquables, %d cases, %d dans la barre" % (len(nodes), len(clicks), len(cells), len(bar)))
    for n in clicks[:12]:
        print("  %s %s" % (n["box"], label_of(n)))
