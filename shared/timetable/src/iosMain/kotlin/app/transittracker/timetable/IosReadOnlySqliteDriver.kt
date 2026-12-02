@file:OptIn(ExperimentalForeignApi::class)

package app.transittracker.timetable

import app.cash.sqldelight.Query
import app.cash.sqldelight.Transacter
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement
import app.transittracker.timetable.sqlite3.SQLITE_DONE
import app.transittracker.timetable.sqlite3.SQLITE_NULL
import app.transittracker.timetable.sqlite3.SQLITE_OK
import app.transittracker.timetable.sqlite3.SQLITE_OPEN_NOMUTEX
import app.transittracker.timetable.sqlite3.SQLITE_OPEN_READONLY
import app.transittracker.timetable.sqlite3.SQLITE_ROW
import cnames.structs.sqlite3
import app.transittracker.timetable.sqlite3.sqlite3_bind_double
import app.transittracker.timetable.sqlite3.sqlite3_bind_int64
import app.transittracker.timetable.sqlite3.sqlite3_bind_null
import app.transittracker.timetable.sqlite3.sqlite3_close_v2
import app.transittracker.timetable.sqlite3.sqlite3_column_blob
import app.transittracker.timetable.sqlite3.sqlite3_column_bytes
import app.transittracker.timetable.sqlite3.sqlite3_column_double
import app.transittracker.timetable.sqlite3.sqlite3_column_int64
import app.transittracker.timetable.sqlite3.sqlite3_column_text
import app.transittracker.timetable.sqlite3.sqlite3_column_type
import app.transittracker.timetable.sqlite3.sqlite3_errmsg
import app.transittracker.timetable.sqlite3.sqlite3_errstr
import app.transittracker.timetable.sqlite3.sqlite3_finalize
import app.transittracker.timetable.sqlite3.sqlite3_open_v2
import app.transittracker.timetable.sqlite3.sqlite3_prepare_v2
import app.transittracker.timetable.sqlite3.sqlite3_step
import cnames.structs.sqlite3_stmt
import app.transittracker.timetable.sqlite3.tt_bind_blob
import app.transittracker.timetable.sqlite3.tt_bind_text
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.refTo
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.Foundation.NSLock

/**
 * A query-only SQLDelight driver over iOS's system SQLite for timetable packs: prebuilt files
 * that must never change. The iOS twin of Android's `ReadOnlySqliteDriver`.
 *
 * - Every connection is opened with `SQLITE_OPEN_READONLY` (and without `SQLITE_OPEN_CREATE`),
 *   so SQLite itself refuses writes and a missing file is not created. No schema is created or
 *   upgraded and `user_version` is never written (SQLDelight's `NativeSqliteDriver` would do
 *   both, which is why it is not used here).
 * - [execute] and transactions are refused: a pack is only queried.
 * - Each statement borrows a connection of its own and returns it when the statement is done, so
 *   concurrent readers on several threads never share one; up to [maxIdle] stay open. A borrowed
 *   connection is used by one thread at a time, so connections skip SQLite's own mutex
 *   (`SQLITE_OPEN_NOMUTEX`).
 * - Arguments are bound with their types (integer, double, text, blob, null).
 */
internal class IosReadOnlySqliteDriver(
    private val path: String,
    private val maxIdle: Int = 4,
) : SqlDriver {
    private val lock = NSLock()
    private val idle = ArrayDeque<Connection>()
    private var closed = false

    /** Opens one connection now, so a missing or unreadable file fails at open time. */
    fun verify() {
        release(borrow())
    }

    override fun <R> executeQuery(
        identifier: Int?,
        sql: String,
        mapper: (SqlCursor) -> QueryResult<R>,
        parameters: Int,
        binders: (SqlPreparedStatement.() -> Unit)?,
    ): QueryResult<R> {
        val connection = borrow()
        try {
            val stmt = connection.prepare(sql)
            try {
                if (binders != null) TypedBinder(connection, stmt).binders()
                return mapper(StatementCursor(connection, stmt))
            } finally {
                sqlite3_finalize(stmt)
            }
        } finally {
            release(connection)
        }
    }

    override fun execute(
        identifier: Int?,
        sql: String,
        parameters: Int,
        binders: (SqlPreparedStatement.() -> Unit)?,
    ): QueryResult<Long> = throw UnsupportedOperationException("Timetable packs are read-only")

    override fun newTransaction(): QueryResult<Transacter.Transaction> =
        throw UnsupportedOperationException("Timetable packs are read-only")

    override fun currentTransaction(): Transacter.Transaction? = null

    override fun addListener(vararg queryKeys: String, listener: Query.Listener) = Unit

    override fun removeListener(vararg queryKeys: String, listener: Query.Listener) = Unit

    override fun notifyListeners(vararg queryKeys: String) = Unit

    override fun close() {
        val toClose = locked {
            closed = true
            idle.toList().also { idle.clear() }
        }
        toClose.forEach { it.close() }
    }

    private fun borrow(): Connection {
        locked {
            check(!closed) { "Driver for $path is closed" }
            idle.removeFirstOrNull()
        }?.let { return it }
        return Connection.open(path)
    }

    private fun release(connection: Connection) {
        val kept = locked {
            if (!closed && idle.size < maxIdle) {
                idle.addFirst(connection)
                true
            } else {
                false
            }
        }
        if (!kept) connection.close()
    }

    private inline fun <T> locked(block: () -> T): T {
        lock.lock()
        try {
            return block()
        } finally {
            lock.unlock()
        }
    }

    /** One read-only `sqlite3*` handle. */
    private class Connection(val db: CPointer<sqlite3>) {
        fun prepare(sql: String): CPointer<sqlite3_stmt> = memScoped {
            val out = alloc<CPointerVar<sqlite3_stmt>>()
            check(sqlite3_prepare_v2(db, sql, -1, out.ptr, null), "prepare")
            out.value ?: throw IllegalStateException("SQLite returned no statement for: $sql")
        }

        fun check(rc: Int, what: String) {
            if (rc != SQLITE_OK) throw IllegalStateException("SQLite $what failed ($rc): ${sqlite3_errmsg(db)?.toKString()}")
        }

        fun close() {
            sqlite3_close_v2(db)
        }

        companion object {
            fun open(path: String): Connection = memScoped {
                val out = alloc<CPointerVar<sqlite3>>()
                val rc = sqlite3_open_v2(path, out.ptr, SQLITE_OPEN_READONLY or SQLITE_OPEN_NOMUTEX, null)
                val db = out.value
                if (rc != SQLITE_OK || db == null) {
                    val message = db?.let { sqlite3_errmsg(it)?.toKString() } ?: sqlite3_errstr(rc)?.toKString()
                    if (db != null) sqlite3_close_v2(db)
                    throw IllegalStateException("Cannot open timetable pack $path ($rc): $message")
                }
                Connection(db)
            }
        }
    }

    /** SQLDelight indexes parameters from 0; SQLite from 1. */
    private class TypedBinder(
        private val connection: Connection,
        private val stmt: CPointer<sqlite3_stmt>,
    ) : SqlPreparedStatement {
        override fun bindBytes(index: Int, bytes: ByteArray?) {
            val rc = when {
                bytes == null -> sqlite3_bind_null(stmt, index + 1)
                // refTo(0) needs an element; an empty blob is still a blob, not NULL.
                bytes.isEmpty() -> tt_bind_blob(stmt, index + 1, null, 0)
                else -> tt_bind_blob(stmt, index + 1, bytes.refTo(0), bytes.size)
            }
            connection.check(rc, "bind")
        }

        override fun bindLong(index: Int, long: Long?) {
            val rc = if (long == null) sqlite3_bind_null(stmt, index + 1) else sqlite3_bind_int64(stmt, index + 1, long)
            connection.check(rc, "bind")
        }

        override fun bindDouble(index: Int, double: Double?) {
            val rc = if (double == null) sqlite3_bind_null(stmt, index + 1) else sqlite3_bind_double(stmt, index + 1, double)
            connection.check(rc, "bind")
        }

        override fun bindString(index: Int, string: String?) {
            val rc = if (string == null) sqlite3_bind_null(stmt, index + 1) else tt_bind_text(stmt, index + 1, string)
            connection.check(rc, "bind")
        }

        override fun bindBoolean(index: Int, boolean: Boolean?) =
            bindLong(index, boolean?.let { if (it) 1L else 0L })
    }

    private class StatementCursor(
        private val connection: Connection,
        private val stmt: CPointer<sqlite3_stmt>,
    ) : SqlCursor {
        override fun next(): QueryResult<Boolean> = when (val rc = sqlite3_step(stmt)) {
            SQLITE_ROW -> QueryResult.Value(true)
            SQLITE_DONE -> QueryResult.Value(false)
            else -> {
                connection.check(rc, "step")
                QueryResult.Value(false)
            }
        }

        private fun isNull(index: Int) = sqlite3_column_type(stmt, index) == SQLITE_NULL

        override fun getString(index: Int): String? {
            if (isNull(index)) return null
            // Text first, then its length in bytes (the order SQLite documents as safe).
            val text = sqlite3_column_text(stmt, index) ?: return ""
            val size = sqlite3_column_bytes(stmt, index)
            return text.readBytes(size).decodeToString()
        }

        override fun getLong(index: Int): Long? = if (isNull(index)) null else sqlite3_column_int64(stmt, index)

        override fun getBytes(index: Int): ByteArray? {
            if (isNull(index)) return null
            val blob = sqlite3_column_blob(stmt, index) ?: return ByteArray(0)
            val size = sqlite3_column_bytes(stmt, index)
            return blob.readBytes(size)
        }

        override fun getDouble(index: Int): Double? = if (isNull(index)) null else sqlite3_column_double(stmt, index)

        override fun getBoolean(index: Int): Boolean? = if (isNull(index)) null else sqlite3_column_int64(stmt, index) == 1L
    }
}
