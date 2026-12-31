"""Robô do circuito: monta a placa inteira no ngspice a partir de circuito.py e a maltrata.

Cada sorteio escolhe bateria (até invertida e em 24 V), chaves, USB, nível de cada pino do chip, tolerância das peças e o que está
ligado em cada pino da tomada OBD (nada, curto com o terra, curto com a bateria, 5 V, outro módulo). Depois confere as
regras que nunca podem ser quebradas. É ponto de repouso (.op): não cobre ruído, aquecimento nem picos rápidos.

Versão para a placa 0.3. Uso: python3 robo.py PASTA-COM-circuito.py [sorteios] [semente]
"""
import os
import random
import re
import subprocess
import sys
import tempfile
from collections import Counter
from concurrent.futures import ThreadPoolExecutor

sys.path.insert(0, sys.argv[1])
import circuito as c  # noqa: E402

N = int(sys.argv[2]) if len(sys.argv) > 2 else 500
SEED = int(sys.argv[3]) if len(sys.argv) > 3 else 1998
NOMINAL = os.environ.get("MOSTRA")

MODELS = """
.model NM NMOS(LEVEL=1 VTO=0.8 KP=0.5 LAMBDA=0.01 IS=1e-14)
.model PM PMOS(LEVEL=1 VTO=-2.0 KP=2.0 LAMBDA=0.01 IS=1e-14)
.model PL PMOS(LEVEL=1 VTO=-0.9 KP=10 LAMBDA=0.01 IS=1e-14)
.model DSI D(IS=1e-9 RS=0.05 N=1.7)
.model DSC D(IS=1e-6 RS=0.05 N=1.05)
.model DLED D(IS=1e-18 RS=5 N=2)
.model DZ12 D(IS=1e-12 RS=2 BV=12 IBV=5m)
.model DZ56 D(IS=1e-12 RS=5 BV=5.6 IBV=5m)
.model T24 D(IS=1e-12 RS=0.5 BV=26.7 IBV=1m)
.model T5 D(IS=1e-12 RS=0.5 BV=6.1 IBV=1m)
.model T28 D(IS=1e-12 RS=0.05 BV=26.7 IBV=5m)
.model SW SW(VT=0.5 VH=0 RON=20 ROFF=1G)
.model SX SW(VT=0.5 VH=0 RON=0.05 ROFF=1G)
.model SG SW(VT=0.5 VH=0 RON=40 ROFF=1G)
.options gmin=1e-11 itl1=500 reltol=1e-3 rshunt=1e10
"""

node = lambda n: "0" if n == c.GND else re.sub(r"[^A-Za-z0-9]", lambda m: {"+": "p"}.get(m[0], "_"), n).lower()
ESP = next(p for p in c.PARTS if p["value"].startswith("ESP32"))
GPIO = sorted({n for k, n in ESP["pins"].items() if n not in (c.GND, c.V33, "EN", "BOOT", "USB_M", "USB_P", "RXD0", "TXD0")})
# O que o programa pode mandar. As entradas analógicas e a leitura da chave ficam sempre soltas.
SAIDAS = [g for g in GPIO if g not in ("VBAT_S", "VBAT2_S", "VREF", "VPP_S", "VBB_S", "GRV_S", "PROG_EN", "CCD_RX", "SCI7")]
COMUNS = [g for g in SAIDAS if not g.startswith("HV")]
LINHAS = [n for n in c.J1NETS if n not in (c.GND, "BATT_IN")]


def num(s):
    m = re.match(r"([\d.]+)([kMunp]?)", s)
    return float(m[1]) * {"": 1, "k": 1e3, "M": 1e6, "u": 1e-6, "n": 1e-9, "p": 1e-12}[m[2]]


def smooth(cond):
    """0 ou 1, com transição suave para o ngspice achar o repouso."""
    return f"(0.5*(1+tanh(20*({cond}))))"


def netlist(s, r):
    out = ["robo", MODELS]
    e = out.append
    for p in c.PARTS:
        ref, v, q = p["ref"], p["value"], {k: node(n) for k, n in p["pins"].items()}
        a, b = q.get("1"), q.get("2")
        if p["prefix"] == "R":
            tol = 0.001 if "0.1%" in v else 0.01
            e(f"R{ref} {a} {b} {num(v) * (1 + r.uniform(-tol, tol)):.6g}")
        elif p["prefix"] == "L":
            e(f"R{ref} {a} {b} 0.05")
        elif p["prefix"] == "F":
            e(f"R{ref} {a} {b} {0.4 if '0,75' in v else 0.3}")
        elif p["prefix"] == "LED":
            e(f"D{ref} {b} {a} DLED")
        elif v == "BAT54S":
            e(f"D{ref}a {q['1']} {q['3']} DSC\nD{ref}b {q['3']} {q['2']} DSC")
        elif v == "BAT54A":
            e(f"D{ref}a {q['3']} {q['1']} DSC\nD{ref}b {q['3']} {q['2']} DSC")
        elif p["prefix"] == "D":
            if v in ("SM5S24CA", "SD24C"):
                m = "T28" if v[1] == "M" else "T24"
                e(f"D{ref}a {a} {ref}m {m}\nD{ref}b {b} {ref}m {m}")
            else:
                e(f"D{ref} {b} {a} {'DZ56' if '5V6' in v else 'DZ12' if v.startswith('BZT') else 'DSI' if v.startswith('1N') else 'DSC'}")
        elif v == "DMN62D2UDW":
            for i, (d, g, so) in enumerate((("6", "2", "1"), ("3", "5", "4"))):
                e(f"M{ref}{i} {q[d]} {q[g]} {q[so]} {q[so]} NM W=1 L=1")
        elif p["prefix"] == "Q":
            pin = {n: q[k] for k, n in p["names"].items()}
            e(f"M{ref} {pin['D']} {pin['G']} {pin['S']} {pin['S']} {'PL' if v.startswith('AO') else 'PM'} W=1 L=1")
        elif v in ("74AHCT1G32", "74AHCT1G02"):
            alto = f"(1-{smooth(f'(1.5-V({q['1']}))')}*{smooth(f'(1.5-V({q['2']}))')})"
            sinal = alto if v.endswith("32") else f"(1-{alto})"
            e(f"B{ref} {ref}o 0 V=V({q['5']})*{sinal}*{smooth(f'V({q['5']})-2')}\nR{ref} {ref}o {q['4']} 30")
        elif v == "TLV803S":
            e(f"B{ref} {ref}c 0 V={smooth(f'2.93-V({q['3']})')}*{smooth(f'V({q['3']})-1.1')}\nS{ref} {q['2']} 0 {ref}c 0 SW")
        elif v.startswith("LM4041"):
            e(f"B{ref} {ref}o 0 V=1.225*{smooth(f'(V({node(c.V33)})-2)/5')}\nR{ref} {ref}o {q['1']} 5")
        elif v == "TLV1701":
            e(f"B{ref} {ref}c 0 V={smooth(f'5*(V({q['3']})-V({q['1']}))')}*{smooth(f'V({q['5']})-2')}\nS{ref} {q['4']} 0 {ref}c 0 SW")
            e(f"D{ref}a {q['1']} {q['5']} DSI\nD{ref}b {q['3']} {q['5']} DSI")
        elif v == "LMR14010A":
            # O repouso com a realimentação ideal é a própria tensão alvo do divisor.
            e(f"B{ref} {ref}o 0 V=min(max(V({q['5']}),0)*0.97, {alvo(p):.4f})*{smooth(f'V({q['5']})-4')}*{smooth(f'V({q['4']})-1.2')}")
            e(f"B{ref}l {ref}o {q['6']} I=max(-1e-6,(V({ref}o)-V({q['6']}))/0.4)\nD{ref}r {q['6']} {q['5']} DSI")
            e(f"B{ref}i {q['5']} 0 I=max(0,(V({ref}o)-V({q['6']}))/0.4)*{alvo(p) / 0.85:.3f}/max(V({q['5']}),4)*{smooth(f'V({q['5']})-4')}")
        elif v.startswith("TLV767"):
            alvo_v = 5.0 if v.endswith("50") else 3.3
            e(f"B{ref} {ref}o 0 V=min(max(V({q['6']})-0.15,0), {alvo_v})*{smooth(f'V({q['6']})-2')}")
            e(f"B{ref}l {ref}o {q['1']} I=max(-1e-6,(V({ref}o)-V({q['1']}))/0.1)\nD{ref} {q['1']} {q['6']} DSI")
            e(f"B{ref}i {q['6']} 0 I=max(0,(V({ref}o)-V({q['1']}))/0.1)*{smooth(f'V({q['6']})-2')}")
        elif v == "LGS6302":
            alvo_v = 1.2 * (1 + 110 / 6.8)
            liga = f"{smooth(f'V({q['4']})-1.5')}*{smooth(f'V({q['5']})-2.7')}*min(0.4,max(0,({alvo_v}-V(vpp))*2))"
            e(f"B{ref} 0 vpp I={liga}\nB{ref}i {q['5']} 0 I={liga}*{alvo_v / 0.85:.2f}/max(V({q['5']}),2.7)")
        elif v == "TPS1H200A":
            e(f"B{ref} {ref}c 0 V={smooth(f'V({q['1']})-1.6')}*{smooth(f'V({q['8']})-3')}\nS{ref} {q['8']} {q['7']} {ref}c 0 SX\nD{ref} {q['7']} {q['8']} DSI")
        elif p["prefix"] == "SW" and v in ("LIGA", "GRAVAR"):
            on = s[v]
            e(f"R{ref}a {a} {b} {0.05 if on else '1G'}")
            if "3" in q:
                e(f"R{ref}b {q['3']} {b} {'1G' if on else 0.05}")
        elif v == "USBLC6-2SC6":
            for k in "13":
                e(f"D{ref}{k} {q[k]} {q['5']} DSI\nD{ref}g{k} 0 {q[k]} DSI\nR{ref}{k} {q[k]} {q[{'1': '6', '3': '4'}[k]]} 0.1")
            e(f"D{ref}z 0 {q['5']} T5")
        elif v.startswith("ESP32"):
            v33 = node(c.V33)
            e(f"Bligado ligado 0 V={smooth(f'V({v33})-2.8')}\nResp {v33} 0 40")  # cerca de 80 mA
            for g in GPIO:
                n = node(g)
                e(f"Bc{n} 0 {n} I=0")  # nó sempre presente
                e(f"Dhi{n} {n} {v33}x DSI\nDlo{n} 0 {n} DSI")
                if g in s["pinos"]:
                    e(f"S{n} {n} {v33 if s['pinos'][g] else 0} ligado 0 SG")
            e(f"Vx {v33}x {v33} 0")
    if s["bomba"]:
        e("Bbomba bomba 0 V=3.0*V(ligado)\nRbomba bomba arm_dc 1.2k")
    e(f"Vbat bat 0 {s['bat']}\nRbat bat {node('BATT_IN')} {'1G' if s['bat'] == 0 else 0.05}")
    e(f"Vusb usb 0 {5 if s['usb'] else 0}\nRusb usb vbus {0.2 if s['usb'] else '100k'}")
    for n, (v, z) in s["obd"].items():
        e(f"Vo{node(n)} o{node(n)} 0 {v}\nRo{node(n)} o{node(n)} {node(n)} {z}")
    e(".op\n.print op all\n.end")
    return "\n".join(out)


def alvo(p):
    fb, vals = p["pins"]["3"], {}
    for x in c.PARTS:
        if x["prefix"] == "R" and fb in x["pins"].values():
            vals[c.GND in x["pins"].values()] = num(x["value"])
    return 0.765 * (1 + vals[False] / vals[True])


def sorteia(r):
    normal = os.environ.get("NORMAL")  # sem curtos, sem bateria invertida e sem 24 V
    bat = r.choice([9, 12.6, 14.4, 16] if normal else [0, -14, 6, 9, 12.6, 14.4, 16, 24])
    b = max(bat, 0) or 12.6
    fora = [(0, "47k"), (0, "47k"), (0, "1"), (b, "1"), (b, "510"), (5, "4.7k"), (5, "1"), (0, "1k")]
    if normal:
        fora = [(0, "47k"), (0, "10k"), (5, "4.7k")]
    obd = {n: r.choice(fora) for n in LINHAS}
    if r.random() < 0.7:
        obd["CCD_P"], obd["CCD_M"] = (2.49, "6.5k"), (2.51, "6.5k")
    return dict(bat=bat, usb=r.random() < 0.4, LIGA=r.random() < 0.8, GRAVAR=r.random() < 0.5, bomba=r.random() < 0.5, obd=obd,
                pinos={g: r.random() < 0.5 for g in SAIDAS if r.random() < (0.75 if g in COMUNS else 0.4)})


def roda(texto):
    with tempfile.NamedTemporaryFile("w", suffix=".cir", delete=False) as f:
        f.write(texto)
    try:
        s = subprocess.run(["ngspice", "-b", f.name], capture_output=True, text=True, timeout=60).stdout
    finally:
        os.unlink(f.name)
    v = {m[1].lower(): float(m[2]) for m in re.finditer(r"^\s*([\w#]+)\s+(-?[\d.]+e[+-]\d+)\s*$", s, re.M)}
    return (v, s) if "vbus" in v else (None, s)


def confere(s, v):
    """As regras. Devolve as quebradas."""
    ruim = []
    V = lambda n: 0.0 if n == c.GND else v[node(n)]
    no = lambda ok, t: None if ok else ruim.append(t)
    v33, v12 = V(c.V33), V(c.V12)
    armado = s["GRAVAR"] and s["bomba"]
    no(v33 < 3.5, f"3,3 V em excesso: {v33:.2f}")
    no(V(c.V5) < 5.5, f"5 V em excesso: {V(c.V5):.2f}")
    for g in GPIO:
        x = V(g)
        # Diodo interno do chip: com 0,6 V de excesso passa perto de 1 mA.
        no(x < v33 + 0.6 and x > -0.6, f"pino do chip {g}: {x:.2f} V com 3,3 V em {v33:.2f}")
    if not armado:
        no(V("VPP") < 1 and V("VBB") < 1, f"trilho de gravação com tensão sem as duas travas: {V('VPP'):.1f} e {V('VBB'):.1f}")
    for n in LINHAS:
        x, (fv, fz) = V(n), s["obd"][n]
        hv = any(s["pinos"].get(f"HV{t}_{n[3:]}") for t in ("12", "20"))
        # Com as linhas SCI, a tensão de um pino chega aos vizinhos pelos resistores de 5 V: conta à parte.
        teto = max(fv, 5.3 if n not in ("OBD7", "OBD15") else max(5.3, v12 + 0.1)) + 0.1
        if not (armado and hv and n in ("OBD6", "OBD9", "OBD12", "OBD14")):
            de = "com 12 V ou 20 V de gravação em outro pino" if armado and any(k.startswith("HV") and l for k, l in s["pinos"].items()) else "sem gravação"
            no(x < teto + 0.3, f"a placa subiu uma linha ({de}): {n} em {x:.1f} V")
    # CCD: sem a chave GRAVAR, nenhum pino do chip pode ligar o envio.
    if not s["GRAVAR"] and V(c.V5) > 4.5:
        no(V("CCD_GP") > V(c.V5) - 0.3 and V("CCD_GN") < 0.3, f"envio na CCD ligado sem a chave: {V('CCD_GP'):.2f} e {V('CCD_GN'):.2f} V")
    if v33 > 3 and s["pinos"].get("VREF") is None:
        no(abs(V("VREF") - 1.225) < 0.02, f"referência em {V('VREF'):.3f} V")
        if s["bat"] >= 6:
            no(abs(V("VBAT_S") * 11 - V("BATT_IN")) < 0.15, f"medida da bateria {V('VBAT_S') * 11:.2f} com {V('BATT_IN'):.2f} no pino 16")
            no(abs(V("VBAT2_S") * 11 - V("BATT_IN")) < 0.15, f"segunda medida {V('VBAT2_S') * 11:.2f} com {V('BATT_IN'):.2f}")
    if not s["usb"]:
        no(V("VBUS") < 1.0, f"energia do carro saindo pela USB: {V('VBUS'):.2f} V")
    if s["bat"] <= 0:
        no(abs(V("BATT_IN") - s["bat"]) < 1, f"a placa alimenta a bateria: {V('BATT_IN'):.2f}")
        no(v12 < 1.0, f"12 V sem bateria: {v12:.2f}")
    for p in c.PARTS:
        if p["prefix"] == "R":
            a, b = p["pins"].values()
            w = (V(a) - V(b)) ** 2 / num(p["value"])
            lim = 0.25 if "1206" in p["fp"] else 0.063
            no(w <= lim, f"{p['ref']} ({p['value']}, {a} a {b}) com {w:.2f} W, aguenta {lim} W")
        elif p["prefix"] == "Q":
            pares = [("1", "2", "3")] if p["value"] != "DMN62D2UDW" else [("2", "1", "6"), ("5", "4", "3")]
            if p["value"] == "DMP6023LE":
                pares = [("1", "3", "2")]
            vgs, vds = {"AO3401A": (12, 30), "SI2309CDS": (20, 60), "DMP6023LE": (20, 60), "DMN62D2UDW": (20, 60)}[p["value"]]
            for g, so, d in pares:
                x, y = V(p["pins"][g]) - V(p["pins"][so]), V(p["pins"][d]) - V(p["pins"][so])
                no(abs(x) <= vgs and abs(y) <= vds, f"{p['ref']} ({p['value']}) com Vgs {x:.1f} e Vds {y:.1f}")
        elif p["value"] == "TLV1701":
            for k in "13":
                x = V(p["pins"][k]) - V(p["pins"]["5"])
                no(x < 0.7, f"{p['ref']} entrada {k} {x:.2f} V acima da alimentação")
    return ruim


def um(i):
    r = random.Random(SEED * 100_000 + i)
    s = sorteia(r)
    v, log = roda(netlist(s, r))
    return i, s, v, (confere(s, v) if v else None), log


def main():
    if NOMINAL:
        s = dict(bat=14.4, usb=False, LIGA=True, GRAVAR=NOMINAL == "g", bomba=NOMINAL == "g", pinos={"HV20_6": NOMINAL == "g", "K_PU": NOMINAL == "n", "PU5_EN": 0, "CCD_TX": 1},
                 obd={n: (0, "47k") for n in LINHAS} | {"CCD_P": (2.49, "6.5k"), "CCD_M": (2.51, "6.5k")})
        v, log = roda(netlist(s, random.Random(1)))
        print(log[:3000] if not v else "\n".join(f"{n:10} {v.get(node(n), 0):8.3f}" for n in
              [c.V12, "+6V", "+6V_D", c.V5, c.V33, "ARM", "ARM_DC", "VHV" if 0 else c.VHV, "VPP", "VBB", "GRV_S", "VBAT_S", "PG", "K_TH", "CCD_RX", *LINHAS, "VBUS"]))
        print(confere(s, v) if v else "")
        return
    conta, exemplo, sem = Counter(), {}, 0
    with ThreadPoolExecutor(os.cpu_count()) as ex:
        for i, s, v, ruim, _ in ex.map(um, range(N)):
            if v is None:
                sem += 1
                continue
            for t in ruim:
                k = re.sub(r"-?\d+\.\d+ (V|W)\b|: OBD.*|: -?[\d.]+.*|Vgs.*", "", t)
                conta[k] += 1
                exemplo.setdefault(k, (i, t, s))
    print(f"{N} sorteios, {sem} sem solução numérica, {len(conta)} tipos de queixa")
    for k, n in conta.most_common():
        i, t, s = exemplo[k]
        print(f"{n:5}x {t}\n       sorteio {i}: bateria {s['bat']}, LIGA {s['LIGA']}, GRAVAR {s['GRAVAR']}, bomba {s['bomba']}, usb {s['usb']}, "
              f"pinos {[g for g, x in s['pinos'].items() if x]}, tomada {({a: b for a, b in s['obd'].items() if b[1] != '47k'})}")


main()
