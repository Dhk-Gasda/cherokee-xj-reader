#!/bin/sh
# Monta o programa para Windows a partir do Linux.
# Uso: ./empacota.sh JDK_DO_LINUX JDK_DO_WINDOWS SAIDA
#   Os dois JDK 21 (Temurin, https://adoptium.net) precisam ser da mesma versão; do Windows só se usa a pasta jmods.
# Precisa também de Go 1.24, Node (npx) e zip.
set -e
linux=$(realpath "$1"); windows=$(realpath "$2"); mkdir -p "$3"; saida=$(realpath "$3")
cd "$(dirname "$0")"
aqui=$(pwd)
versao=$(sed -n 's/^version = "\(.*\)"/\1/p' build.gradle.kts)
for f in extensao/manifest.json lancador/winres.json; do grep -q "\"$versao" $f || { echo "$f não está na versão $versao"; exit 1; }; done
t="$saida/montagem"; rm -rf "$t"; p="$t/Cherokee XJ"; mkdir -p "$p/programa" "$p/claude" "$t/extensao/server"

[ -n "$SEM_COMPILAR" ] || ./gradlew installDist
cp build/install/cherokee-computador/lib/*.jar "$p/programa/"
# Nome sem versão: extrair uma versão nova por cima da antiga troca o arquivo.
mv "$p/programa/cherokee-computador-$versao.jar" "$p/programa/cherokee-computador.jar"

# Só as partes nativas do Windows de 64 bits: as dos outros sistemas são a maior parte do tamanho.
zip -q -d "$p"/programa/sqlite-bundled-jvm-*.jar 'natives/linux*' 'natives/osx*' 'natives/windows_arm64*' || true
zip -q -d "$p"/programa/jSerialComm-*.jar 'Android/*' 'FreeBSD/*' 'Linux/*' 'OpenBSD/*' 'OSX/*' 'Solaris/*' 'Windows/aarch64/*' 'Windows/armv7/*' 'Windows/x86/*' || true

"$linux/bin/java" -cp "build/install/cherokee-computador/lib/*" computador.PrincipalKt --catalogo "$aqui/ponte/catalogo.json"
(cd ponte && go test ./... && GOOS=windows GOARCH=amd64 CGO_ENABLED=0 go build -trimpath -ldflags "-s -w" -o "$p/claude/ponte-cherokee.exe" .)
cp extensao/manifest.json extensao/icone.png "$t/extensao/"
cp "$p/claude/ponte-cherokee.exe" "$t/extensao/server/"
npx -y @anthropic-ai/mcpb@2.1.2 validate "$t/extensao/manifest.json"
npx -y @anthropic-ai/mcpb@2.1.2 pack "$t/extensao" "$p/claude/cherokee-xj.mcpb"

"$linux/bin/jlink" --module-path "$windows/jmods" --output "$p/java" --strip-debug --no-header-files --no-man-pages --compress zip-9 \
  --include-locales=pt-BR,en --add-modules java.base,java.logging,java.management,java.naming,java.xml,jdk.httpserver,jdk.unsupported,jdk.localedata
rm -f "$p/java/lib/jvm.lib"  # só serve para compilar em C
(cd "$p/java" && zip -q -9 -r licencas-do-java.zip legal && rm -rf legal)  # menos arquivos soltos para copiar
(cd lancador && go run github.com/tc-hib/go-winres@v0.3.3 make --in winres.json --arch amd64 --out recursos &&
  GOOS=windows GOARCH=amd64 go build -trimpath -ldflags "-s -w -H windowsgui" -o "$p/Cherokee XJ.exe" . && rm -f recursos*.syso)
cp LEIA-ME.txt README.txt FONTES.txt "$p/"
(cd "$t" && rm -f "$saida/cherokee-xj-windows-$versao.zip" && zip -q -9 -r "$saida/cherokee-xj-windows-$versao.zip" "Cherokee XJ")
ls -l "$saida"/*.zip
