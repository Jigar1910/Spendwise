package com.jigss.spendwise.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

// One saved transaction. The money is kept in paise (₹20.50 = 2050), so it is always exact.
@Entity(tableName = "transactions")
data class TransactionEntity(
    @PrimaryKey val id: Long,
    val title: String,
    val amountPaise: Long,
    val category: String,
    val isIncome: Boolean,
    val isUserAdded: Boolean,
    val dateMillis: Long?, // null when the date was never saved
    val message: String,
    val note: String,
    val photo: String,
    @ColumnInfo(defaultValue = "0") val cash: Boolean = false // paid in cash, not online
)
