"""Transforma o exemplos.json do protocolo em um cabeçalho C++ para os testes."""
import json
import sys

print("struct Exemplo { const char* nome; int tipo, seq; const char* dados; const char* quadro; };")
print("static const Exemplo kExemplos[] = {")
for e in json.load(open(sys.argv[1], encoding="utf-8")):
    print('  {%s, %d, %d, "%s", "%s"},' % (json.dumps(e["nome"], ensure_ascii=False), e["tipo"], e["seq"], e["dados_hex"], e["quadro_hex"]))
print("};")
