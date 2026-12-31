# Programa para Windows

Lê a placa do projeto pela USB. **Não funciona com leitor OBD2 comum.** Como a placa ainda não existe, hoje ele serve para conhecer o projeto com a placa simulada.

![Tela do programa com números simulados](../imagens/programa-windows-simulado.png)

*Tela real do programa, com a placa simulada. Os números são inventados.*

## Conhecer sem a placa

1. Extraia todo o `instalar/cherokee-xj-windows-0.4.0.zip` para uma pasta sua.
2. Abra **Cherokee XJ.exe**. Não precisa instalar mais nada.
3. O Windows pode mostrar um aviso azul, porque o programa não tem assinatura paga. Se você baixou da página oficial do projeto, clique em **Mais informações** e em **Executar assim mesmo**. Na dúvida, não abra.
4. Em **Mais opções**, escolha **Placa própria simulada** e clique em **Conectar nela**.

O programa tem português e inglês, na lista do alto da janela. Ao lado, escolha métrico ou imperial. Sem escolha, os dois seguem o Windows.

## Comparar antes e depois de um conserto

Desde a 0.4.0, abra uma viagem na aba **Viagens** e escolha a outra em **Antes e depois: comparar com…**. A mais antiga vale como a de antes. O que gravar está em [Como testar o app](2-como-testar-o-app.md#consertou-alguma-coisa-compare-antes-e-depois). Só foi testado com viagens simuladas.

## Ligar ao Claude (opcional)

A aba **Claude** mostra os passos. Precisa do aplicativo Claude para Windows. Se atualizar o programa, instale de novo também a extensão. O que o Claude lê vai para a conversa na internet, como qualquer texto escrito ali. Ele só consulta: não apaga códigos nem grava nada no carro.

## Com a placa, no futuro

As instruções completas estão no `LEIA-ME.txt` que vem junto. Um cuidado importante: use o notebook na bateria, sem o carregador, porque o cabo USB une o terra do carro ao do computador.
