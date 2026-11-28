package com.rootindex.app.data.remote

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Creates the schema through the Turso HTTP API (idempotent). Runs once per app process. */
object DatabaseInitializer {
    private val mutex = Mutex()
    @Volatile private var done = false

    suspend fun ensure() {
        if (done) return
        mutex.withLock {
            if (done) return
            TursoClient.execute(DatabaseSchema.statements.map { Stmt(it) })
            done = true
        }
    }
}
