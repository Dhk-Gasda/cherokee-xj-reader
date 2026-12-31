"""Escolhe o lugar de cada peça e grava posicoes.json. Uso: python3 posiciona.py ./arruma segundos [semente...]

As peças da borda (tomada OBD, USB, chaves, LEDs, módulo do ESP32) são fixas. O resto sai da têmpera simulada de arruma.cpp,
que encurta as ligações sem deixar peça sobre peça. Fontes e reguladores andam em grupos rígidos (geometria.GRUPOS).
"""
import json
import subprocess
import sys

import circuito as c
import geometria as g

P = g.P
FIXOS = {  # ref: (x, y, variante); variante = rotação/90, mais 4 na face de baixo
    "J1": (22.5, c.H, 2), "U13": (22.5, 6.45, 0), "J3": (3.3, 13.2, 3), "SW1": (2.5, 26.0, 3), "SW2": (c.W - 2.5, 13.5, 1),
    "H1": (2.5, 2.5, 0), "H2": (c.W - 2.5, 2.5, 0),
    "LED1": (6.8, 1.6, 2), "LED2": (6.8, 3.4, 2), "LED3": (10.6, 1.6, 2), "LED4": (10.6, 3.4, 2),
    "FD1": (38.6, 1.6, 0), "FD2": (1.3, 57.5, 0), "FD3": (c.W - 1.3, 57.5, 0),
    "FD4": (38.6, 1.6, 4), "FD5": (1.3, 57.5, 4), "FD6": (c.W - 1.3, 57.5, 4),
}
FACES = {"SW3": 1, "SW4": 1} | {p["ref"]: 2 for p in c.PARTS if p["prefix"] == "TP"}
# Capacitor perto do pino que ele alimenta: (peça, terminal, peça, terminal, peso)
PERTO = [("C29", "1", "U7", "5", 4), ("C30", "1", "U8", "5", 4), ("C31", "1", "U9", "5", 4), ("C36", "1", "U12", "5", 4), ("C47", "1", "U13", "2", 5),
         ("C46", "1", "U13", "2", 3), ("C50", "1", "U15", "3", 3), ("C25", "1", "U6", "8", 4), ("C24", "1", "U6", "5", 3),
         ("C26", "1", "U13", "31", .5), ("C3", "1", "U13", "4", 2), ("C51", "1", "U13", "8", 2), ("C52", "1", "U13", "9", 2), ("C48", "1", "U13", "3", 1),
         ("C49", "1", "J3", "A4", 2), ("U14", "1", "J3", "A6", 4), ("U14", "3", "J3", "A7", 4), ("C2", "1", "C5", "1", 1), ("C17", "1", "U6", "7", 1)]
# Proteção de cada linha junto ao pino do conector: um pico tem de achar o protetor antes do resto da placa.
PINO = {n: str(k) for k, n in c.OBD.items() if n not in (c.GND, "BATT_IN")}
for _p in c.PARTS:
    if _p["value"] == "SD24C":
        PERTO.append((_p["ref"], "1", "J1", PINO[_p["pins"]["1"]], 7))
PERTO += [("F1", "2", "J1", "16", 3), ("D2", "1", "Q1", "3", 2)]
PESO = {"BATT_IN": 2.5, "BATT_F": 2, "BATT_D": 2, "+12V": 1, "+5V": .6, "VPP": 1.5, "VBB": 1.2, "+12V_GRAV": 1.5, "+6V": 1.5, "+6V_D": 1.5, "CCD_INP": 4, "CCD_INM": 4,
        "K_INP": 3, "K_TH": 2, "PG": 1, "DP_C": 3, "DM_C": 3, "DP_R": 2, "DM_R": 2, "CCD_GP": 1.5, "CCD_GN": 1.5} | {n: 1.4 for n in c.J1NETS if n != c.GND and n != "BATT_IN"}


def grupos():
    usados = {r for x in g.GRUPOS for r in x}
    return g.GRUPOS + [{p["ref"]: (0, 0, 0)} for p in c.PARTS if p["ref"] not in usados]


def escreve(arq, gs, inicio=None):
    nets = sorted({n for p in c.PARTS for n in p["pins"].values()} - {c.GND, c.V33})
    ids = {n: i for i, n in enumerate(nets)}
    pesos = [PESO.get(n, 1) for n in nets]
    extra = {}
    for a, pa, b, pb, w in PERTO:
        extra.setdefault((a, pa), []).append(len(pesos)); extra.setdefault((b, pb), []).append(len(pesos)); pesos.append(w)
    for r in ("D1",):
        extra.setdefault((r, "1"), []).append(len(pesos)); extra.setdefault(("J1", "16"), []).append(len(pesos)); pesos.append(2)
    todas = []
    with open(arq, "w") as f:
        print(len(gs), len(pesos), c.W, c.H, file=f); print(*pesos, file=f)
        for i, gr in enumerate(gs):
            ref = next(iter(gr))
            v = g.variantes(gr); todas.append(v)
            if ref in FIXOS:
                x, y, k = FIXOS[ref]; print(1, x, y, k, 3, file=f)
            else:
                x, y, k = inicio[i] if inicio else (0, 0, 0)
                print(0, x, y, k, FACES.get(ref, 3), file=f)
            for pos, rects, pads in v:
                ps, visto = [], set()
                for r, num, n, x, y in pads:
                    if n in ids:
                        ps.append((ids[n], x, y))
                    if (r, num) not in visto:
                        ps += [(e, x, y) for e in extra.get((r, num), [])]; visto.add((r, num))
                print(len(rects), len(ps), file=f)
                for r in rects: print(*r, file=f)
                for q in ps: print(*q, file=f)
    return todas


def grava(saida, gs, var, nome="posicoes.json"):
    linhas = open(saida).read().split("\n")[1:]
    out = {}
    for gr, v, l in zip(gs, var, linhas):
        x, y, k = l.split(); x, y, k = float(x), float(y), int(k)
        for ref, dx, dy, a in v[k][0]:
            out[ref] = (round(x + dx, 3), round(y + dy, 3), round(a) % 360, "baixo" if k > 3 else "cima")
    with open(g.AQUI + nome, "w") as f:
        f.write("{\n" + ",\n".join(f'"{r}": {json.dumps(q)}' for r, q in out.items()) + "\n}\n")


if __name__ == "__main__":
    prog, seg, sem = sys.argv[1], sys.argv[2], sys.argv[3:] or ["1", "2", "3", "4"]
    gs = grupos()
    var = escreve("/tmp/arruma.txt", gs)
    ps = [subprocess.Popen([prog, "/tmp/arruma.txt", f"/tmp/arruma-{s}.out", seg, s]) for s in sem]
    for p in ps: p.wait()
    def nota(s):
        a, b = open(f"/tmp/arruma-{s}.out").readline().split(); return float(a) + 200 * float(b)
    m = min(sem, key=nota)
    grava(f"/tmp/arruma-{m}.out", gs, var)
    print("melhor:", m, "grupos:", len(gs))
