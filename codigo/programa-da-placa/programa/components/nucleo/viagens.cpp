#include "viagens.h"

#include <cstring>

#include "ccd.h"
#include "quadro.h"

namespace leitor {
namespace {

constexpr uint8_t kRotacao = 0xE4, kVelocidade = 0x24;
constexpr uint8_t kRotacaoLigado = 13;        // × 32 = 416 rpm; o motor de partida não chega lá
constexpr uint16_t kCarregandoMv = 13500;
// A mesma mensagem se repete várias vezes por segundo: guarda só o que mudou, e de tempos em tempos o que não mudou.
constexpr uint32_t kRapidas = 10, kOutras = 50, kRepete = 100;
constexpr uint32_t kPaginaVelha = 250;        // cabe em 1 byte, e limita o que se perde sem energia

uint32_t le32(const uint8_t* p) { return le16(p) | (uint32_t)le16(p + 2) << 16; }

bool inteira(const uint8_t* p) {
  return p[kPagMarca] == kMarcaPagina && p[kPagUsados] <= kPagSoma - kPagRegistros &&
         le16(p + kPagSoma) == crc16(p, kPagSoma);
}

bool apagada(const uint8_t* p) {
  for (size_t i = 0; i < kPagina; i++) if (p[i] != 0xFF) return false;
  return true;
}

}  // namespace

void Viagens::inicia() {
  total_ = g_.tamanho() / kSetor * kPaginasPorSetor;
  n_ = 0;
  proxima_ = ultimaViagem_ = 0;
  aberta_ = temPagina_ = false;
  falhou_ = total_ < 2 * kPaginasPorSetor;
  if (falhou_) return;

  // O setor mais novo é o que tem a página de número maior. A primeira página pode ter ficado pela metade: vale qualquer uma.
  uint8_t p[kPagina];
  uint32_t setores = total_ / kPaginasPorSetor, novo = 0;
  bool ha = false;
  auto primeiraDoSetor = [&](uint32_t s) -> int64_t {
    for (size_t i = 0; i < kPaginasPorSetor; i++) {
      if (!g_.le((s * kPaginasPorSetor + i) * kPagina, p, kPagina)) return -1;
      if (inteira(p) && le32(p + kPagNumero) % total_ == s * kPaginasPorSetor + i) return le32(p + kPagNumero) - (uint32_t)i;
      if (i == 0 && apagada(p)) return -1;
    }
    return -1;
  };
  for (uint32_t s = 0; s < setores; s++) {
    int64_t q = primeiraDoSetor(s);
    if (q >= 0 && (!ha || (uint32_t)q > novo)) { novo = (uint32_t)q; ha = true; }
  }
  if (!ha) return;

  // Do setor mais antigo ao mais novo. Um setor de uma viagem só não precisa ser lido inteiro.
  for (uint32_t k = setores; k-- > 0;) {
    if (novo < k * kPaginasPorSetor) continue;
    uint32_t base = novo - k * kPaginasPorSetor, s = base % total_ / kPaginasPorSetor;
    if (primeiraDoSetor(s) != (int64_t)base) continue;
    uint8_t fim[kPagina];
    if (k && g_.le((s * kPaginasPorSetor + kPaginasPorSetor - 1) * kPagina, fim, kPagina) && inteira(fim) &&
        le32(fim + kPagNumero) == base + kPaginasPorSetor - 1 && le32(p + kPagNumero) == base &&
        le32(fim + kPagViagem) == le32(p + kPagViagem)) {
      conta(p);
      conta(fim);
      continue;
    }
    for (size_t i = 0; i < kPaginasPorSetor; i++) {
      if (!g_.le((s * kPaginasPorSetor + i) * kPagina, p, kPagina)) continue;
      if (inteira(p) && le32(p + kPagNumero) == base + i) conta(p);
      if (k == 0 && !apagada(p)) proxima_ = base + (uint32_t)i + 1;
    }
  }
}

void Viagens::conta(const uint8_t* p) {
  uint32_t v = le32(p + kPagViagem), numero = le32(p + kPagNumero), hora = le32(p + kPagHora);
  if (n_ == 0 || lista_[n_ - 1].numero != v) {
    if (n_ == kMaxViagens) {
      memmove(lista_, lista_ + 1, (kMaxViagens - 1) * sizeof lista_[0]);
      n_--;
    }
    lista_[n_++] = {v, le32(p + kPagEpoca), hora, hora, numero, 0};
  }
  Viagem& u = lista_[n_ - 1];
  u.fim = hora;
  u.paginas = numero - u.primeira + 1;
  if (v > ultimaViagem_) ultimaViagem_ = v;
}

void Viagens::esqueceSetor(uint32_t paginaNova) {
  if (paginaNova < total_) return;
  uint32_t limite = paginaNova - total_ + kPaginasPorSetor;  // daqui para trás, tudo se foi
  size_t fora = 0;
  for (size_t i = 0; i < n_; i++) {
    Viagem& v = lista_[i];
    uint32_t depois = v.primeira + v.paginas;
    if (depois <= limite) {
      fora = i + 1;
    } else if (v.primeira < limite) {
      // Perdeu o começo: a hora de início passa a ser a da primeira página que ficou.
      uint8_t p[kPagina];
      v.paginas = depois - limite;
      v.primeira = limite;
      if (pagina(limite, p)) v.inicio = le32(p + kPagHora);
    }
  }
  if (fora) {
    memmove(lista_, lista_ + fora, (n_ - fora) * sizeof lista_[0]);
    n_ -= fora;
  }
}

void Viagens::pausa(bool p) {
  if (p && !pausada_) encerra();
  pausada_ = p;
}

void Viagens::encerra() {
  fechaPagina();
  aberta_ = false;
}

void Viagens::comecaPagina(uint32_t agora) {
  memset(pag_, 0xFF, sizeof pag_);
  pag_[kPagMarca] = kMarcaPagina;
  pag_[kPagUsados] = 0;
  poe32(pag_ + kPagViagem, numero_);
  poe32(pag_ + kPagHora, agora);
  poe32(pag_ + kPagEpoca, g_.epoca());
  poe16(pag_ + kPagBateria, bateriaMv_);
  temPagina_ = true;
}

void Viagens::fechaPagina() {
  if (!temPagina_) return;
  temPagina_ = false;
  if (pag_[kPagUsados] == 0) return;
  uint32_t lugar = proxima_ % total_;
  if (lugar % kPaginasPorSetor == 0) {
    esqueceSetor(proxima_);
    if (!g_.apaga(lugar / kPaginasPorSetor)) {
      falhou_ = true;
      aberta_ = false;
      return;
    }
  }
  poe32(pag_ + kPagNumero, proxima_);
  poe16(pag_ + kPagSoma, crc16(pag_, kPagSoma));
  if (g_.grava(lugar * kPagina, pag_, kPagina)) conta(pag_);
  proxima_++;
}

void Viagens::tique(uint16_t bateriaMv) {
  bateriaMv_ = bateriaMv;
  if (falhou_ || pausada_) return;
  uint32_t agora = g_.agora();
  if (bateriaMv >= kCarregandoMv) ultimoMotor_ = agora;
  if (aberta_ && agora - ultimoMotor_ >= kFimDepoisDe) encerra();
  if (temPagina_ && agora - le32(pag_ + kPagHora) >= kPaginaVelha) fechaPagina();
}

void Viagens::mensagem(const uint8_t* m, size_t n) {
  if (falhou_ || pausada_ || n < 3 || tamanhoCcd(m[0]) != n) return;
  uint32_t agora = g_.agora();
  bool girando = m[0] == kRotacao && m[1] >= kRotacaoLigado;
  if (girando || bateriaMv_ >= kCarregandoMv) ultimoMotor_ = agora;
  if (!aberta_) {
    if (!girando && bateriaMv_ < kCarregandoMv) return;
    aberta_ = true;
    numero_ = ++ultimaViagem_;
    memset(ultimas_, 0, sizeof ultimas_);
  }

  Ultima& u = ultimas_[m[0]];
  size_t dados = n - 2;  // sem ID nem soma
  if (u.ha) {
    uint32_t passou = agora - u.quando;
    bool mudou = memcmp(u.dados, m + 1, dados) != 0;
    uint32_t espera = m[0] == kRotacao || m[0] == kVelocidade ? kRapidas : kOutras;
    if (passou < (mudou ? espera : kRepete)) return;
  }
  u.ha = true;
  u.quando = agora;
  memcpy(u.dados, m + 1, dados);

  size_t cabe = 2 + dados;
  if (temPagina_ && (pag_[kPagUsados] + cabe > kPagSoma - kPagRegistros || agora - le32(pag_ + kPagHora) >= kPaginaVelha)) fechaPagina();
  if (falhou_) return;
  if (!temPagina_) comecaPagina(agora);
  uint8_t* r = pag_ + kPagRegistros + pag_[kPagUsados];
  r[0] = (uint8_t)(agora - le32(pag_ + kPagHora));
  r[1] = m[0];
  memcpy(r + 2, m + 1, dados);
  pag_[kPagUsados] = (uint8_t)(pag_[kPagUsados] + cabe);
}

bool Viagens::pagina(uint32_t numero, uint8_t* b) {
  if (total_ == 0 || numero >= proxima_ || proxima_ - numero > total_) return false;
  return g_.le(numero % total_ * kPagina, b, kPagina) && inteira(b) && le32(b + kPagNumero) == numero;
}

}  // namespace leitor
