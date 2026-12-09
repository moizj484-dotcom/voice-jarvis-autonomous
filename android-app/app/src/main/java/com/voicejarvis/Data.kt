package com.voicejarvis

import android.content.Context
import androidx.room.*
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

@Entity(tableName = "history")
data class HistoryEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val ts: Long, val heard: String, val intent: String, val result: String)

@Entity(tableName = "aliases")
data class AliasEntity(@PrimaryKey val name: String, val kind: String, val value: String)

@Dao
interface JarvisDao {
    @Insert fun insertHistory(h: HistoryEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun upsertAlias(a: AliasEntity)
    @Query("SELECT * FROM aliases WHERE name = :n LIMIT 1") fun alias(n: String): AliasEntity?
}

@Database(entities = [HistoryEntity::class, AliasEntity::class], version = 1, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): JarvisDao
    companion object {
        @Volatile private var inst: AppDb? = null
        fun get(ctx: Context): AppDb = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(ctx.applicationContext, AppDb::class.java, "jarvis.db").build().also { inst = it }
        }
    }
}

/** Encrypted settings: API key, PC pairing code, language, country code. */
object Secure {
    private fun prefs(ctx: Context) = EncryptedSharedPreferences.create(
        ctx.applicationContext, "secure_prefs",
        MasterKey.Builder(ctx.applicationContext).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)

    fun get(ctx: Context, k: String, d: String = ""): String = prefs(ctx).getString(k, d) ?: d
    fun put(ctx: Context, k: String, v: String) { prefs(ctx).edit().putString(k, v).apply() }

    fun apiKey(ctx: Context) = get(ctx, "gemini_key")
    fun pairToken(ctx: Context) = get(ctx, "pair_token")
    fun pcHost(ctx: Context) = get(ctx, "pc_host")
    fun sttLang(ctx: Context) = get(ctx, "stt_lang", "ur-PK")
    fun countryCode(ctx: Context) = get(ctx, "country_code", "92")
    fun autoReadWhatsApp(ctx: Context) = get(ctx, "auto_read", "1") == "1"
}
