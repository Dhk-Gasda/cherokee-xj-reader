package main

import (
	"bytes"
	"encoding/json"
	"errors"
	"strings"
	"testing"
)

func conversa(t *testing.T, linhas string, chama func(json.RawMessage) (json.RawMessage, error)) []map[string]any {
	t.Helper()
	var s bytes.Buffer
	atende(strings.NewReader(linhas), &s, catalogo{Versao: "9", Instrucoes: "i", Ferramentas: json.RawMessage(`[{"name":"a"}]`)}, chama)
	var r []map[string]any
	for _, l := range strings.Split(strings.TrimSpace(s.String()), "\n") {
		if l == "" {
			continue
		}
		var m map[string]any
		if err := json.Unmarshal([]byte(l), &m); err != nil {
			t.Fatalf("%q: %v", l, err)
		}
		r = append(r, m)
	}
	return r
}

func TestConversaInteira(t *testing.T) {
	r := conversa(t, `{"jsonrpc":"2.0","id":0,"method":"initialize","params":{"protocolVersion":"2024-11-05"}}
{"jsonrpc":"2.0","method":"notifications/initialized"}
{"jsonrpc":"2.0","id":"x","method":"tools/list"}
{"jsonrpc":"2.0","id":2,"method":"resources/list"}
lixo
{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"a"}}`, func(p json.RawMessage) (json.RawMessage, error) {
		return json.RawMessage(`{"content":[]}`), nil
	})
	if len(r) != 5 {
		t.Fatalf("%d respostas: %v", len(r), r)
	}
	if v := r[0]["result"].(map[string]any)["protocolVersion"]; v != "2024-11-05" {
		t.Error(v)
	}
	if r[1]["id"] != "x" || len(r[1]["result"].(map[string]any)["tools"].([]any)) != 1 {
		t.Error(r[1])
	}
	if r[2]["error"].(map[string]any)["code"].(float64) != -32601 || r[3]["error"].(map[string]any)["code"].(float64) != -32700 {
		t.Error(r[2], r[3])
	}
	if r[4]["id"].(float64) != 3 || r[4]["result"] == nil {
		t.Error(r[4])
	}
}

func TestProgramaFechadoViraAvisoClaro(t *testing.T) {
	t.Setenv("CHEROKEE_PASTA", t.TempDir())
	if _, err := chama(json.RawMessage(`{}`)); err == nil || err.Error() != fechado {
		t.Fatal(err)
	}
	r := conversa(t, `{"id":1,"method":"tools/call","params":{}}`, func(json.RawMessage) (json.RawMessage, error) { return nil, errors.New("x") })
	if r[0]["result"].(map[string]any)["isError"] != true {
		t.Error(r)
	}
}
