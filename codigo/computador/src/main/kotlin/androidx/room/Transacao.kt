package androidx.room

/** No Android vem na biblioteca; no computador a Room só oferece a forma de baixo. */
suspend fun <R> RoomDatabase.withTransaction(block: suspend () -> R): R =
    useWriterConnection { it.immediateTransaction { block() } }
