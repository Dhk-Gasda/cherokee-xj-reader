"""Circuito do leitor novo, versão 0.3: cada peça com valor, encapsulamento e ligações.

É a única fonte do circuito. O esquema, a placa e a lista de peças saem daqui. As posições ficam em posicoes.json,
geradas por posiciona.py. Os nomes das peças são os mesmos da 0.2: número que falta é peça retirada, e as peças
novas têm os números mais altos (bloco 12 no fim deste arquivo).
"""
from collections import defaultdict

W, H = 45.0, 65.0  # estimativa: o contorno final depende do espaço em volta da tomada OBD

FP = {
    "R": "Resistor_SMD:R_0402_1005Metric",
    "R1206": "Resistor_SMD:R_1206_3216Metric",
    "C": "Capacitor_SMD:C_0402_1005Metric",
    "C0603": "Capacitor_SMD:C_0603_1608Metric",
    "C1210": "Capacitor_SMD:C_1210_3225Metric",
    "CP": "Capacitor_SMD:CP_Elec_6.3x7.7",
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
    "SOT223": "Package_TO_SOT_SMD:SOT-223-3_TabPin2",
    "WSON6": "Package_SON:WSON-6-1EP_2x2mm_P0.65mm_EP1x1.6mm_ThermalVias",
    "LED": "LED_SMD:LED_0603_1608Metric",
    "PTC1812": "Fuse:Fuse_1812_4532Metric",
    "PTC1206": "Fuse:Fuse_1206_3216Metric",
    "PCM12": "leitor:SW_SPDT_PCM12_na_borda",
    "BTN": "Button_Switch_SMD:SW_SPST_B3U-1000P",
    "USBC": "leitor:USB_C_HRO_TYPE-C-31-M-12_na_borda",
    "OBD": "leitor:OBD2_J1962_Macho_90graus",
    "ESP": "leitor:ESP32-S3-WROOM-1_antena_fora",
    "HOLE": "MountingHole:MountingHole_2.2mm_M2",
    "DO218": "leitor:D_DO-218AC_Vishay",
    "PTC2920": "Fuse:Fuse_2920_7451Metric",
    "HVSSOP8": "Package_SO:HVSSOP-8-1EP_3x3mm_P0.65mm_EP1.57x1.89mm_ThermalVias",
    "FID": "Fiducial:Fiducial_0.5mm_Mask1mm",
    "TP": "TestPoint:TestPoint_Pad_D1.0mm",
}

VERSAO = "0.3"
PARTS = []
_n = defaultdict(int)


def add(prefix, value, fp, pins, block, mpn="", names=None, note=""):
    _n[prefix] += 1
    ref = f"{prefix}{_n[prefix]}"
    PARTS.append(dict(ref=ref, prefix=prefix, value=value, fp=FP[fp], pins={str(k): v for k, v in pins.items()},
                      block=block, mpn=mpn, names=names or {}, note=note))
    return ref


def retirada(prefix, n=1):
    """Pula o número de uma peça que existia na 0.2, para as outras manterem o nome."""
    _n[prefix] += n


def res(value, a, b, block, fp="R", mpn=""):
    return add("R", value, fp, {1: a, 2: b}, block, mpn or f"{value}{'' if '%' in value else ' 1%'} {fp.replace('R', '') or '0402'}")


def cap(value, a, b, block, fp="C"):
    return add("C", value, fp, {1: a, 2: b}, block, f"{value} X7R {fp.replace('C', '') or '0402'}")


def dio(value, k, a, fp, block, mpn=""):
    return add("D", value, fp, {1: k, 2: a}, block, mpn or value, {"1": "K", "2": "A"})


def dual_n(d1, g1, s1, d2, g2, s2, block):
    return add("Q", "DMN62D2UDW", "SOT363", {1: s1, 2: g1, 3: d2, 4: s2, 5: g2, 6: d1}, block,
               "DMN62D2UDW-7", {"1": "S1", "2": "G1", "3": "D2", "4": "S2", "5": "G2", "6": "D1"})


def pfet(value, g, s, d, block, mpn=""):
    return add("Q", value, "SOT23", {1: g, 2: s, 3: d}, block, mpn or value, {"1": "G", "2": "S", "3": "D"})


GND, V33, V5, V12, VHV = "GND", "+3V3", "+5V", "+12V", "+12V_GRAV"


def buck(vin, vout, rtop, tag, block):
    """Redutor LMR14010A, valores da folha de dados (22 uH, 22 uF, 100 nF)."""
    sw, fb, cb, sd = f"SW_{tag}", f"FB_{tag}", f"CB_{tag}", f"SHDN_{tag}"
    add("U", "LMR14010A", "TSOT23-6", {1: cb, 2: GND, 3: fb, 4: sd, 5: vin, 6: sw}, block,
        "LMR14010ADDCR", {"1": "CB", "2": "GND", "3": "FB", "4": "SHDN", "5": "VIN", "6": "SW"})
    cap("100n 50V", cb, sw, block)
    dio("SS36", sw, GND, "SMA", block)
    cap("10u 50V", vin, GND, block, "C1210")
    add("L", "22uH", "L", {1: sw, 2: vout}, block, "SWPA6045S220MT")
    cap("22u 25V", vout, GND, block, "C1210")
    res(f"{rtop} 0.1%", vout, fb, block)
    res("10k 0.1%", GND, fb, block)
    res("100k", sd, vin, block)


# ---------------------------------------------------------------- 1. Entrada de energia
B = "1. Entrada de energia"
OBD = {16: "BATT_IN", 4: GND, 5: GND, 3: "CCD_P", 11: "CCD_M", 7: "OBD7", 15: "OBD15", 6: "OBD6", 9: "OBD9", 12: "OBD12",
       14: "OBD14"}  # os pinos 1, 2 (PCI), 8, 10 e 13 ficam sem ligação
J1NETS = list(OBD.values())
add("J", "OBD2 macho", "OBD", OBD, B, "J1962 macho, 16 pinos, 90 graus, para placa (ver nota)",
    {str(k): f"OBD {k}" for k in range(1, 17)})
# O protetor fica antes do fusível: no pior pico, a corrente dele não passa por F1 (limite de 10 A).
add("F", "0,75A 60V PTC", "PTC2920", {1: "BATT_F", 2: "BATT_IN"}, B, "2920L075/60MR")
add("D", "SM5S24CA", "DO218", {1: "BATT_IN", 2: GND}, B, "SM5S24CAHM3", {"1": "1", "2": "2"})
dio("SS36", "BATT_D", "BATT_F", "SMA", B)
add("Q", "DMP6023LE", "SOT223", {1: "PG", 2: V12, 3: "BATT_D"}, B, "DMP6023LE-13",
    {"1": "G", "2": "D", "3": "S"})
res("100k", "BATT_D", "PG", B)
cap("100n 50V", "BATT_D", "PG", B)
dio("BZT52C12", "BATT_D", "PG", "SOD123", B, "BZT52C12")
res("10k", "PG", "PWR_SW", B)
add("SW", "LIGA", "PCM12", {1: GND, 2: "PWR_SW"}, B, "PCM12SMTR", {"1": "1", "2": "C"})
add("C", "33u 50V", "CP", {1: V12, 2: GND}, B, "EEH-ZC1H330XP, 33u 50V hibrido 6,3x7,7")
# Medida direto no pino 16, antes do fusível: a queda em F1 não entra na conta.
res("100k 0.1%", "BATT_IN", "VBAT_S", B)
res("10k 0.1%", "VBAT_S", GND, B)
cap("100n 50V", "VBAT_S", GND, B)

# ---------------------------------------------------------------- 2. Fontes de 5 V e 3,3 V
B = "2. Fontes de 5 V e 3,3 V"
buck(V12, "+6V", "73.2k", "5V", B)
dio("SS36", "+6V_D", "+6V", "SMA", B)
cap("10u 50V", "+6V_D", GND, B, "C1210")
add("U", "TLV76750", "WSON6", {1: V5, 2: V5, 3: GND, 4: "+6V_D", 5: GND, 6: "+6V_D", 7: GND}, B,
    "TLV76750DRVR", {"1": "OUT", "2": "SNS", "3": "GND", "4": "EN", "5": "GND", "6": "IN", "7": "PAD"})
dio("SS36", "+6V_D", V5, "SMA", B)
cap("22u 25V", V5, GND, B, "C1210")
add("U", "TLV76733", "WSON6", {1: V33, 2: V33, 3: GND, 4: V5, 5: GND, 6: V5, 7: GND}, B,
    "TLV76733DRVR", {"1": "OUT", "2": "SNS", "3": "GND", "4": "EN", "5": "GND", "6": "IN", "7": "PAD"})
cap("10u 50V", V5, GND, B, "C1210")
cap("22u 25V", V33, GND, B, "C1210")
for net in ("+6V_D", V5, V5, V33):
    cap("100n 50V", net, GND, B)
add("LED", "verde", "LED", {1: GND, 2: "LED_P"}, B, "LED 0603 verde", {"1": "K", "2": "A"})
res("4.7k", V33, "LED_P", B)

# ---------------------------------------------------------------- 3. Tensoes de gravacao
B = "3. Tensões de gravação (20 V e 12 V)"
add("U", "LGS6302", "SOT23-5", {1: "SW_VPP", 2: GND, 3: "FB_VPP", 4: "ARM", 5: VHV}, B, "LGS6302B5",
    {"1": "SW", "2": "GND", "3": "FB", "4": "EN", "5": "VIN"})
add("L", "10uH", "L", {1: "SW_VPP", 2: VHV}, B, "SWPA6045S100MT")
dio("SS36", "VPP", "SW_VPP", "SMA", B)
cap("10u 50V", "VPP", GND, B, "C1210")
cap("10u 50V", "VPP", GND, B, "C1210")
cap("10u 50V", VHV, GND, B, "C1210")
res("110k 0.1%", "VPP", "FB_VPP", B)
res("6.8k 0.1%", GND, "FB_VPP", B)
buck("VPP", "VBB", "158k", "VBB", B)
cap("10u 50V", "VPP", GND, B, "C1210")
for net, sense in (("VBB", "VBB_S"), ("VPP", "VPP_S")):
    res("100k", net, sense, B)
    res("10k", sense, GND, B)
    cap("100n 50V", sense, GND, B)
# Entrada da gravação: sem ARM, os trilhos de 12 V e 20 V ficam sem tensão. Com ARM, limite de
# 2000/3,9k = 0,51 A e desligamento travado depois de uns 30 ms em curto (C de 100 nF no DELAY).
add("U", "TPS1H200A", "HVSSOP8", {1: "ARM", 2: GND, 4: "CL_HV", 5: "DLY_HV", 6: GND, 7: VHV, 8: V12, 9: GND}, B,
    "TPS1H200AQDGNRQ1", {"1": "IN", "2": "DIAG_EN", "3": "FAULT#", "4": "CL", "5": "DELAY", "6": "GND", "7": "OUT", "8": "VS", "9": "PAD"})
res("3.9k", "CL_HV", GND, B)
cap("100n 50V", "DLY_HV", GND, B)
cap("100n 50V", V12, GND, B)
# Trava: PROG_EN só vira ARM se o programa ficar alternando o pino a 10 kHz ou mais (bomba de carga). Pino parado em
# qualquer nível, chip travado ou reiniciando, ou chave GRAVAR desligada: ARM cai para zero.
cap("100n 50V", "PROG_EN", "ARM_AC", B)
add("D", "BAT54S", "SOT23", {1: GND, 2: "ARM_DC", 3: "ARM_AC"}, B, "BAT54S",
    {"1": "A1", "2": "K2", "3": "K1/A2"})
cap("1u 25V", "ARM_DC", GND, B, "C0603")
res("100k", "ARM_DC", GND, B)
add("SW", "GRAVAR", "PCM12", {1: "ARM_DC", 2: "ARM", 3: "GRV_OFF"}, B, "PCM12SMTR",
    {"1": "1", "2": "C", "3": "3"})
res("10k", "ARM", GND, B)
# Leitura da chave pelo IO18: nível alto = GRAVAR ligada. Os valores altos não conseguem acionar o ARM.
# O mesmo nó libera o envio na CCD (bloco 4).
res("330k", V33, "GRV_OFF", B)
res("220k", "GRV_OFF", "GRV_S", B)

# ---------------------------------------------------------------- 4. Rede CCD
B = "4. Rede CCD (pinos 3 e 11)"
res("100k", "CCD_M", "CCD_INP", B)
res("100k", "CCD_P", "CCD_INM", B)
cap("47p 50V", "CCD_INP", "CCD_INM", B)  # 22 pF na 0.2: com ruído forte, perdia mais mensagens
res("4.3M", V5, "CCD_INP", B)
res("10M", "CCD_RX", "CCD_INP", B)
add("U", "TLV1701", "SOT23-5", {1: "CCD_INP", 2: GND, 3: "CCD_INM", 4: "CCD_RX", 5: V5}, B,
    "TLV1701AIDBVR", {"1": "IN+", "2": "V-", "3": "IN-", "4": "OUT", "5": "V+"})
cap("100n 50V", V5, GND, B)
res("4.7k", V33, "CCD_RX", B)
res("4.7k", V33, "CCD_TX", B)
# Envio: só com CCD_OFF em nível baixo. CCD_OFF fica preso nos 5 V por R112 e só desce com a chave GRAVAR ligada E os 3,3 V
# firmes há 0,2 s (Q26 e U15, no bloco 12). Com CCD_OFF alto, os dois transistores de envio ficam abertos.
add("U", "74AHCT1G32", "SOT23-5", {1: "CCD_TX", 2: "CCD_OFF", 3: GND, 4: "CCD_GP0", 5: V5}, B,
    "SN74AHCT1G32DBVR", {"1": "A", "2": "B", "3": "GND", "4": "Y", "5": "VCC"})
add("U", "74AHCT1G02", "SOT23-5", {1: "CCD_TX", 2: "CCD_OFF", 3: GND, 4: "CCD_GN0", 5: V5}, B,
    "SN74AHCT1G02DBVR", {"1": "A", "2": "B", "3": "GND", "4": "Y", "5": "VCC"})
cap("100n 50V", V5, GND, B)
cap("100n 50V", V5, GND, B)
res("100", "CCD_GP0", "CCD_GP", B)
res("100", "CCD_GN0", "CCD_GN", B)
pfet("AO3401A", "CCD_GP", V5, "CCD_DP", B)
# O diodo impede que a rede alimente os 5 V da placa desligada, pelo diodo interno do transistor
dio("1N4148W", "CCD_DK", "CCD_DP", "SOD123", B, "1N4148W")
res("360", "CCD_DK", "CCD_P", B, "R1206")
res("360", "CCD_DM", "CCD_M", B, "R1206")
dual_n("CCD_DM", "CCD_GN", GND, "LPU_N", "L_PU", GND, B)
res("10k", "L_PU", GND, B)

# ---------------------------------------------------------------- 5. Rede PCI
# Retirada na 0.3: a XJ 98 não usa esta rede, e as 16 peças ocupariam lugar à toa.
retirada("U", 2); retirada("C", 3); retirada("R", 9); retirada("Q"); retirada("D")

# ---------------------------------------------------------------- 6. Linhas SCI e K
B = "6. Linhas SCI e OBD (pinos 6, 7, 9, 12, 14 e 15)"
sci = [(("OBD7", "SCI7"), ("OBD15", "SCI15")), (("OBD6", "SCI6"), ("OBD9", "SCI9")),
       (("OBD12", "SCI12"), ("OBD14", "SCI14"))]
for i, (a, b) in enumerate(sci):
    if i:
        dual_n(a[0], V33, a[1] + "_L", b[0], V33, b[1] + "_L", B)
    else:  # o pino 7 usa o comparador; a metade livre do transistor fica no GND
        dual_n(GND, GND, GND, b[0], V33, b[1] + "_L", B)
    for hv, lv in (a, b):
        if hv != "OBD7":
            res("4.7k", V33, lv + "_L", B)
            res("100", lv, lv + "_L", B)
        if hv in ("OBD7", "OBD15"):
            dio("SS36", hv + "_K", "PU5", "SMA", B)
            res("1k", hv + "_K", hv, B)
        else:
            res("4.7k", hv + "_U", hv, B)
# Cada resistor de 5 V tem o seu diodo (D35 e D36, bloco 12): a tensão de gravação de um pino não volta para PU5 nem
# chega aos vizinhos, e o carro não alimenta os 5 V por dentro de Q8. D37 segura PU5 se um diodo falhar em curto.
pfet("AO3401A", "PU5_G", V5, "PU5", B)
retirada("D")
res("10k", V5, "PU5_G", B)
dual_n("PU5_G", "PU5_EN", GND, GND, GND, GND, B)
res("10k", "PU5_EN", GND, B)
# Linha K (pino 7) e linha L (pino 15) do OBD-II ISO 9141-2
dual_n("OBD7", "K_TX", GND, "OBD15", "L_TX", GND, B)
res("10k", "K_TX", GND, B)
res("10k", "L_TX", GND, B)
pfet("SI2309CDS", "KPU_G", V12, "KPU_D", B)
res("10k", V12, "KPU_G", B)
res("10k", "KPU_G", "KPU_N", B)
dual_n("KPU_N", "K_PU", GND, "PROG_RTN", "ARM", GND, B)
res("10k", "K_PU", GND, B)
dio("1N4007W", "KPU_K", "KPU_D", "SOD123", B, "1N4007W")
res("1k", "KPU_K", "OBD7", B, "R1206")
res("1k", "KPU_K", "OBD7", B, "R1206")
# Receptor do pino 7. Divisor por 4 e limiar que muda com o modo: cerca de metade da bateria com a linha K
# ligada (K_PU) e cerca de 2 V na SCI de 5 V.
res("100k", "OBD7", "K_INP", B)
res("33k", "K_INP", GND, B)
cap("47p 50V", "K_INP", GND, B)
res("330k", "KPU_D", "K_TH", B)
res("270k", V5, "K_TH", B)
res("30k", "K_TH", GND, B)
add("U", "TLV1701", "SOT23-5", {1: "K_INP", 2: GND, 3: "K_TH", 4: "SCI7", 5: V5}, B,
    "TLV1701AIDBVR", {"1": "IN+", "2": "V-", "3": "IN-", "4": "OUT", "5": "V+"})
res("4.7k", V33, "SCI7", B)
res("1M", "SCI7", "K_INP", B)
cap("100n 50V", V5, GND, B)
# Linha L: 500 ohms para a bateria, com chave própria (IO6), separada da linha K
pfet("SI2309CDS", "LPU_G", V12, "LPU_D", B)
res("10k", V12, "LPU_G", B)
res("10k", "LPU_G", "LPU_N", B)
dio("1N4007W", "LPU_K", "LPU_D", "SOD123", B, "1N4007W")
res("1k", "LPU_K", "OBD15", B, "R1206")
res("1k", "LPU_K", "OBD15", B, "R1206")

# ---------------------------------------------------------------- 7. Chaves de gravacao
B = "7. Chaves de 12 V e 20 V para as linhas SCI"
for line in ("6", "9", "12", "14"):
    g1, g2 = f"HV12_{line}", f"HV20_{line}"
    dual_n(f"N12_{line}", g1, "PROG_RTN", f"N20_{line}", g2, "PROG_RTN", B)
    res("10k", g1, GND, B)
    res("10k", g2, GND, B)
    for rail, tag in (("VBB", "12"), ("VPP", "20")):
        gate = f"P{tag}_{line}"
        res("10k", f"N{tag}_{line}", gate, B)
        res("10k", rail, gate, B)
        pfet("SI2309CDS", gate, rail, f"D{tag}_{line}", B)
        dio("1N4007W", f"OBD{line}", f"D{tag}_{line}", "SOD123", B, "1N4007W")

# ---------------------------------------------------------------- 8. Protecao no conector
B = "8. Proteção junto ao conector"
for net in ("CCD_P", "CCD_M", None, "OBD7", "OBD15", "OBD6", "OBD9", "OBD12", "OBD14"):
    if not net:  # pino 2 (PCI), retirado
        retirada("D"); retirada("C")
        continue
    add("D", "SD24C", "SOD323", {1: net, 2: GND}, B, "SD24C-01FTG", {"1": "1", "2": "2"})
    cap("220p 50V", net, GND, B)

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
    "IO5": "CCD_TX", "IO6": "L_PU", "IO7": "CCD_RX", "IO15": "VBAT2_S", "IO16": "VREF", "IO17": "LED_A",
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
add("U", "ESP32-S3-WROOM-1-N8", "ESP", ESP, B, "ESP32-S3-WROOM-1-N8", names)
cap("22u 25V", V33, GND, B, "C1210")
cap("100n 50V", V33, GND, B)
res("10k", V33, "EN", B)
cap("1u 25V", "EN", GND, B, "C0603")
add("SW", "RESET", "BTN", {1: "EN", 2: GND}, B, "B3U-1000P", {"1": "1", "2": "2"})
res("10k", V33, "BOOT", B)
add("SW", "BOOT", "BTN", {1: "BOOT", 2: GND}, B, "B3U-1000P", {"1": "1", "2": "2"})
retirada("J")  # a serial virou dois pontos de teste
for i, (net, color) in enumerate((("LED_A", "azul"), ("LED_B", "amarelo"), ("LED_C", "vermelho"))):
    add("LED", color, "LED", {1: GND, 2: net + "A"}, B, f"LED 0603 {color}", {"1": "K", "2": "A"})
    res("1k", net, net + "A", B)

# ---------------------------------------------------------------- 10. USB-C
B = "10. USB-C"
usb = {"A1": GND, "A12": GND, "B1": GND, "B12": GND, "A4": "VBUS", "A9": "VBUS", "B4": "VBUS", "B9": "VBUS",
       "A5": "CC1", "B5": "CC2", "A6": "DP_C", "B6": "DP_C", "A7": "DM_C", "B7": "DM_C", "S1": GND}
add("J", "USB-C", "USBC", usb, B, "TYPE-C-31-M-12",
    {"A5": "CC1", "B5": "CC2", "A6": "D+", "B6": "D+", "A7": "D-", "B7": "D-", "S1": "SHIELD", "A4": "VBUS",
     "A9": "VBUS", "B4": "VBUS", "B9": "VBUS", "A1": "GND", "A12": "GND", "B1": "GND", "B12": "GND", "A8": "SBU1",
     "B8": "SBU2"})
res("5.1k", "CC1", GND, B)
res("5.1k", "CC2", GND, B)
add("U", "USBLC6-2SC6", "SOT23-6", {1: "DP_C", 2: GND, 3: "DM_C", 4: "DM_R", 5: "VBUS", 6: "DP_R"}, B,
    "USBLC6-2SC6", {"1": "IO1", "2": "GND", "3": "IO2", "4": "IO2", "5": "VBUS", "6": "IO1"})
res("22", "DP_R", "USB_P", B)
res("22", "DM_R", "USB_M", B)
add("F", "0,5A PTC", "PTC1206", {1: "VBUS", 2: "VBUS_F"}, B, "PTC 1206 0,5 A 13,2 V")
dio("SS36", V5, "VBUS_F", "SMA", B)
cap("10u 50V", "VBUS", GND, B, "C1210")

# ---------------------------------------------------------------- 11. Pontos de teste e furos
B = "11. Pontos de teste"
for net in (V12, "+6V", V5, V33, GND, "CCD_P", "CCD_M", "OBD7", "OBD15", "VPP", "VBB", "CCD_OFF", "TXD0", "RXD0"):
    add("TP", net, "TP", {1: net}, B, "ponto de teste")
for _ in range(6):  # três em cada face
    add("FD", "referencia", "FID", {}, B, "marca de alinhamento")
for _ in range(2):
    add("H", "M2", "HOLE", {}, B, "furo M2")

# ---------------------------------------------------------------- 12. Peças novas da 0.3 (entram nos quadros do que servem)
B = "4. Rede CCD (pinos 3 e 11)"
res("10k", V5, "CCD_OFF", B)
res("10k", V5, "CCD_GP", B)  # segura Q2 aberto enquanto os 5 V sobem
res("10k", "CCD_GN", GND, B)  # idem para Q3
dual_n("CCD_OFF", "GRV_OFF", "OFF_MEIO", "OFF_MEIO", "V33_OK", GND, B)
add("U", "TLV803S", "SOT23", {1: GND, 2: "V33_OK", 3: V33}, B, "TLV803SDBZR", {"1": "GND", "2": "RESET#", "3": "VDD"})
res("10k", V33, "V33_OK", B)
cap("100n 50V", V33, GND, B)
B = "6. Linhas SCI e OBD (pinos 6, 7, 9, 12, 14 e 15)"
for a, b in (("OBD6", "OBD9"), ("OBD12", "OBD14")):
    add("D", "BAT54A", "SOT23", {1: a + "_U", 2: b + "_U", 3: "PU5"}, B, "BAT54A", {"1": "K1", "2": "K2", "3": "A"})
dio("BZT52C5V6", "PU5", GND, "SOD123", B, "BZT52C5V6")
B = "1. Entrada de energia"
# Segunda medida da bateria, por outro divisor e outro conversor do chip (IO15), e uma referência de 1,225 V (IO16).
# O programa compara as duas e corrige o erro do conversor pela referência antes de liberar qualquer gravação.
res("330k 0.1%", "BATT_IN", "VBAT2_S", B)
res("33k 0.1%", "VBAT2_S", GND, B)
cap("100n 50V", "VBAT2_S", GND, B)
add("U", "LM4041-1.2", "SOT23", {1: "VREF", 2: GND}, B, "LM4041BIM3-1.2 (0,2%)", {"1": "K", "2": "A", "3": "NC"})
res("18k", V33, "VREF", B)
cap("100n 50V", "VREF", GND, B)

POWER = {VHV, "BATT_IN", "BATT_F", "BATT_D", V12, "+6V", "+6V_D", V5, "VPP", "VBB", "VBUS", "VBUS_F", "SW_5V", "SW_VBB",
         "SW_VPP", "+12V_GRAV"}
