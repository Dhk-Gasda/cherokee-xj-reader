// A ponte entre o aplicativo Claude e o programa Cherokee XJ.
//
// O Claude abre esta ponte sozinho e conversa com ela por linhas de texto (MCP). Ela repassa cada leitura ao programa,
// que precisa estar aberto. Ela não fala com a placa nem com o carro.
package main

import (
	"bufio"
	"bytes"
	_ "embed"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"time"
)

// Gerado pelo próprio programa ao montar o pacote (--catalogo).
//
//go:embed catalogo.json
var catalogoBruto []byte

type catalogo struct {
	Versao      string          `json:"versao"`
	Instrucoes  string          `json:"instrucoes"`
	Ferramentas json.RawMessage `json:"ferramentas"`
}

type pedido struct {
	ID     json.RawMessage `json:"id"`
	Metodo string          `json:"method"`
	Params json.RawMessage `json:"params"`
}

type erro struct {
	Codigo   int    `json:"code"`
	Mensagem string `json:"message"`
}

// Quem lê é o Claude, que responde no idioma da pessoa.
const fechado = "The Cherokee XJ program is not open on this computer. Ask the person, in their language, to open \"Cherokee XJ\" and try again."

var versoes = []string{"2025-11-25", "2025-06-18", "2025-03-26", "2024-11-05"}

func main() {
	var c catalogo
	if err := json.Unmarshal(catalogoBruto, &c); err != nil {
		panic(err)
	}
	atende(os.Stdin, os.Stdout, c, chama)
}

func atende(entrada io.Reader, saida io.Writer, c catalogo, chama func(json.RawMessage) (json.RawMessage, error)) {
	var tranca sync.Mutex
	var emCurso sync.WaitGroup
	responde := func(id json.RawMessage, resultado any, e *erro) {
		r := map[string]any{"jsonrpc": "2.0", "id": id}
		if e != nil {
			r["error"] = e
		} else {
			r["result"] = resultado
		}
		var b bytes.Buffer
		j := json.NewEncoder(&b) // termina a linha sozinho
		j.SetEscapeHTML(false)
		if err := j.Encode(r); err != nil {
			return
		}
		tranca.Lock()
		defer tranca.Unlock()
		saida.Write(b.Bytes())
	}

	linhas := bufio.NewReader(entrada)
	for {
		linha, err := linhas.ReadBytes('\n')
		if t := bytes.TrimSpace(linha); len(t) > 0 {
			var p pedido
			if json.Unmarshal(t, &p) != nil {
				responde(json.RawMessage("null"), nil, &erro{-32700, "Badly written message"})
			} else if len(p.ID) > 0 { // sem id é um aviso, e aviso não tem resposta
				switch p.Metodo {
				case "initialize":
					responde(p.ID, apresenta(p.Params, c), nil)
				case "ping":
					responde(p.ID, struct{}{}, nil)
				case "tools/list":
					responde(p.ID, map[string]any{"tools": c.Ferramentas}, nil)
				case "tools/call":
					emCurso.Add(1)
					go func() {
						defer emCurso.Done()
						r, err := chama(p.Params)
						if err != nil {
							responde(p.ID, map[string]any{
								"content": []any{map[string]any{"type": "text", "text": err.Error()}}, "isError": true,
							}, nil)
							return
						}
						responde(p.ID, r, nil)
					}()
				default:
					responde(p.ID, nil, &erro{-32601, "Unknown method " + p.Metodo})
				}
			}
		}
		if err != nil {
			break
		}
	}
	emCurso.Wait()
}

func apresenta(params json.RawMessage, c catalogo) any {
	var p struct {
		Versao string `json:"protocolVersion"`
	}
	json.Unmarshal(params, &p)
	versao := versoes[0]
	for _, v := range versoes {
		if v == p.Versao {
			versao = v
		}
	}
	return map[string]any{
		"protocolVersion": versao,
		"capabilities":    map[string]any{"tools": map[string]any{}},
		"serverInfo":      map[string]any{"name": "cherokee-xj", "title": "Cherokee XJ", "version": c.Versao},
		"instructions":    c.Instrucoes,
	}
}

// O programa escreve onde está e a chave da vez a cada abertura, então o recado é lido de novo em cada pedido.
func recado() (porta int, chave string, err error) {
	pasta := os.Getenv("CHEROKEE_PASTA")
	if pasta == "" {
		casa, err := os.UserHomeDir()
		if err != nil {
			return 0, "", err
		}
		pasta = filepath.Join(casa, "CherokeeXJ")
	}
	b, err := os.ReadFile(filepath.Join(pasta, "ponte.json"))
	if err != nil {
		return 0, "", err
	}
	var r struct {
		Porta int    `json:"porta"`
		Chave string `json:"chave"`
	}
	if err = json.Unmarshal(b, &r); err == nil && (r.Porta == 0 || r.Chave == "") {
		err = errors.New("recado vazio")
	}
	return r.Porta, r.Chave, err
}

// Sem Proxy: a conversa nunca sai do computador.
var cliente = &http.Client{Timeout: 60 * time.Second, Transport: &http.Transport{Proxy: nil}}

func chama(params json.RawMessage) (json.RawMessage, error) {
	porta, chave, err := recado()
	if err != nil {
		return nil, errors.New(fechado)
	}
	r, err := http.NewRequest("POST", "http://127.0.0.1:"+strconv.Itoa(porta)+"/ponte/chama", bytes.NewReader(params))
	if err != nil {
		return nil, err
	}
	r.Header.Set("Authorization", "Bearer "+chave)
	resposta, err := cliente.Do(r)
	if err != nil {
		if os.IsTimeout(err) {
			return nil, errors.New("The Cherokee XJ program took too long to answer. Try again.")
		}
		return nil, errors.New(fechado)
	}
	defer resposta.Body.Close()
	corpo, err := io.ReadAll(resposta.Body)
	if err != nil {
		return nil, err
	}
	if resposta.StatusCode != 200 {
		var e struct {
			Erro string `json:"erro"`
		}
		json.Unmarshal(corpo, &e)
		// Outro programa pode ter ficado com a porta depois de o nosso fechar sem se despedir.
		if resposta.StatusCode == 403 || strings.TrimSpace(e.Erro) == "" {
			return nil, errors.New(fechado)
		}
		return nil, errors.New(e.Erro)
	}
	return corpo, nil
}
