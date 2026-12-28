#include "sessao.h"

#include <cstring>

#include "ccd.h"

namespace leitor {
namespace {

constexpr uint32_t kPedacoMs = 1000;
constexpr uint32_t kBatimentoMs = 1000;
constexpr uint32_t kCaladaMs = 2000;
constexpr uint32_t kPresaMs = 200;
constexpr uint8_t kEnderecoObd = 0x33;  // o único da ISO 9141-2; outro despertaria módulos de efeito desconhecido
constexpr uint32_t kUsbSemPedidosMs = 30000;
constexpr uint32_t kSessaoMs = 5000;  // P3 máximo da ISO 9141-2: depois disso o módulo exige novo despertar

enum Tipo : uint8_t {
  HELLO = 0x01, STATUS = 0x02,
  CCD_CONFIG = 0x10, CCD_FILTER = 0x11, CCD_SEND = 0x12,
  SCI_REQUEST = 0x20,
  OBD_OPEN = 0x30, OBD_REQUEST = 0x31, OBD_CLOSE = 0x32,
  VIAGENS = 0x50, VIAGEM_PAGINA = 0x51,
  HEARTBEAT = 0x40, CCD_FRAME = 0x41, FAULT = 0x42,
  ATUALIZA_INICIO = 0x70, ATUALIZA_BLOCO = 0x71, ATUALIZA_FIM = 0x72, ATUALIZA_CANCELA = 0x73,
  GRAVACAO_DE = 0x60, GRAVACAO_ATE = 0x6F,
};

// Nunca 04 (apaga códigos) nem 08 (aciona peças).
bool modoDeLeitura(uint8_t m) {
  return m == 0x01 || m == 0x02 || m == 0x03 || m == 0x07 || m == 0x09 || m == 0x0A;
}

// A segunda barreira, junto das linhas: vale mesmo que um erro na conversa deixe passar o que não devia.
bool trabalhoDeLeitura(const Trabalho& t) {
  switch (t.tipo) {
    case Trabalho::SoltaLinhas: return true;
    case Trabalho::AbreObd: return t.endereco == kEnderecoObd;
    case Trabalho::PedeObd: return t.n > 0 && modoDeLeitura(t.bytes[0]);
    case Trabalho::Sci: return leituraSciPermitida(t.sci.bytes, t.sci.n);
  }
  return false;
}

}  // namespace

bool soLeitura(uint8_t tipo, const uint8_t* d, size_t n) {
  switch (tipo) {
    case HELLO: case STATUS: case CCD_CONFIG: case CCD_FILTER: case OBD_CLOSE:
      return true;
    case OBD_OPEN:
      return n != 1 || d[0] == kEnderecoObd;  // tamanho errado nem chega ao carro: recebe "pedido inválido"
    case OBD_REQUEST:
      return n < 3 || modoDeLeitura(d[2]);
    case SCI_REQUEST:
      // A velocidade alta só funciona depois de um comando que muda o modo do módulo.
      return n < 11 || (d[2] != 2 && leituraSciPermitida(d + 10, n - 10));
    default:
      return false;
  }
}

void executa(const Trabalho& t, Iso9141& iso, Linha& l, Resultado& r) {
  r.trabalho = t;
  r.n = 0;
  if (!trabalhoDeLeitura(t)) {
    r.codigo = kNaoPermitido;
  } else if (t.tipo == Trabalho::SoltaLinhas) {
    iso.fecha();
    r.codigo = kCerto;
  } else if (t.tipo == Trabalho::Sci) {
    static RespostaSci s;  // só a tarefa de diagnóstico passa por aqui
    pedeSci(l, t.sci, s);
    r.codigo = s.codigo;
    r.n = s.n;
    memcpy(r.dados, s.dados, s.n);
  } else {
    static RespostaObd o;
    if (t.tipo == Trabalho::AbreObd) iso.abre(t.endereco, o);
    else iso.pede(t.bytes, t.n, t.prazoMs, o);
    r.codigo = o.codigo;
    r.n = o.n;
    memcpy(r.dados, o.dados, o.n);
  }
}

void Sessao::recebe(Elo elo, const uint8_t* b, size_t n, uint32_t agoraMs) {
  if (elo == Elo::Nenhum) return;
  int i = (int)elo - 1;
  ultimoPedaco_[i] = agoraMs;
  leitores_[i].recebe(b, n, [&](const Quadro& q) { atende(elo, q, agoraMs); });
}

void Sessao::caiu(Elo elo) {
  if (elo == Elo::Nenhum) return;
  leitores_[(int)elo - 1].limpa();
  if (dono_ == elo) trocaDono(Elo::Nenhum);
}

void Sessao::trocaDono(Elo elo) {
  dono_ = elo;
  if (viagens_) viagens_->pausa(elo != Elo::Nenhum);
  if (atualizacao_) atualizacao_->desiste();
  vez_++;
  desligaCcd();
  filtrando_ = false;
}

void Sessao::desligaCcd() {
  ccdLigada_ = ccdPresa_ = ccdOuviu_ = ccdBaixa_ = false;
}

void Sessao::responde(Elo elo, uint8_t tipo, uint16_t seq, uint8_t codigo, const uint8_t* dados, size_t n) {
  uint8_t corpo[kMaxDados];
  if (n + 1 > sizeof corpo) return;
  corpo[0] = codigo;
  if (n) memcpy(corpo + 1, dados, n);
  size_t t = montaQuadro(montagem_, (uint8_t)(tipo | 0x80), seq, corpo, n + 1);
  v_.envia(elo, montagem_, t, false);
}

bool Sessao::avisa(uint8_t tipo, const uint8_t* dados, size_t n) {
  if (dono_ == Elo::Nenhum) return true;
  // O contador anda mesmo se o aviso se perder: é o salto que mostra a perda ao app.
  size_t t = montaQuadro(montagem_, tipo, seqAviso_++, dados, n);
  return v_.envia(dono_, montagem_, t, true);
}

void Sessao::falha(uint8_t linha, uint8_t motivo, uint32_t agoraMs) {
  uint8_t d[6];
  poe32(d, agoraMs);
  d[4] = linha;
  d[5] = motivo;
  avisa(FAULT, d, sizeof d);
}

uint8_t Sessao::estadoCcd(uint32_t agoraMs) const {
  if (!ccdLigada_) return 0;
  if (ccdPresa_) return 3;
  return ccdOuviu_ && agoraMs - ultimaValida_ <= kCaladaMs ? 2 : 1;
}

void Sessao::situacao(uint8_t* p, uint32_t agoraMs) const {
  poe32(p, agoraMs);
  poe16(p + 4, bateriaMv_);
  p[6] = (uint8_t)((ccdLigada_ ? 1 : 0) | (obdAberto_ ? 2 : 0) | (chaveGravar_ ? 4 : 0));
  p[7] = estadoCcd(agoraMs);
  // Sem nenhuma mensagem ainda, conta desde que a escuta foi ligada.
  poe32(p + 8, ccdLigada_ ? agoraMs - (ccdOuviu_ ? ultimaValida_ : ligadaEm_) : 0);
  poe32(p + 12, validas_);
  poe32(p + 16, erradas_);
  poe32(p + 20, descartadas_);
}

void Sessao::enviaTrabalho(Trabalho& t, Elo elo, const Quadro& q) {
  t.elo = elo;
  t.mensagem = q.tipo;
  t.seq = q.seq;
  t.vez = vez_;
  ocupada_ = true;
  v_.diagnostica(t);
}

void Sessao::atende(Elo elo, const Quadro& q, uint32_t agoraMs) {
  if (elo == Elo::Usb) ultimoPedidoUsb_ = agoraMs;
  auto diz = [&](uint8_t codigo) { responde(elo, q.tipo, q.seq, codigo); };

  if (q.tipo == HELLO) {
    if (q.n != 1 || q.dados[0] < kVersao) return diz(kPedidoInvalido);
    if (dono_ != elo) {
      falha(kFalhaLigacao, kPerdeuAVez, agoraMs);  // ainda vai para o dono anterior, se houver
      trocaDono(elo);
    }
    uint8_t d[64] = {kVersao, kModelo};
    poe32(d + 2, kCapacidades | (viagens_ ? kCapacidadeViagens : 0) | (atualizacao_ ? kCapacidadeAtualizacao : 0));
    if (atualizacao_) atualizacao_->aprova();
    size_t n = 6;
    for (const char* s : {id_.programa, id_.numero}) {
      size_t t = strnlen(s, 24);
      memcpy(d + n, s, t);
      d[n + t] = 0;
      n += t + 1;
    }
    return responde(elo, q.tipo, q.seq, kCerto, d, n);
  }
  if (elo != dono_) return diz(kOcupada);

  if (q.tipo >= ATUALIZA_INICIO && q.tipo <= ATUALIZA_CANCELA && atualizacao_) return atendeAtualizacao(elo, q, agoraMs);
  if (atualizacao_ && atualizacao_->ativa() && q.tipo != STATUS) return diz(kOcupada);

  bool conhecido = (q.tipo >= GRAVACAO_DE && q.tipo <= GRAVACAO_ATE) || q.tipo == CCD_SEND || q.tipo == SCI_REQUEST ||
                   (q.tipo >= OBD_OPEN && q.tipo <= OBD_CLOSE);
  if (conhecido && !soLeitura(q.tipo, q.dados, q.n)) {
    // Chave desligada: não permitido. Ligada: esta versão ainda não tem nenhum comando de gravação.
    return diz(chaveGravar_ ? kNaoFaz : kNaoPermitido);
  }
  switch (q.tipo) {
    case STATUS: {
      if (q.n) return diz(kPedidoInvalido);
      uint8_t d[24];
      situacao(d, agoraMs);
      return responde(elo, q.tipo, q.seq, kCerto, d, sizeof d);
    }
    case VIAGENS: case VIAGEM_PAGINA:
      if (!viagens_) return diz(kDesconhecido);
      if (q.n != 4) return diz(kPedidoInvalido);
      return respondeViagens(elo, q);
    case CCD_CONFIG:
      if (q.n != 1 || q.dados[0] > 1) return diz(kPedidoInvalido);
      if (q.dados[0] == 0) desligaCcd();
      else if (!ccdLigada_) {
        desligaCcd();
        ccdLigada_ = true;
        ligadaEm_ = agoraMs;
      }
      return diz(kCerto);
    case CCD_FILTER:
      filtro_.reset();
      for (size_t i = 0; i < q.n; i++) filtro_.set(q.dados[i]);
      filtrando_ = q.n != 0;
      return diz(kCerto);

    case OBD_OPEN: {
      if (q.n != 1) return diz(kPedidoInvalido);
      if (ocupada_) return diz(kOcupada);
      if (bateriaMv_ < kBateriaMinimaMv) return diz(kTensaoBaixa);
      // Sessão ainda viva, de antes de o celular reconectar: despertar de novo confundiria o módulo.
      if (obdAberto_) {
        ultimoPedidoObd_ = agoraMs;
        return responde(elo, q.tipo, q.seq, kCerto, chaves_, 2);
      }
      Trabalho t;
      t.tipo = Trabalho::AbreObd;
      t.endereco = q.dados[0];
      return enviaTrabalho(t, elo, q);
    }
    case OBD_REQUEST: {
      if (q.n < 3 || q.n > 9 || le16(q.dados) == 0) return diz(kPedidoInvalido);
      if (ocupada_) return diz(kOcupada);
      if (!obdAberto_) return diz(kObdFechado);
      if (bateriaMv_ < kBateriaMinimaMv) return diz(kTensaoBaixa);
      Trabalho t;
      t.tipo = Trabalho::PedeObd;
      t.prazoMs = le16(q.dados);
      t.n = q.n - 2u;
      memcpy(t.bytes, q.dados + 2, t.n);
      ultimoPedidoObd_ = agoraMs;
      return enviaTrabalho(t, elo, q);
    }
    case OBD_CLOSE: {
      if (q.n) return diz(kPedidoInvalido);
      if (ocupada_) return diz(kOcupada);
      if (!obdAberto_) return diz(kCerto);
      obdAberto_ = false;
      Trabalho t;
      return enviaTrabalho(t, elo, q);
    }
    case SCI_REQUEST: {
      const uint8_t* d = q.dados;
      if (q.n < 11 || (d[0] != 1 && d[0] != 2) || d[1] > 1 || (d[2] != 1 && d[2] != 2) || d[3] > 1 ||
          !le16(d + 4) || !le16(d + 6) || !le16(d + 8)) {
        return diz(kPedidoInvalido);
      }
      if (d[0] == 2) return diz(kNaoFaz);
      if (ocupada_ || obdAberto_) return diz(kOcupada);
      if (bateriaMv_ < kBateriaMinimaMv) return diz(kTensaoBaixa);
      Trabalho t;
      t.tipo = Trabalho::Sci;
      t.sci.configB = d[1];
      t.sci.esperaEco = d[3] & 1;
      t.sci.prazoMs = le16(d + 4);
      t.sci.maximo = le16(d + 6);
      t.sci.silencioMs = le16(d + 8);
      t.sci.n = q.n - 10u;
      memcpy(t.sci.bytes, d + 10, t.sci.n);
      return enviaTrabalho(t, elo, q);
    }
    default:
      return diz(kDesconhecido);
  }
}

void Sessao::respondeViagens(Elo elo, const Quadro& q) {
  uint32_t pedido = le16(q.dados) | (uint32_t)le16(q.dados + 2) << 16;
  uint8_t d[kMaxDados - 1];
  if (q.tipo == VIAGEM_PAGINA) {
    if (!viagens_->pagina(pedido, d)) return responde(elo, q.tipo, q.seq, kPedidoInvalido);
    return responde(elo, q.tipo, q.seq, kCerto, d, kPagina);
  }
  poe32(d, viagens_->epoca());
  poe32(d + 4, viagens_->agora());
  poe32(d + 8, viagens_->ultima());
  size_t n = 12;
  for (size_t i = 0; i < viagens_->quantas() && n + 24 <= sizeof d; i++) {
    const Viagem& v = viagens_->viagem(i);
    if (v.numero < pedido) continue;
    for (uint32_t x : {v.numero, v.epoca, v.inicio, v.fim, v.primeira, v.paginas}) {
      poe32(d + n, x);
      n += 4;
    }
  }
  responde(elo, q.tipo, q.seq, kCerto, d, n);
}

// Nada aqui chega ao carro: só a memória da própria placa muda.
void Sessao::atendeAtualizacao(Elo elo, const Quadro& q, uint32_t agoraMs) {
  auto diz = [&](uint8_t codigo) { responde(elo, q.tipo, q.seq, codigo); };
  Atualizacao& a = *atualizacao_;
  switch (q.tipo) {
    case ATUALIZA_INICIO:
      if (q.n != 4) return diz(kPedidoInvalido);
      if (ocupada_ || obdAberto_ || (a.ativa() && a.completa())) return diz(kOcupada);
      if (bateriaMv_ < kBateriaMinimaMv) return diz(kTensaoBaixa);
      if (bateriaMv_ >= kMotorLigadoMv) return diz(kMotorLigado);
      if (!a.autorizada()) return diz(kNaoPermitido);  // falta o toque no BOOT
      desligaCcd();
      return diz(a.comeca(le32(q.dados), agoraMs) ? kCerto : kPedidoInvalido);
    case ATUALIZA_BLOCO: {
      if (q.n < 5) return diz(kPedidoInvalido);
      Atualizacao::Bloco b = a.bloco(le32(q.dados), q.dados + 4, q.n - 4u, agoraMs);
      if (b == Atualizacao::Recusado) return diz(kFalhaInterna);
      uint8_t d[4];
      poe32(d, (uint32_t)a.recebido());
      return responde(elo, q.tipo, q.seq, b == Atualizacao::Aceito ? kCerto : kPedidoInvalido, d, sizeof d);
    }
    case ATUALIZA_FIM:
      if (q.n || !a.completa()) return diz(kPedidoInvalido);
      return diz(a.termina(agoraMs) ? kCerto : kFalhaInterna);
    default:
      a.desiste();
      return diz(kCerto);
  }
}

void Sessao::terminou(const Resultado& r, uint32_t agoraMs) {
  const Trabalho& t = r.trabalho;
  ocupada_ = false;
  if (t.mensagem && (r.codigo == kCerto || r.codigo == kSomaErrada)) carroRespondeu_ = true;
  const uint8_t* dados = r.dados;
  size_t n = r.n;
  uint8_t comHora[4 + kMaxRespostaSci];

  if (t.tipo == Trabalho::AbreObd && r.codigo == kCerto) {
    obdAberto_ = true;
    memcpy(chaves_, r.dados, 2);
    ultimoPedidoObd_ = ultimaRespostaObd_ = agoraMs;
    sciUsada_ = false;
  } else if (t.tipo == Trabalho::PedeObd) {
    ultimoPedidoObd_ = agoraMs;
    if (r.codigo == kCerto || r.codigo == kSomaErrada) ultimaRespostaObd_ = agoraMs;
  } else if (t.tipo == Trabalho::Sci) {
    sciUsada_ = true;
    ultimaSci_ = agoraMs;
    poe32(comHora, agoraMs);
    memcpy(comHora + 4, r.dados, r.n);
    dados = comHora;
    n += 4;
  }
  // Se quem pediu já caiu ou perdeu a vez, ninguém espera esta resposta.
  if (t.mensagem && t.elo == dono_ && t.vez == vez_) responde(t.elo, t.mensagem, t.seq, r.codigo, dados, n);
}

void Sessao::blocoCcd(const uint8_t* b, size_t n, bool erroDeLinha, uint32_t agoraMs) {
  if (viagens_ && dono_ == Elo::Nenhum) {
    separaCcd(b, n, erroDeLinha, [&](const uint8_t* m, size_t t, bool certa) {
      if (certa) viagens_->mensagem(m, t);
    });
  }
  if (!ccdLigada_) return;
  separaCcd(b, n, erroDeLinha, [&](const uint8_t* m, size_t t, bool certa) {
    if (certa) {
      validas_++;
      ultimaValida_ = agoraMs;
      ccdOuviu_ = true;
    } else {
      erradas_++;
    }
    if (filtrando_ && !filtro_.test(m[0])) return;
    uint8_t d[5 + kMaxBlocoCcd];
    if (t > kMaxBlocoCcd) return;
    poe32(d, agoraMs);
    d[4] = certa ? 0 : 1;
    memcpy(d + 5, m, t);
    if (!avisa(CCD_FRAME, d, 5 + t)) descartadas_++;
  });
}

void Sessao::tique(uint32_t agoraMs, uint16_t bateriaMv, bool ccdBaixa) {
  bateriaMv_ = bateriaMv;
  if (viagens_) viagens_->tique(bateriaMv);
  if (atualizacao_) atualizacao_->tique(agoraMs);

  // O cabo ligado não diz se o programa do computador continua aberto. Sem ninguém do outro lado, a placa volta a gravar.
  if (dono_ == Elo::Usb && agoraMs - ultimoPedidoUsb_ >= kUsbSemPedidosMs) caiu(Elo::Usb);

  for (Elo elo : {Elo::Bluetooth, Elo::Usb}) {
    int i = (int)elo - 1;
    if (leitores_[i].pelaMetade() && agoraMs - ultimoPedaco_[i] > kPedacoMs) {
      leitores_[i].desistePedaco([&](const Quadro& q) { atende(elo, q, agoraMs); });
    }
  }

  // Em repouso e entre os bits a rede volta ao nível alto o tempo todo; baixa sem parar é curto ou fio preso.
  if (ccdLigada_) {
    if (!ccdBaixa) {
      ccdBaixa_ = ccdPresa_ = false;
    } else if (!ccdBaixa_) {
      ccdBaixa_ = true;
      ccdBaixaDesde_ = agoraMs;
    } else if (!ccdPresa_ && agoraMs - ccdBaixaDesde_ >= kPresaMs) {
      ccdPresa_ = true;
      falha(kFalhaCcd, kLinhaPresa, agoraMs);
    }
  }

  if (!ocupada_) {
    bool semPedidos = agoraMs - ultimoPedidoObd_ >= kSessaoMs;
    if (obdAberto_ && (semPedidos || agoraMs - ultimaRespostaObd_ >= kSessaoMs)) {
      obdAberto_ = false;
      falha(kFalhaObd, semPedidos ? kSemPedidos : kCarroParou, agoraMs);
      ocupada_ = true;
      v_.diagnostica(Trabalho{});
    } else if (sciUsada_ && !obdAberto_ && agoraMs - ultimaSci_ >= kSessaoMs) {
      sciUsada_ = false;
      ocupada_ = true;
      v_.diagnostica(Trabalho{});
    }
  }

  // Volta a avisar só depois de a tensão se recuperar, para não repetir a cada oscilação da partida.
  if (bateriaMv < kBateriaMinimaMv) {
    if (!avisouBateria_) falha(kFalhaEnergia, kBateriaBaixa, agoraMs);
    avisouBateria_ = true;
  } else if (bateriaMv > kBateriaMinimaMv + 500) {
    avisouBateria_ = false;
  }

  if (agoraMs - ultimoBatimento_ >= kBatimentoMs) {
    ultimoBatimento_ = agoraMs;
    uint8_t d[24];
    situacao(d, agoraMs);
    avisa(HEARTBEAT, d, sizeof d);
  }
}

}  // namespace leitor
