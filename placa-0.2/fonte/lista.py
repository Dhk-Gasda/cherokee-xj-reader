"""Lista de peças e arquivo de posições para montagem. Uso: python3 lista.py pecas.csv posicoes.csv"""
import csv
import sys

import circuito as c


CENTRO = {"Cabo OBD2": (13.75, 0), "Serial": (0, -3.81)}


def main(bom, pos):
    parts = [p for p in c.PARTS if p["prefix"] not in ("H", "TP", "FD") and not p["dnp"]]
    groups = {}
    for p in parts:
        groups.setdefault((p["value"], p["fp"].split(":")[1], p["mpn"]), []).append(p["ref"])
    with open(bom, "w", newline="", encoding="utf-8-sig") as f:
        w = csv.writer(f, delimiter=";")
        w.writerow(["Quantidade", "Referências", "Valor", "Código ou especificação", "Encapsulamento"])
        for (value, fp, mpn), refs in sorted(groups.items(), key=lambda g: g[1][0]):
            w.writerow([len(refs), " ".join(refs), value, mpn, fp])
    with open(pos, "w", newline="", encoding="utf-8-sig") as f:
        w = csv.writer(f, delimiter=";")
        w.writerow(["Referência", "Valor", "Encapsulamento", "X mm", "Y mm (de baixo para cima)", "Rotação", "Face"])
        for p in parts:
            dx, dy = CENTRO.get(p["value"], (0, 0))  # J1 e J2: a peça é posicionada pelo pino 1; aqui vai o centro
            w.writerow([p["ref"], p["value"], p["fp"].split(":")[1], f'{p["x"] + dx:.2f}', f'{c.H - p["y"] - dy:.2f}', p["rot"], "cima"])
    print(len(parts), "peças,", len(groups), "tipos")


if __name__ == "__main__":
    main(*sys.argv[1:3])
