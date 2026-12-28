#include "ble.h"

#include <atomic>
#include <cstdio>
#include <cstring>

#include "esp_log.h"
#include "esp_random.h"
#include "esp_timer.h"
#include "eventos.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "nvs.h"
#include "pareamento.h"
#include "sdkconfig.h"

#if CONFIG_LEITOR_BANCADA

namespace ble {
void inicia() { aparelho.senha = 123456; }
void envia(const uint8_t*, size_t) {}
bool conectado() { return false; }
bool aceitandoCelularNovo() { return false; }
void abreJanela() {}
void esqueceTodos() {}
void vigia() {}
}  // namespace ble

#else

#include "host/ble_hs.h"
#include "host/util/util.h"
#include "nimble/nimble_port.h"
#include "nimble/nimble_port_freertos.h"
#include "services/gap/ble_svc_gap.h"
#include "services/gatt/ble_svc_gatt.h"

extern "C" void ble_store_config_init(void);

namespace ble {
namespace {

const char* TAG = "ble";

// c81b000X-368e-454f-9400-b4b20e839ad1, do byte menos significativo para o mais.
#define UUID_LEITOR(x) BLE_UUID128_INIT(0xd1, 0x9a, 0x83, 0x0e, 0xb2, 0xb4, 0x00, 0x94, 0x4f, 0x45, 0x8e, 0x36, x, 0x00, 0x1b, 0xc8)
const ble_uuid128_t kServico = UUID_LEITOR(0x01);
const ble_uuid128_t kEscrita = UUID_LEITOR(0x02);
const ble_uuid128_t kAvisos = UUID_LEITOR(0x03);

constexpr int64_t kIdentificaUs = 60ll * 1000 * 1000;

std::atomic<uint16_t> conexao{BLE_HS_CONN_HANDLE_NONE};
std::atomic<bool> segura{false}, assinou{false};
std::atomic<int64_t> conectouEm{0};
leitor::Pareamento pareamento;
bool pareando = false;
uint16_t alcaAvisos;
uint8_t tipoEndereco;

uint32_t agoraMs() { return (uint32_t)(esp_timer_get_time() / 1000); }
bool podeParear() { return pareamento.aceita(agoraMs()); }

bool identificada(uint16_t c) {
  ble_gap_conn_desc d;
  return ble_gap_conn_find(c, &d) == 0 && d.sec_state.encrypted && d.sec_state.authenticated && d.sec_state.bonded;
}

int acesso(uint16_t c, uint16_t, ble_gatt_access_ctxt* x, void*) {
  if (x->op != BLE_GATT_ACCESS_OP_WRITE_CHR) return BLE_ATT_ERR_UNLIKELY;
  if (!identificada(c)) return BLE_ATT_ERR_INSUFFICIENT_AUTHEN;
  uint8_t b[256];
  for (os_mbuf* m = x->om; m; m = SLIST_NEXT(m, om_next)) {
    for (uint16_t i = 0; i < m->om_len; i += sizeof b) {
      uint16_t n = m->om_len - i < (int)sizeof b ? m->om_len - i : sizeof b;
      memcpy(b, m->om_data + i, n);
      publicaBytes(leitor::Elo::Bluetooth, b, n);
    }
  }
  return 0;
}

const ble_gatt_chr_def kCaracteristicas[] = {
    {.uuid = &kEscrita.u, .access_cb = acesso, .arg = nullptr, .descriptors = nullptr,
     .flags = BLE_GATT_CHR_F_WRITE | BLE_GATT_CHR_F_WRITE_NO_RSP | BLE_GATT_CHR_F_WRITE_ENC | BLE_GATT_CHR_F_WRITE_AUTHEN,
     .min_key_size = 16, .val_handle = nullptr, .cpfd = nullptr},
    {.uuid = &kAvisos.u, .access_cb = acesso, .arg = nullptr, .descriptors = nullptr,
     .flags = BLE_GATT_CHR_F_NOTIFY | BLE_GATT_CHR_F_NOTIFY_INDICATE_ENC | BLE_GATT_CHR_F_NOTIFY_INDICATE_AUTHEN,
     .min_key_size = 16, .val_handle = &alcaAvisos, .cpfd = nullptr},
    {},
};
const ble_gatt_svc_def kServicos[] = {
    {.type = BLE_GATT_SVC_TYPE_PRIMARY, .uuid = &kServico.u, .includes = nullptr, .characteristics = kCaracteristicas},
    {},
};

int acontece(ble_gap_event* e, void*);

void anuncia() {
  ble_hs_adv_fields f = {};
  f.flags = BLE_HS_ADV_F_DISC_GEN | BLE_HS_ADV_F_BREDR_UNSUP;
  f.name = (const uint8_t*)aparelho.nome;
  f.name_len = strlen(aparelho.nome);
  f.name_is_complete = 1;
  ble_hs_adv_fields r = {};
  r.uuids128 = &kServico;
  r.num_uuids128 = 1;
  r.uuids128_is_complete = 1;
  ble_gap_adv_params p = {};
  p.conn_mode = BLE_GAP_CONN_MODE_UND;
  p.disc_mode = BLE_GAP_DISC_MODE_GEN;
  p.itvl_min = BLE_GAP_ADV_ITVL_MS(100);
  p.itvl_max = BLE_GAP_ADV_ITVL_MS(150);
  int rc = ble_gap_adv_set_fields(&f);
  if (!rc) rc = ble_gap_adv_rsp_set_fields(&r);
  if (!rc) rc = ble_gap_adv_start(tipoEndereco, nullptr, BLE_HS_FOREVER, &p, acontece, nullptr);
  if (rc && rc != BLE_HS_EALREADY) ESP_LOGE(TAG, "anúncio falhou: %d", rc);
}

int acontece(ble_gap_event* e, void*) {
  switch (e->type) {
    case BLE_GAP_EVENT_CONNECT:
      if (e->connect.status != 0) {
        anuncia();
        break;
      }
      segura = assinou = false;
      pareando = false;
      conectouEm = esp_timer_get_time();
      conexao = e->connect.conn_handle;
      break;

    case BLE_GAP_EVENT_DISCONNECT: {
      conexao = BLE_HS_CONN_HANDLE_NONE;
      segura = assinou = false;
      if (pareando) pareamento.errou();  // desistiu ou errou a senha
      pareando = false;
      static Evento q;
      q.tipo = Evento::Caiu;
      q.elo = leitor::Elo::Bluetooth;
      q.n = 0;
      publica(q, portMAX_DELAY);  // perdido, a placa seguiria falando com quem já saiu
      anuncia();
      break;
    }

    case BLE_GAP_EVENT_ENC_CHANGE:
      if (e->enc_change.status == 0 && identificada(e->enc_change.conn_handle)) {
        segura = true;
        pareando = false;
        pareamento.acertou();
      } else {
        ble_gap_terminate(e->enc_change.conn_handle, BLE_ERR_REM_USER_CONN_TERM);
      }
      break;

    case BLE_GAP_EVENT_PASSKEY_ACTION: {
      ble_sm_io io = {};
      io.action = e->passkey.params.action;
      if (io.action != BLE_SM_IOACT_DISP || !podeParear()) {
        ESP_LOGW(TAG, "pareamento recusado");
        ble_gap_terminate(e->passkey.conn_handle, BLE_ERR_AUTH_FAIL);
        break;
      }
      pareando = true;
      io.passkey = aparelho.senha;
      ble_sm_inject_io(e->passkey.conn_handle, &io);
      break;
    }

    case BLE_GAP_EVENT_REPEAT_PAIRING: {
      // O celular esqueceu a placa. Só apaga o vínculo antigo com o pareamento aberto.
      if (!podeParear()) return BLE_GAP_REPEAT_PAIRING_IGNORE;
      ble_gap_conn_desc d;
      if (ble_gap_conn_find(e->repeat_pairing.conn_handle, &d) == 0) ble_store_util_delete_peer(&d.peer_id_addr);
      return BLE_GAP_REPEAT_PAIRING_RETRY;
    }

    case BLE_GAP_EVENT_SUBSCRIBE:
      if (e->subscribe.attr_handle == alcaAvisos) assinou = e->subscribe.cur_notify;
      break;

    default:
      break;
  }
  return 0;
}

void sincronizou() {
  ble_hs_util_ensure_addr(0);
  ble_hs_id_infer_auto(0, &tipoEndereco);
  anuncia();
}

void tarefa(void*) {
  nimble_port_run();
  nimble_port_freertos_deinit();
}

uint32_t senhaDaPlaca() {
  nvs_handle_t h;
  ESP_ERROR_CHECK(nvs_open("leitor", NVS_READWRITE, &h));
  uint32_t s = 0;
  if (nvs_get_u32(h, "senha", &s) != ESP_OK || s > 999999) {
    do s = esp_random() >> 12; while (s > 999999);  // 20 bits, sem favorecer nenhum número
    ESP_ERROR_CHECK(nvs_set_u32(h, "senha", s));
    ESP_ERROR_CHECK(nvs_commit(h));
  }
  nvs_close(h);
  return s;
}

}  // namespace

void inicia() {
  ESP_ERROR_CHECK(nimble_port_init());
  aparelho.senha = senhaDaPlaca();  // com o rádio ligado, o sorteio do chip é de verdade

  ble_hs_cfg.sync_cb = sincronizou;
  ble_hs_cfg.store_status_cb = ble_store_util_status_rr;  // cheio: esquece o celular mais antigo
  ble_hs_cfg.sm_io_cap = BLE_SM_IO_CAP_DISP_ONLY;
  ble_hs_cfg.sm_bonding = 1;
  ble_hs_cfg.sm_mitm = 1;
  ble_hs_cfg.sm_sc = 1;
  ble_hs_cfg.sm_sc_only = 1;
  ble_hs_cfg.sm_our_key_dist = BLE_SM_PAIR_KEY_DIST_ENC | BLE_SM_PAIR_KEY_DIST_ID;
  ble_hs_cfg.sm_their_key_dist = BLE_SM_PAIR_KEY_DIST_ENC | BLE_SM_PAIR_KEY_DIST_ID;

  ble_svc_gap_init();
  ble_svc_gatt_init();
  ESP_ERROR_CHECK(ble_gatts_count_cfg(kServicos) || ble_gatts_add_svcs(kServicos) ? ESP_FAIL : ESP_OK);
  ble_svc_gap_device_name_set(aparelho.nome);
  ble_store_config_init();
  nimble_port_freertos_init(tarefa);
}

bool conectado() { return segura; }
bool aceitandoCelularNovo() { return podeParear(); }

void abreJanela() { pareamento.toque(agoraMs()); }

void esqueceTodos() {
  uint16_t c = conexao;
  if (c != BLE_HS_CONN_HANDLE_NONE) ble_gap_terminate(c, BLE_ERR_REM_USER_CONN_TERM);
  ble_store_clear();
  abreJanela();
}

void vigia() {
  uint16_t c = conexao;
  if (c != BLE_HS_CONN_HANDLE_NONE && !segura && esp_timer_get_time() - conectouEm > kIdentificaUs) {
    ble_gap_terminate(c, BLE_ERR_REM_USER_CONN_TERM);
  }
}

void envia(const uint8_t* b, size_t n) {
  uint16_t c = conexao;
  if (c == BLE_HS_CONN_HANDLE_NONE || !segura || !assinou) return;
  uint16_t mtu = ble_att_mtu(c);
  size_t cabe = mtu > 23 ? mtu - 3 : 20;
  for (int tentativas = 0; n && tentativas < 400;) {
    size_t k = n < cabe ? n : cabe;
    os_mbuf* m = ble_hs_mbuf_from_flat(b, k);
    int rc = m ? ble_gatts_notify_custom(c, alcaAvisos, m) : BLE_HS_ENOMEM;
    if (rc == BLE_HS_ENOMEM || rc == BLE_HS_EAGAIN || rc == BLE_HS_EBUSY) {
      tentativas++;
      vTaskDelay(pdMS_TO_TICKS(5));
      if (conexao != c) return;
      continue;
    }
    if (rc) return;
    b += k;
    n -= k;
  }
}

}  // namespace ble
#endif
