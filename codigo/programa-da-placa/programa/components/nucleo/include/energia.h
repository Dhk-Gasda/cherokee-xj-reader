// Decide quando a placa dorme, para não descarregar a bateria do carro parado (o pino 16 tem 12 V sempre).
#pragma once
#include <cstdint>

namespace leitor {

// Celular conectado não entra na conta: o app religa sozinho e manteria a placa acordada com o carro desligado.
struct Situacao {
  uint32_t agoraMs;
  uint16_t bateriaMv;
  bool usb;             // computador ligado na USB-C: alguém pôs o cabo de propósito
  bool carroRespondeu;  // resposta válida no diagnóstico desde a última consulta
  bool botao;           // BOOT apertado: alguém está mexendo na placa
};

class Energia {
 public:
  static constexpr uint32_t kEsperaMs = 15 * 60 * 1000;
  // Bateria fraca com o carro parado: guardar o que resta para a partida. Abaixo de 6 V não há bateria ligada
  // (placa na bancada, só com a USB).
  static constexpr uint32_t kEsperaFracaMs = 2 * 60 * 1000;
  static constexpr uint16_t kFracaMv = 12000, kSemBateriaMv = 6000;
  // Acima disso o alternador está carregando: motor ligado.
  static constexpr uint16_t kMotorLigadoMv = 13200;

  // Cada bloco que chegou da rede CCD. Só conversa de verdade conta; ruído no fio, não.
  void ouviuRede(bool somaCerta, uint32_t agoraMs);
  bool deveDormir(const Situacao& s);

 private:
  uint32_t ultimaVidaMs_ = 0;
  uint32_t ultimaBoaMs_ = 0;  // a partida derruba a tensão por instantes: só conta a bateria fraca sem parar
  uint32_t janelaMs_ = 0;
  uint32_t certas_ = 0, erradas_ = 0;
};

}  // namespace leitor
