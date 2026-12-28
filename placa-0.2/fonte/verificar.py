"""Regras elétricas próprias e comparação entre circuito, esquema e placa.

Uso: python3 verificar.py leitor-novo.kicad_sch leitor-novo.kicad_pcb
"""
import re
import subprocess
import sys
import tempfile
from collections import defaultdict

import pcbnew

import circuito as c
import placa

fails = []


def check(ok, text):
    print(("ok    " if ok else "FALHA ") + text)
    if not ok:
        fails.append(text)


parts = {p["ref"]: p for p in c.PARTS}
nets = defaultdict(list)
for p in c.PARTS:
    for pin, net in p["pins"].items():
        nets[net].append((p["ref"], pin))
name = lambda ref, pin: parts[ref]["names"].get(pin, pin)


def resistor(a, b):
    return [p["value"] for p in c.PARTS if p["prefix"] == "R" and set(p["pins"].values()) == {a, b}]


def rules():
    check(all(len(v) > 1 for v in nets.values()), "nenhuma rede com um terminal só")
    for g in [n for n in nets if n.startswith("HV")] + ["ARM", "ARM_DC", "K_TX", "L_TX", "K_PU", "L_PU", "PU5_EN", "PCI_TX"]:
        check(bool(resistor(g, c.GND)), f"{g} fica desligado sem o programa (resistor para GND)")
    hv_src = []
    for p in c.PARTS:
        for g, s in (("2", "1"), ("5", "4")):
            if p["value"] == "DMN62D2UDW" and p["pins"][g].startswith("HV"):
                hv_src.append(p["pins"][s])
    check(len(hv_src) == 8 and set(hv_src) == {"PROG_RTN"}, "os 8 comandos de 12 V e 20 V passam pela trava PROG_RTN")
    others = [(r, name(r, k)) for r, k in nets["PROG_RTN"] if (r, name(r, k)[0]) and not name(r, k).startswith("S")]
    check(len(others) == 1 and others[0][1] == "D2", f"PROG_RTN só sai pelo transistor do ARM {others}")
    arm = {(parts[r]["value"], name(r, k)) for r, k in nets["ARM"]}
    check(arm == {("GRAVAR", "C"), ("10k", "1"), ("LGS6302", "EN"), ("TPS1H200A", "IN"), ("DMN62D2UDW", "G2")},
          "ARM só vem da chave física GRAVAR")
    pe = sorted((parts[r]["prefix"], r) for r, k in nets["PROG_EN"])
    check([x for x, _ in pe] == ["C", "U"], "PROG_EN chega à trava só por um capacitor: pino parado não arma")
    dc = {(parts[r]["value"], name(r, k)) for r, k in nets["ARM_DC"]}
    check(dc == {("BAT54S", "K2"), ("1u 25V", "1"), ("100k", "1"), ("GRAVAR", "1")}, "ARM_DC só é carregado pela bomba")
    vhv = {(parts[r]["value"], name(r, k)) for r, k in nets[c.VHV]}
    check(("TPS1H200A", "OUT") in vhv and not any(parts[r]["prefix"] == "Q" for r, _ in nets[c.VHV]),
          "os trilhos de 12 V e 20 V só recebem energia por U6, comandado pelo ARM")
    for r, k in nets["VPP"] + nets["VBB"]:
        p = parts[r]
        ok = not any(n.startswith("OBD") or n in (c.V12, c.V5, c.V33) for q, n in p["pins"].items() if q != k)
        if not ok:
            check(False, f"trilho de gravação toca outra rede por {r}")
    lim = 2500 * 0.8 / 3900
    check(resistor("CL_HV", c.GND) == ["3.9k"] and 0.4 < lim < 0.65, f"limite de corrente da gravação = {lim:.2f} A")
    u = next(p for p in c.PARTS if p["value"].startswith("ESP32"))["pins"]
    check(u["16"] == "K_TX" and u["26"] == "L_TX" and u["15"] == "K_PU", "IO46, IO45 e IO3 em nível baixo na partida")
    check(u["11"] == "GRV_S" and resistor("GRV_OFF", "GRV_S") == ["220k"] and resistor("GRV_OFF", c.V33) == ["1M"],
          "IO18 só lê a chave, por resistores altos")
    v = 3.3 * 10 / (10 + 220)
    check(v < 0.4, f"mesmo com IO18 em nível alto, ARM fica em {v:.2f} V com a chave desligada")
    for q in [p for p in c.PARTS if p["prefix"] == "Q" and p["names"].get("1") == "G"]:
        g, src, dr = q["pins"]["1"], q["pins"]["2"], q["pins"]["3"]
        direct = dr in c.J1NETS or any(dr in p["pins"].values() and set(p["pins"].values()) & set(c.J1NETS) - {c.GND}
                                       for p in c.PARTS if p["prefix"] == "R" and not p["dnp"])
        if not q["dnp"]:
            check(not direct, f"{q['ref']}: o carro não alimenta {src} por dentro do transistor")
    for r in ("K", "L"):
        n = resistor(f"{r}PU_K", "OBD7" if r == "K" else "OBD15")
        check(n == ["1k", "1k"], f"linha {r}: 500 ohms para a bateria, com chave e diodo")
    for n in c.J1NETS:
        if n not in (c.GND, "BATT_IN"):
            check(any(parts[r]["value"] == "SD24C" for r, _ in nets[n]), f"proteção de 24 V em {n}")
    check(any(parts[r]["value"] == "SM5S24CA" for r, _ in nets["BATT_IN"]), "protetor de pico do alternador antes do fusível")
    fb = {"+6V": ("FB_5V", .765), "VBB": ("FB_VBB", .765), "VPP": ("FB_VPP", 1.2)}
    target = {"+6V": (6.2, 6.6), "VBB": (12.5, 13.2), "VPP": (20.0, 21.2)}
    val = lambda s: float(s.split()[0].rstrip("k"))
    for rail, (f, ref) in fb.items():
        v = ref * (1 + val(resistor(rail, f)[0]) / val(resistor(c.GND, f)[0]))
        check(target[rail][0] < v < target[rail][1], f"{rail} = {v:.2f} V")


def netlist(sch):
    with tempfile.NamedTemporaryFile(suffix=".net") as t:
        subprocess.run(["kicad-cli", "sch", "export", "netlist", "-o", t.name, sch], check=True, capture_output=True)
        s = open(t.name, encoding="utf-8").read()
    out = {}
    for blk in s[s.index("(nets"):].split("(net (code")[1:]:
        n = re.search(r'\(name "([^"]*)"', blk)[1]
        for r, p in re.findall(r'\(node \(ref "([^"]+)"\) \(pin "([^"]+)"', blk):
            if not n.startswith("unconnected"):
                out[r, p] = n
    return out


def antena(b):
    """Nenhum cobre nas quatro camadas no recorte da antena, com 0,2 mm de folga para dentro da placa."""
    xa, xb, ya = placa.RECORTE
    o = placa.pt(xa, 0)
    box = pcbnew.BOX2I(o, placa.pt(xb, ya + 0.2) - o)
    for layer, nm in ((pcbnew.F_Cu, "1"), (pcbnew.In1_Cu, "2"), (pcbnew.In2_Cu, "3"), (pcbnew.B_Cu, "4")):
        area = 0.0
        rect = pcbnew.SHAPE_POLY_SET(); rect.NewOutline()
        for x, y in ((box.GetX(), box.GetY()), (box.GetRight(), box.GetY()), (box.GetRight(), box.GetBottom()),
                     (box.GetX(), box.GetBottom())):
            rect.Append(x, y)
        zones = 0
        for z in b.Zones():
            if not z.GetIsRuleArea() and z.IsOnLayer(layer):
                zones += 1
                s = pcbnew.SHAPE_POLY_SET(z.GetFilledPolysList(layer))
                s.BooleanIntersection(rect, pcbnew.SHAPE_POLY_SET.PM_FAST)
                area += s.Area() / 1e12
        hits = [t for t in b.GetTracks() if t.IsOnLayer(layer) and t.GetBoundingBox().Intersects(box)]
        check(zones > 0 and area == 0 and not hits, f"camada {nm}: sem cobre na área da antena")


def main(sch, pcb):
    rules()
    want = {(p["ref"], k): n for p in c.PARTS for k, n in p["pins"].items()}
    check(netlist(sch) == want, f"esquema igual ao circuito ({len(want)} terminais)")
    b = pcbnew.LoadBoard(pcb)
    got = {(f.GetReference(), p.GetNumber()): p.GetNetname() for f in b.GetFootprints() for p in f.Pads() if p.GetNetname()}
    check(got == want, "placa igual ao circuito")
    b.BuildConnectivity()
    n = b.GetConnectivity().GetUnconnectedCount(False)
    check(n == 0, f"ligações faltando na placa: {n}")
    antena(b)
    print("\nResultado:", "tudo certo" if not fails else f"{len(fails)} falha(s)")
    sys.exit(bool(fails))


if __name__ == "__main__":
    main(*sys.argv[1:3])
