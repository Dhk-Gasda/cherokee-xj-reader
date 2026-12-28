package com.example.agenticcar.service

import com.example.agenticcar.protocol.sci.ModuleReading

/** A link that can also ask the engine module in Chrysler's own way (SCI line). It only reads. */
interface ModuleSource {
    /** Null when this board cannot do it or the module stayed silent. Stops the standard diagnosis for some seconds. */
    suspend fun readModule(): ModuleReading?
}
