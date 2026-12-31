"""Lista de peças e arquivo de posições para montagem. Uso: python3 lista.py pecas.csv posicoes.csv"""
import csv
import json
import sys

import circuito as c
import geometria as g


def main(bom, pos):
    onde = json.load(open(g.AQUI + "posicoes.json"))
    parts = [p for p in c.PARTS if p["prefix"] not in ("H", "TP", "FD")]
    groups = {}
    for p in parts:
        groups.setdefault((p["value"], p["fp"].split(":")[1], p["mpn"]), []).append(p["ref"])
    with open(bom, "w", newline="", encoding="utf-8-sig") as f:
        w = csv.writer(f, delimiter=";")
        w.writerow(["Quantidade", "Referências", "Valor", "Código ou especificação", "Encapsulamento"])
        for (value, fp, mpn), refs in sorted(groups.items(), key=lambda t: t[1][0]):
            w.writerow([len(refs), " ".join(refs), value, mpn, fp])
    with open(pos, "w", newline="", encoding="utf-8-sig") as f:
        w = csv.writer(f, delimiter=";")
        w.writerow(["Referência", "Valor", "Encapsulamento", "X mm", "Y mm (de baixo para cima)", "Rotação", "Face"])
        for p in parts:
            x, y, a, face = onde[p["ref"]]
            w.writerow([p["ref"], p["value"], p["fp"].split(":")[1], f"{x:.2f}", f"{c.H - y:.2f}", a, face])
    n = sum(onde[p["ref"]][3] == "cima" for p in parts)
    print(len(parts), "peças,", len(groups), "tipos,", n, "em cima e", len(parts) - n, "embaixo")


if __name__ == "__main__":
    main(*sys.argv[1:3])
