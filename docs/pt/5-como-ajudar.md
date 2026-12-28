# Como ajudar

Não precisa saber programar.

| Se você tem | Pode ajudar assim |
|---|---|
| Só um celular Android | Abrir o app com o carro simulado e contar o que ficou confuso |
| XJ e leitor OBD2 | Seguir [Como testar o app](2-como-testar-o-app.md) |
| XJ e acesso a um scanner de oficina | Contar quais dados e módulos ele lê, com o ano do carro |
| Experiência com mecânica da XJ | Corrigir [Falhas comuns da XJ](falhas-e-obd.md) |
| Experiência com eletrônica | Revisar [a placa](4-a-placa.md), ou montar uma e testar na bancada, [por sua conta e risco](../../placa-0.2/READ-BEFORE-BUILDING.md#leia-antes-de-montar-a-placa-02) |
| Experiência com programação | Ver o código, abaixo |

Mande relatos, perguntas e correções [por aqui](https://github.com/Dhk-Gasda/cherokee-xj-reader/issues/new/choose). Precisa de uma conta gratuita do GitHub.

## O que mais falta saber

1. Quais dados a XJ entrega pelo OBD2, em cada ano.
2. Se a 4.0 de 1998 usa o módulo JTEC, e quais falhas do SBEC3 valem nele. A lista atual é do SBEC3.
3. Se o último dado da mensagem CCD `0C` é o ar da admissão ou a temperatura de fora.
4. Se óleo e tanque da rede CCD batem com os ponteiros.

## Código

| Pasta | O que é | Como compilar |
|---|---|---|
| `codigo/app` | App Android, em Kotlin | [README](../../codigo/app/README.md) |
| `codigo/computador` | Programa para Windows. Usa partes do app, então mantenha as duas pastas lado a lado | `empacota.sh` |
| `codigo/programa-da-placa` | Programa do ESP32-S3, em C++ | [LEIA-ME](../../codigo/programa-da-placa/programa/LEIA-ME.md) |

Documentos técnicos: [rede CCD](tecnico/rede-ccd.md), [conversa entre placa e app](../../codigo/programa-da-placa/protocolo/protocolo-placa-celular.md) e [roteiro para analisar viagens com o Claude](tecnico/roteiro-com-claude.md).

Três combinados:

- **Só leitura.** Mudança que transmita, apague ou grave algo no carro precisa ser discutida antes.
- **Diga o que foi testado e onde:** simulação, bancada ou carro, e de que ano.
- **Conte a origem** de cada tabela ou trecho copiado, com a licença.
