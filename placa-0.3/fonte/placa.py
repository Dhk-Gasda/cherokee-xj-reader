"""Gera a placa do KiCad a partir de circuito.py e posicoes.json. Uso: python3 placa.py saida.kicad_pcb [saida.dsn]"""
import json
import re
import sys

import pcbnew

import circuito as c
import geometria as g

MM = pcbnew.FromMM
OX, OY = 50.0, 50.0  # deslocamento da placa na folha
POS = json.load(open(g.AQUI + "posicoes.json"))
F, I1, I2, I3, I4, B = pcbnew.F_Cu, pcbnew.In1_Cu, pcbnew.In2_Cu, pcbnew.In3_Cu, pcbnew.In4_Cu, pcbnew.B_Cu
LINHAS = {n for n in c.J1NETS if n not in (c.GND, "BATT_IN")}


def pt(x, y):
    return pcbnew.VECTOR2I(MM(x + OX), MM(y + OY))


def build():
    b = pcbnew.BOARD()
    b.SetCopperLayerCount(6)
    b.SetLayerType(I1, pcbnew.LT_POWER); b.SetLayerType(I4, pcbnew.LT_POWER)
    ds = b.GetDesignSettings()
    ds.SetBoardThickness(MM(1.6))
    ds.m_TrackMinWidth = MM(0.15)
    ds.m_ViasMinSize = MM(0.45)
    ds.m_MinThroughDrill = MM(0.2)
    ds.m_CopperEdgeClearance = MM(0.3)
    ds.m_HoleToHoleMin = MM(0.25)
    ds.m_MinClearance = MM(0.13)
    ns = ds.m_NetSettings
    d = ns.m_DefaultNetClass
    d.SetClearance(MM(0.13)); d.SetTrackWidth(MM(0.15)); d.SetViaDiameter(MM(0.5)); d.SetViaDrill(MM(0.25))
    pw = pcbnew.NETCLASS("Power")
    pw.SetClearance(MM(0.15)); pw.SetTrackWidth(MM(0.4)); pw.SetViaDiameter(MM(0.6)); pw.SetViaDrill(MM(0.3))
    li = pcbnew.NETCLASS("Linha")
    li.SetClearance(MM(0.15)); li.SetTrackWidth(MM(0.2)); li.SetViaDiameter(MM(0.5)); li.SetViaDrill(MM(0.25))
    ns.m_NetClasses["Power"] = pw; ns.m_NetClasses["Linha"] = li
    nets = {}
    for p in c.PARTS:
        for n in p["pins"].values():
            if n not in nets:
                nets[n] = pcbnew.NETINFO_ITEM(b, n)
                b.Add(nets[n])
    for n in c.POWER:
        nets[n].SetNetClass(pw)
    for n in LINHAS:
        nets[n].SetNetClass(li)
    for p in c.PARTS:
        f = g.footprint(p)
        x, y, a, face = POS[p["ref"]]
        for pad in f.Pads():
            n = p["pins"].get(pad.GetNumber())
            if n:
                pad.SetNet(nets[n])
            if n == c.GND and p["value"] in ("TLV76750", "TLV76733", "TPS1H200A", "SM5S24CA"):
                pad.SetZoneConnection(pcbnew.ZONE_CONNECTION_FULL)
        b.Add(f)
        if face == "baixo":
            f.Flip(f.GetPosition(), True)
        f.SetPosition(pt(x, y)); f.SetOrientationDegrees(a)
        if p["prefix"] == "FD":
            f.SetLocalClearance(MM(0.3))
        f.Value().SetVisible(False)
        f.Reference().SetTextSize(pcbnew.VECTOR2I(MM(0.7), MM(0.7)))
        f.Reference().SetTextThickness(MM(0.1))
    cs = [(0, 0), (c.W, 0), (c.W, c.H), (0, c.H)]
    for (x1, y1), (x2, y2) in zip(cs, cs[1:] + cs[:1]):
        s = pcbnew.PCB_SHAPE(b); s.SetShape(pcbnew.SHAPE_T_SEGMENT); s.SetLayer(pcbnew.Edge_Cuts)
        s.SetStart(pt(x1, y1)); s.SetEnd(pt(x2, y2)); s.SetWidth(MM(0.1)); b.Add(s)
    zone(b, nets[c.GND], I1); zone(b, nets[c.V33], I4)
    tb = b.GetTitleBlock()
    tb.SetTitle("Leitor XJ"); tb.SetRevision(c.VERSAO); b.SetTitleBlock(tb)
    fixas(b, nets)
    return b, nets


def zone(b, net, layer, cantos=None, prio=0, folga=0.2, cheio=False):
    z = pcbnew.ZONE(b)
    z.SetLayer(layer); z.SetNet(net)
    o = z.Outline(); o.NewOutline()
    m = 0.4
    for x, y in cantos or ((m, m), (c.W - m, m), (c.W - m, c.H - m), (m, c.H - m)):
        o.Append(MM(x + OX), MM(y + OY))
    z.SetLocalClearance(MM(folga)); z.SetMinThickness(MM(0.15))
    z.SetThermalReliefGap(MM(0.2)); z.SetThermalReliefSpokeWidth(MM(0.25))
    z.SetPadConnection(pcbnew.ZONE_CONNECTION_FULL if cheio else pcbnew.ZONE_CONNECTION_THERMAL)
    z.SetAssignedPriority(prio)
    b.Add(z)
    return z


def trilha(b, net, layer, w, p1, p2):
    t = pcbnew.PCB_TRACK(b)
    t.SetStart(p1); t.SetEnd(p2); t.SetLayer(layer); t.SetWidth(MM(w)); t.SetNet(net); t.SetLocked(True); b.Add(t)


def fixas(b, nets):
    """Trilhas curtas e críticas dos conversores, no sistema do grupo; seguem a face e a rotação em que o grupo ficou."""
    fp = {f.GetReference(): f for f in b.GetFootprints()}
    pad = lambda r, n: next(p for p in fp[r].Pads() if p.GetNumber() == n)
    for (u, l, d, cin, sw, vin) in (("U1", "L1", "D4", "C5", "SW_5V", c.V12), ("U5", "L3", "D8", "C19", "SW_VBB", "VPP")):
        # nó de chaveamento: pino 6 -> diodo -> indutor
        liga(b, nets[sw], fp[u], [(pad(u, "6"), None), ((2.2, -0.95), 0.5), ((3.0, -1.5), 0.5), (pad(d, "1"), 0.8)])
        liga(b, nets[sw], fp[u], [(pad(d, "1"), None), (pad(l, "1"), 1.0)])
        liga(b, nets[vin], fp[u], [(pad(u, "5"), None), ((2.6, 0.0), 0.5), (pad(cin, "1"), 0.5)])
    liga(b, nets["SW_VPP"], fp["U4"], [(pad("U4", "1"), None), ((-2.1, -0.95), 0.5), (pad("D7", "2"), 0.8)])
    liga(b, nets["SW_VPP"], fp["U4"], [(pad("D7", "2"), None), (pad("L2", "1"), 1.0)])
    liga(b, nets["VPP"], fp["U4"], [(pad("D7", "1"), None), (pad("C15", "1"), 0.8), (pad("C16", "1"), 0.8)])
    liga(b, nets[c.VHV], fp["U4"], [(pad("U4", "5"), None), (pad("C17", "1"), 0.5)])
    liga(b, nets[c.VHV], fp["U4"], [(pad("C17", "1"), None), (pad("L2", "2"), 0.75)])


def liga(b, net, ref, pontos):
    """Une os pontos em sequência. Tupla (x, y) = mm no sistema da peça de referência."""
    face = ref.IsFlipped()
    ang = ref.GetOrientation()
    def p(q):
        if not isinstance(q, tuple):
            return q.GetPosition()
        v = pcbnew.VECTOR2I(MM(q[0]), MM(-q[1] if face else q[1]))
        f = pcbnew.PCB_TRACK(b); f.SetStart(v); f.SetEnd(v); f.Rotate(pcbnew.VECTOR2I(0, 0), ang)
        return f.GetStart() + ref.GetPosition()
    for (a, _), (q, w) in zip(pontos, pontos[1:]):
        trilha(b, net, B if face else F, w, p(a), p(q))


def dsn(b, arq):
    """Exporta para o Freerouting. In1 (GND) e In4 (3,3 V) são planos: o roteador só desce até eles por via."""
    pcbnew.ExportSpecctraDSN(b, arq)
    s = open(arq).read()
    for l in ("In1.Cu", "In4.Cu"):
        s = re.sub(r'(\(layer ' + re.escape(l) + r'\s+\(type )signal', r'\1power', s)
    open(arq, "w").write(s)
    # Pelo script, o KiCad 7 põe todas as redes na classe padrão: separa aqui, senão as trilhas de força saem finas.
    t = open(arq, encoding="utf-8").read()
    i = t.index("(class kicad_default"); j = t.index("(circuit", i)
    nomes = re.findall(r'"[^"]*"|\S+', t[i + len("(class kicad_default"):j])
    pot = [n for n in nomes if n.strip('"') in c.POWER]
    lin = [n for n in nomes if n.strip('"') in LINHAS - c.POWER]
    resto = [n for n in nomes if n not in pot + lin]
    t = t[:i] + "(class kicad_default " + " ".join(resto) + "\n      " + t[j:]
    t = t.replace("(class Linha\n", "(class Linha " + " ".join(lin) + "\n").replace("(class Power\n", "(class Power " + " ".join(pot) + "\n")
    open(arq, "w", encoding="utf-8").write(t)


if __name__ == "__main__":
    board, _ = build()
    pcbnew.SaveBoard(sys.argv[1], board)
    if len(sys.argv) > 2:
        dsn(board, sys.argv[2])
