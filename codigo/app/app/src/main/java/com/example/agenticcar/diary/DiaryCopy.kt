package com.example.agenticcar.diary

import com.example.agenticcar.data.db.FuelingEntity
import com.example.agenticcar.data.db.MaintenanceItemEntity
import com.example.agenticcar.data.db.OdometerEntity
import com.example.agenticcar.data.db.ServiceEntity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

data class DiaryContent(
    val items: List<MaintenanceItemEntity> = emptyList(),
    val services: List<ServiceEntity> = emptyList(),
    val fuelings: List<FuelingEntity> = emptyList(),
    val readings: List<OdometerEntity> = emptyList(),
) {
    val isEmpty get() = items.isEmpty() && services.isEmpty() && fuelings.isEmpty() && readings.isEmpty()
}

/**
 * The diary in a file of its own. It shares a database with the trips, which hold the places visited and
 * stay out of Android's cloud backup; this copy is what lets the diary come back on another phone.
 */
class DiaryCopy(private val folder: File) {
    private val file = File(folder, "diario.json")

    val exists get() = file.exists()

    @Throws(IOException::class)
    fun write(content: DiaryContent) {
        folder.mkdirs()
        val next = File(folder, "diario.json.novo")
        next.writeText(encode(content))
        // On Android the rename replaces the old copy at once; elsewhere it may refuse to.
        if (!next.renameTo(file)) {
            next.copyTo(file, overwrite = true)
            next.delete()
        }
    }

    /** Null when there is no copy or it is damaged. */
    fun read(): DiaryContent? = runCatching { decode(file.readText()) }.getOrNull()

    companion object {
        fun encode(c: DiaryContent): String = JSONObject()
            .put("version", 1)
            .put("items", JSONArray(c.items.map {
                JSONObject().put("id", it.id).put("name", it.name).putOpt("km", it.intervalKm).putOpt("months", it.intervalMonths)
            }))
            .put("services", JSONArray(c.services.map {
                JSONObject().put("id", it.id).putOpt("item", it.itemId).put("t", it.t).put("km", it.km).put("title", it.title)
                    .putOpt("part", it.part).putOpt("cost", it.cost).putOpt("note", it.note)
            }))
            .put("fuelings", JSONArray(c.fuelings.map {
                JSONObject().put("id", it.id).put("t", it.t).put("km", it.km).put("litres", it.litres)
                    .put("price", it.pricePerL).put("full", it.fullTank)
            }))
            .put("odometer", JSONArray(c.readings.map { JSONObject().put("id", it.id).put("t", it.t).put("km", it.km) }))
            .toString()

        fun decode(text: String): DiaryContent {
            val root = JSONObject(text)
            fun <T> each(name: String, read: (JSONObject) -> T): List<T> =
                root.getJSONArray(name).let { list -> (0 until list.length()).map { read(list.getJSONObject(it)) } }
            return DiaryContent(
                each("items") {
                    MaintenanceItemEntity(
                        it.getLong("id"), it.getString("name"),
                        if (it.has("km")) it.getInt("km") else null, if (it.has("months")) it.getInt("months") else null,
                    )
                },
                each("services") {
                    ServiceEntity(
                        it.getLong("id"), if (it.has("item")) it.getLong("item") else null, it.getLong("t"), it.getDouble("km"),
                        it.getString("title"), if (it.has("part")) it.getString("part") else null,
                        if (it.has("cost")) it.getDouble("cost") else null, if (it.has("note")) it.getString("note") else null,
                    )
                },
                each("fuelings") {
                    FuelingEntity(it.getLong("id"), it.getLong("t"), it.getDouble("km"), it.getDouble("litres"), it.getDouble("price"), it.getBoolean("full"))
                },
                each("odometer") { OdometerEntity(it.getLong("id"), it.getLong("t"), it.getDouble("km")) },
            )
        }
    }
}
