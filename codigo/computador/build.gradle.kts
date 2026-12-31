plugins {
    kotlin("jvm") version "2.4.21"
    id("com.google.devtools.ksp") version "2.3.12"
    application
}

version = "0.4.0"

// Quase toda a lógica é a do app Android: os arquivos vêm de lá a cada compilação.
val codigoDoApp = file("../app/app/src/main/java")
val doApp = listOf(
    "protocol/board/**", "protocol/ccd/**", "protocol/obd/**", "protocol/sci/**",
    "protocol/mcp/ObdMcpTools.kt", "protocol/mcp/TelemetryQueries.kt",
    "checkup/**", "alerts/AlertEngine.kt", "alerts/AlertMonitor.kt", "alerts/AlertSettings.kt",
    "data/TelemetryState.kt", "data/VehicleSettings.kt",
    "data/db/TelemetryDao.kt", "data/db/TelemetryEntities.kt", "data/db/DiaryDao.kt", "data/db/DiaryEntities.kt",
    "data/recording/**", "data/location/GradeEstimator.kt",
    "diary/Csv.kt", "diary/DiaryRepository.kt", "diary/DiaryCopy.kt", "diary/DiaryMath.kt",
    "service/ObdSession.kt", "service/BusSource.kt", "service/ModuleSource.kt", "service/TripSource.kt",
    "service/Elm327Link.kt", "service/SimulatedCherokeeLink.kt",
    "service/board/BoardLink.kt", "service/board/BoardTransport.kt", "service/board/RawBusLog.kt",
    "service/board/SimulatedBoardTransport.kt", "service/board/SimulatedProgram.kt", "service/board/SimulatedTrips.kt",
    "text/Texts.kt", "text/Units.kt", "text/English.kt",
    "ui/alerts/AlertText.kt", "ui/board/SignalStyle.kt", "ui/board/BoardModel.kt",
).map { "com/example/agenticcar/$it" }

val fontesDoApp = tasks.register<Sync>("fontesDoApp") {
    from(codigoDoApp) { include(doApp) }
    into(layout.buildDirectory.dir("generated/app"))
}

/** Os textos do app (strings.xml) na forma que o código dele espera. */
val geraTextos = tasks.register("geraTextos") {
    val pastas = listOf("values", "values-en")
    val xmls = pastas.map { file("../app/app/src/main/res/$it/strings.xml") }
    val saida = layout.buildDirectory.dir("generated/textos")
    inputs.files(xmls)
    outputs.dir(saida)
    doLast {
        val porIdioma = xmls.map { xml ->
            val nos = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml).getElementsByTagName("string")
            (0 until nos.length).map { nos.item(it) }
                .associate { it.attributes.getNamedItem("name").nodeValue to it.textContent }
                .filterKeys { it.startsWith("alert_") || it == "value_unknown" }
        }
        val nomes = porIdioma[0].keys.toList()
        check(porIdioma.all { it.keys == nomes.toSet() }) { "Há avisos sem tradução" }
        fun literal(t: String) = "\"" + t.replace("\\'", "'").replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$") + "\""
        saida.get().file("com/example/agenticcar/R.kt").asFile.apply { parentFile.mkdirs() }.writeText(buildString {
            appendLine("package com.example.agenticcar\n\nobject R {\n    object string {")
            nomes.forEachIndexed { i, nome -> appendLine("        const val $nome = $i") }
            appendLine("    }")
            listOf("portugues", "ingles").forEachIndexed { i, idioma ->
                appendLine("\n    val $idioma = arrayOf(")
                nomes.forEach { appendLine("        ${literal(porIdioma[i].getValue(it))},") }
                appendLine("    )")
            }
            appendLine("}")
        })
    }
}

kotlin {
    jvmToolchain(21)
    compilerOptions { freeCompilerArgs.add("-Xannotation-default-target=param-property") }
    sourceSets.main {
        kotlin.srcDir(geraTextos)
        kotlin.srcDir(fontesDoApp)
    }
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.sqlite:sqlite-bundled:2.6.2")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("io.modelcontextprotocol:kotlin-sdk-server:0.16.0")
    implementation("com.fazecast:jSerialComm:2.11.4")
    implementation("org.json:json:20261213")
    implementation("javax.inject:javax.inject:1")
    runtimeOnly("org.slf4j:slf4j-nop:2.0.17")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
}

application { mainClass = "computador.PrincipalKt" }

tasks.processResources {
    val v = project.version.toString()
    inputs.property("versao", v)
    filesMatching("versao.txt") { expand("versao" to v) }
}

tasks.test {
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
