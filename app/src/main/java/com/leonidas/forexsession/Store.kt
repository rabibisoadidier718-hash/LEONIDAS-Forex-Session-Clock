package com.leonidas.forexsession

import android.content.Context
import android.content.SharedPreferences
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import org.json.JSONArray
import org.json.JSONObject

@Entity(tableName = "trades")
data class TradeRow(@PrimaryKey val position: Int, val json: String)

@Dao
abstract class TradeDao {
    @Query("SELECT * FROM trades ORDER BY position")
    abstract fun all(): List<TradeRow>

    @Query("DELETE FROM trades")
    abstract fun clear()

    @Insert
    abstract fun insert(rows: List<TradeRow>)

    @Transaction
    open fun replace(rows: List<TradeRow>) {
        clear()
        insert(rows)
    }
}

@Database(entities = [TradeRow::class], version = 1, exportSchema = false)
abstract class LeonidasDb : RoomDatabase() {
    abstract fun trades(): TradeDao
}

class TradeStore(context: Context, private val prefs: SharedPreferences) {

    private val dao = Room.databaseBuilder(
        context.applicationContext, LeonidasDb::class.java, "leonidas.db"
    ).allowMainThreadQueries().build().trades()

    /** Au premier lancement, copie les trades de l'ancienne version. L'ancienne copie est conservée. */
    fun load(): JSONArray {
        if (!prefs.getBoolean("room_migrated", false)) {
            val old = try {
                JSONArray(prefs.getString("trades", "[]") ?: "[]")
            } catch (_: Exception) {
                JSONArray()
            }
            save(old)
            prefs.edit().putBoolean("room_migrated", true).commit()
        }
        val result = JSONArray()
        dao.all().forEach { result.put(JSONObject(it.json)) }
        return result
    }

    fun save(trades: JSONArray) {
        dao.replace((0 until trades.length()).mapNotNull { i ->
            trades.optJSONObject(i)?.let { TradeRow(i, it.toString()) }
        })
    }
}
