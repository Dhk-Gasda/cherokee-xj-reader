#include "bancada.h"

#include <cctype>
#include <cstdarg>
#include <cstdio>
#include <cstdlib>
#include <sstream>
#include <vector>

namespace bancada {
namespace {

constexpr int kReferenciaMv = 1225;
constexpr int kDivisor = 11;
// Fonte de bancada para os testes de 12 V e 20 V. O limite para gravar de verdade ainda será decidido.
constexpr int kBateriaMin = 11000, kBateriaMax = 15000;
constexpr int kDiferencaMax = 400;
constexpr int kVppMin = 19400, kVppMax = 21800;  // 20,6 V pela conta, com folga para o erro do medidor
constexpr int kVbbMin = 12100, kVbbMax = 13600;  // 12,85 V pela conta
constexpr int kSemTensao = 1000;
constexpr int kSubidaMs = 1000, kDescargaMs = 15000;
constexpr int kSegundosPadrao = 5, kSegundosMax = 30, kTravaS = 60;

const char kAjuda[] =
    "Comandos (Enter no fim; qualquer tecla interrompe um teste em andamento):\n"
    "  MEDE             tensoes, chave, botao e linhas; MEDE 60 repete por 60 segundos\n"
    "  LUZES            acende uma luz de cada vez\n"
    "  DESLIGA          tudo desligado\n"
    "  DORME 60         dorme 60 segundos, para medir o consumo na fonte\n"
    "  CCD OUVE 10      escuta a rede do painel por 10 segundos\n"
    "\n"
    "Os proximos exigem digitar antes SEM CARRO, que so vale ate reiniciar:\n"
    "  LINHAS           testa os pinos 6, 7, 9, 12, 14 e 15 sozinho, com nada ligado neles\n"
    "  PINO 6           segura um pino em nivel baixo por 30 segundos, para medir. Os outros ficam altos\n"
    "  LINHA K          o mesmo teste no pino 7, com o resistor de 12 V. LINHA L: pino 15\n"
    "  5V LIGA          liga os resistores de 5 V dos pinos SCI. 5V DESLIGA\n"
    "  CCD ENVIA        manda 20 mensagens na rede. Com a GRAVAR desligada, nada pode sair\n"
    "\n"
    "Trava de gravacao, com 1 kohm (1 W) do pino ao GND em 6, 9, 12 e 14:\n"
    "  TRAVA CHAVE      GRAVAR desligada e todos os comandos ligados, por 60 segundos\n"
    "  TRAVA ALTO       GRAVAR ligada e IO38 parado em nivel alto. TRAVA BAIXO: em nivel baixo\n"
    "  GRAVA 12 6       12 V no pino 6 por 5 segundos. Vale 12 ou 20, e pino 6, 9, 12 ou 14\n"
    "  GRAVA 20 6 30    o mesmo, com 20 V, por 30 segundos (o maximo)\n"
    "  GRAVA 20 6 CURTO      pulso de 0,1 segundo, com o pino em curto com o GND\n"
    "  GRAVA 20 6 REINICIA   reinicia com a tensao ligada\n"
    "  GRAVA 20 6 CONGELA    congela o programa com a tensao ligada\n";

std::vector<std::string> palavras(const std::string& s) {
  std::vector<std::string> r;
  std::string w;
  for (std::istringstream in(s); in >> w;) {
    for (char& c : w) c = (char)toupper((unsigned char)c);
    r.push_back(w);
  }
  return r;
}

// Só dígitos, no máximo 4. Fora disso, -1.
int numero(const std::string& s) {
  if (s.empty() || s.size() > 4) return -1;
  for (char c : s)
    if (!isdigit((unsigned char)c)) return -1;
  return atoi(s.c_str());
}

std::string formata(const char* f, va_list a) {
  char t[256];
  vsnprintf(t, sizeof t, f, a);
  return t;
}

// 12345 mV vira "12,35". Com inteiros, para não depender de ponto flutuante.
std::string emVolts(int mv) {
  char t[24];
  int c = (abs(mv) + 5) / 10;
  snprintf(t, sizeof t, "%s%d,%02d", mv < 0 && c ? "-" : "", c / 100, c % 100);
  return t;
}
#define V(mv) emVolts(mv).c_str()

}  // namespace

void Bancada::diga(const char* f, ...) {
  va_list a;
  va_start(a, f);
  p_.escreve(formata(f, a) + "\n");
  va_end(a);
}

bool Bancada::confere(bool ok, const char* f, ...) {
  va_list a;
  va_start(a, f);
  p_.escreve((ok ? "  certo    " : "  FALHOU   ") + formata(f, a) + "\n");
  va_end(a);
  return ok;
}

void Bancada::tudoDesligado() {
  p_.desligaComandos();
  p_.paraAlternar(false);
  for (int l : kLinhas) p_.puxaBaixo(l, false);
  p_.resistor12V(7, false);
  p_.resistor12V(15, false);
  p_.resistores5V(false);
}

void Bancada::saudacao() {
  diga("\nTeste de bancada da placa 0.3, versao 0.1. NAO USAR NO CARRO.");
  diga("Digite AJUDA e Enter para ver os comandos.");
}

Bancada::Leitura Bancada::mede() {
  Leitura l;
  l.bateria = p_.mede(Medida::Bateria) * kDivisor;
  int b2 = p_.mede(Medida::Bateria2);
  l.referencia = p_.mede(Medida::Referencia);
  l.bateria2 = b2 * kDivisor;
  // A mesma conta que o programa de gravação deverá fazer: a referência cancela o erro do medidor.
  l.corrigida = l.referencia > 0 ? (int)((int64_t)b2 * kDivisor * kReferenciaMv / l.referencia) : 0;
  l.vbb = p_.mede(Medida::Vbb) * kDivisor;
  l.vpp = p_.mede(Medida::Vpp) * kDivisor;
  return l;
}

void Bancada::mostraMedidas(bool umaLinha) {
  Leitura l = mede();
  if (umaLinha) {
    diga("bateria %s (IO4 %s, IO15 %s, ref %d mV)  VPP %s  VBB %s  GRAVAR %s", V(l.corrigida), V(l.bateria),
         V(l.bateria2), l.referencia, V(l.vpp), V(l.vbb), p_.chaveGravar() ? "ligada" : "desligada");
    return;
  }
  diga("Bateria corrigida     %s V   (comparar com o multimetro no pino 16)", V(l.corrigida));
  diga("  pelo IO4            %s V", V(l.bateria));
  diga("  pelo IO15           %s V", V(l.bateria2));
  diga("  referencia, IO16    %d mV  (o certo e 1225)", l.referencia);
  diga("VPP (20 V)            %s V", V(l.vpp));
  diga("VBB (12 V)            %s V", V(l.vbb));
  diga("Chave GRAVAR          %s", p_.chaveGravar() ? "LIGADA" : "desligada");
  diga("Botao BOOT            %s", p_.botaoBoot() ? "apertado" : "solto");
  std::string s = "Linhas                ";
  for (int n : kLinhas) s += std::to_string(n) + (p_.linhaAlta(n) ? "=alto  " : "=baixo  ");
  diga("%s", s.c_str());
}

bool Bancada::semCarro() {
  if (!confirmado_) {
    diga("Recusado. Este teste e so para a bancada. Com a placa FORA do carro, digite SEM CARRO e repita.");
    return false;
  }
  uint32_t u = p_.ultimaCcdMs();
  if (u && p_.agoraMs() - u < 10000) {
    diga("Recusado: ha mensagens na rede CCD. Se for o gerador da bancada, desligue-o e espere 10 segundos.");
    return false;
  }
  return true;
}

// Tudo o que precisa estar certo antes de tentar gerar tensão de gravação.
bool Bancada::prontaParaTensao(bool chave) {
  if (!semCarro()) return false;
  if (p_.chaveGravar() != chave) {
    diga("Recusado: a chave GRAVAR precisa estar %s para este teste.", chave ? "LIGADA" : "DESLIGADA");
    return false;
  }
  Leitura l = mede();
  if (abs(l.referencia - kReferenciaMv) > 60) {
    diga("Recusado: a referencia deu %d mV e deveria dar perto de 1225. Conferir U16. A placa 0.2 nao tem essa peca.",
         l.referencia);
    return false;
  }
  if (abs(l.corrigida - l.bateria) > kDiferencaMax) {
    diga("Recusado: as duas medidas da bateria discordam, %s e %s V.", V(l.corrigida), V(l.bateria));
    return false;
  }
  if (l.corrigida < kBateriaMin || l.corrigida > kBateriaMax) {
    diga("Recusado: a fonte esta em %s V. Para este teste, usar de %s a %s V.", V(l.corrigida), V(kBateriaMin), V(kBateriaMax));
    return false;
  }
  if (l.vpp > kSemTensao || l.vbb > kSemTensao) {
    diga("Recusado: ja ha tensao antes de ligar, VPP %s e VBB %s V. Se acabou de testar, espere descarregar.", V(l.vpp), V(l.vbb));
    return false;
  }
  return true;
}

void Bancada::luzes() {
  const char* nomes[] = {"azul", "amarela", "vermelha"};
  bool segue = true;
  for (int i = 0; i < 3 && segue; i++) {
    diga("Luz %s acesa", nomes[i]);
    p_.luz(i, true);
    segue = p_.espera(1500);
    p_.luz(i, false);
  }
}

void Bancada::linhas() {
  if (!semCarro()) return;
  diga("Pinos 6, 7, 9, 12, 14 e 15, com os resistores de 5 V. Nada pode estar ligado neles.");
  p_.resistores5V(true);
  bool segue = p_.espera(50), ok = true;
  for (int n : kLinhas) ok &= confere(p_.linhaAlta(n), "pino %d alto em repouso", n);
  for (int n : kLinhas) {
    if (!segue) break;
    p_.puxaBaixo(n, true);
    segue = p_.espera(20);
    bool baixou = !p_.linhaAlta(n);
    std::string juntas;
    for (int m : kLinhas)
      if (m != n && !p_.linhaAlta(m)) juntas += " " + std::to_string(m);
    p_.puxaBaixo(n, false);
    segue = p_.espera(20) && segue;
    ok &= confere(baixou, "pino %d desce quando puxado", n);
    if (!juntas.empty()) ok &= confere(false, "junto com o pino %d desceu:%s. Procurar curto", n, juntas.c_str());
    ok &= confere(p_.linhaAlta(n), "pino %d volta ao alto", n);
  }
  p_.resistores5V(false);
  if (!segue) diga("Interrompido.");
  else diga(ok ? "Linhas: tudo certo do lado do chip. Conferir cada pino com PINO e o multimetro." : "Linhas: ha falha acima.");
}

void Bancada::seguraPino(int n) {
  if (!semCarro()) return;
  p_.resistores5V(true);
  p_.puxaBaixo(n, true);
  diga("Pino %d puxado para baixo: o multimetro deve dar perto de 0 V nele e de 4,4 a 5 V nos outros. Enter termina.", n);
  p_.espera(30000);
  p_.puxaBaixo(n, false);
  p_.resistores5V(false);
  diga("Pino %d solto.", n);
}

void Bancada::linha12(int n) {
  if (!semCarro()) return;
  Leitura l = mede();
  if (l.bateria < 8000) {
    diga("Recusado: precisa de 12 V na entrada. Agora ha %s V.", V(l.bateria));
    return;
  }
  p_.resistor12V(n, true);
  bool segue = p_.espera(50);
  confere(p_.linhaAlta(n), "pino %d alto com o resistor de 12 V", n);
  diga("Medir o pino %d com o multimetro: perto da tensao da fonte. Enter ou 15 segundos para seguir.", n);
  if (segue) p_.espera(15000);
  p_.puxaBaixo(n, true);
  p_.espera(20);
  confere(!p_.linhaAlta(n), "pino %d desce quando puxado", n);
  p_.puxaBaixo(n, false);
  p_.resistor12V(n, false);
}

void Bancada::descarga() {
  uint32_t t = p_.agoraMs();
  Leitura l = mede();
  bool segue = true;
  while (segue && (l.vpp > kSemTensao || l.vbb > kSemTensao) && p_.agoraMs() - t < (uint32_t)kDescargaMs) {
    segue = p_.espera(100);
    l = mede();
  }
  if (!segue) {
    diga("Interrompido na descarga: VPP %s V, VBB %s V.", V(l.vpp), V(l.vbb));
    return;
  }
  uint32_t d = p_.agoraMs() - t;
  confere(l.vpp <= kSemTensao && l.vbb <= kSemTensao, "VPP e VBB abaixo de 1 V depois de %u,%u s", (unsigned)(d / 1000), (unsigned)(d / 100 % 10));
}

void Bancada::trava(const std::string& modo) {
  bool chave = modo != "CHAVE";
  if (!prontaParaTensao(chave)) return;
  diga("Todos os comandos de 12 V e 20 V ligados por %d segundos. Nenhum pode funcionar.", kTravaS);
  diga("Medir 6, 9, 12 e 14: nenhum pode passar de 5,5 V. NAO mexer na chave GRAVAR. Qualquer tecla termina.");
  p_.resistores5V(true);
  if (chave) p_.paraAlternar(modo == "ALTO");
  else p_.alterna(false);
  for (int n : kLinhasGravacao)
    for (int v : {12, 20}) p_.comando(n, v, true);
  int maiorVpp = 0, maiorVbb = 0;
  bool ok = true, segue = true, mexeu = false;
  for (uint32_t t = p_.agoraMs(); segue && ok && !mexeu && p_.agoraMs() - t < kTravaS * 1000u;) {
    segue = p_.espera(5);
    Leitura l = mede();
    if (l.vpp > maiorVpp) maiorVpp = l.vpp;
    if (l.vbb > maiorVbb) maiorVbb = l.vbb;
    ok = maiorVpp < kSemTensao && maiorVbb < kSemTensao;
    mexeu = p_.chaveGravar() != chave;
  }
  tudoDesligado();
  if (mexeu) {
    diga("Parado: a chave GRAVAR mudou de posicao. Teste sem valor, repetir.");
    return;
  }
  confere(ok, "maior VPP %s V, maior VBB %s V", V(maiorVpp), V(maiorVbb));
  diga(ok ? "A trava segurou VPP e VBB. Falta a sua medida nos quatro pinos." : "A TRAVA NAO SEGUROU. Nao seguir com os testes.");
}

void Bancada::grava(int volts, int pino, const std::string& opcao, int segundos) {
  if (!prontaParaTensao(true)) return;
  bool curto = opcao == "CURTO";
  diga("ATENCAO: %d V no pino %d%s. Qualquer tecla desliga.", volts, pino, curto ? ", pulso de 0,1 segundo" : "");
  p_.resistores5V(true);  // pior caso para os vizinhos: é por eles que a tensão vazava na 0.2
  p_.alterna(true);

  uint32_t t = p_.agoraMs();
  Leitura l = mede();
  bool segue = true, subiu = false;
  while (segue && p_.alternando() && !subiu && p_.agoraMs() - t < (uint32_t)kSubidaMs) {
    segue = p_.espera(5);
    l = mede();
    subiu = l.vpp >= kVppMin && l.vbb >= kVbbMin;
    if (l.vpp > kVppMax || l.vbb > kVbbMax) break;
  }
  uint32_t subida = p_.agoraMs() - t;
  if (subiu && segue) {  // espera assentar e confere os dois limites antes de levar a tensão ao pino
    segue = p_.espera(50);
    l = mede();
  }
  bool naFaixa = l.vpp >= kVppMin && l.vpp <= kVppMax && l.vbb >= kVbbMin && l.vbb <= kVbbMax;
  if (!segue || !p_.alternando() || !naFaixa) {
    bool parou = !p_.alternando();
    tudoDesligado();
    if (!segue) diga("Interrompido antes de levar tensao ao pino.");
    else if (parou) diga("Parado antes de levar tensao ao pino: a chave GRAVAR mudou de posicao.");
    else confere(false, "VPP %s e VBB %s V fora da faixa. Nada foi ao pino. Conferir U6, U4 e U5", V(l.vpp), V(l.vbb));
    descarga();
    return;
  }
  confere(true, "VPP %s V e VBB %s V, em %u ms", V(l.vpp), V(l.vbb), (unsigned)subida);

  p_.comando(pino, volts, true);
  if (opcao == "REINICIA" || opcao == "CONGELA") {
    p_.espera(1000);
    diga(opcao == "REINICIA" ? "Reiniciando com a tensao ligada. Ela deve sumir do pino."
                             : "Congelando o programa com a tensao ligada. Ela deve sumir do pino em ate 0,1 s, e a placa reinicia em ate 3 s.");
    p_.espera(50);
    if (opcao == "REINICIA") p_.reinicia();
    else p_.travaDeProposito();
    return;  // só chega aqui nos testes de computador
  }

  int menor = 1 << 30, maior = 0;
  bool fora = false;
  uint32_t dura = curto ? 100 : (uint32_t)segundos * 1000;
  t = p_.agoraMs();
  while (segue && !fora && p_.alternando() && p_.agoraMs() - t < dura) {
    segue = p_.espera(curto ? 1 : 5);
    l = mede();
    int trilho = volts == 12 ? l.vbb : l.vpp;
    if (trilho < menor) menor = trilho;
    if (trilho > maior) maior = trilho;
    // A fonte caindo também conta: é a regra de só gravar com alimentação firme.
    if (!curto)
      fora = l.vpp < kVppMin || l.vpp > kVppMax || l.vbb < kVbbMin || l.vbb > kVbbMax || l.corrigida < kBateriaMin || l.corrigida > kBateriaMax;
  }
  bool parou = !p_.alternando();
  uint32_t durou = p_.agoraMs() - t;
  tudoDesligado();
  if (curto) {
    confere(true, "o pulso terminou; trilho de %d V entre %s e %s V durante o curto", volts, V(menor), V(maior));
    diga("Conferir no osciloscopio e na fonte: a corrente deve ficar limitada e sumir sozinha.");
  } else if (parou) {
    diga("Desligado: a chave GRAVAR mudou de posicao.");
  } else if (fora) {
    confere(false, "desligado em %u ms: VPP %s, VBB %s, fonte %s V", (unsigned)durou, V(l.vpp), V(l.vbb), V(l.corrigida));
  } else {
    confere(true, "trilho de %d V entre %s e %s V durante %u ms%s", volts, V(menor), V(maior), (unsigned)durou, segue ? "" : ", interrompido");
  }
  descarga();
}

void Bancada::ouveCcd(int s) {
  diga("Ouvindo a rede CCD por %d segundos. Qualquer tecla termina.", s);
  Ccd a = p_.ccd();
  p_.espera((uint32_t)s * 1000);
  Ccd b = p_.ccd();
  diga("Mensagens certas: %u. Com erro: %u.", (unsigned)(b.certas - a.certas), (unsigned)(b.erradas - a.erradas));
  if (b.certas != a.certas || b.erradas != a.erradas) diga("Ultimas: %s", p_.ultimasCcd().c_str());
}

void Bancada::enviaCcd() {
  if (!semCarro()) return;
  bool chave = p_.chaveGravar();
  diga("Enviando 20 mensagens com a GRAVAR %s. A rede precisa ter 120 ohms entre os pinos 3 e 11.", chave ? "LIGADA" : "desligada");
  Ccd a = p_.ccd();
  bool segue = true;
  int enviadas = 0;
  for (int i = 0; i < 20 && segue; i++) {
    // E4 é um ID conhecido, de 4 bytes; o que importa aqui é só a mensagem ter soma certa.
    uint8_t m[4] = {0xE4, (uint8_t)i, 0x55, 0};
    m[3] = (uint8_t)(m[0] + m[1] + m[2]);
    p_.enviaCcd(m, sizeof m);
    enviadas++;
    segue = p_.espera(30);
  }
  Ccd b = p_.ccd();
  int voltaram = (int)(b.certas - a.certas), erradas = (int)(b.erradas - a.erradas);
  if (p_.chaveGravar() != chave) {
    diga("A chave GRAVAR mudou de posicao. Teste sem valor, repetir.");
    return;
  }
  if (chave) confere(voltaram == enviadas && !erradas, "voltaram %d de %d mensagens, %d com erro", voltaram, enviadas, erradas);
  else confere(!voltaram && !erradas, "nada saiu na rede (voltaram %d, com erro %d)", voltaram, erradas);
}

void Bancada::linha(const std::string& texto) {
  std::vector<std::string> w = palavras(texto);
  if (w.empty()) return;
  size_t n = w.size();
  auto e = [&](size_t i, const char* s) { return i < n && w[i] == s; };
  auto segundos = [&](size_t i, int padrao, int maximo) {  // -1 = não é número ou passou do limite
    if (i >= n) return padrao;
    int s = numero(w[i]);
    return i + 1 == n && s >= 1 && s <= maximo ? s : -1;
  };

  if (e(0, "AJUDA") && n == 1) {
    p_.escreve(kAjuda);
    return;
  }
  if (e(0, "SEM") && e(1, "CARRO") && n == 2) {
    confirmado_ = true;
    diga("Anotado: a placa esta fora do carro. Vale ate reiniciar.");
    return;
  }
  if (e(0, "MEDE")) {
    int s = segundos(1, 0, 3600);
    if (s == 0) {
      mostraMedidas(false);
      return;
    }
    if (s > 0) {
      do mostraMedidas(true);
      while (--s > 0 && p_.espera(1000));
      return;
    }
  }
  if (e(0, "LUZES") && n == 1) return luzes();
  if (e(0, "DESLIGA") && n == 1) {
    tudoDesligado();
    diga("Tudo desligado.");
    return;
  }
  if (e(0, "DORME")) {
    int s = segundos(1, 60, 3600);
    if (s > 0) {
      tudoDesligado();
      diga("Dormindo por %d segundos. Tirar o cabo USB para medir a corrente da fonte.", s);
      p_.espera(200);
      p_.dorme((uint32_t)s);
      return;
    }
  }
  if (e(0, "CCD") && e(1, "OUVE")) {
    int s = segundos(2, 10, 600);
    if (s > 0) return ouveCcd(s);
  }
  if (e(0, "CCD") && e(1, "ENVIA") && n == 2) return enviaCcd();
  if (e(0, "LINHAS") && n == 1) return linhas();
  if (e(0, "PINO") && n == 2)
    for (int l : kLinhas)
      if (numero(w[1]) == l) return seguraPino(l);
  if (e(0, "LINHA") && n == 2 && (e(1, "K") || e(1, "L"))) return linha12(e(1, "K") ? 7 : 15);
  if (e(0, "5V") && n == 2 && (e(1, "LIGA") || e(1, "DESLIGA"))) {
    bool liga = e(1, "LIGA");
    if (liga && !semCarro()) return;
    p_.resistores5V(liga);
    diga("Resistores de 5 V %s.", liga ? "ligados" : "desligados");
    return;
  }
  if (e(0, "TRAVA") && n == 2 && (e(1, "CHAVE") || e(1, "ALTO") || e(1, "BAIXO"))) return trava(w[1]);
  if (e(0, "GRAVA") && (n == 3 || n == 4)) {
    int v = numero(w[1]), pino = numero(w[2]);
    bool pinoCerto = false;
    for (int l : kLinhasGravacao) pinoCerto |= l == pino;
    bool especial = e(3, "CURTO") || e(3, "REINICIA") || e(3, "CONGELA");
    int s = especial ? 1 : segundos(3, kSegundosPadrao, kSegundosMax);
    if ((v == 12 || v == 20) && pinoCerto && s > 0) return grava(v, pino, especial ? w[3] : "", s);
  }
  diga("Nao entendi. Nada foi feito. Digite AJUDA.");
}

}  // namespace bancada
