"""Gera o esquema do KiCad a partir de circuito.py. Uso: python3 esquema.py saida.kicad_sch

Cada bloco do circuito vira um quadro. As ligações entre peças usam nomes de rede.
"""
import sys
import uuid
from collections import OrderedDict

import circuito as c

NS = uuid.UUID("c81bbab8-368e-454f-9400-b4b20e839ad1")
G = 1.27
ROOT = str(uuid.uuid5(NS, "folha"))


def uid(*a):
    return str(uuid.uuid5(NS, "/".join(map(str, a))))


def esc(s):
    return s.replace("\\", "\\\\").replace('"', '\\"')


def text_fx(size=1.27, just="", hide=False):
    j = f" (justify {just})" if just else ""
    return f"(effects (font (size {size} {size})){j}{' hide' if hide else ''})"


TWO = {
    "R": ["(rectangle (start -2.54 -1.016) (end 2.54 1.016) (stroke (width 0.254) (type default)) (fill (type none)))"],
    "C": ["(polyline (pts (xy -0.635 -1.905) (xy -0.635 1.905)) (stroke (width 0.4) (type default)) (fill (type none)))",
          "(polyline (pts (xy 0.635 -1.905) (xy 0.635 1.905)) (stroke (width 0.4) (type default)) (fill (type none)))",
          "(polyline (pts (xy -2.54 0) (xy -0.635 0)) (stroke (width 0) (type default)) (fill (type none)))",
          "(polyline (pts (xy 0.635 0) (xy 2.54 0)) (stroke (width 0) (type default)) (fill (type none)))"],
    "L": [f"(arc (start {x} 0) (mid {x + 0.8467} 0.8467) (end {x + 1.6933} 0) (stroke (width 0.254) (type default)) (fill (type none)))"
          for x in (-2.54, -0.8467, 0.8467)],
    "D": ["(polyline (pts (xy -1.27 -1.27) (xy -1.27 1.27)) (stroke (width 0.254) (type default)) (fill (type none)))",
          "(polyline (pts (xy 1.27 -1.27) (xy 1.27 1.27) (xy -1.27 0) (xy 1.27 -1.27)) (stroke (width 0.254) (type default)) (fill (type outline)))",
          "(polyline (pts (xy -2.54 0) (xy -1.27 0)) (stroke (width 0) (type default)) (fill (type none)))",
          "(polyline (pts (xy 1.27 0) (xy 2.54 0)) (stroke (width 0) (type default)) (fill (type none)))"],
    "TVS": ["(polyline (pts (xy 0 -1.27) (xy 0 1.27)) (stroke (width 0.254) (type default)) (fill (type none)))",
            "(polyline (pts (xy -2.54 0) (xy -1.905 0) (xy -1.905 1.27) (xy 0 0) (xy -1.905 -1.27) (xy -1.905 0)) (stroke (width 0.254) (type default)) (fill (type none)))",
            "(polyline (pts (xy 2.54 0) (xy 1.905 0) (xy 1.905 1.27) (xy 0 0) (xy 1.905 -1.27) (xy 1.905 0)) (stroke (width 0.254) (type default)) (fill (type none)))"],
    "F": ["(rectangle (start -2.54 -0.762) (end 2.54 0.762) (stroke (width 0.254) (type default)) (fill (type none)))",
          "(polyline (pts (xy -2.54 0) (xy 2.54 0)) (stroke (width 0) (type default)) (fill (type none)))"],
}


def shape(p):
    """Devolve (nome do símbolo, desenho, pinos{num:(x,y,ângulo)}, meia altura, meia largura). y para cima."""
    kind = {"LED": "D"}.get(p["prefix"], p["prefix"])
    if p["value"] in ("SD24C", "SM5S24CA"):
        kind = "TVS"
    if kind in TWO and len(p["pins"]) == 2:
        return kind, TWO[kind], {"1": (-5.08, 0, 0), "2": (5.08, 0, 180)}, 2.54, 2.54
    if kind in ("TP", "H", "FD"):
        g = ["(circle (center 0 0) (radius 1.27) (stroke (width 0.254) (type default)) (fill (type none)))"]
        return kind, g, ({"1": (-3.81, 0, 0)} if kind == "TP" else {}), 2.54, 1.27
    nums = sorted(p["names"], key=lambda n: (len(n), n)) if p["names"] else list(p["pins"])
    if kind == "Q" and len(nums) == 3:
        left, right = [n for n in nums if p["names"][n] == "G"], [n for n in nums if p["names"][n] != "G"]
        right.sort(key=lambda n: p["names"][n] != "S")
    elif kind == "Q":
        left, right = ["2", "5"], ["6", "1", "3", "4"]
    elif kind == "J" and p["value"] != "USB-C":
        left, right = [], nums
    else:
        gnd = [n for n in nums if p["pins"].get(n) == c.GND]
        rest = [n for n in nums if n not in gnd]
        half = (len(nums) + 1) // 2
        left, right = rest[:half], rest[half:] + gnd
    rows = max(len(left), len(right))
    hw = 10.16 if p["prefix"] in ("U", "J") else 5.08
    hh = 2.54 * (rows + 1) / 2
    hh = round(hh / G) * G
    pins = {}
    for side, x, ang in ((left, -hw - 2.54, 0), (right, hw + 2.54, 180)):
        for i, n in enumerate(side):
            pins[n] = (x, round(hh - 2.54 * (i + 1), 3), ang)
    g = [f"(rectangle (start {-hw} {hh}) (end {hw} {-hh}) (stroke (width 0.254) (type default)) (fill (type background)))"]
    name = "".join(ch if ch.isalnum() or ch in "-_" else "_" for ch in f"{p['prefix']}_{p['value']}_{len(nums)}")
    return name, g, pins, hh, hw


def lib_symbol(name, p, draw, pins):
    two = name in TWO or name in ("TP", "H", "FD")
    ln = 2.54
    out = [f'(symbol "leitor:{name}" {"(pin_numbers hide) " if two else ""}(pin_names (offset 0.5){" hide" if two else ""}) (in_bom yes) (on_board yes)']
    for i, (k, v) in enumerate((("Reference", p["prefix"]), ("Value", name), ("Footprint", ""), ("Datasheet", ""))):
        out.append(f'(property "{k}" "{esc(v)}" (at 0 0 0) {text_fx(hide=i > 1)})')
    out.append(f'(symbol "{name}_0_1" ' + " ".join(draw) + ")")
    out.append(f'(symbol "{name}_1_1"')
    for n, (x, y, a) in pins.items():
        label = p["names"].get(n, "~") if not two else "~"
        out.append(f'(pin passive line (at {x} {y} {a}) (length {ln}) (name "{esc(label)}" {text_fx(1.0)}) (number "{n}" {text_fx(1.0)}))')
    out.append("))")
    return "\n".join(out)


def snap(v):
    return round(round(v / G) * G, 3)


def main(path):
    libs, body = OrderedDict(), []
    blocks = OrderedDict()
    for p in c.PARTS:
        blocks.setdefault(p["block"], []).append(p)
    cols = [20.0, 20.0, 20.0]  # próxima altura livre de cada coluna
    colw, page = 270.0, (841.0, 470.0)
    for title, parts in blocks.items():
        col = min(range(3), key=lambda k: cols[k])
        x0, y0 = 12.0 + col * (colw + 4), cols[col]
        x, y, rowh = x0 + 6, y0 + 12, 0.0
        big_first = sorted(parts, key=lambda q: -len(q["names"]) if len(q["names"]) > 2 else 0)
        for p in big_first:
            name, draw, pins, hh, hw = shape(p)
            if name not in libs:
                libs[name] = lib_symbol(name, p, draw, pins)
            cw = 2 * (hw + 2.54 + 17.0) if len(pins) != 1 else 36.0
            ch = 2 * hh + 9.0
            if x + cw > x0 + colw - 4:
                x, y, rowh = x0 + 6, y + rowh, 0.0
            cx, cy = snap(x + cw / 2), snap(y + hh + 6)
            x += cw
            rowh = max(rowh, ch)
            body.append(
                f'(symbol (lib_id "leitor:{name}") (at {cx} {cy} 0) (unit 1) (in_bom {"no" if p["prefix"] in ("H", "TP", "FD") else "yes"}) (on_board yes) (dnp {"yes" if p["dnp"] else "no"}) (uuid {uid(p["ref"])})\n'
                f'(property "Reference" "{p["ref"]}" (at {cx} {round(cy - hh - 3.4, 3)} 0) {text_fx(1.27)})\n'
                f'(property "Value" "{esc(p["value"])}{" (NAO MONTAR)" if p["dnp"] else ""}" (at {cx} {round(cy - hh - 1.4, 3)} 0) {text_fx(1.0)})\n'
                f'(property "Footprint" "{p["fp"]}" (at {cx} {cy} 0) {text_fx(hide=True)})\n'
                f'(property "Datasheet" "" (at {cx} {cy} 0) {text_fx(hide=True)})\n'
                f'(property "MPN" "{esc(p["mpn"])}" (at {cx} {cy} 0) {text_fx(hide=True)})\n'
                + "\n".join(f'(pin "{n}" (uuid {uid(p["ref"], n)}))' for n in pins)
                + f'\n(instances (project "leitor-novo" (path "/{ROOT}" (reference "{p["ref"]}") (unit 1)))))')
            for n, (px, py, a) in pins.items():
                ax, ay = round(cx + px, 3), round(cy - py, 3)
                net = p["pins"].get(n)
                if net is None:
                    body.append(f'(no_connect (at {ax} {ay}) (uuid {uid(p["ref"], n, "nc")}))')
                    continue
                left = a == 0
                rot, just = (180, "right") if left else (0, "left")
                body.append(f'(global_label "{esc(net)}" (shape passive) (at {ax} {ay} {rot}) (fields_autoplaced) '
                            f'{text_fx(1.0, just)} (uuid {uid(p["ref"], n, "l")}))')
        bottom = y + rowh + 3
        body.append(f'(rectangle (start {x0} {y0}) (end {x0 + colw} {round(bottom, 2)}) (stroke (width 0.3) (type dash)) (fill (type none)) (uuid {uid(title, "box")}))')
        body.append(f'(text "{esc(title)}" (at {x0 + 3} {y0 + 6} 0) {text_fx(2.6, "left bottom")} (uuid {uid(title, "t")}))')
        cols[col] = bottom + 6
    print("alturas usadas (mm):", [round(v) for v in cols], "de", page[1])
    with open(path, "w", encoding="utf-8") as f:
        f.write(f'(kicad_sch (version 20230121) (generator eeschema)\n(uuid {ROOT})\n(paper "User" 841 470)\n'
                '(title_block (title "Leitor novo CCD, SCI e OBD para Jeep Cherokee XJ") (date "2026-12-27") (rev "0.2 para revisao")\n'
                '(comment 1 "Projeto novo; o Chrysler Scanner V2.40 (GPLv3) serviu de referencia")\n'
                '(comment 2 "Nao fabricar antes da revisao de um tecnico"))\n(lib_symbols\n')
        f.write("\n".join(libs.values()) + ")\n" + "\n".join(body))
        f.write('\n(sheet_instances (path "/" (page "1"))))\n')


if __name__ == "__main__":
    main(sys.argv[1])
