#!/usr/bin/env python3
"""Roda o programa compilado em um ESP32-S3 simulado (QEMU da Espressif) com um carro de mentira nas seriais.

Uso: roda_qemu.py caminho/qemu-system-xtensa ccd|diagnostico caminho/gerar_exemplos.py
Usa o codificador de referência do protocolo, escrito à parte do programa da placa.
"""
import hashlib
import importlib.util
import os
import select
import socket
import struct
import subprocess
import sys
import tempfile
import threading
import time

qemu, parte, ref = sys.argv[1:4]
build = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "build-bancada" if parte == "ccd" else "build-diagnostico")
spec = importlib.util.spec_from_file_location("ref", ref)
R = importlib.util.module_from_spec(spec)
spec.loader.exec_module(R)

pasta = tempfile.mkdtemp()
imagem = os.path.join(pasta, "flash.bin")
flash = bytearray(b"\xff" * (8 << 20))
for pos, nome in ((0, "bootloader/bootloader.bin"), (0x8000, "partition_table/partition-table.bin"),
                  (0xF000, "ota_data_initial.bin"), (0x20000, "leitor-xj.bin")):
    d = open(os.path.join(build, nome), "rb").read()
    flash[pos:pos + len(d)] = d
open(imagem, "wb").write(flash)

servidores = []
args = [qemu, "-M", "esp32s3", "-nographic", "-monitor", "none", "-drive", f"file={imagem},if=mtd,format=raw"]
for i in range(2):
    caminho = os.path.join(pasta, f"u{i}")
    s = socket.socket(socket.AF_UNIX)
    s.bind(caminho)
    s.listen(1)
    servidores.append(s)
    args += ["-serial", f"unix:{caminho}"]
proc = subprocess.Popen(args, stderr=subprocess.PIPE, stdout=subprocess.DEVNULL)
pc, rede = (s.accept()[0] for s in servidores)

falhas = 0


def confere(nome, ok, detalhe=""):
    global falhas
    falhas += not ok
    print(("certo   " if ok else "FALHOU  ") + nome, detalhe if not ok else "", flush=True)


class Carro(threading.Thread):
    """Módulo do motor: eco de um fio só, despertar de 5 baud e algumas respostas."""

    RESPOSTAS = {b"\x01\x05": [b"\x41\x05\x7b"], b"\x03": [b"\x43\x01\x18\x03\x00\x00\x00", b"\x43\x04\x20\x00\x00\x00\x00"]}

    def __init__(self):
        super().__init__(daemon=True)
        self.niveis, self.acordado, self.pedido, self.vistos, self.endereco = [], False, b"", [], None
        self.bits = []
        self.espera_inversa = False
        self.sci = False

    def run(self):
        while True:
            try:
                d = rede.recv(1)
            except OSError:
                return
            if not d:
                return
            b = d[0]
            if os.environ.get("VERBOSO"):
                print("        K", d.hex(), round(time.monotonic(), 3))
            if self.sci:
                rede.sendall(d)  # eco do módulo
                if b == 0x10:
                    rede.sendall(b"\x01\xfe\x0f")
                continue
            if not self.acordado and not self.espera_inversa and b in (0xB0, 0xB1):
                self.nivel(b & 1)
                continue
            rede.sendall(d)
            if self.espera_inversa:
                self.espera_inversa = False
                self.acordado = b == 0xF7
                time.sleep(0.03)
                rede.sendall(b"\xcc")
                continue
            self.pedido += d
            p = self.pedido
            if len(p) >= 5 and sum(p[:-1]) & 0xFF == p[-1]:
                self.pedido = b""
                self.vistos.append(p)
                time.sleep(0.03)
                for m in self.RESPOSTAS.get(p[3:-1], []):
                    m = b"\x48\x6b\x10" + m
                    rede.sendall(m + bytes([sum(m) & 0xFF]))
                    time.sleep(0.035)

    def nivel(self, v):
        self.niveis.append((time.monotonic(), v))
        if len(self.niveis) < 11:
            return
        t0 = self.niveis[0][0]
        self.bits = [round((t - t0) * 1000) for t, _ in self.niveis]
        self.endereco = sum(self.niveis[i][1] << (i - 1) for i in range(1, 9))
        self.niveis = []
        # o último nível é o fim do bit de parada: a placa solta a linha de novo ali
        threading.Timer(0.1, lambda: self.chaves()).start()

    def chaves(self):
        self.espera_inversa = True
        rede.sendall(b"\x55")
        time.sleep(0.01)
        rede.sendall(b"\x08")
        time.sleep(0.005)
        rede.sendall(b"\x08")


dec, avisos, cru = R.Decoder(), [], b""


def ouve(ate, quer=None):
    global cru
    while time.monotonic() < ate:
        if not select.select([pc], [], [], max(0, ate - time.monotonic()))[0]:
            break
        d = pc.recv(4096)
        cru = (cru + d)[-4000:]
        for m in dec.feed(d):
            if quer and m[0] == quer[0] | 0x80 and m[1] == quer[1]:
                return m[2]
            avisos.append((time.monotonic(), *m))
    return None


seq = 0


def pede(tipo, dados=b"", espera=2.0):
    global seq
    seq += 1
    pc.sendall(R.encode(tipo, seq, dados))
    return ouve(time.monotonic() + espera, (tipo, seq))


try:
    carro = Carro()
    if parte == "diagnostico":
        carro.start()
    esperada = []
    if parte == "ccd":
        # Sem ninguém conversando, a placa grava sozinha o que ouve.
        time.sleep(4)
        for i in range(60):
            rede.sendall(R.ccd(0xE4, 25 + i % 40, 0x40))
            time.sleep(0.1)
            esperada.append(25 + i % 40)
    r = None
    inicio = time.monotonic()
    while r is None and time.monotonic() - inicio < 20:
        r = pede(1, b"\x01", 1)
    confere("HELLO", r is not None and r[:7] == bytes.fromhex("000101ab010000") and b"0.1.7\0XJ-" in r, r)
    if r is None:
        print(cru.decode(errors="replace"))
        sys.exit(1)
    pc.sendall(b"SENHA\r\n")
    ouve(time.monotonic() + 0.5)
    confere("SENHA em texto", b"senha 123456" in cru, cru[-200:])

    if parte == "ccd":
        r = pede(0x50, bytes(4))
        ok = r is not None and r[0] == 0 and len(r) == 13 + 24
        confere("uma viagem gravada sem ninguém conectado", ok, r)
        if ok:
            epoca, agora, ultima, numero, ep, comeco, fim, primeira, paginas = struct.unpack("<9I", r[1:])
            confere("relógio e números da viagem", ep == epoca and numero == ultima == 1 and comeco <= fim <= agora and paginas == 1, r.hex())
            p = pede(0x51, struct.pack("<I", primeira))
            confere("página inteira", p is not None and len(p) == 257 and p[1] == 0x56 and R.crc16(p[1:255]) == struct.unpack_from("<H", p, 255)[0], p)
            regs, i = p[21:21 + p[2]], 0
            lidos = [regs[k + 2] for k in range(0, len(regs), 4)]
            confere("rotações gravadas, uma por segundo", 5 <= len(lidos) <= 8 and all(x in esperada for x in lidos), lidos)
        confere("página que não existe", pede(0x51, struct.pack("<I", 9999)) == b"\x07")

    avisos.clear()
    ouve(time.monotonic() + 5.2)
    h = [a for a in avisos if a[1] == 0x40]
    passos = [struct.unpack_from("<I", b[3])[0] - struct.unpack_from("<I", a[3])[0] for a, b in zip(h, h[1:])]
    confere("HEARTBEAT a cada 1 s", len(h) in (5, 6) and all(990 <= p <= 1030 for p in passos), passos)
    confere("bateria no HEARTBEAT", h and struct.unpack_from("<H", h[0][3], 4)[0] == 12600)

    if parte == "ccd":
        # Rede CCD
        rede.sendall(b"\xe4\x00\xf4\xd8")
        time.sleep(0.1)
        confere("filtro e escuta", pede(0x11, b"\xe4\x8c") == b"\0" and pede(0x10, b"\x01") == b"\0")
        avisos.clear()
        enviadas = 0
        for i in range(100):
            rede.sendall(R.ccd(0xE4, i, 0x40))
            ouve(time.monotonic() + 0.012)
            rede.sendall(R.ccd(0x24, i, i))
            ouve(time.monotonic() + 0.012)
            enviadas += 1
        rede.sendall(b"\x8c\x80\x90\x00")
        ouve(time.monotonic() + 0.5)
        q = [a[3] for a in avisos if a[1] == 0x41]
        boas = [m[5:] for m in q if m[4] == 0]
        confere("100 mensagens da CCD na ordem, só as do filtro", boas == [R.ccd(0xE4, i, 0x40) for i in range(100)], len(boas))
        confere("soma errada marcada", [m[5:] for m in q if m[4]] == [b"\x8c\x80\x90\x00"], q[-1:])
        s = pede(2)
        confere("contadores", s[8] == 2 and struct.unpack_from("<III", s, 13) == (200, 1, 0), s.hex())
        seqs = [a[2] for a in avisos if a[1] >= 0x40 and a[1] < 0x80]
        confere("nenhum aviso perdido", all((b - a) & 0xFFFF == 1 for a, b in zip(seqs, seqs[1:])))

    if parte == "diagnostico":
        # OBD
        t = time.monotonic()
        r = pede(0x30, b"\x33", 6)
        confere("OBD_OPEN", r == b"\0\x08\x08", r)
        confere("endereço 33 a 5 baud", carro.endereco == 0x33, carro.endereco)
        confere("bits de 200 ms", carro.bits and all(abs(b - 200 * i) < 15 for i, b in enumerate(carro.bits)), carro.bits)
        print("        abertura em %.2f s; bits em %s ms" % (time.monotonic() - t, carro.bits))
        r = pede(0x31, struct.pack("<H", 1000) + b"\x01\x05")
        confere("temperatura da água", r == bytes.fromhex("0007486b1041057b84"), r)
        r = pede(0x31, struct.pack("<H", 1000) + b"\x03")
        confere("códigos de falha em duas mensagens", r is not None and r[0] == 0 and len(r) == 1 + 2 * 12, r)
        confere("modo 04 recusado", pede(0x31, struct.pack("<H", 1000) + b"\x04") == b"\x09")
        confere("SCI espera o OBD", pede(0x20, struct.pack("<BBBBHHH", 1, 0, 1, 1, 500, 64, 50) + b"\x10") == b"\x05")
        confere("só leituras no fio", [p[3] for p in carro.vistos] == [1, 3], carro.vistos)
        avisos.clear()
        ouve(time.monotonic() + 5.6)
        f = [a[3][4:] for a in avisos if a[1] == 0x42]
        confere("sessão cai depois de 5 s", f == [b"\x03\x01"], f)

        # SCI
        carro.sci = True
        r = pede(0x20, struct.pack("<BBBBHHH", 1, 0, 1, 1, 500, 64, 50) + b"\x10")
        confere("SCI códigos de falha", r is not None and r[0] == 0 and r[5:] == b"\x10\x01\xfe\x0f", r)
        confere("SCI apagar recusado", pede(0x20, struct.pack("<BBBBHHH", 1, 0, 1, 1, 500, 64, 50) + b"\x17") == b"\x09")
        for tipo in (0x12, 0x60, 0x6F):
            confere("recusa %02X" % tipo, pede(tipo, b"\x01") == b"\x09")

    if parte == "ccd":
        # Troca do programa, com outro igual a este e de versão diferente.
        original = open(os.path.join(build, "leitor-xj.bin"), "rb").read()

        def outra_versao(img, versao):
            img = bytearray(img)
            img[48:80] = versao.ljust(32, b"\0")
            pos, soma = 24, 0xEF
            for _ in range(img[1]):
                n = struct.unpack_from("<I", img, pos + 4)[0]
                for x in img[pos + 8:pos + 8 + n]:
                    soma ^= x
                pos += 8 + n
            pos += 15 - pos % 16
            img[pos] = soma
            return bytes(img[:pos + 1]) + hashlib.sha256(img[:pos + 1]).digest()

        def troca(img):
            r = pede(0x70, struct.pack("<I", len(img)), 5)
            if r != b"\0":
                return r
            for p in range(0, len(img), 472):
                r = pede(0x71, struct.pack("<I", p) + img[p:p + 472], 5)
                if r != b"\0" + struct.pack("<I", min(p + 472, len(img))):
                    return r
            return pede(0x72, b"", 10)

        def versao():
            r = None
            for _ in range(20):
                r = r or pede(1, b"\x01", 1)
            return r[7:].split(b"\0")[0] if r else None

        nova = outra_versao(original, b"9.9.9")
        ruim = bytearray(nova)
        ruim[len(ruim) // 2] ^= 1
        confere("programa estragado é recusado", troca(bytes(ruim)) == b"\x0c")
        confere("e o atual continua", versao() == b"0.1.7")
        t = time.monotonic()
        confere("programa novo aceito", troca(nova) == b"\0")
        print("        troca em %.0f s" % (time.monotonic() - t))
        time.sleep(35)  # ninguém conversa: ele não prova que funciona
        confere("sem ninguém conversar, volta o anterior", versao() == b"0.1.7")
        confere("programa novo aceito de novo", troca(nova) == b"\0")
        time.sleep(3)
        confere("programa novo no ar", versao() == b"9.9.9")
        time.sleep(25)
        confere("e fica", versao() == b"9.9.9")
        inicio = time.monotonic() - 25

    # Lixo e carga
    pc.sendall(os.urandom(3000).replace(b"\xaa", b"\x00") + b"\xaa\x55\x01\x01\x00\x00\xff\x01")
    time.sleep(1.5)
    confere("responde depois do lixo", (pede(2) or b"\xff")[0] == 0)
    s = pede(2)
    hora = struct.unpack_from("<I", s, 1)[0]
    confere("não reiniciou no teste", hora > (time.monotonic() - inicio) * 1000 - 5000, hora)
finally:
    proc.kill()
    erro = proc.stderr.read().decode(errors="replace").strip()
    if erro:
        print("qemu:", erro[:600])
print("falhas:", falhas)
sys.exit(falhas != 0)
