package com.example.agenticcar.data.db

import android.content.Context
import android.util.Log
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.SQLiteException
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** As mesmas tabelas do app. A partir da primeira entrega, mudar uma tabela exige uma migração também aqui. */
@Database(
    entities = [
        TripEntity::class, SignalBlockEntity::class, EventEntity::class,
        MaintenanceItemEntity::class, ServiceEntity::class, FuelingEntity::class, OdometerEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class TelemetryDatabase : RoomDatabase() {
    abstract fun telemetryDao(): TelemetryDao

    abstract fun diaryDao(): DiaryDao

    companion object {
        const val NAME = "viagens.db"

        fun build(context: Context): TelemetryDatabase =
            Room.databaseBuilder<TelemetryDatabase>(context.getDatabasePath(NAME).path)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()

        /**
         * Com o arquivo estragado nada mais seria lido nem gravado, em nenhuma abertura. Ele é posto de lado, inteiro, e o
         * programa segue com um novo. Devolve o nome que o antigo recebeu, ou null se estava tudo bem.
         */
        fun separaEstragado(context: Context): String? {
            val arquivo = context.getDatabasePath(NAME)
            if (!arquivo.exists() || perfeito(arquivo)) return null
            val nome = "viagens-com-defeito-${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))}.db"
            for (fim in listOf("", "-wal", "-shm")) {
                val de = File(arquivo.path + fim)
                if (de.exists()) Files.move(de.toPath(), File(arquivo.parentFile, nome + fim).toPath())
            }
            Log.w("Viagens", "o arquivo de viagens estava estragado e virou $nome")
            return nome
        }

        private fun perfeito(arquivo: File): Boolean = try {
            BundledSQLiteDriver().open(arquivo.path).use { c ->
                c.prepare("PRAGMA quick_check(1)").use { it.step() && it.getText(0) == "ok" }
            }
        } catch (e: SQLiteException) {
            // Só o que é defeito do arquivo: 11 é conteúdo estragado, 26 é não ser um banco. Ocupado ou sem permissão não é.
            if (Regex("""code: (11|26)\b""").containsMatchIn(e.message.orEmpty())) false else throw e
        }
    }
}
