package com.jigss.spendwise.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

// These run on a background thread. See TransactionStore.kt
@Dao
interface TransactionDao {

    @Query("SELECT * FROM transactions ORDER BY id")
    fun getAll(): List<TransactionEntity>

    // Adds a new row, or replaces the row that has the same id
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun save(item: TransactionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun saveAll(items: List<TransactionEntity>)

    @Query("DELETE FROM transactions WHERE id = :id")
    fun delete(id: Long)

    @Query("DELETE FROM transactions")
    fun deleteAll()
}