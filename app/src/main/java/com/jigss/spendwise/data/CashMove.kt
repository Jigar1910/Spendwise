package com.jigss.spendwise.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

// Cash that came into your hand, or a correction. Money you spend in cash is a normal transaction.
@Entity(tableName = "cash_moves")
data class CashMove(
    @PrimaryKey val id: Long,
    val amountPaise: Long, // less than 0 for a correction, or cash given as udhaar
    val note: String,
    val dateMillis: Long
)

@Dao
interface CashMoveDao {

    @Query("SELECT * FROM cash_moves ORDER BY id")
    fun getAll(): List<CashMove>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun save(item: CashMove)

    @Query("DELETE FROM cash_moves WHERE id = :id")
    fun delete(id: Long)

    @Query("DELETE FROM cash_moves")
    fun deleteAll()
}
