# Entenda o projeto

## O problema

A Cherokee XJ 98 tem módulos eletrônicos que conversam entre si, mas mostra pouco disso ao dono. O painel tem ponteiros e luzes. Quando a luz da injeção acende, é preciso um aparelho para saber o motivo.

## A ideia

Ligar um leitor na tomada de diagnóstico do carro e mandar os dados para uma tela que explique o que eles querem dizer.

```
                    ┌─ leitor OBD2 comum ─ Bluetooth ─┐
Cherokee ─ tomada ──┤                                 ├─ app no celular
           OBD2     └─ placa do projeto ── Bluetooth ─┘
                              └──────────── USB ──────── programa no Windows ─ Claude (opcional)
```

Você usa **um** dos dois: o leitor comum, que já existe para comprar, ou a placa do projeto, que ainda não foi fabricada.

## O que cada caminho mostra

| Dado | Leitor comum | Placa do projeto |
|---|---|---|
| Rotação, velocidade, temperatura da água | Sim | Sim |
| Bateria e alternador | Sim | Sim |
| Códigos de falha comuns do motor | Sim | Sim |
| Falhas guardadas na linha própria da Chrysler | Não | Sim, como pista |
| Pressão do óleo e nível do tanque | Não | Sim, a confirmar |
| Gravar viagens sem o celular por perto | Não | Sim, cerca de 70 horas pela conta |
| Módulo do câmbio | Não | Ainda não |

A tabela diz o que os programas foram feitos para mostrar. O que cada Cherokee entrega de verdade, só o teste no carro dirá.

## O que o app faz

- **Carro:** conecta ao leitor, mostra os números principais e toca alarme de temperatura e de bateria.
- **Painel:** mostradores para o celular no suporte.
- **Check-up:** lê os códigos, explica o que pode ser e diz o que conferir primeiro. Desde a 1.9.0, também compara duas viagens, antes e depois de um conserto.
- **Diário:** manutenção, abastecimentos, consumo e custo.
- **Análise:** repete uma viagem gravada, com gráficos e mapa.

## Precisa de inteligência artificial para usar?

Não. O app, a placa e o programa funcionam sem ela. Quem usa o Claude pode, se quiser, deixar que ele leia as viagens para responder perguntas. Isso vem desligado no app.

## Palavras que aparecem nos documentos

| Palavra | O que é |
|---|---|
| OBD2 | A tomada de diagnóstico do carro e o jeito padrão de ler o motor por ela |
| ELM327 | O tipo mais comum de leitor OBD2 barato |
| ISO 9141-2 | O "idioma" OBD2 esperado na XJ 98 |
| CCD | A rede interna da Chrysler, por onde os módulos e o painel trocam dados |
| SCI | A linha própria da Chrysler para falar com o módulo do motor |
| PCM | O módulo do motor, que controla injeção e ignição |
| JTEC e SBEC3 | Dois modelos de módulo do motor. O da XJ 98 deve ser o JTEC |
| Código de falha | Letra e números que o módulo guarda quando percebe um problema, como P0320 |
| APK | O arquivo que instala um app no Android |
| Firmware | O programa que fica dentro da placa |
| GPLv3 e MIT | Licenças. As duas deixam copiar e mudar; a GPLv3 exige que as versões distribuídas continuem abertas |

## O que falta

1. Testar o app em mais celulares e em carros de verdade.
2. Medir o espaço em volta da tomada OBD2 e terminar a [placa 0.3](4-a-placa.md#placa-03-em-revisão), menor, que fica direto na tomada.
3. Revisão por um técnico, fabricação de uma unidade e teste de bancada.
4. Primeiro teste da placa no carro, só ouvindo.
