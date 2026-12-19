package `in`.ignishers.milkmanager2.database

import `in`.ignishers.milkmanager2.models.Payment
import kotlinx.coroutines.flow.Flow

/**
 * Repository mediating operations on customer payments.
 *
 * Provides reactive streams and coroutine-based functions for recording payments,
 * querying historical statements, and maintaining billing records.
 *
 * @param paymentDao The Room DAO for payment records.
 */
class PaymentRepository(private val paymentDao: PaymentRoomDao) {
    /**
     * Observes payments for a specific customer ordered newest first.
     *
     * @param customerId ID of the customer.
     * @return [Flow] emitting the list of payments.
     */
    fun getPaymentsForCustomer(customerId: Long): Flow<List<Payment>> = paymentDao.getPaymentsForCustomer(customerId)

    /**
     * Observes payments received from a customer on a given date.
     *
     * @param customerId ID of the customer.
     * @param date Date formatted as YYYY-MM-DD.
     * @return [Flow] emitting matching payments.
     */
    fun getPaymentsByDate(customerId: Long, date: String): Flow<List<Payment>> = paymentDao.getPaymentsByDate(customerId, date)

    /**
     * Fetches payments made by a customer within an inclusive date range.
     *
     * @param customerId ID of the customer.
     * @param startDate Start date (YYYY-MM-DD).
     * @param endDate End date (YYYY-MM-DD).
     * @return List of payments within the range.
     */
    suspend fun getPaymentsByDateRange(customerId: Long, startDate: String, endDate: String): List<Payment> =
        paymentDao.getPaymentsByDateRange(customerId, startDate, endDate)

    /**
     * Fetches all recorded payments for a customer across their entire history.
     *
     * @param customerId ID of the customer.
     * @return List of all customer payments.
     */
    suspend fun getAllPaymentsForCustomer(customerId: Long): List<Payment> =
        paymentDao.getAllPaymentsForCustomer(customerId)

    /**
     * Inserts a new customer payment.
     *
     * @param payment The [Payment] record to insert.
     * @return Row ID of the inserted record.
     */
    suspend fun insert(payment: Payment): Long {
        return paymentDao.insert(payment)
    }

    /**
     * Updates an existing customer payment record.
     *
     * @param payment The modified [Payment] entity.
     */
    suspend fun update(payment: Payment) {
        paymentDao.update(payment)
    }

    /**
     * Deletes a payment record by ID and returns the number of deleted rows.
     *
     * @param payment The [Payment] entity to delete.
     * @return Number of rows removed from the database.
     */
    suspend fun delete(payment: Payment): Int {
        return paymentDao.deleteById(payment.paymentId)
    }
}

