# De onde veio cada fato

Programa novo. O código-fonte do Chrysler Scanner não foi aberto, copiado nem traduzido. Do autor dele foram usados a página pública de documentação e a tabela de pinos do esquema V2.40.

| Fato | Fonte |
|---|---|
| CCD: 7812,5 bits/s, 8 bits, 10 bits de silêncio no fim, início da próxima 2 bits depois | [Resumo da rede CCD e do chip CDP68HC68S1](https://www.cnblogs.com/shangdawei/p/3570499.html) |
| CCD: soma no último byte, `FF` sozinho acorda a rede | [Tabela da rede CCD](https://chryslerccdsci.wordpress.com/ccd-bus/) e [rede-ccd.md](../../../docs/pt/tecnico/rede-ccd.md) |
| ISO 9141-2: endereço 33 a 5 bits/s em K e L, tempos W1 a W5 e P1 a P4, cabeçalhos, soma, bytes-chave 08 e 94, 5 s sem pedido encerram | [ISO 9141-2:1994](https://law.resource.org/pub/us/cfr/ibr/inc/iso/iso.9142-2.1994.pdf), lida por resumo automático. **Conferir a tabela de tempos no original** |
| SCI: pinos 6 e 7 (configuração A), 12 e 7 (B) no módulo do motor | Tabela de pinos no esquema V2.40 (SAE J2610) |
| SCI: comandos `10`, `11`, `14` e `2E` só leem | [Página SCI-bus](https://chryslerccdsci.wordpress.com/sci-bus/), escrita para o módulo **SBEC3** |
| Pinos do chip | [circuito.py](../../../placa-0.2/fonte/circuito.py) |
| Funções do ESP32-S3 | ESP-IDF 5.5.7, código e documentação |

## O que falta descobrir

1. **SCI na XJ 98.** A 4.0 usa outro módulo, o JTEC. Busca refeita em 2026-12-30:
   - Um registro publicado de uma Cherokee XJ com JTEC ([conversa 11 do Chrysler Scanner](https://github.com/laszlodaniel/ChryslerScanner/discussions/11)) mostra o módulo respondendo na configuração A, a 7812,5 bits/s, repetindo o pedido e juntando o valor, sem soma (`28 00 00` recebe `28 00 00 67`). É a mesma forma que este programa usa. Os números em volta (`3D 00 ... `) são do aparelho deles, por interpretação nossa.
   - Uma [análise do programa de um JTEC de 1997](https://jtec-manual.viperecu.com/) (Dodge Viper V10, feita com IA, sem conferência independente) diz que ele atende a linha SCI e o pedido `2A`. A seção 8-7, com a lista de comandos, ainda não foi lida.
   - **Continua sem confirmação:** se `10`, `11`, `14` e `2E` significam o mesmo no JTEC, as contas de cada valor e os tempos entre bytes. Nada mudou no programa. O app só mostra os valores se água e bateria baterem com a leitura comum. A confirmar no carro.
2. **SCI em 62500 bits/s.** Exige um comando que muda o modo do módulo (`12`). Fica recusada até haver teste no carro.
3. **Bytes-chave da XJ 98.** O programa aceita 08 08 e 94 94, os da ISO 9141-2.
4. **Silêncio da CCD no ESP32-S3.** O chip fecha a mensagem com cerca de 11 bits de silêncio. Entre duas mensagens há pelo menos 12. Se elas se juntarem mesmo assim, o programa separa pela soma.
