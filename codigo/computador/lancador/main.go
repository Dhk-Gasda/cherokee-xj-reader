//go:build windows

// Abre o programa com o Java que vem na própria pasta, sem janela preta e sem instalar nada.
package main

import (
	"os"
	"os/exec"
	"path/filepath"
	"syscall"
	"unsafe"
)

func avisa(texto string) {
	t, _ := syscall.UTF16PtrFromString(texto)
	n, _ := syscall.UTF16PtrFromString("Cherokee XJ")
	const erro = 0x10
	syscall.NewLazyDLL("user32.dll").NewProc("MessageBoxW").Call(0, uintptr(unsafe.Pointer(t)), uintptr(unsafe.Pointer(n)), erro)
}

// Em português se o Windows estiver em português; nos outros, em inglês.
func fala(portugues, ingles string) string {
	const portuguesDoWindows = 0x16
	idioma, _, _ := syscall.NewLazyDLL("kernel32.dll").NewProc("GetUserDefaultUILanguage").Call()
	if idioma&0x3ff == portuguesDoWindows {
		return portugues
	}
	return ingles
}

func main() {
	eu, err := os.Executable()
	if err != nil {
		avisa(fala("Não descobri em que pasta o programa está.", "Could not find out which folder the program is in."))
		return
	}
	pasta := filepath.Dir(eu)
	java := filepath.Join(pasta, "java", "bin", "javaw.exe")
	if _, err := os.Stat(java); err != nil {
		avisa(fala("Faltam arquivos do programa. Extraia o arquivo .zip inteiro para uma pasta e abra o Cherokee XJ de lá, não de dentro do .zip.",
			"Program files are missing. Extract the whole .zip file to a folder and open Cherokee XJ from there, not from inside the .zip."))
		return
	}
	// O nosso arquivo vem primeiro: assim ele vence o cherokee-computador-0.1.0.jar que tiver sobrado de uma pasta antiga.
	classes := filepath.Join(pasta, "programa", "cherokee-computador.jar") + ";" + filepath.Join(pasta, "programa", "*")
	args := append([]string{
		"-Xmx512m", "-Dcherokee.pasta=" + pasta, "-cp", classes, "computador.PrincipalKt",
	}, os.Args[1:]...)
	c := exec.Command(java, args...)
	// Opções de Java de outro programa do computador não valem aqui.
	for _, v := range os.Environ() {
		if len(v) > 5 && (v[:5] == "JAVA_" || v[:5] == "_JAVA" || v[:5] == "JDK_J") {
			continue
		}
		c.Env = append(c.Env, v)
	}
	if err := c.Start(); err != nil {
		avisa(fala("O programa não abriu: ", "The program did not open: ") + err.Error())
	}
}
