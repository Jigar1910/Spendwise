package com.jigss.spendwise.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [TransactionEntity::class, DetectedPayment::class, CashMove::class, UdhaarEntry::class],
    version = 4,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun transactionDao(): TransactionDao
    abstract fun detectedPaymentDao(): DetectedPaymentDao
    abstract fun cashMoveDao(): CashMoveDao
    abstract fun udhaarDao(): UdhaarDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        // Version 2 adds the table for detected payments. Saved transactions are not touched.
        private val addDetectedPayments = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `detected_payments` (" +
                            "`ref` TEXT NOT NULL, " +
                            "`amountPaise` INTEGER NOT NULL, " +
                            "`isIncome` INTEGER NOT NULL, " +
                            "`payee` TEXT NOT NULL, " +
                            "`account` TEXT NOT NULL, " +
                            "`message` TEXT NOT NULL, " +
                            "`sender` TEXT NOT NULL, " +
                            "`trusted` INTEGER NOT NULL, " +
                            "`dateMillis` INTEGER NOT NULL, " +
                            "`handled` INTEGER NOT NULL, " +
                            "PRIMARY KEY(`ref`))"
                )
            }
        }

        // Version 3 adds cash: a mark on transactions, and a table for cash you add.
        // Everything saved before stays, marked as online.
        private val addCash = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `cash` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `cash_moves` (" +
                            "`id` INTEGER NOT NULL, " +
                            "`amountPaise` INTEGER NOT NULL, " +
                            "`note` TEXT NOT NULL, " +
                            "`dateMillis` INTEGER NOT NULL, " +
                            "PRIMARY KEY(`id`))"
                )
            }
        }

        // Version 4 adds the table for money you lent or borrowed. Nothing else changes.
        private val addUdhaar = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `udhaar` (" +
                            "`id` INTEGER NOT NULL, " +
                            "`person` TEXT NOT NULL, " +
                            "`kind` TEXT NOT NULL, " +
                            "`amountPaise` INTEGER NOT NULL, " +
                            "`note` TEXT NOT NULL, " +
                            "`dateMillis` INTEGER NOT NULL, " +
                            "`cash` INTEGER NOT NULL, " +
                            "PRIMARY KEY(`id`))"
                )
            }
        }

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "spendwise_money.db"
                )
                    .addMigrations(addDetectedPayments, addCash, addUdhaar)
                    .build()
                    .also { instance = it }
            }
    }
}
