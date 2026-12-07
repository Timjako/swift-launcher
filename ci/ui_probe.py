#!/usr/bin/env python3
"""Lit un export uiautomator et répond à une question simple pour le test du glisser-déposer.

Usage : ui_probe.py ui.xml first|second|labels|bar
  first, second : centre (x y) de la première et de la deuxième appli de la grille
  labels        : noms des deux premières applis, séparés par |
  bar           : nombre de boutons cliquables dans la barre de gauche
"""
import re
import sys

xml = open(sys.argv[1], encoding="utf-8").read()
what = sys.argv[2]

nodes = []
for m in re.finditer(
    r'<node [^>]*?text="([^"]*)"[^>]*?clickable="true"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml
):
    text = m.group(1)
    left, top, right, bottom = (int(m.group(i)) for i in range(2, 6))
    nodes.append((text, left, top, right, bottom))

cells = sorted(
    [n for n in nodes if n[1] >= 96 and (n[3] - n[1]) <= 200 and (n[4] - n[2]) <= 200 and n[0]],
    key=lambda n: (n[2] // 40, n[1]),
)
bar = [n for n in nodes if n[3] <= 110]


def center(n):
    return "%d %d" % ((n[1] + n[3]) // 2, (n[2] + n[4]) // 2)


if what == "first" and len(cells) > 0:
    print(center(cells[0]))
elif what == "second" and len(cells) > 1:
    print(center(cells[1]))
elif what == "labels" and len(cells) > 1:
    print(cells[0][0] + "|" + cells[1][0])
elif what == "bar":
    print(len(bar))
