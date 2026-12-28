# Third-party notices

This app is a modified version of [Agentic Car](https://github.com/Shreyamkmr/AgenticCar) 1.2.0, commit `82a847d`,
copyright (c) 2026 Shreyam, MIT-licensed (see [LICENSE](LICENSE)). The APK also contains the
components below, each under its own license.

## cloudflared (bundled binary, modified)

- **Project:** [cloudflare/cloudflared](https://github.com/cloudflare/cloudflared), release `2026.10.0`
- **License:** Apache License 2.0, full text in [tools/cloudflared/LICENSE-cloudflared.txt](tools/cloudflared/LICENSE-cloudflared.txt)
- **Copyright:** Cloudflare, Inc.
- **Modification:** one file was added, [`tools/cloudflared/android_dns.go`](tools/cloudflared/android_dns.go),
  which routes DNS lookups to servers given in the `CLOUDFLARED_DNS_SERVERS` environment variable
  (Android has no `/etc/resolv.conf`). No upstream file was changed. The binary is built by
  [`tools/cloudflared/build.ps1`](tools/cloudflared/build.ps1) and shipped as
  `lib/arm64-v8a/libcloudflared.so`.
- Its Go module dependencies are distributed under their own (permissive) licenses, as listed in
  the upstream repository.

## Libraries

| Component | License |
|---|---|
| [MCP Kotlin SDK](https://github.com/modelcontextprotocol/kotlin-sdk) | MIT |
| [Ktor](https://github.com/ktorio/ktor) | Apache-2.0 |
| [Netty](https://github.com/netty/netty) | Apache-2.0 |
| [Kotlin standard library, kotlinx.coroutines, kotlinx.serialization](https://github.com/JetBrains) | Apache-2.0 |
| AndroidX (Compose, Room, Lifecycle, Activity, Core) | Apache-2.0 |
| [Dagger / Hilt](https://github.com/google/dagger) | Apache-2.0 |

## Chrysler Scanner (referência, sem código)

Os números de falha e as contas da linha própria da Chrysler (`protocol/sci/`) foram consultados no projeto
[Chrysler Scanner](https://github.com/laszlodaniel/ChryslerScanner), de László Dániel (GPL-3.0). Nenhum trecho do programa dele foi copiado: as
descrições foram escritas de novo, em português. Antes de vender o app, confirme esse ponto com o autor ou com um advogado.
