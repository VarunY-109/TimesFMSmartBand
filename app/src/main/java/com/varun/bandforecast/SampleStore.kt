package com.varun.bandforecast

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File

/** One per-minute activity sample as delivered by the Mi Band 4. */
data class Sample(
    val ts: Long,
    val kind: Int,
    val intensity: Int,
    val steps: Int,
    val hr: Int
)

class SampleStore(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "band.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE samples (
                ts INTEGER PRIMARY KEY,
                kind INTEGER NOT NULL,
                intensity INTEGER NOT NULL,
                steps INTEGER NOT NULL,
                hr INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // v1 only
    }

    fun upsert(samples: List<Sample>) {
        if (samples.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (s in samples) {
                val v = ContentValues().apply {
                    put("ts", s.ts)
                    put("kind", s.kind)
                    put("intensity", s.intensity)
                    put("steps", s.steps)
                    put("hr", s.hr)
                }
                db.insertWithOnConflict("samples", null, v, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun count(): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM samples", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }

    fun latest(): Sample? =
        readableDatabase.rawQuery(
            "SELECT ts, kind, intensity, steps, hr FROM samples ORDER BY ts DESC LIMIT 1", null
        ).use { c ->
            if (c.moveToFirst()) Sample(c.getLong(0), c.getInt(1), c.getInt(2), c.getInt(3), c.getInt(4)) else null
        }

    fun getSamplesSince(sinceMs: Long): List<Sample> {
        val out = mutableListOf<Sample>()
        readableDatabase.rawQuery(
            "SELECT ts, kind, intensity, steps, hr FROM samples WHERE ts >= ? ORDER BY ts ASC",
            arrayOf(sinceMs.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(Sample(c.getLong(0), c.getInt(1), c.getInt(2), c.getInt(3), c.getInt(4)))
            }
        }
        return out
    }

    fun deleteAll(): Int {
        val n = count()
        writableDatabase.delete("samples", null, null)
        return n
    }

    /** Writes all samples to a CSV file and returns the row count. */
    fun exportCsv(out: File): Int {
        out.parentFile?.mkdirs()
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
        var n = 0
        out.bufferedWriter().use { w ->
            w.write("time,epoch_ms,kind,intensity,steps,heart_rate\n")
            readableDatabase.rawQuery(
                "SELECT ts, kind, intensity, steps, hr FROM samples ORDER BY ts ASC", null
            ).use { c ->
                while (c.moveToNext()) {
                    val ts = c.getLong(0)
                    w.write(
                        "${fmt.format(java.util.Date(ts))},$ts,${c.getInt(1)},${c.getInt(2)},${c.getInt(3)},${c.getInt(4)}\n"
                    )
                    n++
                }
            }
        }
        return n
    }
}
