"""Circuito do leitor novo, versão 0.2: cada peça com valor, encapsulamento, ligações e posição.

É a única fonte do projeto. O esquema, a placa e a lista de peças saem daqui.
Posições em mm, com origem no canto superior esquerdo da placa.
"""
from collections import defaultdict

W, H = 120.0, 86.0

FP = {
    "R": "Resistor_SMD:R_0603_1608Metric",
    "R1206": "Resistor_SMD:R_1206_3216Metric",
    "C": "Capacitor_SMD:C_0603_1608Metric",
    "C0805": "Capacitor_SMD:C_0805_2012Metric",
    "C1210": "Capacitor_SMD:C_1210_3225Metric",
    "CP": "Capacitor_SMD:CP_Elec_8x10.5",
    "L": "Inductor_SMD:L_Sunlord_SWPA6045S",
    "SMA": "Diode_SMD:D_SMA",
    "SMB": "Diode_SMD:D_SMB",
    "SOD123": "Diode_SMD:D_SOD-123",
    "SOD323": "Diode_SMD:D_SOD-323",
    "SOT23": "Package_TO_SOT_SMD:SOT-23",
    "SOT23-5": "Package_TO_SOT_SMD:SOT-23-5",
    "SOT23-6": "Package_TO_SOT_SMD:SOT-23-6",
    "TSOT23-6": "Package_TO_SOT_SMD:TSOT-23-6",
    "SOT363": "Package_TO_SOT_SMD:SOT-363_SC-70-6",
    "SOT89": "Package_TO_SOT_SMD:SOT-89-3",
    "SOT223": "Package_TO_SOT_SMD:SOT-223-3_TabPin2",
    "WSON6": "Package_SON:WSON-6-1EP_2x2mm_P0.65mm_EP1x1.6mm_ThermalVias",
    "LED": "LED_SMD:LED_0603_1608Metric",
    "PTC1812": "Fuse:Fuse_1812_4532Metric",
    "PTC1206": "Fuse:Fuse_1206_3216Metric",
    "PCM12": "Button_Switch_SMD:SW_SPDT_PCM12",
    "BTN": "Button_Switch_SMD:SW_SPST_TL3342",
    "USBC": "Connector_USB:USB_C_Receptacle_HRO_TYPE-C-31-M-12",
    "XH12": "Connector_JST:JST_XH_B12B-XH-A_1x12_P2.50mm_Vertical",
    "HDR4": "Connector_PinHeader_2.54mm:PinHeader_1x04_P2.54mm_Vertical",
    "ESP": "RF_Module:ESP32-S3-WROOM-1",
    "HOLE": "MountingHole:MountingHole_3.2mm_M3",
    "DO218": "leitor:D_DO-218AC_Vishay",
    "PTC2920": "Fuse:Fuse_2920_7451Metric",
    "HVSSOP8": "Package_SO:HVSSOP-8-1EP_3x3mm_P0.65mm_EP1.57x1.89mm_ThermalVias",
    "FID": "Fiducial:Fiducial_1mm_Mask2mm",
    "TP": "TestPoint:TestPoint_Pad_D1.5mm",
}

VERSAO = "0.2"
PARTS = []
NAO_MONTAR = False  # peças com lugar na placa, mas fora da montagem
_n = defaultdict(int)


def add(prefix, value, fp, pins, block, pos, rot=0, mpn="", names=None, note=""):
    _n[prefix] += 1
    ref = f"{prefix}{_n[prefix]}"
    PARTS.append(dict(ref=ref, prefix=prefix, value=value, fp=FP[fp], pins={str(k): v for k, v in pins.items()},
                      block=block, x=pos[0], y=pos[1], rot=rot, mpn=mpn, names=names or {}, note=note, dnp=NAO_MONTAR))
    return ref


def res(value, a, b, block, pos, rot=0, fp="R", mpn=""):
    return add("R", value, fp, {1: a, 2: b}, block, pos, rot, mpn or f"{value}{'' if '%' in value else ' 1%'} {fp.replace('R', '') or '0603'}")


def cap(value, a, b, block, pos, rot=0, fp="C"):
    return add("C", value, fp, {1: a, 2: b}, block, pos, rot, f"{value} X7R {fp.replace('C', '') or '0603'}")


def dio(value, k, a, fp, block, pos, rot=0, mpn=""):
    return add("D", value, fp, {1: k, 2: a}, block, pos, rot, mpn or value, {"1": "K", "2": "A"})


def dual_n(d1, g1, s1, d2, g2, s2, block, pos, rot=0):
    return add("Q", "DMN62D2UDW", "SOT363", {1: s1, 2: g1, 3: d2, 4: s2, 5: g2, 6: d1}, block, pos, rot,
               "DMN62D2UDW-7", {"1": "S1", "2": "G1", "3": "D2", "4": "S2", "5": "G2", "6": "D1"})


def pfet(value, g, s, d, block, pos, rot=0, mpn=""):
    return add("Q", value, "SOT23", {1: g, 2: s, 3: d}, block, pos, rot, mpn or value, {"1": "G", "2": "S", "3": "D"})


GND, V33, V5, V12, VHV = "GND", "+3V3", "+5V", "+12V", "+12V_GRAV"


def buck(vin, vout, rtop, tag, block, ox, oy, extra_out=None):
    """Redutor LMR14010A, valores da folha de dados (22 uH, 22 uF, 100 nF)."""
    p = lambda x, y: (ox + x, oy + y)
    sw, fb, cb, sd = f"SW_{tag}", f"FB_{tag}", f"CB_{tag}", f"SHDN_{tag}"
    add("U", "LMR14010A", "TSOT23-6", {1: cb, 2: GND, 3: fb, 4: sd, 5: vin, 6: sw}, block, p(0, 0), 0,
        "LMR14010ADDCR", {"1": "CB", "2": "GND", "3": "FB", "4": "SHDN", "5": "VIN", "6": "SW"})
    cap("100n 50V", cb, sw, block, p(0, -3.0))
    dio("SS36", sw, GND, "SMA", block, p(6.6, -1.4))
    cap("10u 50V", vin, GND, block, p(5.6, 2.2), 0, "C1210")
    add("L", "22uH", "L", {1: sw, 2: vout}, block, p(5.2, -6.9), 0, "SWPA6045S220MT")
    cap("22u 25V", vout, GND, block, p(11.6, -6.9), 90, "C1210")
    res(f"{rtop} 0.1%", vout, fb, block, p(-3.6, 2.2))
    res("10k 0.1%", GND, fb, block, p(-3.6, 0.5))
    res("100k", sd, vin, block, p(0.9, 3.2))


# ---------------------------------------------------------------- 1. Entrada de energia
B = "1. Entrada de energia"
J1NETS = ["BATT_IN", GND, GND, "CCD_P", "CCD_M", "PCI", "OBD7", "OBD15", "OBD6", "OBD9", "OBD12", "OBD14"]
OBDPIN = [16, 4, 5, 3, 11, 2, 7, 15, 6, 9, 12, 14]
J1X, J1Y = 45.0, 80.0
add("J", "Cabo OBD2", "XH12", {i + 1: n for i, n in enumerate(J1NETS)}, B, (J1X, J1Y), 0, "B12B-XH-A",
    {str(i + 1): f"OBD {p}" for i, p in enumerate(OBDPIN)})
# O protetor fica antes do fusível: no pior pico, a corrente dele não passa por F1 (limite de 10 A).
add("F", "0,75A 60V PTC", "PTC2920", {1: "BATT_F", 2: "BATT_IN"}, B, (36.5, 80.5), 0, "2920L075/60MR")
add("D", "SM5S24CA", "DO218", {1: "BATT_IN", 2: GND}, B, (40.5, 70.9), 0, "SM5S24CAHM3", {"1": "1", "2": "2"})
dio("SS36", "BATT_D", "BATT_F", "SMA", B, (27.5, 80.5), 0)
add("Q", "DMP6023LE", "SOT223", {1: "PG", 2: V12, 3: "BATT_D"}, B, (18.7, 79.4), 180, "DMP6023LE-13",
    {"1": "G", "2": "D", "3": "S"})
res("100k", "BATT_D", "PG", B, (27.0, 76.6))
cap("100n 50V", "BATT_D", "PG", B, (27.0, 74.9))
dio("BZT52C12", "BATT_D", "PG", "SOD123", B, (27.0, 72.8), 0, "BZT52C12")
res("10k", "PG", "PWR_SW", B, (23.0, 72.0), 90)
add("SW", "LIGA", "PCM12", {1: GND, 2: "PWR_SW"}, B, (2.5, 66.0), 270, "PCM12SMTR", {"1": "1", "2": "C"})
add("C", "100u 50V", "CP", {1: V12, 2: GND}, B, (11.0, 70.5), 90, "100u 50V eletrolitico 8x10,5 105C")
res("100k", "BATT_F", "VBAT_S", B, (28.2, 66.0))
res("10k", "VBAT_S", GND, B, (28.2, 67.7))
cap("100n 50V", "VBAT_S", GND, B, (28.2, 69.4))

# ---------------------------------------------------------------- 2. Fontes de 5 V e 3,3 V
B = "2. Fontes de 5 V e 3,3 V"
buck(V12, "+6V", "73.2k", "5V", B, 9.0, 58.5)
dio("SS36", "+6V_D", "+6V", "SMA", B, (20.4, 45.0), 90)
cap("10u 50V", "+6V_D", GND, B, (15.4, 44.5), 90, "C1210")
add("U", "TLV76750", "WSON6", {1: V5, 2: V5, 3: GND, 4: "+6V_D", 5: GND, 6: "+6V_D", 7: GND}, B, (10.0, 44.5), 180,
    "TLV76750DRVR", {"1": "OUT", "2": "SNS", "3": "GND", "4": "EN", "5": "GND", "6": "IN", "7": "PAD"})
dio("SS36", "+6V_D", V5, "SMA", B, (9.6, 40.4), 0)
cap("22u 25V", V5, GND, B, (4.5, 44.5), 90, "C1210")
add("U", "TLV76733", "WSON6", {1: V33, 2: V33, 3: GND, 4: V5, 5: GND, 6: V5, 7: GND}, B, (10.0, 34.5), 180,
    "TLV76733DRVR", {"1": "OUT", "2": "SNS", "3": "GND", "4": "EN", "5": "GND", "6": "IN", "7": "PAD"})
cap("10u 50V", V5, GND, B, (15.4, 34.5), 90, "C1210")
cap("22u 25V", V33, GND, B, (4.5, 34.5), 90, "C1210")
for net, x, y in (("+6V_D", 12.6, 44.5), (V5, 7.4, 44.5), (V5, 12.6, 34.5), (V33, 7.4, 34.5)):
    cap("100n 50V", net, GND, B, (x, y), 90)
add("LED", "verde", "LED", {1: GND, 2: "LED_P"}, B, (20.5, 36.0), 0, "LED 0603 verde", {"1": "K", "2": "A"})
res("4.7k", V33, "LED_P", B, (20.5, 33.8))

# ---------------------------------------------------------------- 3. Tensoes de gravacao
B = "3. Tensões de gravação (20 V e 12 V)"
ox, oy = 92.0, 78.0
add("U", "LGS6302", "SOT23-5", {1: "SW_VPP", 2: GND, 3: "FB_VPP", 4: "ARM", 5: VHV}, B, (ox, oy), 0, "LGS6302B5",
    {"1": "SW", "2": "GND", "3": "FB", "4": "EN", "5": "VIN"})
add("L", "10uH", "L", {1: "SW_VPP", 2: VHV}, B, (ox, oy - 6.8), 0, "SWPA6045S100MT")
dio("SS36", "VPP", "SW_VPP", "SMA", B, (ox - 6.3, oy - 1.15))
cap("10u 50V", "VPP", GND, B, (ox - 5.6, oy + 2.3), 0, "C1210")
cap("10u 50V", "VPP", GND, B, (ox - 5.6, oy + 5.6), 0, "C1210")
cap("10u 50V", VHV, GND, B, (ox + 5.1, oy - 0.6), 0, "C1210")
res("110k 0.1%", "VPP", "FB_VPP", B, (ox - 0.6, oy + 3.2))
res("6.8k 0.1%", GND, "FB_VPP", B, (ox - 0.6, oy + 5.0))
buck("VPP", "VBB", "158k", "VBB", B, 104.8, 77.4)
cap("10u 50V", "VPP", GND, B, (ox + 4.4, oy + 3.2), 0, "C1210")
for net, sense, y in (("VBB", "VBB_S", 65.0), ("VPP", "VPP_S", 62.8)):
    res("100k", net, sense, B, (99.0, y))
    res("10k", sense, GND, B, (102.4, y))
    cap("100n 50V", sense, GND, B, (105.8, y))
# Entrada da gravação: sem ARM, os trilhos de 12 V e 20 V ficam sem tensão. Com ARM, limite de
# 2000/3,9k = 0,51 A e desligamento travado depois de uns 30 ms em curto (C de 100 nF no DELAY).
add("U", "TPS1H200A", "HVSSOP8", {1: "ARM", 2: GND, 4: "CL_HV", 5: "DLY_HV", 6: GND, 7: VHV, 8: V12, 9: GND}, B,
    (88.0, 64.5), 0, "TPS1H200AQDGNRQ1", {"1": "IN", "2": "DIAG_EN", "3": "FAULT#", "4": "CL", "5": "DELAY", "6": "GND",
                                          "7": "OUT", "8": "VS", "9": "PAD"})
res("3.9k", "CL_HV", GND, B, (83.2, 65.5))
cap("100n 50V", "DLY_HV", GND, B, (88.0, 67.2))
cap("100n 50V", V12, GND, B, (94.4, 62.6))
# Trava: PROG_EN só vira ARM se o programa ficar alternando o pino a 10 kHz ou mais (bomba de carga). Pino parado em
# qualquer nível, chip travado ou reiniciando, ou chave GRAVAR desligada: ARM cai para zero.
cap("100n 50V", "PROG_EN", "ARM_AC", B, (104.4, 57.4))
add("D", "BAT54S", "SOT23", {1: GND, 2: "ARM_DC", 3: "ARM_AC"}, B, (108.0, 57.4), 0, "BAT54S",
    {"1": "A1", "2": "K2", "3": "K1/A2"})
cap("1u 25V", "ARM_DC", GND, B, (111.8, 57.0))
res("100k", "ARM_DC", GND, B, (111.8, 58.8))
add("SW", "GRAVAR", "PCM12", {1: "ARM_DC", 2: "ARM", 3: "GRV_OFF"}, B, (117.5, 58.0), 90, "PCM12SMTR",
    {"1": "1", "2": "C", "3": "3"})
res("10k", "ARM", GND, B, (111.8, 60.6))
# Leitura da chave pelo IO18: nível alto = GRAVAR ligada. Os valores altos não conseguem acionar o ARM.
res("1M", V33, "GRV_OFF", B, (107.6, 60.6))
res("220k", "GRV_OFF", "GRV_S", B, (104.2, 60.6))

# ---------------------------------------------------------------- 4. Rede CCD
B = "4. Rede CCD (pinos 3 e 11)"
res("100k", "CCD_M", "CCD_INP", B, (42.0, 57.5), 0)
res("100k", "CCD_P", "CCD_INM", B, (42.0, 59.3), 0)
cap("22p 50V", "CCD_INP", "CCD_INM", B, (45.4, 58.4), 90)
res("4.3M", V5, "CCD_INP", B, (42.0, 55.7), 0)
res("10M", "CCD_RX", "CCD_INP", B, (45.4, 55.0), 0)
add("U", "TLV1701", "SOT23-5", {1: "CCD_INP", 2: GND, 3: "CCD_INM", 4: "CCD_RX", 5: V5}, B, (49.0, 58.0), 0,
    "TLV1701AIDBVR", {"1": "IN+", "2": "V-", "3": "IN-", "4": "OUT", "5": "V+"})
cap("100n 50V", V5, GND, B, (49.0, 55.4))
res("4.7k", V33, "CCD_RX", B, (53.4, 59.0))
res("4.7k", V33, "CCD_TX", B, (28.0, 52.0))
add("U", "74AHCT1G125", "SOT23-5", {1: GND, 2: "CCD_TX", 3: GND, 4: "CCD_GP0", 5: V5}, B, (28.0, 55.0), 0,
    "SN74AHCT1G125DBVR", {"1": "OE#", "2": "A", "3": "GND", "4": "Y", "5": "VCC"})
add("U", "74AHCT1G04", "SOT23-5", {2: "CCD_TX", 3: GND, 4: "CCD_GN0", 5: V5}, B, (28.0, 60.0), 0,
    "SN74AHCT1G04DBVR", {"2": "A", "3": "GND", "4": "Y", "5": "VCC"})
cap("100n 50V", V5, GND, B, (31.8, 53.0))
cap("100n 50V", V5, GND, B, (31.8, 58.0))
res("100", "CCD_GP0", "CCD_GP", B, (31.8, 55.6))
res("100", "CCD_GN0", "CCD_GN", B, (31.8, 60.6))
pfet("AO3401A", "CCD_GP", V5, "CCD_DP", B, (36.0, 55.0))
# O diodo impede que a rede alimente os 5 V da placa desligada, pelo diodo interno do transistor
dio("1N4148W", "CCD_DK", "CCD_DP", "SOD123", B, (36.4, 51.4), 0, "1N4148W")
res("360", "CCD_DK", "CCD_P", B, (36.0, 58.0), 0, "R1206")
res("360", "CCD_DM", "CCD_M", B, (36.0, 60.8), 0, "R1206")
dual_n("CCD_DM", "CCD_GN", GND, "LPU_N", "L_PU", GND, B, (36.0, 63.6))
res("10k", "L_PU", GND, B, (32.0, 64.0))

# ---------------------------------------------------------------- 5. Rede PCI
B = "5. Rede PCI (pino 2)"
# A XJ 98 não usa esta rede: as peças têm lugar na placa, mas não são montadas (poupa cerca de 5 mA).
NAO_MONTAR = True
add("U", "LM317L", "SOT89", {1: "ADJ_7V5", 2: "+7V5", 3: V12}, B, (28.0, 45.0), 0, "LM317LIPK",
    {"1": "ADJ", "2": "OUT", "3": "IN"})
cap("100n 50V", V12, GND, B, (24.2, 48.4))
res("240", "+7V5", "ADJ_7V5", B, (28.0, 41.6))
res("1.2k", "ADJ_7V5", GND, B, (24.4, 41.6))
cap("10u 50V", "+7V5", GND, B, (33.4, 45.0), 90, "C1210")
add("U", "TLV1701", "SOT23-5", {1: "PCI_INP", 2: GND, 3: "PCI_TH", 4: "PCI_RX", 5: "+7V5"}, B, (40.0, 45.5), 0,
    "TLV1701AIDBVR", {"1": "IN+", "2": "V-", "3": "IN-", "4": "OUT", "5": "V+"})
cap("100n 50V", "+7V5", GND, B, (40.0, 42.9))
res("10k", "PCI", "PCI_INP", B, (36.8, 42.0), 90)
res("4.7k", V5, "PCI_TH", B, (36.2, 48.6), 0)
res("10k", "PCI_TH", GND, B, (40.4, 48.6), 0)
pfet("AO3401A", "PCI_G", "+7V5", "PCI_D", B, (48.0, 45.5))
res("1k", "+7V5", "PCI_G", B, (48.0, 42.9))
dio("1N4148W", "PCI", "PCI_D", "SOD123", B, (52.6, 45.2), 180, "1N4148W")
res("10k", "PCI", GND, B, (52.0, 48.0))
NAO_MONTAR = False
res("4.7k", V33, "PCI_RX", B, (43.6, 46.6), 0)
res("10k", "PCI_TX", GND, B, (44.0, 50.8))

# ---------------------------------------------------------------- 6. Linhas SCI e K
B = "6. Linhas SCI e OBD (pinos 6, 7, 9, 12, 14 e 15)"
sci = [(("OBD7", "SCI7"), ("OBD15", "SCI15")), (("OBD6", "SCI6"), ("OBD9", "SCI9")),
       (("OBD12", "SCI12"), ("OBD14", "SCI14"))]
for i, (a, b) in enumerate(sci):
    cx, cy = 64.0, 38.0 + 6.4 * i
    if i:
        dual_n(a[0], V33, a[1] + "_L", b[0], V33, b[1] + "_L", B, (cx, cy))
    else:  # o pino 7 usa o comparador; a metade livre do transistor fica no GND
        dual_n(GND, GND, GND, b[0], V33, b[1] + "_L", B, (cx, cy))
    for (hv, lv), s in ((a, -1), (b, 1)):
        yy = cy + s * 2.0
        if hv != "OBD7":
            res("4.7k", V33, lv + "_L", B, (cx - 3.6, yy))
            res("100", lv, lv + "_L", B, (cx - 6.8, yy))
        if hv in ("OBD7", "OBD15"):
            dio("SS36", hv + "_K", "PU5", "SMA", B, (cx + 9.5, cy + s * 1.8), 180)
            res("1k", hv + "_K", hv, B, (cx + 3.6, yy))
        else:
            res("4.7k", "PU5", hv, B, (cx + 3.6, yy))
pfet("AO3401A", "PU5_G", V5, "PU5_D", B, (73.0, 44.0))
dio("MBR0540", "PU5", "PU5_D", "SOD123", B, (77.2, 44.2), 90, "MBR0540T1G")
res("10k", V5, "PU5_G", B, (73.0, 47.0))
dual_n("PU5_G", "PU5_EN", GND, "PCI_G", "PCI_TX", GND, B, (73.0, 50.2))
res("10k", "PU5_EN", GND, B, (76.8, 49.6))
# Linha K (pino 7) e linha L (pino 15) do OBD-II ISO 9141-2
dual_n("OBD7", "K_TX", GND, "OBD15", "L_TX", GND, B, (62.0, 60.0))
res("10k", "K_TX", GND, B, (58.4, 59.0))
res("10k", "L_TX", GND, B, (65.6, 61.0))
pfet("SI2309CDS", "KPU_G", V12, "KPU_D", B, (73.0, 57.3), 0, "SI2309CDS-T1-GE3")
res("10k", V12, "KPU_G", B, (73.0, 54.6))
res("10k", "KPU_G", "KPU_N", B, (68.4, 56.6))
dual_n("KPU_N", "K_PU", GND, "PROG_RTN", "ARM", GND, B, (69.0, 60.0))
res("10k", "K_PU", GND, B, (65.2, 57.4))
dio("1N4007W", "KPU_K", "KPU_D", "SOD123", B, (77.4, 57.3), 180, "1N4007W")
res("1k", "KPU_K", "OBD7", B, (74.0, 60.8), 0, "R1206")
res("1k", "KPU_K", "OBD7", B, (74.0, 63.4), 0, "R1206")
# Receptor do pino 7. Divisor por 4 e limiar que muda com o modo: cerca de metade da bateria com a linha K
# ligada (K_PU) e cerca de 2 V na SCI de 5 V.
res("100k", "OBD7", "K_INP", B, (52.8, 34.4))
res("33k", "K_INP", GND, B, (52.8, 36.1))
cap("47p 50V", "K_INP", GND, B, (52.8, 37.8))
res("330k", "KPU_D", "K_TH", B, (52.8, 39.5))
res("270k", V5, "K_TH", B, (44.8, 39.5))
res("30k", "K_TH", GND, B, (44.8, 37.8))
add("U", "TLV1701", "SOT23-5", {1: "K_INP", 2: GND, 3: "K_TH", 4: "SCI7", 5: V5}, B, (48.8, 36.6), 0,
    "TLV1701AIDBVR", {"1": "IN+", "2": "V-", "3": "IN-", "4": "OUT", "5": "V+"})
res("4.7k", V33, "SCI7", B, (44.8, 36.1))
res("1M", "SCI7", "K_INP", B, (52.8, 32.7))
cap("100n 50V", V5, GND, B, (48.8, 33.9))
# Linha L: 500 ohms para a bateria, com chave própria (IO6), separada da linha K
pfet("SI2309CDS", "LPU_G", V12, "LPU_D", B, (46.0, 62.2), 0, "SI2309CDS-T1-GE3")
res("10k", V12, "LPU_G", B, (42.0, 61.8))
res("10k", "LPU_G", "LPU_N", B, (42.0, 63.6))
dio("1N4007W", "LPU_K", "LPU_D", "SOD123", B, (51.2, 61.1), 180, "1N4007W")
res("1k", "LPU_K", "OBD15", B, (50.4, 63.5), 0, "R1206")
res("1k", "LPU_K", "OBD15", B, (55.2, 63.5), 0, "R1206")

# ---------------------------------------------------------------- 7. Chaves de gravacao
B = "7. Chaves de 12 V e 20 V para as linhas SCI"
for i, line in enumerate(("6", "9", "12", "14")):
    cx, cy = 88.0 + 18.6 * (i % 2), 36.5 + 9.6 * (i // 2)
    g1, g2 = f"HV12_{line}", f"HV20_{line}"
    dual_n(f"N12_{line}", g1, "PROG_RTN", f"N20_{line}", g2, "PROG_RTN", B, (cx, cy))
    res("10k", g1, GND, B, (cx, cy - 2.2))
    res("10k", g2, GND, B, (cx, cy + 2.2))
    for rail, tag, s in (("VBB", "12", 1), ("VPP", "20", -1)):
        gate = f"P{tag}_{line}"
        res("10k", f"N{tag}_{line}", gate, B, (cx + s * 3.5, cy - s * 1.8), 0 if s > 0 else 180)
        res("10k", rail, gate, B, (cx + s * 3.5, cy), 0 if s > 0 else 180)
        pfet("SI2309CDS", gate, rail, f"D{tag}_{line}", B, (cx + s * 7.1, cy), 0 if s > 0 else 180, "SI2309CDS-T1-GE3")
        dio("1N4007W", f"OBD{line}", f"D{tag}_{line}", "SOD123", B, (cx + s * 6.2, cy + s * 3.1), 0 if s > 0 else 180,
            "1N4007W")

# ---------------------------------------------------------------- 8. Protecao no conector
B = "8. Proteção junto ao conector"
for i, net in enumerate(J1NETS):
    if net in ("BATT_IN", GND):
        continue
    x = J1X + 2.5 * i
    add("D", "SD24C", "SOD323", {1: net, 2: GND}, B, (x, 73.2), 270, "SD24C-01FTG", {"1": "1", "2": "2"})
    cap("220p 50V", net, GND, B, (x, 69.4), 270)

# ---------------------------------------------------------------- 9. Chip principal
B = "9. Chip principal (ESP32-S3)"
ESP = {1: GND, 2: V33, 3: "EN", 40: GND, 41: GND, 27: "BOOT", 13: "USB_M", 14: "USB_P", 36: "RXD0", 37: "TXD0"}
IO = {4: "IO4", 5: "IO5", 6: "IO6", 7: "IO7", 8: "IO15", 9: "IO16", 10: "IO17", 11: "IO18", 12: "IO8", 15: "IO3",
      16: "IO46", 17: "IO9", 18: "IO10", 19: "IO11", 20: "IO12", 21: "IO13", 22: "IO14", 23: "IO21", 24: "IO47",
      25: "IO48", 26: "IO45", 28: "IO35", 29: "IO36", 30: "IO37", 31: "IO38", 32: "IO39", 33: "IO40", 34: "IO41",
      35: "IO42", 38: "IO2", 39: "IO1"}
# IO3, IO45 e IO46 definem o modo de partida: so recebem sinais com resistor para GND.
# IO18 pode soltar um pulso alto ao ligar (guia da Espressif): so le a chave, atras de 220k.
GPIO = {
    "IO1": "VBB_S", "IO2": "VPP_S", "IO4": "VBAT_S",
    "IO5": "CCD_TX", "IO6": "L_PU", "IO7": "CCD_RX", "IO15": "PCI_TX", "IO16": "PCI_RX", "IO17": "LED_A",
    "IO18": "GRV_S", "IO8": "PU5_EN",
    "IO3": "K_PU", "IO46": "K_TX", "IO45": "L_TX",
    "IO9": "SCI7", "IO10": "SCI15", "IO11": "SCI6", "IO12": "SCI9", "IO13": "SCI12", "IO14": "SCI14",
    "IO21": "HV20_6", "IO47": "HV12_6", "IO48": "HV20_12", "IO35": "HV12_12", "IO36": "HV20_9", "IO37": "HV12_9",
    "IO38": "PROG_EN", "IO39": "HV12_14", "IO40": "HV20_14", "IO41": "LED_B", "IO42": "LED_C",
}
for pad, io in IO.items():
    if GPIO[io]:
        ESP[pad] = GPIO[io]
names = {"1": "GND", "2": "3V3", "3": "EN", "27": "IO0", "13": "IO19", "14": "IO20", "36": "IO44", "37": "IO43",
         "40": "GND", "41": "GND"}
names.update({str(k): v for k, v in IO.items()})
add("U", "ESP32-S3-WROOM-1-N8", "ESP", ESP, B, (62.0, 12.9), 0, "ESP32-S3-WROOM-1-N8", names)
cap("22u 25V", V33, GND, B, (46.5, 9.0), 90, "C1210")
cap("100n 50V", V33, GND, B, (49.8, 9.4), 90)
res("10k", V33, "EN", B, (46.0, 12.8))
cap("1u 25V", "EN", GND, B, (42.6, 12.8))
add("SW", "RESET", "BTN", {1: "EN", 2: GND}, B, (36.0, 12.0), 0, "TL3342F160QG", {"1": "1", "2": "2"})
res("10k", V33, "BOOT", B, (75.4, 21.6))
add("SW", "BOOT", "BTN", {1: "BOOT", 2: GND}, B, (81.5, 22.0), 0, "TL3342F160QG", {"1": "1", "2": "2"})
add("J", "Serial", "HDR4", {1: V33, 2: "TXD0", 3: "RXD0", 4: GND}, B, (116.0, 26.0), 180, "Barra de pinos 1x4 2,54 mm",
    {"1": "3V3", "2": "TX", "3": "RX", "4": "GND"})
for i, (net, color) in enumerate((("LED_A", "azul"), ("LED_B", "amarelo"), ("LED_C", "vermelho"))):
    add("LED", color, "LED", {1: GND, 2: net + "A"}, B, (24.0, 5.0 + 3.0 * i), 180, f"LED 0603 {color}", {"1": "K", "2": "A"})
    res("1k", net, net + "A", B, (28.0, 5.0 + 3.0 * i), 180)

# ---------------------------------------------------------------- 10. USB-C
B = "10. USB-C"
usb = {"A1": GND, "A12": GND, "B1": GND, "B12": GND, "A4": "VBUS", "A9": "VBUS", "B4": "VBUS", "B9": "VBUS",
       "A5": "CC1", "B5": "CC2", "A6": "DP_C", "B6": "DP_C", "A7": "DM_C", "B7": "DM_C", "S1": GND}
add("J", "USB-C", "USBC", usb, B, (3.3, 20.0), 270, "TYPE-C-31-M-12",
    {"A5": "CC1", "B5": "CC2", "A6": "D+", "B6": "D+", "A7": "D-", "B7": "D-", "S1": "SHIELD", "A4": "VBUS",
     "A9": "VBUS", "B4": "VBUS", "B9": "VBUS", "A1": "GND", "A12": "GND", "B1": "GND", "B12": "GND", "A8": "SBU1",
     "B8": "SBU2"})
res("5.1k", "CC1", GND, B, (12.6, 16.0))
res("5.1k", "CC2", GND, B, (12.6, 24.0))
add("U", "USBLC6-2SC6", "SOT23-6", {1: "DP_C", 2: GND, 3: "DM_C", 4: "DM_R", 5: "VBUS", 6: "DP_R"}, B, (17.0, 20.0), 0,
    "USBLC6-2SC6", {"1": "IO1", "2": "GND", "3": "IO2", "4": "IO2", "5": "VBUS", "6": "IO1"})
res("22", "DP_R", "USB_P", B, (22.0, 19.0))
res("22", "DM_R", "USB_M", B, (22.0, 21.0))
add("F", "0,5A PTC", "PTC1206", {1: "VBUS", 2: "VBUS_F"}, B, (15.0, 27.5), 0, "PTC 1206 0,5 A 13,2 V")
dio("SS36", V5, "VBUS_F", "SMA", B, (22.0, 27.5), 180)
cap("10u 50V", "VBUS", GND, B, (9.4, 28.6), 90, "C1210")

# ---------------------------------------------------------------- 11. Pontos de teste e furos
B = "11. Pontos de teste"
TESTE = [(V12, 27.0, 33.0), ("+6V", 30.3, 33.0), (V5, 33.6, 33.0), (V33, 36.9, 33.0), ("+7V5", 40.2, 33.0),
         (GND, 43.5, 30.4), ("CCD_P", 52.5, 65.9), ("CCD_M", 55.0, 65.9), ("OBD7", 60.0, 65.9),
         ("OBD15", 62.5, 65.9), ("VPP", 97.17, 56.58), ("VBB", 114.3, 65.0)]
for net, x, y in TESTE:
    add("TP", net, "TP", {1: net}, B, (x, y), 0, "ponto de teste")
for x, y in ((9.5, 3.5), (W - 9.5, 3.5), (9.5, H - 3.0)):
    add("FD", "referencia", "FID", {}, B, (x, y), 0, "marca de alinhamento")
for x, y in ((3.8, 3.8), (W - 3.8, 3.8), (3.8, H - 3.8), (W - 3.8, H - 3.8)):
    add("H", "M3", "HOLE", {}, B, (x, y), 0, "furo M3")

POWER = {VHV, "BATT_IN", "BATT_F", "BATT_D", V12, "+6V", "+6V_D", V5, "VPP", "VBB", "VBUS", "VBUS_F", "SW_5V", "SW_VBB",
         "SW_VPP"}
