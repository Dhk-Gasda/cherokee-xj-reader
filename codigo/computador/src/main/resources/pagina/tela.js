'use strict';
const $ = s => document.querySelector(s);

// Os textos são escritos em português; ingles.js tem a tradução de cada um.
const IDIOMA = document.documentElement.lang;
// O programa já manda os números convertidos; aqui só entram os nomes.
const IMPERIAL = document.documentElement.dataset.unidades === 'IMPERIAL';
const U = IMPERIAL ? { km: 'mi', kmh: 'mph', c: '°F', kpa: 'psi' } : { km: 'km', kmh: 'km/h', c: '°C', kpa: 'kPa' };
const t = (texto, ...args) => ((IDIOMA === 'en' && INGLES[texto]) || texto).replace(/\{(\d)\}/g, (m, i) => args[i] ?? m);
{
  const nos = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
  while (nos.nextNode()) { const n = nos.currentNode, s = n.data.trim(); if (s) n.data = n.data.replace(s, () => t(s)); }
  $('#idioma').setAttribute('aria-label', t('Idioma'));
  $('#unidades').setAttribute('aria-label', t('Unidades'));
}

// Os textos vêm do carro e do disco: entram sempre como texto, nunca como HTML.
function el(nome, props = {}, ...filhos) {
  const e = document.createElement(nome);
  for (const [k, v] of Object.entries(props)) {
    if (k === 'class') e.className = v;
    else if (k.startsWith('on')) e.addEventListener(k.slice(2), v);
    else if (v === true) e.setAttribute(k, '');
    else if (v !== false && v != null) e.setAttribute(k, v);
  }
  e.append(...filhos.filter(f => f != null));
  return e;
}
const poe = (onde, ...filhos) => onde.replaceChildren(...filhos.filter(f => f != null));
async function pega(caminho) {
  const r = await fetch(caminho);
  const j = await r.json();
  if (!r.ok) throw new Error(j.erro);
  return j;
}
async function manda(caminho, corpo = {}) {
  const r = await fetch(caminho, { method: 'POST', headers: { 'X-XJ': '1' }, body: JSON.stringify(corpo) });
  if (!r.ok) throw new Error((await r.json()).erro);
}
const numero = (v, casas = 0) => v == null ? '—' : v.toLocaleString(IDIOMA, { minimumFractionDigits: casas, maximumFractionDigits: casas });

// A chave da abertura não fica à vista na barra de endereço.
history.replaceState(null, '', '/');

// ---- abas

let aba = 'agora';
for (const b of document.querySelectorAll('nav button')) b.addEventListener('click', () => mostraAba(b.dataset.aba));
function mostraAba(nome) {
  aba = nome;
  for (const b of document.querySelectorAll('nav button')) b.setAttribute('aria-selected', b.dataset.aba === nome);
  for (const s of document.querySelectorAll('main > section')) s.hidden = s.id !== nome;
  if (nome === 'viagens') carregaViagens();
  if (nome === 'claude') mostraClaude();
}

// ---- agora

const PRINCIPAIS = ['rpm', 'speed', 'coolant_temp', 'adapter_voltage'];
const NOMES = { rpm: ['RPM', ''], speed: ['Velocidade', U.kmh], coolant_temp: ['Água', U.c], adapter_voltage: ['Bateria', 'V'] };
let ultimo = null, toqueFeito = null, trazidasVistas = 0, falhas = 0;

function situacao(e) {
  switch (e.situacao) {
    case 'ligada': return e.simulada ? t('Simulação, sem carro') : t('Conectado ao carro');
    case 'ligando': return e.simulada ? t('Abrindo simulação…') : t('Conectando…');
    case 'procurando': return t('Procurando a placa…');
    case 'celular': return t('O celular está usando a placa');
    case 'erro': return e.simulada ? t('Simulação parada') : t('Sem leitura do carro');
    default: return t('Desconectado');
  }
}

function mostraEstado(e) {
  const s = $('#situacao');
  s.textContent = situacao(e);
  s.className = e.situacao;
  const solto = e.situacao === 'parada' || e.situacao === 'celular';
  $('#ligar').textContent = solto ? t('Conectar') : t('Desconectar');
  $('#ligar').className = solto ? 'forte' : '';

  $('#alertas').replaceChildren(...e.alertas.map((a, i) => el('div', { class: 'alerta' + (a.critico ? ' critico' : '') },
    el('div', {}, el('b', {}, a.titulo), a.oque),
    i === 0 ? el('button', { onclick: () => manda('/api/silenciar'), disabled: e.silenciado }, e.silenciado ? t('Som silenciado') : t('Silenciar 5 min')) : null)));

  const avisos = [];
  if (e.separadas) avisos.push(t('O arquivo de viagens estava estragado. Comecei um novo e guardei o antigo com o nome {0}, na pasta CherokeeXJ.', e.separadas));
  if (e.simulada) avisos.push(t('Os números abaixo são inventados, para conhecer o programa sem o carro.'));
  if (e.chave === 'gravar') avisos.push(t('A chave GRAVAR da placa está ligada. Este programa só lê, então pode desligá-la.'));
  if (e.trazendo) avisos.push(t('Trazendo as viagens guardadas na placa…'));
  if (e.codigos) avisos.push(e.codigos === 1 ? t('O carro tem 1 código de falha. Veja a viagem de hoje na aba Viagens.') : t('O carro tem {0} códigos de falha. Veja a viagem de hoje na aba Viagens.', e.codigos));
  $('#aviso').hidden = !avisos.length;
  $('#aviso').textContent = avisos.join(' ');

  const valores = Object.fromEntries(e.sinais.map(x => [x.chave, x]));
  const vivo = e.situacao === 'ligada';
  $('#principais').replaceChildren(...(vivo ? PRINCIPAIS.map(k => {
    const v = valores[k];
    return el('div', {}, el('div', { class: 'nome' }, t(NOMES[k][0])),
      el('div', { class: 'valor' }, v ? v.valor : '—', el('small', {}, v ? NOMES[k][1] : t('sem leitura'))));
  }) : []));
  $('#outros').replaceChildren(...(vivo ? e.sinais.filter(x => !PRINCIPAIS.includes(x.chave)).map(x =>
    el('div', {}, el('span', { class: 'nome' }, x.nome), el('span', { class: 'valor' }, x.valor + (x.unidade ? ' ' + x.unidade : '')))) : []));

  const chaveVazio = [e.situacao, e.erro].join('|');
  if ($('#vazio').dataset.para !== chaveVazio) {
    $('#vazio').dataset.para = chaveVazio;
    $('#vazio').replaceChildren(...explica(e));
  }

  const o = $('#onde');
  const opcoes = [...e.portas.map(p => [p.nome, `${p.nome}: ${p.descricao}`]), ...e.simulacoes.map(p => [p.nome, p.descricao])];
  if (o.dataset.lista !== JSON.stringify(opcoes)) {
    const antes = o.value;
    o.dataset.lista = JSON.stringify(opcoes);
    o.replaceChildren(...opcoes.map(([v, nome]) => el('option', { value: v }, nome)));
    if (opcoes.some(x => x[0] === antes)) o.value = antes;
  }
  if (!$('#idioma').options.length) {
    $('#idioma').append(...e.idiomas.map(i => el('option', { value: i.codigo }, i.nome)));
    $('#idioma').value = IDIOMA;
    $('#unidades').append(...e.unidades.map(u => el('option', { value: u.codigo }, u.nome)));
    $('#unidades').value = document.documentElement.dataset.unidades;
  }
  $('#rede').hidden = !e.rede;
  $('#versao').textContent = t('Versão {0}. Só lê o carro: não apaga códigos, não aciona peças e não grava em nenhum módulo.', e.versao);

  if (e.trazidas !== trazidasVistas) {
    trazidasVistas = e.trazidas;
    if (aba === 'viagens') carregaViagens();
  }
  if (toqueFeito !== null && e.toque.n > toqueFeito) apita(e.toque.critico);
  toqueFeito = e.toque.n;
  ultimo = e;
}

function explica(e) {
  switch (e.situacao) {
    case 'procurando': return [el('h2', {}, t('Ligue a placa neste computador')),
      el('ol', {},
        el('li', {}, t('Encaixe a placa na tomada OBD do carro e ligue a chave LIGA dela.')),
        el('li', {}, t('Ligue a USB-C da placa no computador, com um cabo que passe dados. Alguns cabos só carregam.')),
        el('li', {}, t('Vire a chave do carro. O programa encontra a placa sozinho.'))),
      el('p', {}, el('b', {}, t('Use o computador na bateria, sem o carregador. ')), t('Com o carregador, uma corrente pode passar pelo cabo entre o carro e a tomada.')),
      el('p', { class: 'pequeno' }, t('Para ver as viagens guardadas na placa, basta o cabo. Para conhecer o programa sem a placa, escolha uma simulação em Mais opções.'))];
    case 'erro': return [el('h2', {}, t('Sem leitura do carro')), el('p', {}, e.erro || ''), el('p', { class: 'pequeno' }, t('O programa continua tentando sozinho.'))];
    case 'celular': return [el('h2', {}, t('O celular assumiu a placa')), el('p', {}, t('A placa conversa com um aparelho por vez. Para voltar a usar aqui, clique em Conectar.'))];
    case 'parada': return [el('h2', {}, t('Desconectado')), el('p', {}, t('O carro não está sendo vigiado por este programa.'))];
    default: return [];
  }
}

let som = null;
function apita(critico) {
  try {
    som ??= new AudioContext();
    som.resume();
    const vezes = critico ? 6 : 3, liga = critico ? .22 : .35, pausa = critico ? .11 : .25;
    for (let i = 0; i < vezes; i++) {
      const o = som.createOscillator(), g = som.createGain(), quando = som.currentTime + i * (liga + pausa);
      o.type = 'square'; o.frequency.value = critico ? 1400 : 880; g.gain.value = .25;
      o.connect(g).connect(som.destination); o.start(quando); o.stop(quando + liga);
    }
  } catch { /* sem som, o aviso continua na tela */ }
}
// O navegador só deixa tocar som depois de um clique na página.
addEventListener('pointerdown', () => { som ??= new AudioContext(); som.resume(); }, { once: true });

const comErro = f => async () => { try { await f(); } catch (x) { alert2(x.message); } atualiza(); };
function alert2(dizeres) { $('#aviso').hidden = false; $('#aviso').textContent = dizeres; }
$('#ligar').addEventListener('click', comErro(() => ['parada', 'celular'].includes(ultimo?.situacao) ? manda('/api/conectar') : manda('/api/desconectar')));
$('#usar').addEventListener('click', comErro(() => manda('/api/conectar', { onde: $('#onde').value })));
// Recarregar traz tudo no idioma novo, inclusive o que vem do programa.
$('#idioma').addEventListener('change', comErro(async () => { await manda('/api/idioma', { idioma: $('#idioma').value }); location.reload(); }));
$('#unidades').addEventListener('change', comErro(async () => { await manda('/api/unidades', { unidades: $('#unidades').value }); location.reload(); }));
let encerrado = false;
$('#encerrar').addEventListener('click', async () => {
  encerrado = true;
  await manda('/api/encerrar').catch(() => {});
  document.body.replaceChildren(el('main', {}, el('h2', {}, t('Programa encerrado')), el('p', {}, t('Pode fechar esta janela.'))));
});
addEventListener('pagehide', () => { if (!encerrado) navigator.sendBeacon('/api/fechou'); });

async function atualiza() {
  if (encerrado) return;
  try {
    mostraEstado(await pega('/api/estado'));
    falhas = 0;
  } catch {
    if (encerrado || ++falhas < 3) return;
    // Número velho na tela parece carro em ordem: some com tudo.
    $('#situacao').textContent = t('O programa parou'); $('#situacao').className = 'erro';
    $('#principais').replaceChildren(); $('#outros').replaceChildren(); $('#alertas').replaceChildren();
    $('#aviso').hidden = true;
    $('#vazio').dataset.para = '';
    $('#vazio').replaceChildren(el('h2', {}, t('O programa parou')), el('p', {}, t('Os números foram tirados da tela porque não são mais atuais. Abra o Cherokee XJ de novo.')));
  }
}
(async () => { for (;;) { await atualiza(); await new Promise(r => setTimeout(r, 500)); } })();

// ---- viagens

let escolhida = null, todasViagens = [], sinaisEscolhidos = new Set();
async function carregaViagens() {
  const v = todasViagens = await pega('/api/viagens');
  if (!v.length) {
    $('#lista').replaceChildren();
    $('#detalhe').replaceChildren(el('div', { class: 'vazio' }, el('h2', {}, t('Nenhuma viagem ainda')),
      el('p', {}, t('As viagens aparecem aqui quando a placa é ligada ao computador: as que ela gravou sozinha e as feitas com o computador ligado nela.'))));
    return;
  }
  $('#lista').replaceChildren(...v.map(x => el('button', { 'data-id': x.id, onclick: () => abreViagem(x.id) }, x.inicio + (x.dataIncerta ? t(' (data incerta)') : ''),
    el('span', {}, [x.emAndamento ? t('em andamento') : numero(x.minutos) + ' min', numero(x.distancia, 1) + ' ' + U.km, x.simulada ? t('simulada') : null, x.daPlaca ? t('gravada pela placa') : null].filter(Boolean).join(' · ')))));
  if (!v.some(x => x.id === escolhida)) abreViagem(v[0].id); else marca();
}
function marca() { for (const b of $('#lista').children) b.setAttribute('aria-current', Number(b.dataset.id) === escolhida); }

const GRAVIDADE = { STOP: 'Pare e verifique', FIX_SOON: 'Resolver logo', WATCH: 'Acompanhar' };
const itens = l => el('ul', {}, ...l.map(x => el('li', {}, x)));
async function abreViagem(id) {
  escolhida = id;
  marca();
  const v = await pega('/api/viagem?id=' + id);
  if (escolhida !== id) return;
  const r = v.resumo, aviso = el('span', { class: 'pequeno', role: 'status' });
  const s = v.situacoes, outras = todasViagens.filter(x => x.id !== id && x.simulada === r.simulada && !x.emAndamento);
  poe($('#detalhe'),
    el('h2', {}, t('Viagem de {0}', r.inicio)),
    el('div', { class: 'pequeno' }, [numero(r.minutos) + ' min', numero(r.distancia, 1) + ' ' + U.km, t('máxima {0}', numero(r.maxVelocidade) + ' ' + U.kmh), numero(r.maxRpm) + ' rpm', t('água até {0}', numero(r.maxAgua) + ' ' + U.c)].join(' · ')),
    r.simulada ? el('p', { class: 'aviso' }, t('Viagem simulada: os números são inventados.')) : null,
    r.dataIncerta ? el('p', { class: 'aviso' }, t('A placa tinha ficado sem energia, então a data é aproximada. A ordem das viagens está certa.')) : null,
    el('div', { class: 'acoes' },
      el('a', { class: 'botao', href: '/api/viagem.csv?id=' + id }, t('Salvar planilha (CSV)')),
      el('button', { onclick: async () => { await navigator.clipboard.writeText(v.texto); aviso.textContent = t('Relatório copiado.'); } }, t('Copiar relatório')),
      el('button', { disabled: v.normal, title: t('As próximas viagens serão comparadas com esta'), onclick: async ev => {
        try { await manda('/api/normal', { viagem: String(id) }); ev.target.disabled = true; ev.target.textContent = t('É a referência'); } catch (x) { aviso.textContent = x.message; }
      } }, v.normal ? t('É a referência') : t('Usar como referência')),
      outras.length ? el('select', { 'aria-label': t('Antes e depois: comparar com…'), onchange: ev => { if (ev.target.value) comparaViagens(id, ev.target.value).catch(x => { aviso.textContent = x.message; ev.target.value = ''; }); } },
        el('option', { value: '' }, t('Antes e depois: comparar com…')),
        ...outras.map(x => el('option', { value: x.id }, x.inicio + ' · ' + numero(x.distancia, 1) + ' ' + U.km))) : null, aviso),
    el('h3', {}, v.achados.length ? t('Possíveis falhas') : v.bem.length ? t('Nenhum sinal de falha nesta viagem') : t('Esta viagem foi curta demais para avaliar')),
    ...v.achados.map(f => el('div', { class: 'achado ' + f.gravidade },
      el('div', { class: 'etiqueta' }, t(GRAVIDADE[f.gravidade]) + (f.direto ? t(' · medido direto') : t(' · pista'))),
      el('b', {}, f.titulo), el('p', {}, f.visto), el('p', { class: 'pequeno' }, t('Conferir nesta ordem:')), el('ol', {}, ...f.conferir.map(c => el('li', {}, c))), testeBarato(f.teste))),
    v.achados.length ? el('p', { class: 'pequeno' }, t('São suspeitas para conferir, não um diagnóstico. Pista quer dizer que outras causas dão o mesmo sinal.')) : null,
    el('h3', {}, t('Ao longo da viagem')),
    el('div', { class: 'escolha', id: 'escolha' }),
    el('div', { id: 'graficos' }),
    s.length ? el('h3', {}, t('Médias por situação')) : null,
    s.length ? el('div', { class: 'rolagem' }, el('table', {},
      el('thead', {}, el('tr', {}, ...['Situação', 'Tempo (min)', 'RPM', t('Água ({0})', U.c), 'Tensão (V)', 'Ajuste de combustível (%)', t('Coletor ({0})', U.kpa)].map(c => el('th', {}, t(c))))),
      el('tbody', {}, ...s.map(x => el('tr', {}, el('td', {}, x.nome), ...[numero(x.segundos / 60, 1), numero(x.rpm), numero(x.agua), numero(x.volts, 1), numero(x.ajuste, 1), numero(x.coletor, IMPERIAL ? 1 : 0)].map(c => el('td', {}, c))))))) : null,
    v.bem.length ? el('h3', {}, t('Sem sinal de problema')) : null, v.bem.length ? itens(v.bem) : null,
    v.modulo.length ? el('h3', {}, t('Lido direto do módulo do motor')) : null, v.modulo.length ? itens(v.modulo) : null,
    v.semResposta.length ? el('h3', {}, t('Não deu para avaliar')) : null, v.semResposta.length ? itens(v.semResposta) : null);

  const tem = new Set(v.sinais.map(x => x.id));
  sinaisEscolhidos = new Set([...sinaisEscolhidos].filter(x => tem.has(x)));
  if (!sinaisEscolhidos.size) sinaisEscolhidos = new Set(v.sinais.slice(0, 4).map(x => x.id));
  const desenha = async () => {
    for (const b of $('#escolha').children) b.setAttribute('aria-pressed', sinaisEscolhidos.has(Number(b.dataset.id)));
    const ids = v.sinais.map(x => x.id).filter(x => sinaisEscolhidos.has(x));
    const d = ids.length ? await pega(`/api/serie?id=${id}&sinais=${ids}`) : { series: [] };
    if (escolhida === id) graficos(d);
  };
  $('#escolha').replaceChildren(...v.sinais.map(x => el('button', { 'data-id': x.id, onclick: () => {
    sinaisEscolhidos.has(x.id) ? sinaisEscolhidos.delete(x.id) : sinaisEscolhidos.size < 8 && sinaisEscolhidos.add(x.id);
    desenha();
  } }, x.nome)));
  await desenha();
}

const testeBarato = dizeres => el('p', { class: 'teste' }, el('b', {}, t('Teste barato antes de trocar peça: ')), dizeres);

// Duas viagens lado a lado; a mais antiga é a de antes do conserto.
async function comparaViagens(uma, outra) {
  const c = await pega(`/api/comparacao?uma=${uma}&outra=${outra}`);
  if (escolhida !== uma) return;
  const aviso = el('span', { class: 'pequeno', role: 'status' });
  const s = c.suspeito, mudou = sentido => c.mudancas.filter(m => m.sentido === sentido).map(m => m.titulo + '. ' + m.visto);
  const parte = (titulo, lista) => lista.length ? [el('h3', {}, titulo), itens(lista)] : [];
  poe($('#detalhe'),
    el('h2', {}, c.resultado),
    el('div', { class: 'pequeno' }, t('Antes: {0}', c.antes.inicio) + ' · ' + t('Depois: {0}', c.depois.inicio)),
    c.depois.simulada ? el('p', { class: 'aviso' }, t('Viagem simulada: os números são inventados.')) : null,
    el('div', { class: 'acoes' },
      el('button', { onclick: () => abreViagem(uma) }, t('Voltar à viagem')),
      el('button', { onclick: async () => { await navigator.clipboard.writeText(c.texto); aviso.textContent = t('Relatório copiado.'); } }, t('Copiar relatório')), aviso),
    s ? el('div', { class: 'achado ' + s.gravidade }, el('div', { class: 'etiqueta' }, t('Próximo suspeito') + (s.direto ? t(' · medido direto') : t(' · pista'))),
      el('b', {}, s.titulo), el('p', {}, s.visto), testeBarato(s.teste)) : null,
    ...parte(t('O que sumiu'), c.sumiu), ...parte(t('Melhorou'), mudou('BETTER')), ...parte(t('Piorou'), mudou('WORSE')),
    c.faixas.length ? el('h3', {}, t('Com o pé embaixo, por rotação')) : null,
    c.faixas.length ? el('p', { class: 'pequeno' }, t('Antes → depois. Valor do meio de cada faixa, com o motor quente: {0} s antes, {1} s depois.', c.segundosAntes, c.segundosDepois)) : null,
    c.faixas.length ? el('div', { class: 'rolagem' }, el('table', {},
      el('thead', {}, el('tr', {}, ...['RPM', t('Coletor ({0})', U.kpa), t('Sonda (V)'), t('Avanço (°)')].map(x => el('th', {}, x)))),
      el('tbody', {}, ...c.faixas.map(f => el('tr', {}, ...f.map(x => el('td', {}, x))))))) : null,
    ...parte(t('O que ainda falta'), c.falta), ...parte(t('Cuidado ao comparar'), c.cuidados), ...parte(t('Sem mudança clara'), mudou('SAME')),
    el('p', { class: 'pequeno' }, t('São suspeitas para conferir, não um diagnóstico. Pista quer dizer que outras causas dão o mesmo sinal.')));
}

// Um gráfico por sinal, todos no mesmo tempo: unidades diferentes nunca dividem um eixo.
function graficos(d) {
  const L = 1000, A = 116, topo = 8, base = 22, esq = 56;
  const svg = (n, a, ...f) => { const e = document.createElementNS('http://www.w3.org/2000/svg', n); for (const k in a) e.setAttribute(k, a[k]); e.append(...f); return e; };
  const largura = Math.max(320, $('#graficos').clientWidth || L);
  const hora = i => new Date(d.inicio + i * d.passoMs).toLocaleTimeString(IDIOMA, { hour12: false });
  const cursores = [];
  const blocos = d.series.map(s => {
    const v = s.valores, n = v.length, tem = v.filter(x => x != null);
    let min = Math.min(...tem), max = Math.max(...tem);
    if (!tem.length) return el('div', { class: 'grafico' }, el('div', { class: 'titulo' }, el('b', {}, s.nome), el('span', {}, t('sem leitura'))));
    const folga = Math.max((max - min) * .08, 10 ** -s.casas); min -= folga; max += folga;
    const x = i => esq + (largura - esq - 6) * i / (n - 1), y = q => topo + (A - topo - base) * (1 - (q - min) / (max - min));
    let c = '', solto = true;
    v.forEach((q, i) => { if (q == null) { solto = true; return; } c += (solto ? 'M' : 'L') + x(i).toFixed(1) + ' ' + y(q).toFixed(1); solto = false; });
    const meio = [min + folga, max - folga];
    const rotulo = (px, py, dizeres, a = 'end') => { const e = svg('text', { x: px, y: py, 'text-anchor': a, 'font-size': 12, fill: 'var(--tinta2)' }); e.textContent = dizeres; return e; };
    const risco = svg('line', { y1: topo, y2: A - base, stroke: 'var(--tinta2)', 'stroke-width': 1, visibility: 'hidden' });
    const bola = svg('circle', { r: 4, fill: 'var(--serie)', stroke: 'var(--fundo)', 'stroke-width': 2, visibility: 'hidden' });
    const unidade = s.unidade ? ' ' + s.unidade : '';
    const lido = el('span', {}, '');
    const faixa = t('{0} a {1}', numero(meio[0], s.casas), numero(meio[1], s.casas)) + unidade;
    lido.textContent = faixa;
    cursores.push(i => {
      const q = i == null ? null : v[i];
      risco.setAttribute('visibility', i == null ? 'hidden' : 'visible');
      bola.setAttribute('visibility', q == null ? 'hidden' : 'visible');
      if (i == null) { lido.textContent = faixa; return; }
      risco.setAttribute('x1', x(i)); risco.setAttribute('x2', x(i));
      if (q != null) { bola.setAttribute('cx', x(i)); bola.setAttribute('cy', y(q)); }
      lido.textContent = `${hora(i)}: ${q == null ? t('sem leitura') : numero(q, s.casas) + unidade}`;
    });
    const g = svg('svg', { viewBox: `0 0 ${largura} ${A}`, role: 'img', 'aria-label': t('{0}: de {1}', s.nome, faixa), tabindex: 0 },
      ...(meio[0] === meio[1] ? [meio[0]] : meio).flatMap(q => [svg('line', { x1: esq, x2: largura - 6, y1: y(q), y2: y(q), stroke: 'var(--grade)' }), rotulo(esq - 8, y(q) + 4, numero(q, s.casas))]),
      rotulo(esq, A - 5, hora(0), 'start'), rotulo(largura - 6, A - 5, hora(n - 1)),
      svg('path', { d: c, fill: 'none', stroke: 'var(--serie)', 'stroke-width': 2, 'stroke-linejoin': 'round', 'stroke-linecap': 'round' }), risco, bola);
    let i = 0;
    const vai = k => { i = Math.max(0, Math.min(n - 1, k)); cursores.forEach(f => f(i)); };
    g.addEventListener('pointermove', e => { const r = g.getBoundingClientRect(); vai(Math.round(((e.clientX - r.left) / r.width * largura - esq) / (largura - esq - 6) * (n - 1))); });
    g.addEventListener('pointerleave', () => cursores.forEach(f => f(null)));
    g.addEventListener('blur', () => cursores.forEach(f => f(null)));
    g.addEventListener('keydown', e => { const k = { ArrowLeft: -1, ArrowRight: 1, PageUp: -20, PageDown: 20 }[e.key]; if (k) { e.preventDefault(); vai(i + k); } });
    return el('div', { class: 'grafico' }, el('div', { class: 'titulo' }, el('b', {}, s.nome), lido), g);
  });
  $('#graficos').replaceChildren(...(blocos.length ? blocos : [el('p', { class: 'pequeno' }, t('Escolha acima o que quer ver.'))]));
}

// ---- Claude

async function mostraClaude() {
  const c = await pega('/api/claude');
  const copia = (dizeres, rotulo) => el('button', { onclick: async e => { await navigator.clipboard.writeText(dizeres); e.target.textContent = t('Copiado'); } }, rotulo);
  poe($('#claude'),
    el('h2', {}, t('Pergunte ao Claude sobre a Cherokee')),
    el('p', {}, t('O Claude do computador pode ler as viagens, o check-up, os códigos e os dados ao vivo deste programa, e ajudar a achar a causa de um problema. Ele só lê: não apaga códigos nem muda nada no carro.')),
    el('h3', {}, t('Ligar pela primeira vez')),
    c.extensao ? el('ol', {},
      el('li', {}, t('Abra o aplicativo Claude deste computador, em Configurações, Extensões.')),
      el('li', {}, t('Escolha instalar uma extensão a partir de um arquivo e aponte para este:'), el('pre', {}, c.extensao), copia(c.extensao, t('Copiar caminho'))),
      el('li', {}, t('Confirme a instalação e comece uma conversa nova.'))) : el('p', {}, t('A extensão não está nesta pasta. Ela vem no pacote instalado do programa, em claude\\cherokee-xj.mcpb.')),
    c.manual ? el('details', {}, el('summary', {}, t('Se a extensão não instalar')),
      el('p', {}, t('Em Configurações, Desenvolvedor, Editar configuração, junte este trecho ao arquivo e reabra o Claude:')), el('pre', {}, JSON.stringify(JSON.parse(c.manual), null, 2)), copia(JSON.stringify(JSON.parse(c.manual), null, 2), t('Copiar trecho'))) : null,
    el('h3', {}, t('Exemplos do que perguntar')),
    itens([t('Como a Cherokee foi na última viagem?'), t('Troquei o filtro de combustível. Compare a viagem de antes com a de depois: resolveu?'), t('A temperatura da água está subindo mais que o normal?'), t('O que quer dizer este código de falha e o que confiro primeiro?'), t('Acabei de ligar o ar-condicionado. Que mensagem da rede do carro mudou?')]),
    el('p', { class: 'pequeno' }, t('Este programa precisa estar aberto. O que o Claude ler vai para a conversa dele na internet, como qualquer texto que você escreve ali.')));
}
