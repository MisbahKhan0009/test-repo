package app.unsaid.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import androidx.room.RoomDatabase.Callback

@Database(entities = [EntryEntity::class, DraftEntity::class], version = 1, exportSchema = true)
abstract class UnsaidDatabase : RoomDatabase() {
    abstract fun dao(): JournalDao

    companion object {
        const val FILE_NAME = "unsaid.db"
        private var libLoaded = false

        private fun loadLib() {
            if (!libLoaded) { System.loadLibrary("sqlcipher"); libLoaded = true }
        }

        /** Raw-key syntax: the 256-bit derived key is used directly, never the passcode. */
        private fun passphrase(key: ByteArray): ByteArray {
            val hex = key.joinToString("") { "%02x".format(it) }
            return "x'$hex'".toByteArray(Charsets.US_ASCII)
        }

        fun open(context: Context, key: ByteArray, name: String = FILE_NAME): Pair<UnsaidDatabase, ByteArray> {
            loadLib()
            val pass = passphrase(key)
            val factory = SupportOpenHelperFactory(pass, null, false)
            val db = Room.databaseBuilder(context.applicationContext, UnsaidDatabase::class.java, name)
                .openHelperFactory(factory)
                .setJournalMode(JournalMode.TRUNCATE)
                .addCallback(object : Callback() {
                    override fun onOpen(db: SupportSQLiteDatabase) {
                        db.query("PRAGMA secure_delete = ON").close()
                    }
                })
                .build()
            return db to pass
        }

        fun deleteFiles(context: Context, name: String = FILE_NAME) {
            val f = context.getDatabasePath(name)
            listOf(f, java.io.File(f.path + "-wal"), java.io.File(f.path + "-shm"), java.io.File(f.path + "-journal"))
                .forEach { app.unsaid.util.SecureFiles.shred(it) }
        }
    }
}
