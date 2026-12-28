"""Junta as trilhas do roteador, preenche os planos e roda o DRC do KiCad.

Uso: python3 finalizar.py placa_sem_trilhas.kicad_pcb trilhas.ses saida.kicad_pcb relatorio.txt
"""
import math
import re
import sys

import pcbnew

import circuito as c
import placa

MM = pcbnew.FromMM


def no_recorte(x, y):
    """Verdadeiro se uma via em (x, y) ficaria perto demais do recorte da antena."""
    xa, xb, ya = placa.RECORTE
    return xa - 1.4 < x < xb + 1.4 and y < ya + 0.8


def stitch(b, net):
    """Vias de GND espalhadas para ligar as faces ao plano interno, longe de qualquer outra rede."""
    items = [t for t in b.GetTracks()] + [p for f in b.GetFootprints() for p in f.Pads()]
    fps = {f.GetReference(): f for f in b.GetFootprints()}
    ant = next(f for f in fps.values() if f.GetValue().startswith("ESP32")).GetPosition()
    boxes = [(i.GetBoundingBox(), i) for i in items]
    n = 0
    y = 1.5
    while y < c.H - 1:
        x = 1.5
        while x < c.W - 1:
            p = placa.pt(x, y)
            in_ant = abs(p.x - ant.x) < MM(24.6) and p.y < ant.y - MM(6.2)
            edge_hole = False
            clear = MM(0.3 + 0.22)
            hit = in_ant or edge_hole or no_recorte(x, y)
            if not hit:
                for bb, i in boxes:
                    if bb.GetX() - clear < p.x < bb.GetRight() + clear and bb.GetY() - clear < p.y < bb.GetBottom() + clear:
                        if i.HitTest(p, clear + MM(0.05)):
                            hit = True
                            break
            if not hit:
                for f in fps.values():
                    if f.GetReference().startswith("H"):
                        d = f.GetPosition() - p
                        if (d.x ** 2 + d.y ** 2) ** 0.5 < MM(4.2):
                            hit = True
            if not hit:
                v = pcbnew.PCB_VIA(b)
                v.SetPosition(p); v.SetWidth(MM(0.6)); v.SetDrill(MM(0.3)); v.SetNet(net)
                b.Add(v); n += 1
            x += 4.0
        y += 4.0
    return n


def load_ses(b, path):
    """Lê as trilhas e vias do arquivo SES do Freerouting. Unidade: a da linha (resolution)."""
    text = open(path, encoding="utf-8").read()
    text = text[text.index("(routes"):]
    unit = 1000 / float(re.search(r"\(resolution um ([\d.]+)\)", text)[1])  # nm por unidade
    layers = {"F.Cu": pcbnew.F_Cu, "B.Cu": pcbnew.B_Cu, "In1.Cu": pcbnew.In1_Cu, "In2.Cu": pcbnew.In2_Cu}
    vec = lambda x, y: pcbnew.VECTOR2I(round(float(x) * unit), round(-float(y) * unit))
    tracks = vias = 0
    for block in re.split(r"\(net ", text[text.index("(network_out"):])[1:]:
        name = re.match(r'"([^"]*)"|([^\s)]+)', block)
        net = b.FindNet(name[1] or name[2])
        for layer, width, pts in re.findall(r"\(path (\S+) ([\d.]+)\s+([-\d.\s]+)\)", block):
            v = pts.split()
            pts = [vec(v[i], v[i + 1]) for i in range(0, len(v), 2)]
            for p1, p2 in zip(pts, pts[1:]):
                t = pcbnew.PCB_TRACK(b)
                t.SetStart(p1); t.SetEnd(p2); t.SetLayer(layers[layer]); t.SetNet(net)
                t.SetWidth(round(float(width) * unit)); b.Add(t); tracks += 1
        for size, drill, x, y in re.findall(r'\(via "?Via\[0-3\]_(\d+):(\d+)_um"?\s+(-?[\d.]+) (-?[\d.]+)', block):
            t = pcbnew.PCB_VIA(b)
            t.SetPosition(vec(x, y)); t.SetWidth(int(size) * 1000); t.SetDrill(int(drill) * 1000); t.SetNet(net)
            b.Add(t); vias += 1
    print("trechos:", tracks, "vias:", vias)


def fanout(b, net):
    """Liga cada terminal desta rede ao plano interno, com uma via perto e um trecho curto de trilha."""
    code = net.GetNetCode()
    foreign = [t for t in b.GetTracks() if t.GetNetCode() != code]
    foreign += [p for f in b.GetFootprints() for p in f.Pads() if p.GetNetCode() != code]
    holes = [t for t in b.GetTracks() if t.GetClass() == "PCB_VIA"]
    holes += [p for f in b.GetFootprints() for p in f.Pads() if p.GetDrillSizeX() > 0]
    keep = [(i.GetBoundingBox(), i) for i in foreign]
    own = [t for t in holes if t.GetNetCode() == code]
    ant = next(f for f in b.GetFootprints() if f.GetValue().startswith("ESP32")).GetPosition()
    cl, r, w = MM(0.17), MM(0.3), MM(0.3)

    def free(shape, layers, bb):
        bb.Inflate(cl + MM(0.05))
        for obb, i in keep:
            if not obb.Intersects(bb):
                continue
            for layer in layers:
                if i.IsOnLayer(layer) or (i.GetClass() == "PCB_VIA") or i.GetClass() == "PAD" and i.GetDrillSizeX() > 0:
                    if i.GetEffectiveShape(layer).Collide(shape, cl):
                        return False
        return True

    added, failed = 0, []
    pads = [(f.GetReference(), p) for f in b.GetFootprints() for p in f.Pads()
            if p.GetNetCode() == code and p.GetDrillSizeX() == 0 and p.GetNumber()]
    for ref, p in pads:
        c0 = p.GetPosition()
        near = [v for v in own if (v.GetPosition() - c0).EuclideanNorm() < MM(0.4)
                or p.HitTest(v.GetPosition())]
        if near:
            continue
        done = False
        spots = []
        for k in range(16):
            for d in range(0, 10):
                bb = p.GetBoundingBox()
                a = math.pi * k / 8
                ext = min(abs(bb.GetWidth() / 2 / math.cos(a)) if abs(math.cos(a)) > 1e-6 else 1e12,
                          abs(bb.GetHeight() / 2 / math.sin(a)) if abs(math.sin(a)) > 1e-6 else 1e12)
                dist = ext + r + MM(0.12) + MM(0.2) * d
                spots.append((dist, k, pcbnew.VECTOR2I(int(c0.x + dist * math.cos(a)), int(c0.y + dist * math.sin(a)))))
        for dist, _, q in sorted(spots, key=lambda t: t[:2]):
            x, y = pcbnew.ToMM(q.x) - placa.OX, pcbnew.ToMM(q.y) - placa.OY
            if not (0.9 < x < c.W - 0.9 and 0.9 < y < c.H - 0.9):
                continue
            if no_recorte(x, y):
                continue
            if abs(q.x - ant.x) < MM(24.5) and q.y < ant.y - MM(6.2):
                continue
            if any((h.GetPosition() - q).EuclideanNorm() < MM(0.15 + 0.3) + h.GetDrillValue() / 2
                   if h.GetClass() == "PCB_VIA" else
                   (h.GetPosition() - q).EuclideanNorm() < MM(0.15 + 0.3) + h.GetDrillSizeX() / 2 for h in holes):
                continue
            box = pcbnew.BOX2I(pcbnew.VECTOR2I(q.x - r, q.y - r), pcbnew.VECTOR2I(2 * r, 2 * r))
            if not free(pcbnew.SHAPE_CIRCLE(q, r), (pcbnew.F_Cu, pcbnew.B_Cu), box):
                continue
            t = pcbnew.PCB_TRACK(b)
            width = min(w, p.GetBoundingBox().GetWidth(), p.GetBoundingBox().GetHeight())
            t.SetStart(c0); t.SetEnd(q); t.SetLayer(pcbnew.F_Cu); t.SetWidth(width); t.SetNet(net)
            if not free(pcbnew.SHAPE_SEGMENT(c0, q, width), (pcbnew.F_Cu,), t.GetBoundingBox()):
                continue
            v = pcbnew.PCB_VIA(b)
            v.SetPosition(q); v.SetWidth(2 * r); v.SetDrill(MM(0.3)); v.SetNet(net)
            b.Add(t); b.Add(v); own.append(v); holes.append(v)
            added += 1; done = True
            break
        if not done:
            failed.append(f"{ref}.{p.GetNumber()}")
    print(f"{net.GetNetname()}: {added} vias novas; sem espaço em {failed}")


def widen(b):
    """Engrossa as trilhas de potência até onde a distância para as outras redes deixa."""
    tracks = [t for t in b.GetTracks() if t.GetClass() == "PCB_TRACK" and t.GetNetname() in c.POWER]
    others = list(b.GetTracks()) + [p for f in b.GetFootprints() for p in f.Pads()]
    cl = MM(0.2)
    total = thin = 0
    for t in tracks:
        layer = t.GetLayer()
        for w in (1.5, 1.2, 1.0, 0.8, 0.6, 0.5):
            if MM(w) <= t.GetWidth():
                break
            shape = pcbnew.SHAPE_SEGMENT(t.GetStart(), t.GetEnd(), MM(w))
            bb = t.GetBoundingBox(); bb.Inflate(MM(w) + cl)
            hit = False
            for i in others:
                if i.GetNetCode() == t.GetNetCode() or not i.GetBoundingBox().Intersects(bb):
                    continue
                if i.IsOnLayer(layer) and i.GetEffectiveShape(layer).Collide(shape, cl):
                    hit = True
                    break
            x = [pcbnew.ToMM(v) for v in (t.GetStart().x, t.GetEnd().x)]
            y = [pcbnew.ToMM(v) for v in (t.GetStart().y, t.GetEnd().y)]
            m = 0.4 + w / 2
            if min(x) < placa.OX + m or max(x) > placa.OX + c.W - m or min(y) < placa.OY + m or max(y) > placa.OY + c.H - m:
                hit = True
            for f in b.GetFootprints():  # furos sem rede e recorte de borda
                for p in f.Pads():
                    if p.GetNetCode() == 0 and p.GetBoundingBox().Intersects(bb) and p.GetEffectiveShape(layer).Collide(shape, cl + MM(0.1)):
                        hit = True
            if not hit:
                t.SetWidth(MM(w))
                break
        length = pcbnew.ToMM(t.GetLength())
        total += length
        thin += length if t.GetWidth() < MM(0.5) else 0
    print(f"trilhas de potência: {total:.0f} mm, das quais {thin:.0f} mm com menos de 0,5 mm")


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


def label(b, text, x, y, size=1.2, rot=0):
    t = pcbnew.PCB_TEXT(b)
    t.SetText(text); t.SetPosition(placa.pt(x, y)); t.SetLayer(pcbnew.F_SilkS)
    t.SetTextSize(pcbnew.VECTOR2I(MM(size), MM(size))); t.SetTextThickness(MM(size * 0.15))
    t.SetTextAngle(pcbnew.EDA_ANGLE(rot, pcbnew.DEGREES_T))
    b.Add(t)
    return t


def tidy_silk(b):
    """Põe cada referência num lado livre da peça. Sem lugar, ela fica só no desenho de montagem."""
    labels = [label(b, "PCI: NAO MONTAR", 38.7, 40.4, 0.8), label(b, "LIGA", 3.0, 71.9), label(b, "GRAVAR", 109.5, 54.5), label(b, "USB", 3.6, 27.6),
              label(b, "RESET", 36.0, 16.6), label(b, "BOOT", 81.5, 26.6), label(b, "OBD2", 79.0, 82.5),
              label(b, f"Leitor XJ {c.VERSAO}", 101.0, 11.0, 1.5),
              label(b, "PROTOTIPO: revisar antes de usar", 101.0, 14.0, 1.0),
              label(b, "Ref. Chrysler Scanner V2.40, GPLv3", 101.0, 16.2, 0.9)]
    busy = [t.GetBoundingBox() for t in labels]
    fps = list(b.GetFootprints())
    for f in fps:
        for p in f.Pads():
            bb = p.GetBoundingBox(); bb.Inflate(MM(0.12)); busy.append(bb)
        for g in f.GraphicalItems():
            if g.GetLayer() == pcbnew.F_SilkS and g.GetClass() != "MTEXT":
                busy.append(g.GetBoundingBox())
    xa, xb, ya = placa.RECORTE
    corte = pcbnew.BOX2I(placa.pt(xa, 0), placa.pt(xb, ya) - placa.pt(xa, 0)); corte.Inflate(MM(0.2)); busy.append(corte)
    edge = b.GetBoardEdgesBoundingBox()
    hidden = 0
    for f in fps:
        r = f.Reference()
        if f.GetReference().startswith("TP"):
            q = f.GetPosition()
            nome = {"CCD_P": "P3", "CCD_M": "P11", "OBD7": "P7", "OBD15": "P15"}.get(f.GetValue(), f.GetValue().lstrip("+"))
            t = label(b, nome, 0, 0, 0.8)
            for dx, dy in ((0, -1.7), (0, 1.7), (2.8, 0), (-2.8, 0), (0, -2.8), (0, 2.8)):
                t.SetPosition(pcbnew.VECTOR2I(q.x + MM(dx), q.y + MM(dy)))
                if not any(t.GetBoundingBox().Intersects(o) for o in busy):
                    break
            else:
                print("rótulo sem lugar:", nome)
            busy.append(t.GetBoundingBox())
            r.SetLayer(pcbnew.F_Fab)
            continue
        if f.GetReference()[0] == "H" or f.GetReference().startswith("FD"):
            r.SetLayer(pcbnew.F_Fab)
            continue
        pads = [p.GetBoundingBox() for p in f.Pads()]
        box = pads[0]
        for bb in pads[1:]:
            box.Merge(bb)
        c0, w, h = box.GetCenter(), box.GetWidth() // 2, box.GetHeight() // 2
        r.SetTextSize(pcbnew.VECTOR2I(MM(0.8), MM(0.8))); r.SetTextThickness(MM(0.12))
        r.SetTextAngle(pcbnew.EDA_ANGLE(0, pcbnew.DEGREES_T)); r.SetKeepUpright(True)
        tb = r.GetBoundingBox()
        tw, th = tb.GetWidth() // 2, tb.GetHeight() // 2
        ok = False
        for gap in (0.35, 0.8, 1.3):
            for dx, dy in ((0, -h - th - MM(gap)), (0, h + th + MM(gap)), (w + tw + MM(gap), 0), (-w - tw - MM(gap), 0)):
                r.SetPosition(pcbnew.VECTOR2I(c0.x + dx, c0.y + dy))
                bb = r.GetBoundingBox()
                if edge.Contains(bb) and not any(bb.Intersects(o) for o in busy):
                    ok = True
                    break
            if ok:
                break
        if ok:
            busy.append(bb)
        else:
            r.SetPosition(c0); r.SetLayer(pcbnew.F_Fab); hidden += 1
    print("referências só no desenho de montagem:", hidden)


def main(src, ses, out, report):
    b = pcbnew.LoadBoard(src)
    load_ses(b, ses)
    tidy_silk(b)
    print("pontas removidas:", prune(b))
    widen(b)
    for f in b.GetFootprints():
        if f.GetValue() in ("TLV76750", "TLV76733", "TPS1H200A", "SM5S24CA"):  # terminais térmicos ligados por inteiro ao GND
            for p in f.Pads():
                if p.GetNetname() == c.GND:
                    p.SetZoneConnection(pcbnew.ZONE_CONNECTION_FULL)
    gnd = b.FindNet(c.GND)
    fanout(b, b.FindNet(c.V33))
    fanout(b, gnd)
    print("vias de costura:", stitch(b, gnd))
    for layer in (pcbnew.F_Cu, pcbnew.B_Cu):
        placa.zone(b, gnd, layer)
    pcbnew.ZONE_FILLER(b).Fill(b.Zones())
    b.BuildConnectivity()
    print("ligações faltando:", b.GetConnectivity().GetUnconnectedCount(False))
    pcbnew.SaveBoard(out, b)
    pcbnew.WriteDRCReport(b, report, pcbnew.EDA_UNITS_MILLIMETRES, True)


if __name__ == "__main__":
    main(*sys.argv[1:5])
