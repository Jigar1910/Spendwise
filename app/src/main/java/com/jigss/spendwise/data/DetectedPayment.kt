package com.jigss.spendwise.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

// A payment found in a bank message, waiting for Yes or No.
// The bank's reference number is the key, so the same payment is never added twice.
@Entity(tableName = "detected_payments")
data class DetectedPayment(
    @PrimaryKey val ref: String,
    val amountPaise: Long,
    val isIncome: Boolean,
    val payee: String,
    val account: String,
    val message: String,
    val sender: String,
    val trusted: Boolean,
    val dateMillis: Long,
    val handled: Boolean
)

@Dao
interface DetectedPaymentDao {

    @Query("SELECT * FROM detected_payments WHERE handled = 0 ORDER BY dateMillis DESC")
    fun waiting(): List<DetectedPayment>

    // Empty when it was already answered
    @Query("SELECT * FROM detected_payments WHERE ref = :ref AND handled = 0")
    fun waitingOne(ref: String): List<DetectedPayment>

    // Returns -1 when this reference number is already known
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun add(item: DetectedPayment): Long

    // Keeps only the reference number and forgets the details
    @Query(
        "UPDATE detected_payments SET handled = 1, message = '', payee = '', " +
                "account = '', sender = '', amountPaise = 0 WHERE ref = :ref"
    )
    fun markHandled(ref: String)

    @Query("UPDATE detected_payments SET message = :message WHERE ref = :ref")
    fun setMessage(ref: String, message: String)

    @Query("DELETE FROM detected_payments")
    fun deleteAll()
}