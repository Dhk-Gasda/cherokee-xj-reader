#!/usr/bin/env python3
"""Roda o teste de bancada compilado em um ESP32-S3 simulado. Uso: roda_qemu.py caminho/qemu-system-xtensa

O chip simulado não tem pinos nem medidor: tensões e chave são inventadas. Aqui se confere a conversa, a serial da CCD, a
alternância do IO38 parando sozinha com o programa congelado e a reinicialização. Este simulador não tem o cão de guarda
que reinicia a placa congelada, nem o sono: esses dois só na bancada.
"""
import os, select, socket, subprocess, sys, tempfile, time

build = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "build-simulada")
pasta = tempfile.mkdtemp()
flash = bytearray(b"\xff" * (8 << 20))
for pos, nome in ((0, "bootloader/bootloader.bin"), (0x8000, "partition_table/partition-table.bin"), (0x20000, "teste-de-bancada.bin")):
    d = open(os.path.join(build, nome), "rb").read()
    flash[pos:pos + len(d)] = d
open(pasta + "/flash.bin", "wb").write(flash)
args, serv = [sys.argv[1], "-M", "esp32s3", "-nographic", "-monitor", "none", "-drive", f"file={pasta}/flash.bin,if=mtd,format=raw"], []
for i in range(2):
    s = socket.socket(socket.AF_UNIX); s.bind(f"{pasta}/u{i}"); s.listen(1); serv.append(s)
    args += ["-serial", f"unix:{pasta}/u{i}"]
proc = subprocess.Popen(args, stderr=subprocess.DEVNULL, stdout=subprocess.DEVNULL)
pc, ccd = (s.accept()[0] for s in serv)
falhas = 0


def confere(nome, ok, detalhe=""):
    global falhas
    falhas += not ok
    print(("certo   " if ok else "FALHOU  ") + nome, "" if ok else repr(detalhe), flush=True)


def ouve(s, prazo, fim=None):
    r, t = b"", time.monotonic()
    while time.monotonic() - t < prazo and not (fim and fim in r):
        if select.select([s], [], [], 0.05)[0]:
            r += s.recv(4096)
    return r.decode("latin1")


def faz(cmd, prazo=5, fim=b"\r\n> "):
    pc.sendall(cmd.encode() + b"\r\n")
    return ouve(pc, prazo, fim)


try:
    time.sleep(3)
    r = faz("")
    confere("saudação", "NAO USAR NO CARRO" in r, r)
    confere("sem a frase, recusa", "Recusado" in faz("GRAVA 20 6"))
    r = faz("MEDE"); confere("medidas", "12,59 V" in r or "12,60 V" in r, r)
    faz("SEM CARRO")
    r = faz("GRAVA 20 6 2", 25); confere("grava 2 s, e o LF do Enter não interrompe", "trilho de 20 V" in r and "interrompido" not in r, r)
    pc.sendall(b"GRAVA 20 6 10\r"); a = ouve(pc, 2); pc.sendall(b"x"); r = ouve(pc, 25, b"\r\n> ")
    confere("tecla desliga", "interrompido" in r, a + r)
    pc.sendall(b"CCD OUVE 2\r"); time.sleep(0.6)
    for i in range(10):
        ccd.sendall(bytes([0xE4, i, 0x40, (0xE4 + i + 0x40) & 255])); time.sleep(0.05)
    ccd.sendall(b"\xe4\x00\x00\x00")
    r = ouve(pc, 6, b"\r\n> "); confere("CCD: 10 certas e 1 com erro", "certas: 10. Com erro: 1." in r, r)
    confere("rede falando: recusa tensão", "ha mensagens na rede" in faz("GRAVA 20 6"))
    time.sleep(11); ouve(ccd, 0.1)
    pc.sendall(b"CCD ENVIA\r"); volta, t = b"", time.monotonic()
    while time.monotonic() - t < 3:
        if select.select([ccd], [], [], 0.05)[0]:
            d = ccd.recv(100); volta += d; ccd.sendall(d)
    r = ouve(pc, 3, b"\r\n> "); confere("CCD: envia 20 e ouve as 20", "voltaram 20 de 20" in r and len(volta) == 80, (r, volta.hex()))
    r = faz("GRAVA 20 6 5", 25); confere("as próprias mensagens não contam como carro", "trilho de 20 V" in r, r)
    pc.sendall(b"GRAVA 12 9 REINICIA\r"); ouve(pc, 10, b"Reiniciando"); time.sleep(5)
    r = faz(""); confere("reinicia com a tensão ligada e volta sem a permissão", "NAO USAR NO CARRO" in r and "Recusado" in faz("GRAVA 20 6"), r)
    faz("SEM CARRO"); pc.sendall(b"GRAVA 20 6 CONGELA\r")
    r = ouve(pc, 15, b"Congelando"); r += ouve(pc, 1, b"reinicia em ate 3 s."); t = time.monotonic()
    r = ouve(pc, 5, b"[pulso parou]"); d = time.monotonic() - t
    confere("congelado: o pulso para sozinho (%.2f s)" % d, "[pulso parou]" in r and d < 0.5, r)
finally:
    proc.kill()
print("falhas:", falhas)
sys.exit(falhas != 0)
