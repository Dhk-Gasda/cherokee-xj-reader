"""Rede CCD enquanto a placa liga e desliga. Compara a 0.2 com a 0.3. Uso: python3 ccd_partida.py"""
import re, subprocess, tempfile
MOD = """.model NM NMOS(LEVEL=1 VTO=0.8 KP=0.5 LAMBDA=0.01 CGSO=5e-11 CGDO=1e-11 IS=1e-14)
.model PL PMOS(LEVEL=1 VTO=-0.9 KP=10 LAMBDA=0.01 CGSO=6e-10 CGDO=6e-11 IS=1e-14)
.model DR D(IS=1e-9 RS=0.05 N=1.7)
.model SW SW(VT=0.5 VH=0 RON=20 ROFF=1G)
.options reltol=1e-3 itl4=200
"""
sm = lambda x: f"(0.5*(1+tanh(10*({x}))))"
def roda(versao, chave, atraso, tx=None, mostra=False):
    # 5 V sobe em 1 ms a partir de 1 ms; 3,3 V sobe "atraso" depois; os dois caem a partir de 400 ms (3,3 V segue os 5 V)
    v33 = f"0 0 {1+atraso}m 0 {1.5+atraso}m 3.3 400m 3.3 401m 3.3 404m 0"
    c = ["ccd partida", MOD, "V5 v5 0 PWL(0 0 1m 0 2m 5 400m 5 406m 0)", f"V33 v33 0 PWL({v33})",
         "R28 v33 tx 4.7k", "Cp tx 0 20p",
         "Rcp cp a 6.5k\nVa a 0 2.49\nRcm cm b 6.5k\nVb b 0 2.51\nRt cp cm 120\nC1 cp 0 1n\nC2 cm 0 1n",
         "Mp dp gp v5 v5 PL W=1 L=1\nDk dp dk DR\nR31 dk cp 360\nMn dm gn 0 0 NM W=1 L=1\nR32 dm cm 360\nR29 gp0 gp 100\nR30 gn0 gn 100"]
    if tx: c.append(f"Stx tx 0 k 0 SW\nVk k 0 {tx}")
    if versao == "0.2":
        c += [f"Bp p0 0 V=V(v5)*{sm('V(tx)-0.3*V(v5)')}\nRp p0 gp0 30", f"Bn n0 0 V=V(v5)*{sm('0.3*V(v5)-V(tx)')}\nRn n0 gn0 30"]
    else:
        alto = f"(1-{sm('0.3*V(v5)-V(tx)')}*{sm('0.3*V(v5)-V(off)')})"
        c += [f"Bp p0 0 V=V(v5)*{alto}\nRp p0 gp0 30", f"Bn n0 0 V=V(v5)*(1-{alto})\nRn n0 gn0 30",
              "R112 v5 off 10k\nR113 v5 gp 10k\nR114 gn 0 10k\nM1 off g1 mid mid NM W=1 L=1\nM2 mid ok 0 0 NM W=1 L=1\nCo off 0 10p",
              ("R21 v33 g1 330k" if chave else "R21 v33 g1 330k\nRsw g1 0 10k"), "R115 v33 ok 10k",
              # supervisor: solta 200 ms depois de 2,93 V; abaixo de 1,1 V não garante nada (tratado como solto)
              f"Bt t 0 I=-1e-6*{sm('20*(V(v33)-2.93)')}+V(t)*1e-2*(1-{sm('20*(V(v33)-2.93)')})\nCt t 0 0.2u",
              f"Brst rst 0 V=(1-{sm('V(t)-1')})*{sm('V(v33)-1.1')}\nS1 ok 0 rst 0 SW\n.ic V(t)=0"]
    c += [".tran 20u 420m 0 20u", ".control\nrun\nlet d=v(cp)-v(cm)\nmeas tran sobe MAX d from=0 to=20m\nmeas tran meio MAX d from=20m to=199m\nmeas tran firme MAX d from=250m to=399m\nmeas tran desce MAX d from=400m to=420m\n.endc\n.end"]
    with tempfile.NamedTemporaryFile("w", suffix=".cir", delete=False) as f: f.write("\n".join(c))
    s = subprocess.run(["ngspice", "-b", f.name], capture_output=True, text=True).stdout
    return {m[1]: float(m[2])*1000 for m in re.finditer(r"^(sobe|meio|firme|desce)\s*=\s*(\S+)", s, re.M)}, s
if __name__ == "__main__":
    pulso = "PULSE(0 1 100m 1u 1u 1m 2m)"  # o chip manda dados a partir de 100 ms
    for nome, a in (("0.2, placa ligando", ("0.2", True, 2)), ("0.3, chave GRAVAR desligada", ("0.3", False, 2)), ("0.3, chave GRAVAR ligada", ("0.3", True, 2)),
                    ("0.3, chave desligada e chip mandando", ("0.3", False, 2, pulso)), ("0.3, chave ligada e chip mandando", ("0.3", True, 2, pulso))):
        r, s = roda(*a)
        print(f"{nome:40}", "  ".join(f"{k} {v:7.1f} mV" for k, v in r.items()) or s[-800:])
