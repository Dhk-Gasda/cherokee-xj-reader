"""Regras elétricas próprias e comparação entre circuito, esquema e placa 0.3.

Uso: python3 verificar.py leitor-0.3.kicad_sch leitor-0.3.kicad_pcb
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
quem = lambda net: {(parts[r]["value"], name(r, k)) for r, k in nets[net] if parts[r]["prefix"] != "TP"}


def resistor(a, b):
    return [p["value"] for p in c.PARTS if p["prefix"] == "R" and set(p["pins"].values()) == {a, b}]


def rules():
    check(all(len(v) > 1 for v in nets.values()), "nenhuma rede com um terminal só")
    for x in [n for n in nets if n.startswith("HV")] + ["ARM", "ARM_DC", "K_TX", "L_TX", "K_PU", "L_PU", "PU5_EN"]:
        check(bool(resistor(x, c.GND)), f"{x} fica desligado sem o programa (resistor para GND)")
    hv_src = []
    for p in c.PARTS:
        for a, s in (("2", "1"), ("5", "4")):
            if p["value"] == "DMN62D2UDW" and p["pins"][a].startswith("HV"):
                hv_src.append(p["pins"][s])
    check(len(hv_src) == 8 and set(hv_src) == {"PROG_RTN"}, "os 8 comandos de 12 V e 20 V passam pela trava PROG_RTN")
    others = [(r, name(r, k)) for r, k in nets["PROG_RTN"] if not name(r, k).startswith("S")]
    check(len(others) == 1 and others[0][1] == "D2", f"PROG_RTN só sai pelo transistor do ARM {others}")
    check(quem("ARM") == {("GRAVAR", "C"), ("10k", "1"), ("LGS6302", "EN"), ("TPS1H200A", "IN"), ("DMN62D2UDW", "G2")},
          "ARM só vem da chave física GRAVAR")
    check(sorted(parts[r]["prefix"] for r, _ in nets["PROG_EN"]) == ["C", "U"], "PROG_EN chega à trava só por um capacitor: pino parado não arma")
    check(quem("ARM_DC") == {("BAT54S", "K2"), ("1u 25V", "1"), ("100k", "1"), ("GRAVAR", "1")}, "ARM_DC só é carregado pela bomba")
    check(("TPS1H200A", "OUT") in quem(c.VHV) and not any(parts[r]["prefix"] == "Q" for r, _ in nets[c.VHV]),
          "os trilhos de 12 V e 20 V só recebem energia por U6, comandado pelo ARM")
    ruim = [r for r, k in nets["VPP"] + nets["VBB"]
            if any(n.startswith("OBD") or n in (c.V12, c.V5, c.V33) for q, n in parts[r]["pins"].items() if q != k)]
    check(not ruim, f"nenhum trilho de gravação toca outra rede por uma peça só {ruim}")
    lim = 2500 * 0.8 / 3900
    check(resistor("CL_HV", c.GND) == ["3.9k"] and 0.4 < lim < 0.65, f"limite de corrente da gravação = {lim:.2f} A")
    u = next(p for p in c.PARTS if p["value"].startswith("ESP32"))["pins"]
    check(u["16"] == "K_TX" and u["26"] == "L_TX" and u["15"] == "K_PU", "IO46, IO45 e IO3 em nível baixo na partida")
    check(u["11"] == "GRV_S" and resistor("GRV_OFF", "GRV_S") == ["220k"] and resistor("GRV_OFF", c.V33) == ["330k"],
          "IO18 só lê a chave, por resistores altos")
    par = 1 / (1 / 330 + 1 / 220); v = 3.3 * 10 / (10 + par)
    check(v < 0.4, f"mesmo com IO18 em nível alto, ARM fica em {v:.2f} V com a chave desligada")
    # novo na 0.3: tensão de gravação isolada dos vizinhos
    for line in ("6", "9", "12", "14"):
        q = quem(f"OBD{line}_U")
        check(resistor(f"OBD{line}_U", f"OBD{line}") == ["4.7k"] and len(q) == 2 and any(a == "BAT54A" and b[0] == "K" for a, b in q),
              f"o resistor de 5 V do pino {line} só recebe energia por um diodo próprio")
    check(quem("PU5") == {("SS36", "A"), ("AO3401A", "D"), ("BAT54A", "A"), ("BZT52C5V6", "K")}, "PU5 só alimenta diodos e tem o zener de 5,6 V")
    # novo na 0.3: envio na CCD
    pinos = lambda v: next(p for p in c.PARTS if p["value"] == v)["pins"]
    for v in ("74AHCT1G32", "74AHCT1G02"):
        check([pinos(v)[k] for k in "123"] == ["CCD_TX", "CCD_OFF", c.GND], f"{v}: envio da CCD com a trava CCD_OFF")
    check(resistor("CCD_OFF", c.V5) == ["10k"] and resistor("CCD_GP", c.V5) == ["10k"] and resistor("CCD_GN", c.GND) == ["10k"], "envio da CCD travado em repouso")
    q = parts["Q26"]["pins"]
    check((q["6"], q["2"], q["1"], q["3"], q["5"], q["4"]) == ("CCD_OFF", "GRV_OFF", "OFF_MEIO", "OFF_MEIO", "V33_OK", c.GND) and len(nets["OFF_MEIO"]) == 2,
          "CCD_OFF só desce com a chave GRAVAR e os 3,3 V firmes, em série")
    check(quem("V33_OK") == {("TLV803S", "RESET#"), ("10k", "2"), ("DMN62D2UDW", "G2")}, "V33_OK só depende do supervisor, não do programa")
    check(next(p for p in c.PARTS if set(p["pins"].values()) == {"CCD_INP", "CCD_INM"})["value"] == "47p 50V", "C28 = 47 pF")
    # novo na 0.3: medida da bateria
    check(resistor("BATT_IN", "VBAT_S") == ["100k 0.1%"] and resistor("BATT_IN", "VBAT2_S") == ["330k 0.1%"], "duas medidas da bateria, direto no pino 16")
    check(u["4"] == "VBAT_S" and u["8"] == "VBAT2_S" and u["9"] == "VREF", "medidas em IO4 e IO15, referência em IO16")
    for q in [p for p in c.PARTS if p["prefix"] == "Q" and p["names"].get("1") == "G"]:
        src, dr = q["pins"]["2"], q["pins"]["3"]
        direct = dr in c.J1NETS or any(dr in p["pins"].values() and set(p["pins"].values()) & set(c.J1NETS) - {c.GND}
                                       for p in c.PARTS if p["prefix"] == "R")
        check(not direct, f"{q['ref']}: o carro não alimenta {src} por dentro do transistor")
    for r in ("K", "L"):
        check(resistor(f"{r}PU_K", "OBD7" if r == "K" else "OBD15") == ["1k", "1k"], f"linha {r}: 500 ohms para a bateria, com chave e diodo")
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
    ant = next(f for f in b.GetFootprints() if f.GetValue().startswith("ESP32")).GetPosition()
    topo = pcbnew.ToMM(ant.y) - placa.OY - 6.45
    check(abs(topo) < 0.01, "a antena do ESP32 fica inteira para fora da placa, sem cobre embaixo")
    fina = [t for t in b.GetTracks() if t.GetClass() == "PCB_TRACK" and t.GetNetname() == "BATT_IN" and t.GetWidth() < pcbnew.FromMM(1.0) and t.GetLength() > pcbnew.FromMM(3)]
    print(f"nota  trechos de BATT_IN com menos de 1 mm e mais de 3 mm: {len(fina)}")
    print("\nResultado:", "tudo certo" if not fails else f"{len(fails)} falha(s)")
    sys.exit(bool(fails))


if __name__ == "__main__":
    main(*sys.argv[1:3])
