"""Lê do KiCad o tamanho e os terminais de cada peça, nas 4 rotações e nas 2 faces, e monta os grupos rígidos."""
import os
import pcbnew
import circuito as c

LIB = "/usr/share/kicad/footprints/"
AQUI = os.path.dirname(os.path.abspath(__file__)) + "/"
MM = pcbnew.FromMM
P = {p["ref"]: p for p in c.PARTS}
FOLGA = 0.18  # espaço extra em volta de cada peça solta, para as trilhas e vias
_B = pcbnew.BOARD()  # as peças precisam de uma placa para virar de face


def footprint(p):
    lib, name = p["fp"].split(":")
    f = pcbnew.FootprintLoad((AQUI if lib == "leitor" else LIB) + lib + ".pretty", name)
    f.SetFPID(pcbnew.LIB_ID(lib, name))
    f.SetReference(p["ref"]); f.SetValue(p["value"])
    return f


def busca(tipo, valor, *redes):
    """Nome da peça com este valor ligada a estas redes."""
    r = [p["ref"] for p in c.PARTS if p["prefix"] == tipo and p["value"].startswith(valor) and set(redes) <= set(p["pins"].values())]
    assert r, (tipo, valor, redes)
    return r


def redutor(tag, vin, vout):
    sw, fb = f"SW_{tag}", f"FB_{tag}"
    u = busca("U", "LMR14010A", sw)[0]
    n = int(u[1:])
    cin = {"5V": "C5", "VBB": "C19"}[tag]
    cout = {"5V": "C6", "VBB": "C20"}[tag]
    assert set(P[cin]["pins"].values()) == {vin, c.GND} and set(P[cout]["pins"].values()) == {vout, c.GND}
    return {u: (0, 0, 0), busca("C", "100n", sw)[0]: (0, -2.6, 0), busca("D", "SS36", sw)[0]: (6.0, -1.5, 0), cin: (5.4, 1.95, 0),
            busca("L", "22uH", sw)[0]: (4.6, -6.6, 0), cout: (10.4, -6.6, 90),
            busca("R", "", vout, fb)[0]: (-3.0, 1.5, 0), busca("R", "10k", c.GND, fb)[0]: (-3.0, 0.3, 0),
            busca("R", "100k", f"SHDN_{tag}", vin)[0]: (0.6, 2.7, 0)}


GRUPOS = [
    redutor("5V", c.V12, "+6V"), redutor("VBB", "VPP", "VBB"),
    {"U4": (0, 0, 0), "L2": (0, -6.2, 0), "D7": (-5.9, -1.15, 0), "C15": (-5.0, 2.35, 0), "C16": (-5.0, 5.75, 0), "C17": (4.9, -0.4, 0),
     "R10": (-0.9, 2.6, 0), "R11": (-0.9, 3.8, 0), "C21": (4.9, 3.0, 0)},
    {"U2": (0, 0, 180), "C11": (2.3, 0, 90), "C12": (-2.3, 0, 90), "C7": (4.4, 0, 90), "C8": (-4.4, 0, 90)},
    {"U3": (0, 0, 180), "C13": (2.3, 0, 90), "C14": (-2.3, 0, 90), "C9": (4.4, 0, 90), "C10": (-4.4, 0, 90)},
]


def variantes(grupo):
    """8 variantes (face, rotação) do grupo: lista de (ref, dx, dy, ângulo), retângulos e terminais, em mm."""
    out = []
    zero = pcbnew.VECTOR2I(0, 0)
    for face in (0, 1):
        for rot in (0, 90, 180, 270):
            pos, rects, pads = [], [], []
            for ref, (x, y, a) in grupo.items():
                f = footprint(P[ref]); _B.Add(f)
                f.SetPosition(pcbnew.VECTOR2I(MM(x), MM(y))); f.SetOrientationDegrees(a)
                if face:
                    f.Flip(zero, True)
                f.Rotate(zero, pcbnew.EDA_ANGLE(rot, pcbnew.DEGREES_T))
                q = f.GetPosition()
                pos.append((ref, q.x / 1e6, q.y / 1e6, f.GetOrientationDegrees()))
                box = None
                for g in f.GraphicalItems():
                    if g.GetLayer() in (pcbnew.F_CrtYd, pcbnew.B_CrtYd):
                        b = g.GetBoundingBox(); b.Inflate(-g.GetWidth() // 2)
                        box = b if box is None else box
                        box.Merge(b)
                for p in f.Pads():
                    b = p.GetBoundingBox()
                    k = 0 if face == 0 else 1
                    furo = p.GetDrillSizeX() > 0
                    n = P[ref]["pins"].get(p.GetNumber(), "")
                    pads.append((ref, p.GetNumber(), n, p.GetPosition().x / 1e6, p.GetPosition().y / 1e6))
                    if furo:  # ocupa a outra face também
                        b.Inflate(MM(0.25))
                        rects.append((1 - k, b.GetX() / 1e6, b.GetY() / 1e6, b.GetRight() / 1e6, b.GetBottom() / 1e6))
                if ref == "U13":  # só o corpo e os terminais: a antena fica fora da placa
                    b = pcbnew.BOX2I(pcbnew.VECTOR2I(MM(-9.9), MM(-12.8)), pcbnew.VECTOR2I(MM(19.8), MM(26.3)))
                    box = b
                    q = f.GetPosition(); box.Move(q)
                if ref == "J1" or P[ref]["prefix"] == "H":
                    box = pcbnew.BOX2I(f.GetPosition(), pcbnew.VECTOR2I(0, 0))
                    for p in f.Pads():
                        b = p.GetBoundingBox(); b.Inflate(MM(0.35 if ref == "J1" else 0.6)); box.Merge(b) if box.GetWidth() else None
                        if not box.GetWidth():
                            box = b
                if box is not None:
                    m = MM(FOLGA) if len(grupo) == 1 and ref not in ("J1", "U13", "J3", "SW1", "SW2") else 0
                    box.Inflate(m)
                    rects.append((face, box.GetX() / 1e6, box.GetY() / 1e6, box.GetRight() / 1e6, box.GetBottom() / 1e6))
            for f in list(_B.GetFootprints()):
                _B.Delete(f)
            out.append((pos, rects, pads))
    return out
