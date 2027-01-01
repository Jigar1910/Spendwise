package com.jigss.spendwise.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

// Money lent to a person or borrowed from them. It is not spending and not income.
@Entity(tableName = "udhaar")
data class UdhaarEntry(
    @PrimaryKey val id: Long,
    val person: String,
    val kind: String, // GAVE, GOT_BACK, TOOK or PAID_BACK
    val amountPaise: Long, // always more than 0
    val note: String,
    val dateMillis: Long,
    val cash: Boolean
)

@Dao
interface UdhaarDao {

    @Query("SELECT * FROM udhaar ORDER BY id")
    fun getAll(): List<UdhaarEntry>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun save(item: UdhaarEntry)

    @Query("DELETE FROM udhaar WHERE id = :id")
    fun delete(id: Long)

    @Query("DELETE FROM udhaar")
    fun deleteAll()
}
