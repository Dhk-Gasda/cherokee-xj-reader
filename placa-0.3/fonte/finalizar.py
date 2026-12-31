"""Junta as trilhas do roteador, engrossa a potência, preenche os planos, arruma a serigrafia e roda o DRC do KiCad.

Uso: python3 finalizar.py trilhas.ses saida.kicad_pcb relatorio.txt
"""
import json
import os
import re
import sys

os.environ.setdefault("KICAD7_FOOTPRINT_DIR", "/usr/share/kicad/footprints")  # o DRC compara com a biblioteca

import pcbnew

import circuito as c
import geometria as g
import placa

MM = pcbnew.FromMM
F, B = pcbnew.F_Cu, pcbnew.B_Cu
SINAIS = (F, placa.I2, placa.I3, B)


def load_ses(b, path):
    """Lê as trilhas e vias do arquivo SES do Freerouting. Unidade: a da linha (resolution)."""
    text = open(path, encoding="utf-8").read()
    text = text[text.index("(routes"):]
    unit = 1000 / float(re.search(r"\(resolution um ([\d.]+)\)", text)[1])
    layers = {"F.Cu": F, "B.Cu": B, "In1.Cu": placa.I1, "In2.Cu": placa.I2, "In3.Cu": placa.I3, "In4.Cu": placa.I4}
    vec = lambda x, y: pcbnew.VECTOR2I(round(float(x) * unit), round(-float(y) * unit))
    tracks = vias = 0
    for block in re.split(r"\(net ", text[text.index("(network_out"):])[1:]:
        name = re.match(r'"([^"]*)"|([^\s)]+)', block)
        net = b.FindNet(name[1] or name[2])
        for layer, width, pts in re.findall(r"\(path (\S+) ([\d.]+)\s+([-\d.\s]+)\)", block):
            v = pts.split()
            pts = [vec(v[i], v[i + 1]) for i in range(0, len(v), 2)]
            for p1, p2 in zip(pts, pts[1:]):
                if p1 == p2:
                    continue
                t = pcbnew.PCB_TRACK(b)
                t.SetStart(p1); t.SetEnd(p2); t.SetLayer(layers[layer]); t.SetNet(net)
                t.SetWidth(max(round(float(width) * unit), MM(0.15))); b.Add(t); tracks += 1
        for size, drill, x, y in re.findall(r'\(via "?Via\[0-5\]_(\d+):(\d+)_um"?\s+(-?[\d.]+) (-?[\d.]+)', block):
            t = pcbnew.PCB_VIA(b)
            t.SetPosition(vec(x, y)); t.SetWidth(int(size) * 1000); t.SetDrill(int(drill) * 1000); t.SetNet(net)
            b.Add(t); vias += 1
    print("trechos:", tracks, "vias:", vias)


def cabe(itens, borda, net, layer, shape, folga):
    """Verdadeiro se a forma não chega perto de outra rede nem da borda."""
    bb = shape.BBox(folga)
    if not borda.Contains(bb):
        return False
    for ibb, i in itens:
        if i.GetNetCode() == net and net:
            continue
        if not ibb.Intersects(bb):
            continue
        furo = i.GetClass() == "PCB_VIA" or (i.GetClass() == "PAD" and i.GetDrillSizeX() > 0)
        if (furo or i.IsOnLayer(layer)) and i.GetEffectiveShape(layer).Collide(shape, folga):
            return False
    return True


def itens(b):
    return [(i.GetBoundingBox(), i) for i in list(b.GetTracks()) + [p for f in b.GetFootprints() for p in f.Pads()]]


def area(m):
    return pcbnew.BOX2I(placa.pt(m, m), placa.pt(c.W - m, c.H - m) - placa.pt(m, m))


def widen(b):
    """Engrossa as trilhas de potência até onde a distância para as outras redes deixa."""
    total = fina = 0
    its = itens(b)
    onde = {i.m_Uuid.AsString(): k for k, (_, i) in enumerate(its)}
    for t in [t for t in b.GetTracks() if t.GetClass() == "PCB_TRACK" and t.GetNetname() in c.POWER]:
        for w in (2.0, 1.5, 1.2, 1.0, 0.8, 0.6, 0.5, 0.4, 0.3, 0.25):
            if MM(w) <= t.GetWidth():
                break
            if cabe(its, area(0.35), t.GetNetCode(), t.GetLayer(), pcbnew.SHAPE_SEGMENT(t.GetStart(), t.GetEnd(), MM(w)), MM(0.16)):
                t.SetWidth(MM(w)); its[onde[t.m_Uuid.AsString()]] = (t.GetBoundingBox(), t); break
        n = pcbnew.ToMM(t.GetLength())
        total += n; fina += n if t.GetWidth() < MM(0.4) else 0
    print(f"trilhas de potência: {total:.0f} mm, das quais {fina:.0f} mm com menos de 0,4 mm")


# Da tomada (pino 16) até o protetor D1: cobre largo em quatro camadas, porque o pico do alternador passa por aqui.
BATERIA = (28.0, 45.2, 39.2, 61.2)


def stitch(b, net, caixa=(1.0, 1.0, c.W - 0.8, c.H - 0.8), passo=1.5):
    """Vias espalhadas, longe de qualquer outra rede, para ligar as faces entre si."""
    its = itens(b)
    furos = [i for _, i in its if i.GetClass() == "PCB_VIA" or (i.GetClass() == "PAD" and i.GetDrillSizeX() > 0)]
    n = 0
    y = caixa[1]
    while y < caixa[3]:
        x = caixa[0]
        while x < caixa[2]:
            p = placa.pt(x, y); s = pcbnew.SHAPE_CIRCLE(p, MM(0.25))
            perto = any((h.GetPosition() - p).EuclideanNorm() < MM(0.6 if h.GetNetCode() == 0 else 0.45) + (h.GetDrillValue() if h.GetClass() == "PCB_VIA" else h.GetDrillSizeX()) / 2 for h in furos)
            sobre = any(i.GetClass() == "PAD" and bb.Contains(p) for bb, i in its)
            if not perto and not sobre and all(cabe(its, area(0.5), net.GetNetCode(), l, s, MM(0.16)) for l in SINAIS):
                v = pcbnew.PCB_VIA(b); v.SetPosition(p); v.SetWidth(MM(0.5)); v.SetDrill(MM(0.25)); v.SetNet(net); b.Add(v)
                its.append((v.GetBoundingBox(), v)); furos.append(v); n += 1
            x += passo
        y += passo
    return n


def prune(b):
    """Tira pontas de trilha que não levam a lugar nenhum."""
    n = 0
    while True:
        b.BuildConnectivity()
        conn = b.GetConnectivity()
        ends = [t for t in b.GetTracks() if t.GetClass() == "PCB_TRACK" and conn.TestTrackEndpointDangling(t, False)]
        if not ends:
            return n
        for t in ends:
            b.Delete(t); n += 1


def label(b, text, x, y, layer, size=1.0):
    t = pcbnew.PCB_TEXT(b)
    t.SetText(text); t.SetPosition(placa.pt(x, y)); t.SetLayer(layer)
    t.SetTextSize(pcbnew.VECTOR2I(MM(size), MM(size))); t.SetTextThickness(MM(max(size * 0.15, 0.1)))
    t.SetMirrored(layer == pcbnew.B_SilkS)
    b.Add(t)
    return t


ROTULO = {"CCD_P": "P3", "CCD_M": "P11", "OBD7": "P7", "OBD15": "P15", "CCD_OFF": "TRAVA", "+12V": "12V", "+5V": "5V", "TXD0": "TX", "RXD0": "RX"}
TEXTOS = [("LIGA", "SW1"), ("GRAVAR", "SW2"), ("RESET", "SW3"), ("BOOT", "SW4"), ("USB", "J3")]


def silk(b):
    """Põe cada nome num lugar livre. Sem lugar, o nome fica só no desenho de montagem."""
    borda = area(0.25)
    ocultas = 0
    for camada, mask in ((pcbnew.F_SilkS, F), (pcbnew.B_SilkS, B)):
        fps = [f for f in b.GetFootprints() if (f.GetLayer() == F) == (mask == F)]
        busy = []
        for f in b.GetFootprints():
            for p in f.Pads():
                if p.IsOnLayer(mask):
                    bb = p.GetBoundingBox(); bb.Inflate(MM(0.15)); busy.append(bb)
        for f in fps:
            for gr in list(f.GraphicalItems()):
                if gr.GetLayer() != camada:
                    continue
                if gr.GetClass() != "MTEXT":
                    busy.append(gr.GetBoundingBox())

        def acha(t, box, longe=False):
            c0, w, h = box.GetCenter(), box.GetWidth() // 2, box.GetHeight() // 2
            tb = t.GetBoundingBox(); tw, th = tb.GetWidth() // 2, tb.GetHeight() // 2
            for gap in (0.15, 0.5, 1.0, 1.6) + ((2.2,) if longe else ()):
                for ddx in (0, 0.8, -0.8) + ((0.4, -0.4, 1.2, -1.2, 1.6, -1.6) if longe else ()):
                    for dx, dy in ((MM(ddx), -h - th - MM(gap)), (MM(ddx), h + th + MM(gap)), (w + tw + MM(gap), MM(ddx)), (-w - tw - MM(gap), MM(ddx))):
                        t.SetPosition(pcbnew.VECTOR2I(c0.x + dx, c0.y + dy))
                        bb = t.GetBoundingBox()
                        t.Move(c0 + pcbnew.VECTOR2I(dx, dy) - bb.GetCenter()); bb = t.GetBoundingBox()
                        if borda.Contains(bb) and not any(bb.Intersects(o) for o in busy):
                            busy.append(bb)
                            return True
            return False

        def caixa(f):
            ps = [p.GetBoundingBox() for p in f.Pads()]
            box = ps[0]
            for bb in ps[1:]:
                box.Merge(bb)
            return box
        por = {f.GetReference(): f for f in fps}
        for texto, ref in TEXTOS:
            if ref in por and not acha(t := label(b, texto, 0, 0, camada, 0.9), caixa(por[ref]), True):
                print("sem lugar para o texto", texto); b.Delete(t)
        for f in fps:
            if f.GetReference().startswith("TP"):
                t = label(b, ROTULO.get(f.GetValue(), f.GetValue().lstrip("+")), 0, 0, camada, 0.8)
                if not acha(t, caixa(f), True):
                    print("sem lugar para o ponto", f.GetValue()); b.Delete(t)
        if mask == B:
            for texto, tam, giro in ((f"Leitor XJ {c.VERSAO} PROTOTIPO", 0.8, 0), (f"Leitor XJ {c.VERSAO} PROTOTIPO", 0.8, 90), (f"XJ {c.VERSAO} PROTOTIPO", 0.8, 0), (f"XJ {c.VERSAO} PROTOTIPO", 0.8, 90), (f"XJ {c.VERSAO}", 0.8, 0)):
                t = label(b, texto, 0, 0, camada, tam)
                t.SetTextAngle(pcbnew.EDA_ANGLE(giro, pcbnew.DEGREES_T))
                box = pcbnew.BOX2I(placa.pt(c.W / 2, 8), pcbnew.VECTOR2I(1, 1))
                achou = False
                for y in [q / 2 for q in range(3, int(c.H * 2) - 3)]:
                    for x in [q / 2 for q in range(3, 87)]:
                        t.SetPosition(placa.pt(x, y)); bb = t.GetBoundingBox()
                        if not achou and borda.Contains(bb) and not any(bb.Intersects(o) for o in busy):
                            busy.append(bb); achou = True; fim = placa.pt(x, y)
                if achou:
                    t.SetPosition(fim); break
                b.Delete(t)
            else:
                print("sem lugar para o título")
        for f in fps:
            r = f.Reference(); r.SetTextSize(pcbnew.VECTOR2I(MM(0.8), MM(0.8)))
            r.SetTextAngle(pcbnew.EDA_ANGLE(0, pcbnew.DEGREES_T)); r.SetKeepUpright(True)
            fab = pcbnew.F_Fab if mask == F else pcbnew.B_Fab
            if f.GetReference()[:2] in ("TP", "FD") or f.GetReference()[0] == "H" or not acha(r, caixa(f)):
                r.SetPosition(f.GetPosition()); r.SetLayer(fab); ocultas += 1
    print("nomes só no desenho de montagem:", ocultas)


def classes(out):
    """Grava no projeto a classe de cada rede: pelo script, o KiCad 7 salva as classes sem as redes."""
    pro = out.replace(".kicad_pcb", ".kicad_pro")
    d = json.load(open(pro, encoding="utf-8"))
    d["net_settings"]["netclass_patterns"] = [
        {"netclass": cl, "pattern": n} for cl, ns in (("Power", c.POWER), ("Linha", placa.LINHAS - c.POWER)) for n in sorted(ns)]
    json.dump(d, open(pro, "w", encoding="utf-8"), indent=2)


def main(ses, out, report):
    b, _ = placa.build()
    load_ses(b, ses)
    print("pontas removidas:", prune(b))
    widen(b)
    gnd = b.FindNet(c.GND)
    bat = b.FindNet("BATT_IN")
    print("vias da bateria:", stitch(b, bat, BATERIA, 0.8))
    x1, y1, x2, y2 = BATERIA
    for layer in SINAIS:
        placa.zone(b, bat, layer, ((x1, y1), (x2, y1), (x2, y2), (x1, y2)), prio=2, folga=0.2, cheio=True)
    print("vias de costura:", stitch(b, gnd))
    for layer in SINAIS:
        placa.zone(b, gnd, layer, folga=0.16)
    b.FindFootprintByReference("R86").FindPadByNumber("2").SetZoneConnection(pcbnew.ZONE_CONNECTION_FULL)  # só cabia um braço de alívio
    silk(b)
    pcbnew.SaveBoard(out, b)
    classes(out)
    b = pcbnew.LoadBoard(out)
    pcbnew.ZONE_FILLER(b).Fill(b.Zones())
    b.BuildConnectivity()
    print("ligações faltando:", b.GetConnectivity().GetUnconnectedCount(False))
    pcbnew.SaveBoard(out, b)
    classes(out)
    pcbnew.WriteDRCReport(b, report, pcbnew.EDA_UNITS_MILLIMETRES, True)


if __name__ == "__main__":
    main(*sys.argv[1:4])
