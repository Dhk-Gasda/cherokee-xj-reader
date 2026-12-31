"""Tensão nos pinos SCI vizinhos com 20,6 V em um deles, em três montagens. Uso: python3 hv_vizinhos.py"""
import re, subprocess, tempfile
MOD = ".model DS D(IS=1e-7 RS=1 N=1.05 BV=30)\n.model DZ D(IS=1e-12 RS=5 BV={z} IBV=5m)\n.model PL PMOS(LEVEL=1 VTO=-0.9 KP=10 LAMBDA=0.01 IS=1e-14)\n"
def roda(tipo, z=5.6, curto=False, liga=1):
    c = ["hv", MOD.format(z=z), "V5 v5 0 5", f"Vg g 0 {0 if liga else 5}", "Vh o6 0 19.9"]
    c += ["M1 pu g v5 v5 PL W=1 L=1"] if tipo == "0.3" else ["M1 pd g v5 v5 PL W=1 L=1\nD14 pd pu DS"]
    if tipo != "0.2": c.append("Dz 0 pu DZ")
    for i, n in enumerate(("6", "9", "12", "14")):
        if tipo == "0.3": c.append(f"R{n} u{n} o{n} 4.7k\n" + (f"Rc{n} pu u{n} 1" if curto and n == "6" else f"D{n} pu u{n} DS"))
        else: c.append(f"R{n} pu o{n} 4.7k")
        if n != "6": c.append(f"Rl{n} o{n} 0 47k")
    c.append(".op\n.print op v(o9) v(pu) i(v5)\n.end")
    with tempfile.NamedTemporaryFile("w", suffix=".cir", delete=False) as f: f.write("\n".join(c))
    s = subprocess.run(["ngspice", "-b", f.name], capture_output=True, text=True).stdout
    m = re.search(r"^0\s+(\S+)\s+(\S+)\s+(\S+)", s, re.M)
    return [float(x) for x in m.groups()] if m else s
for nome, k in (("0.2", dict(tipo="0.2")), ("0.2, 5 V das linhas desligado", dict(tipo="0.2", liga=0)), ("só o zener de 5,6 V", dict(tipo="zener")), ("0.3: diodos + zener", dict(tipo="0.3")),
                ("0.3, 5 V das linhas desligado", dict(tipo="0.3", liga=0)), ("0.3 com um diodo em curto", dict(tipo="0.3", curto=True)), ("0.3 com um diodo em curto, 5 V desligado", dict(tipo="0.3", curto=True, liga=0)), ("0.3, zener de 5,2 V", dict(tipo="0.3", z=5.2))):
    r = roda(**k); print(f"{nome:45} vizinho {r[0]:6.2f} V   PU5 {r[1]:6.2f} V   corrente devolvida aos 5 V {max(r[2],0)*1000:5.2f} mA" if isinstance(r, list) else r[-500:])
