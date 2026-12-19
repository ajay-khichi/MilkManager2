package `in`.ignishers.milkmanager2.database

import androidx.room.*
import `in`.ignishers.milkmanager2.models.Payment
import kotlinx.coroutines.flow.Flow
import java.math.BigDecimal

/**
 * Data Access Object (DAO) for customer payment collections.
 *
 * Provides database queries for recording payments, retrieving customer payment history,
 * querying date-filtered payments, and aggregating total collected revenue.
 */
@Dao
interface PaymentRoomDao {
    /**
     * Fetches all recorded payments ordered chronologically.
     *
     * @return List of all [Payment] records.
     */
    @Query("SELECT * FROM payment ORDER BY payment_date ASC, payment_id ASC")
    suspend fun getAllPaymentsList(): List<Payment>

    /**
     * Inserts or replaces a payment record.
     *
     * @param payment The [Payment] entity to persist.
     * @return Generated row ID.
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(payment: Payment): Long

    /**
     * Inserts or replaces multiple payment records in a batch.
     *
     * @param payments List of [Payment] records to persist.
     * @return List of generated row IDs.
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(payments: List<Payment>): List<Long>

    /**
     * Updates an existing payment record.
     *
     * @param payment The modified [Payment] entity.
     * @return Number of rows updated.
     */
    @Update
    suspend fun update(payment: Payment): Int

    /**
     * Deletes a payment record.
     *
     * @param payment The [Payment] entity to delete.
     * @return Number of rows deleted.
     */
    @Delete
    suspend fun delete(payment: Payment): Int

    /**
     * Deletes a payment record by its primary key ID.
     *
     * @param paymentId Primary key ID of the payment to remove.
     * @return Number of rows deleted.
     */
    @Query("DELETE FROM payment WHERE payment_id = :paymentId")
    suspend fun deleteById(paymentId: Long): Int

    /**
     * Observes all payments for a specific customer, newest first.
     *
     * @param customerId ID of the customer.
     * @return [Flow] emitting payments for this customer.
     */
    @Query("SELECT * FROM payment WHERE customer_id_fk = :customerId ORDER BY payment_date DESC")
    fun getPaymentsForCustomer(customerId: Long): Flow<List<Payment>>

    /**
     * Observes payments received from a customer on a specific date.
     *
     * @param customerId ID of the customer.
     * @param date Date formatted as YYYY-MM-DD.
     * @return [Flow] emitting payments matching customer and date.
     */
    @Query("SELECT * FROM payment WHERE customer_id_fk = :customerId AND payment_date = :date ORDER BY payment_id DESC")
    fun getPaymentsByDate(customerId: Long, date: String): Flow<List<Payment>>

    /**
     * Fetches payments made by a customer within an inclusive date range.
     *
     * @param customerId ID of the customer.
     * @param startDate Inclusive start date (YYYY-MM-DD).
     * @param endDate Inclusive end date (YYYY-MM-DD).
     * @return List of matching payment records.
     */
    @Query("SELECT * FROM payment WHERE customer_id_fk = :customerId AND payment_date BETWEEN :startDate AND :endDate ORDER BY payment_date ASC, payment_id ASC")
    suspend fun getPaymentsByDateRange(customerId: Long, startDate: String, endDate: String): List<Payment>

    /**
     * Fetches the complete payment history for a customer ordered chronologically.
     *
     * @param customerId ID of the customer.
     * @return Complete list of customer payments.
     */
    @Query("SELECT * FROM payment WHERE customer_id_fk = :customerId ORDER BY payment_date ASC, payment_id ASC")
    suspend fun getAllPaymentsForCustomer(customerId: Long): List<Payment>

    /**
     * Computes the grand total of all payments collected across the business.
     *
     * @return Total collected payment sum, or null if no payments exist.
     */
    @Query("SELECT SUM(payment_amount) FROM payment")
    suspend fun getTotalCollectedLifetime(): BigDecimal?

    /**
     * Computes the total payments collected within an inclusive date range.
     *
     * @param startDate Inclusive start date (YYYY-MM-DD).
     * @param endDate Inclusive end date (YYYY-MM-DD).
     * @return Total collected sum within the interval, or null.
     */
    @Query("SELECT SUM(payment_amount) FROM payment WHERE payment_date >= :startDate AND payment_date <= :endDate")
    suspend fun getTotalCollectedDateRange(startDate: String, endDate: String): BigDecimal?

    /**
     * Fetches all payments recorded across all customers within a date range.
     *
     * @param startDate Inclusive start date (YYYY-MM-DD).
     * @param endDate Inclusive end date (YYYY-MM-DD).
     * @return List of payment records within the period.
     */
    @Query("SELECT * FROM payment WHERE payment_date >= :startDate AND payment_date <= :endDate ORDER BY payment_date ASC, payment_id ASC")
    suspend fun getPaymentsDateRange(startDate: String, endDate: String): List<Payment>
}

