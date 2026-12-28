"""Gera a placa do KiCad a partir de circuito.py. Uso: python3 placa.py saida.kicad_pcb"""
import os
import sys

import pcbnew

import circuito as c

LIB = "/usr/share/kicad/footprints/"
AQUI = os.path.dirname(os.path.abspath(__file__)) + "/"
MM = pcbnew.FromMM
# Recorte da placa sob a antena do ESP32-S3: (x inicial, x final, profundidade)
RECORTE = (38.0, 86.0, 6.3)
OX, OY = 50.0, 50.0  # deslocamento da placa na folha


def pt(x, y):
    return pcbnew.VECTOR2I(MM(x + OX), MM(y + OY))


def build():
    b = pcbnew.BOARD()
    b.SetCopperLayerCount(4)
    ds = b.GetDesignSettings()
    ds.SetBoardThickness(MM(1.6))
    ds.m_TrackMinWidth = MM(0.15)
    ds.m_ViasMinSize = MM(0.5)
    ds.m_MinThroughDrill = MM(0.2)  # furos térmicos dos encapsulamentos
    ds.m_CopperEdgeClearance = MM(0.3)
    ds.m_HoleToHoleMin = MM(0.25)
    ds.m_MinClearance = MM(0.15)
    ns = ds.m_NetSettings
    d = ns.m_DefaultNetClass
    d.SetClearance(MM(0.15)); d.SetTrackWidth(MM(0.2)); d.SetViaDiameter(MM(0.6)); d.SetViaDrill(MM(0.3))
    pw = pcbnew.NETCLASS("Power")
    pw.SetClearance(MM(0.18)); pw.SetTrackWidth(MM(0.6)); pw.SetViaDiameter(MM(0.8)); pw.SetViaDrill(MM(0.4))
    ns.m_NetClasses["Power"] = pw
    nets = {}
    for p in c.PARTS:
        for n in p["pins"].values():
            if n not in nets:
                nets[n] = pcbnew.NETINFO_ITEM(b, n)
                b.Add(nets[n])
    for n in c.POWER:
        nets[n].SetNetClass(pw)
    for p in c.PARTS:
        lib, name = p["fp"].split(":")
        f = pcbnew.FootprintLoad((AQUI if lib == "leitor" else LIB) + lib + ".pretty", name)
        f.SetFPID(pcbnew.LIB_ID(lib, name))
        f.SetReference(p["ref"]); f.SetValue(p["value"])
        f.SetPosition(pt(p["x"], p["y"]))
        f.SetOrientationDegrees(p["rot"])
        for pad in f.Pads():
            n = p["pins"].get(pad.GetNumber())
            if n:
                pad.SetNet(nets[n])
        if p["dnp"]:
            f.SetAttributes(f.GetAttributes() | pcbnew.FP_EXCLUDE_FROM_POS_FILES | pcbnew.FP_EXCLUDE_FROM_BOM)
        if p["prefix"] == "FD":
            f.SetLocalClearance(MM(0.6))
        f.Value().SetVisible(False)
        f.Reference().SetTextSize(pcbnew.VECTOR2I(MM(0.8), MM(0.8)))
        f.Reference().SetTextThickness(MM(0.12))
        b.Add(f)
    xa, xb, ya = RECORTE
    corners = [(0, 0), (xa, 0), (xa, ya), (xb, ya), (xb, 0), (c.W, 0), (c.W, c.H), (0, c.H)]
    for (x1, y1), (x2, y2) in zip(corners, corners[1:] + corners[:1]):
        s = pcbnew.PCB_SHAPE(b); s.SetShape(pcbnew.SHAPE_T_SEGMENT); s.SetLayer(pcbnew.Edge_Cuts)
        s.SetStart(pt(x1, y1)); s.SetEnd(pt(x2, y2)); s.SetWidth(MM(0.1)); b.Add(s)
    for layer, net in ((pcbnew.In1_Cu, c.GND), (pcbnew.In2_Cu, c.V33)):
        zone(b, nets[net], layer)
    antena(b)
    tb = b.GetTitleBlock()
    tb.SetTitle("Leitor XJ"); tb.SetRevision(c.VERSAO); b.SetTitleBlock(tb)
    for net, layer, width, pts in fixed_tracks():
        pts = [pt(*q) for q in pts]
        for p1, p2 in zip(pts, pts[1:]):
            t = pcbnew.PCB_TRACK(b)
            t.SetStart(p1); t.SetEnd(p2); t.SetLayer(layer); t.SetWidth(MM(width)); t.SetNet(nets[net]); t.SetLocked(True)
            b.Add(t)
    for net, x, y, size, drill in fixed_vias():
        t = pcbnew.PCB_VIA(b)
        t.SetPosition(pt(x, y)); t.SetWidth(MM(size)); t.SetDrill(MM(drill)); t.SetNet(nets[net]); t.SetLocked(True)
        b.Add(t)
    return b, nets


def fixed_tracks():
    """Trilhas curtas e críticas, traçadas à mão: conversores e USB-C."""
    F, B = pcbnew.F_Cu, pcbnew.B_Cu
    out = []
    for sw, vin, ox, oy in (("SW_5V", c.V12, 9.0, 58.5), ("SW_VBB", "VPP", 104.8, 77.4)):
        q = lambda x, y: (ox + x, oy + y)
        out += [
            (sw, F, 0.5, [q(1.1375, -0.95), q(2.2, -0.95), q(2.95, -1.4), q(4.6, -1.4)]),
            (sw, F, 1.0, [q(2.95, -6.9), q(2.95, -1.4)]),
            (vin, F, 0.5, [q(1.1375, 0), q(2.6, 0), q(4.125, 1.5), q(4.125, 2.2)]),
        ]
    ox, oy = 92.0, 78.0
    q = lambda x, y: (ox + x, oy + y)
    out += [
        ("SW_VPP", F, 0.5, [q(-1.1375, -0.95), q(-2.2, -1.15), q(-4.3, -1.15)]),
        ("SW_VPP", F, 1.0, [q(-2.2, -6.8), q(-2.2, -1.3)]),
        (c.VHV, F, 0.5, [q(1.1375, -0.95), q(3.6, -0.6)]),
        (c.VHV, F, 1.0, [q(2.2, -6.8), q(3.6, -4.8), q(3.6, -0.6)]),
        (c.VHV, F, 0.4, [(90.2, 64.175), (91.4, 64.175)]),
        (c.VHV, F, 1.0, [(91.4, 64.175), (94.2, 66.6), (94.2, 71.2)]),
        (c.V12, F, 0.4, [(90.2, 63.525), (91.4, 62.6)]),
        (c.V12, F, 0.8, [(91.4, 62.6), (93.6, 62.6)]),
    ]
    # Caminho da bateria e tronco de 12 V até o elevador de 20 V, na borda de baixo
    out += [
        ("BATT_IN", F, 1.5, [(45.0, 80.0), (43.0, 80.5), (39.9, 80.5)]),
        ("BATT_IN", F, 1.5, [(47.07, 70.9), (47.07, 75.6), (45.0, 77.7), (45.0, 80.0)]),
        ("BATT_F", F, 1.5, [(33.1, 80.5), (29.5, 80.5)]),
        ("BATT_D", F, 1.5, [(25.5, 80.5), (24.0, 79.0), (24.0, 77.1), (21.85, 77.1)]),
        (c.V12, F, 1.5, [(15.55, 79.4), (11.0, 74.2)]),
        (c.V12, F, 2.0, [(15.55, 79.4), (15.55, 84.0)]),
        (c.V12, B, 2.0, [(15.55, 84.0), (15.55, 83.4), (80.5, 83.4)]),
        (c.V12, B, 1.2, [(80.5, 83.4), (80.5, 61.4), (91.6, 61.4), (91.6, 62.6)]),
        # Saída de 20 V: dos capacitores do elevador até o conversor de 12,85 V, por baixo
        ("VPP", B, 0.8, [(83.7, 78.4), (83.7, 79.37), (89.6, 79.37), (90.2, 79.97), (93.6, 79.97)]),
        ("VPP", F, 0.8, [(93.6, 80.31), (94.03, 80.31)]),
    ]
    x = 3.3 + 4.045  # coluna de terminais do USB-C
    out += [
        ("DM_C", F, 0.2, [(x, 19.25), (x - 1.2, 19.25), (x - 1.2, 20.25), (x, 20.25)]),
        ("DP_C", F, 0.2, [(x, 19.75), (x + 1.1, 19.75), (x + 1.3, 19.55), (x + 1.7, 19.55)]),
        ("DP_C", F, 0.2, [(x, 20.75), (x + 1.1, 20.75), (x + 1.3, 20.95), (x + 1.7, 20.95)]),
        ("DP_C", B, 0.2, [(x + 1.7, 19.55), (x + 1.7, 20.95)]),
        ("VBUS", F, 0.4, [(x, 17.55), (x + 3.0, 17.55)]),
        ("VBUS", F, 0.4, [(x, 22.45), (x + 3.0, 22.45)]),
        ("VBUS", B, 0.5, [(x + 3.0, 17.55), (x + 3.0, 22.45)]),
    ]
    return out


def fixed_vias():
    x = 3.3 + 4.045
    return [("DP_C", x + 1.7, 19.55, 0.6, 0.3), ("DP_C", x + 1.7, 20.95, 0.6, 0.3),
            (c.V12, 15.55, 82.8, 0.8, 0.4), (c.V12, 15.55, 84.0, 0.8, 0.4),
            ("VPP", 83.7, 78.4, 0.8, 0.4), ("VPP", 83.7, 79.37, 0.8, 0.4),
            ("VPP", 93.6, 80.2, 0.8, 0.4), (c.V12, 91.6, 61.6, 0.8, 0.4), (c.V12, 91.6, 62.6, 0.8, 0.4),
            ("VBUS", x + 3.0, 17.55, 0.8, 0.4), ("VBUS", x + 3.0, 22.45, 0.8, 0.4)]


def zone(b, net, layer, prio=0):
    z = pcbnew.ZONE(b)
    z.SetLayer(layer); z.SetNet(net)
    o = z.Outline(); o.NewOutline()
    m = 0.5
    for x, y in ((m, m), (c.W - m, m), (c.W - m, c.H - m), (m, c.H - m)):
        o.Append(MM(x + OX), MM(y + OY))
    z.SetLocalClearance(MM(0.2)); z.SetMinThickness(MM(0.2))
    z.SetThermalReliefGap(MM(0.25)); z.SetThermalReliefSpokeWidth(MM(0.35))
    z.SetPadConnection(pcbnew.ZONE_CONNECTION_THERMAL)
    z.SetAssignedPriority(prio)
    b.Add(z)
    return z


def antena(b):
    """Área sem cobre nas quatro camadas em volta da antena. A peça do KiCad 7 esquece a camada In2."""
    z = pcbnew.ZONE(b)
    z.SetIsRuleArea(True)
    ls = pcbnew.LSET()
    for l in (pcbnew.F_Cu, pcbnew.In1_Cu, pcbnew.In2_Cu, pcbnew.B_Cu):
        ls.AddLayer(l)
    z.SetLayerSet(ls)
    z.SetDoNotAllowTracks(True); z.SetDoNotAllowVias(True); z.SetDoNotAllowCopperPour(True)
    z.SetDoNotAllowPads(False); z.SetDoNotAllowFootprints(False)
    o = z.Outline(); o.NewOutline()
    xa, xb, ya = RECORTE
    for x, y in ((xa - 1, -1), (xb + 1, -1), (xb + 1, ya + 0.3), (xa - 1, ya + 0.3)):
        o.Append(MM(x + OX), MM(y + OY))
    b.Add(z)


if __name__ == "__main__":
    board, _ = build()
    pcbnew.SaveBoard(sys.argv[1], board)
