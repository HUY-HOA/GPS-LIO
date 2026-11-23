package com.huyhoa.gpslio.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.huyhoa.gpslio.location.LocationFix
import org.json.JSONObject

data class QueuedLocation(
    val id: String,
    val payload: JSONObject,
    val accountId: String
)

class LocationQueueDb private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DATABASE_NAME, null, DATABASE_VERSION) {

    private val appContext = context.applicationContext

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE pending_locations (" +
                "id TEXT PRIMARY KEY NOT NULL, " +
                "payload TEXT NOT NULL, " +
                "created_at INTEGER NOT NULL, " +
                "account_id TEXT NOT NULL)"
        )
        db.execSQL("CREATE INDEX idx_pending_account_created ON pending_locations(account_id, created_at)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE pending_locations ADD COLUMN account_id TEXT NOT NULL DEFAULT ''")
            db.execSQL("DROP INDEX IF EXISTS idx_pending_created")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_pending_account_created ON pending_locations(account_id, created_at)")
        }
    }

    fun enqueue(fix: LocationFix) {
        val accountId = SessionStore.user(appContext)?.optString("id").orEmpty()
        if (accountId.isBlank()) return

        val payload = JSONObject()
            .put("id", fix.id)
            .put("latitude", fix.latitude)
            .put("longitude", fix.longitude)
            .put("accuracyMeters", fix.accuracyMeters)
            .put("speedMetersPerSecond", fix.speedMetersPerSecond.takeIf { it >= 0f })
            .put("altitudeMeters", fix.altitudeMeters)
            .put("accelerationMetersPerSecondSquared", fix.accelerationMetersPerSecondSquared)
            .put("motionState", fix.motionState)
            .put("capturedAt", fix.capturedAtMillis)

        val encryptedPayload = runCatching {
            SessionStore.encryptQueuePayload(payload.toString())
        }.getOrNull() ?: return

        val values = ContentValues().apply {
            put("id", fix.id)
            put("payload", encryptedPayload)
            put("created_at", System.currentTimeMillis())
            put("account_id", accountId)
        }
        writableDatabase.insertWithOnConflict(
            "pending_locations",
            null,
            values,
            SQLiteDatabase.CONFLICT_IGNORE
        )
    }

    fun nextBatch(accountId: String, limit: Int = 100): List<QueuedLocation> {
        val result = mutableListOf<QueuedLocation>()
        val legacyPayloads = mutableListOf<Pair<String, String>>()
        readableDatabase.rawQuery(
            "SELECT id, payload, account_id FROM pending_locations WHERE account_id = ? ORDER BY created_at ASC LIMIT ?",
            arrayOf(accountId, limit.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                val storedPayload = cursor.getString(1)
                val decodedPayload = if (storedPayload.trimStart().startsWith("{")) {
                    // Legacy JSON rows are migrated losslessly after the cursor closes.
                    legacyPayloads += id to storedPayload
                    storedPayload
                } else {
                    // Never downgrade an authentication/decryption failure to plaintext.
                    SessionStore.decryptQueuePayload(storedPayload)
                }
                result += QueuedLocation(
                    id = id,
                    payload = JSONObject(decodedPayload),
                    accountId = cursor.getString(2)
                )
            }
        }

        legacyPayloads.forEach { (id, plaintext) ->
            runCatching {
                val values = ContentValues().apply {
                    put("payload", SessionStore.encryptQueuePayload(plaintext))
                }
                writableDatabase.update(
                    "pending_locations",
                    values,
                    "id = ? AND account_id = ?",
                    arrayOf(id, accountId)
                )
            }
        }
        return result
    }

    fun delete(ids: List<String>) {
        if (ids.isEmpty()) return
        val placeholders = ids.joinToString(",") { "?" }
        writableDatabase.delete(
            "pending_locations",
            "id IN (" + placeholders + ")",
            ids.toTypedArray()
        )
    }

    fun count(accountId: String): Int {
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM pending_locations WHERE account_id = ?",
            arrayOf(accountId)
        ).use {
            return if (it.moveToFirst()) it.getInt(0) else 0
        }
    }

    companion object {
        private const val DATABASE_NAME = "gps_lio_queue.db"
        private const val DATABASE_VERSION = 2

        @Volatile
        private var instance: LocationQueueDb? = null

        fun get(context: Context): LocationQueueDb =
            instance ?: synchronized(this) {
                instance ?: LocationQueueDb(context).also { instance = it }
            }
    }
}
