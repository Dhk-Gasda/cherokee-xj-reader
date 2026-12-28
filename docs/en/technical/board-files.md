# Board files: factory data and how to regenerate them

**Experimental board, never built or tested. Building it is at your own risk: [read this first](../../../placa-0.2/READ-BEFORE-BUILDING.md).**

## Factory data for board 0.2

Translation of `placa-0.2/fabricacao/dados-para-a-fabrica.txt`.

- **Board:** 120 × 86 mm, 4 layers, FR-4, 1.6 mm, with a 48 × 6.3 mm cutout on the top edge, under the antenna.
- **Copper:** 1 oz (35 µm) on the outer layers and 0.5 oz (17.5 µm) on the inner ones.
- **Layer order:** F_Cu (signals), In1_Cu (GND), In2_Cu (3.3 V), B_Cu (signals).
- **Finish:** ENIG. Green mask, white silkscreen.
- **Minimums:** 0.2 mm trace, 0.15 mm clearance, 0.2 mm drill (only under U2, U3, U6 and U13).
- **Electrical test of all connections:** yes.
- **Assembly:** all parts on the top side. J1, J2 and the tabs of J3 go through the board.
- **Positions:** measured from the lower left corner of the board. J1 and J2 are given by the part's center.
- **Alignment marks:** FD1, FD2 and FD3.
- **Rotation:** check it in the assembly preview.
- **DO NOT POPULATE** the 14 parts of the PCI network, marked as such in the schematic and absent from the parts list and positions.
- **Resistors, capacitors and LEDs:** the assembler may choose the manufacturer part number, within the specification in the list.

## Regenerating the board

You need KiCad 7.0.11 with its Python module `pcbnew`. In `placa-0.2/fonte`, run in this order:

1. `python3 esquema.py leitor-novo.kicad_sch`
2. `python3 placa.py sem-trilhas.kicad_pcb`
3. `python3 finalizar.py sem-trilhas.kicad_pcb trilhas.ses leitor-novo.kicad_pcb verificacao.txt`
4. `python3 verificar.py leitor-novo.kicad_sch leitor-novo.kicad_pcb`
5. `sh fabricar.sh leitor-novo.kicad_pcb fabricacao`

`circuito.py` is the single source: parts, connections and positions. `leitor.pretty` holds the D1 footprint, drawn from Vishay's sheet. `trilhas.ses` holds the traces routed by Freerouting. If a part changes place or connection, the traces must be routed again: export the DSN, keep the inner layers out of the routing (`use_layer F.Cu B.Cu` in the class) and save a new `trilhas.ses`.
