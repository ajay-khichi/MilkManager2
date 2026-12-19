package `in`.ignishers.milkmanager2.utils

import android.content.Context
import android.net.Uri
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import `in`.ignishers.milkmanager2.database.AppDatabase
import `in`.ignishers.milkmanager2.models.AppSetting
import `in`.ignishers.milkmanager2.models.Customer
import `in`.ignishers.milkmanager2.models.DailyTransaction
import `in`.ignishers.milkmanager2.models.MilkPurchase
import `in`.ignishers.milkmanager2.models.MilkRate
import `in`.ignishers.milkmanager2.models.Payment
import `in`.ignishers.milkmanager2.models.RouteGroup
import `in`.ignishers.milkmanager2.models.Supplier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.math.BigDecimal
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Statistics and counts of records processed during backup and restore operations.
 *
 * @property customersCount Total customer records processed.
 * @property routesCount Total route group records processed.
 * @property transactionsCount Total daily delivery transaction records processed.
 * @property paymentsCount Total customer payment records processed.
 * @property ratesCount Total milk rate records processed.
 * @property settingsCount Total configuration settings processed.
 * @property suppliersCount Total raw milk supplier records processed.
 * @property purchasesCount Total milk purchase records processed.
 */
data class BackupStats(
    var customersCount: Int = 0,
    var routesCount: Int = 0,
    var transactionsCount: Int = 0,
    var paymentsCount: Int = 0,
    var ratesCount: Int = 0,
    var settingsCount: Int = 0,
    var suppliersCount: Int = 0,
    var purchasesCount: Int = 0
) {
    /**
     * Formats a human-readable summary string of non-zero record counts.
     *
     * @return Formatted summary like "12 customers, 45 transactions, 5 payments".
     */
    fun summary(): String {
        val parts = mutableListOf<String>()
        if (customersCount > 0) parts.add("$customersCount customers")
        if (routesCount > 0) parts.add("$routesCount routes")
        if (transactionsCount > 0) parts.add("$transactionsCount transactions")
        if (paymentsCount > 0) parts.add("$paymentsCount payments")
        if (ratesCount > 0) parts.add("$ratesCount rates")
        if (settingsCount > 0) parts.add("$settingsCount settings")
        if (suppliersCount > 0) parts.add("$suppliersCount suppliers")
        if (purchasesCount > 0) parts.add("$purchasesCount purchases")
        return if (parts.isEmpty()) "0 records" else parts.joinToString(", ")
    }
}

/**
 * Data container for full database JSON export and import serialization.
 *
 * @property version Backup schema format version.
 * @property app Application name identifier.
 * @property exportTimestamp Timestamp in epoch milliseconds when the backup was produced.
 * @property routes List of all route group entities.
 * @property customers List of all customer entities.
 * @property transactions List of all milk delivery transactions.
 * @property payments List of all payment collection records.
 * @property rates List of all global milk price history records.
 * @property settings List of key-value application configuration settings.
 * @property suppliers List of milk suppliers / vendors.
 * @property purchases List of raw milk purchase records.
 */
data class DatabaseBackupJson(
    val version: Int = 1,
    val app: String = "MilkManager2",
    val exportTimestamp: Long = System.currentTimeMillis(),
    val routes: List<RouteGroup> = emptyList(),
    val customers: List<Customer> = emptyList(),
    val transactions: List<DailyTransaction> = emptyList(),
    val payments: List<Payment> = emptyList(),
    val rates: List<MilkRate> = emptyList(),
    val settings: List<AppSetting> = emptyList(),
    val suppliers: List<Supplier> = emptyList(),
    val purchases: List<MilkPurchase> = emptyList()
)

/**
 * Manager handling comprehensive database backup, restore, import, and export workflows.
 *
 * Supports multiple formats:
 * - Multi-table ZIP container holding individual CSV files.
 * - Full database JSON serialization.
 * - Single-table CSV exports/imports for customers, transactions, suppliers, and purchases.
 * - Automatic format detection via magic byte and header sniffing.
 *
 * @param context Android context for resolving content URIs and streams.
 * @param db The Room [AppDatabase] instance.
 */
class DatabaseBackupManager(
    private val context: Context,
    private val db: AppDatabase
) {
    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()

    // -------------------------------------------------------------------------
    // 1. ALL TABLES CSV EXPORT (ZIP Container with 6 CSV files)
    // -------------------------------------------------------------------------
    /**
     * Exports all database tables into individual CSV files packaged within a single ZIP file.
     *
     * @param uri Target storage [Uri] destination chosen by the user.
     * @return [Result] containing [BackupStats] counts of exported entities.
     */
    suspend fun exportAllTablesToZip(uri: Uri): Result<BackupStats> = withContext(Dispatchers.IO) {
        try {
            val stats = BackupStats()
            context.contentResolver.openOutputStream(uri)?.use { rawOut ->
                ZipOutputStream(rawOut.buffered(32768)).use { zos ->
                    val writer = OutputStreamWriter(zos, StandardCharsets.UTF_8)
                    stats.routesCount = writeZipCsvEntry(
                        zos, writer, "route_group.csv",
                        "group_id,parent_group_id,group_name,sort_order,seller_id,is_synced,updated_at,remote_id\n",
                        db.routeGroupDao().getAllRouteGroupsList(),
                        ::formatRouteCsvRow
                    )
                    stats.customersCount = writeZipCsvEntry(
                        zos, writer, "customer.csv",
                        "customer_id,customer_name,customer_mobile,route_id_fk,address_detail,default_qty_morning,default_qty_evening,customer_due_balance,sort_order,auto_entry_enabled,seller_id,is_synced,updated_at,remote_id\n",
                        db.customerDao().getAllCustomersList(),
                        ::formatCustomerCsvRow
                    )
                    stats.transactionsCount = writeZipCsvEntry(
                        zos, writer, "milk_transaction.csv",
                        "transaction_id,customer_id_fk,transaction_date,transaction_session,transaction_quantity,transaction_amount,transaction_timestamp,transaction_milk_type,seller_id,is_synced,updated_at,remote_id\n",
                        db.dailyTransactionDao().getAllTransactionsList(),
                        ::formatTransactionCsvRow
                    )
                    stats.paymentsCount = writeZipCsvEntry(
                        zos, writer, "payment.csv",
                        "payment_id,customer_id_fk,payment_date,payment_amount,payment_mode,payment_reference,seller_id,is_synced,updated_at,remote_id\n",
                        db.paymentDao().getAllPaymentsList(),
                        ::formatPaymentCsvRow
                    )
                    stats.ratesCount = writeZipCsvEntry(
                        zos, writer, "global_milk_price.csv",
                        "price_id,price_per_litre,effective_date,seller_id,is_synced,updated_at,remote_id\n",
                        db.milkRateDao().getAllRatesList(),
                        ::formatMilkRateCsvRow
                    )
                    stats.settingsCount = writeZipCsvEntry(
                        zos, writer, "app_settings.csv",
                        "setting_key,setting_value\n",
                        db.appSettingsDao().getAllSettingsList(),
                        ::formatAppSettingCsvRow
                    )
                    stats.suppliersCount = writeZipCsvEntry(
                        zos, writer, "supplier.csv",
                        "supplier_id,supplier_name,supplier_mobile,supplier_address,default_rate,is_active,sort_order,is_synced,updated_at,created_at\n",
                        db.supplierDao().getAllSuppliersList(),
                        ::formatSupplierCsvRow
                    )
                    stats.purchasesCount = writeZipCsvEntry(
                        zos, writer, "milk_purchase.csv",
                        "purchase_id,supplier_id_fk,purchase_date,purchase_session,quantity,price_per_litre,total_amount,is_paid,payment_date,notes,is_synced,updated_at,created_at\n",
                        db.milkPurchaseDao().getPurchasesForMonthList(""),
                        ::formatMilkPurchaseCsvRow
                    )
                }
            }
            Result.success(stats)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    private fun <T> writeZipCsvEntry(
        zos: ZipOutputStream,
        writer: OutputStreamWriter,
        entryName: String,
        header: String,
        items: List<T>,
        formatRow: (T) -> String
    ): Int {
        zos.putNextEntry(ZipEntry(entryName))
        writer.write(header)
        for (item in items) {
            writer.write(formatRow(item))
        }
        writer.flush()
        zos.closeEntry()
        return items.size
    }

    private fun formatRouteCsvRow(r: RouteGroup): String =
        "${r.id ?: ""}," +
        "${r.parentId ?: ""}," +
        "${escapeCsv(r.name)}," +
        "${r.sortOrder ?: 0}," +
        "${escapeCsv(r.syncSellerId)}," +
        "${r.syncIsSynced ?: 0}," +
        "${r.syncUpdatedAt ?: 0}," +
        "${r.remoteId ?: ""}\n"

    private fun formatCustomerCsvRow(c: Customer): String =
        "${c.id ?: ""}," +
        "${escapeCsv(c.name)}," +
        "${escapeCsv(c.mobile)}," +
        "${c.routeGroupId ?: ""}," +
        "${escapeCsv(c.address)}," +
        "${c.defaultQtyMorning ?: BigDecimal.ZERO}," +
        "${c.defaultQtyEvening ?: BigDecimal.ZERO}," +
        "${c.currentDue ?: BigDecimal.ZERO}," +
        "${c.sortOrder ?: 0}," +
        "${if (c.autoEntryEnabled) 1 else 0}," +
        "${escapeCsv(c.syncSellerId)}," +
        "${c.syncIsSynced ?: 0}," +
        "${c.syncUpdatedAt ?: 0}," +
        "${c.remoteId ?: ""}\n"

    private fun formatTransactionCsvRow(t: DailyTransaction): String =
        "${t.transactionId}," +
        "${t.customerId}," +
        "${escapeCsv(t.date)}," +
        "${escapeCsv(t.session)}," +
        "${t.quantity ?: BigDecimal.ZERO}," +
        "${t.amount ?: BigDecimal.ZERO}," +
        "${escapeCsv(t.timestamp)}," +
        "${escapeCsv(t.milkType)}," +
        "${escapeCsv(t.syncSellerId)}," +
        "${t.syncIsSynced ?: 0}," +
        "${t.syncUpdatedAt ?: 0}," +
        "${t.remoteId ?: ""}\n"

    private fun formatPaymentCsvRow(p: Payment): String =
        "${p.paymentId}," +
        "${p.customerId}," +
        "${escapeCsv(p.date)}," +
        "${p.amount}," +
        "${escapeCsv(p.paymentMode)}," +
        "${escapeCsv(p.reference)}," +
        "${escapeCsv(p.syncSellerId)}," +
        "${p.syncIsSynced ?: 0}," +
        "${p.syncUpdatedAt ?: 0}," +
        "${p.remoteId ?: ""}\n"

    private fun formatMilkRateCsvRow(r: MilkRate): String =
        "${r.id}," +
        "${r.price}," +
        "${escapeCsv(r.effectiveDate)}," +
        "${escapeCsv(r.syncSellerId)}," +
        "${r.syncIsSynced ?: 0}," +
        "${r.syncUpdatedAt ?: 0}," +
        "${r.remoteId ?: ""}\n"

    private fun formatAppSettingCsvRow(s: AppSetting): String =
        "${escapeCsv(s.key)}," +
        "${escapeCsv(s.value)}\n"

    private fun formatSupplierCsvRow(sp: Supplier): String =
        "${sp.id}," +
        "${escapeCsv(sp.name)}," +
        "${escapeCsv(sp.mobile)}," +
        "${escapeCsv(sp.address)}," +
        "${sp.defaultRate}," +
        "${sp.isActive}," +
        "${sp.sortOrder}," +
        "${sp.isSynced}," +
        "${sp.updatedAt}," +
        "${sp.createdAt}\n"

    private fun formatMilkPurchaseCsvRow(mp: MilkPurchase): String =
        "${mp.id}," +
        "${mp.supplierId}," +
        "${escapeCsv(mp.purchaseDate)}," +
        "${escapeCsv(mp.session)}," +
        "${mp.quantity}," +
        "${mp.pricePerLitre}," +
        "${mp.totalAmount}," +
        "${mp.isPaid}," +
        "${escapeCsv(mp.paymentDate)}," +
        "${escapeCsv(mp.notes)}," +
        "${mp.isSynced}," +
        "${mp.updatedAt}," +
        "${mp.createdAt}\n"

    // -------------------------------------------------------------------------
    // 2. ALL TABLES CSV IMPORT (From ZIP containing CSV files)
    // -------------------------------------------------------------------------
    /**
     * Unpacks and imports all tables from a ZIP archive containing individual table CSV files.
     *
     * Inserts records inside a single database transaction ordered to honor foreign-key dependencies.
     *
     * @param uri The [Uri] pointing to the selected ZIP file.
     * @return [Result] containing [BackupStats] of imported records.
     */
    suspend fun importAllTablesFromZip(uri: Uri): Result<BackupStats> = withContext(Dispatchers.IO) {
        try {
            val rawIn = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(Exception("Cannot open input stream"))

            val tables = ParsedBackupTables()
            ZipInputStream(rawIn.buffered(32768)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val entryName = entry.name.substringAfterLast("/").lowercase()
                    val reader = BufferedReader(InputStreamReader(zis, StandardCharsets.UTF_8))
                    parseZipEntry(entryName, reader, tables)
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            val stats = insertAllBackupTables(
                routes = tables.routes,
                customers = tables.customers,
                transactions = tables.transactions,
                payments = tables.payments,
                rates = tables.rates,
                settings = tables.settings,
                suppliers = tables.suppliers,
                purchases = tables.purchases
            )
            Result.success(stats)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    private data class ParsedBackupTables(
        val routes: MutableList<RouteGroup> = mutableListOf(),
        val customers: MutableList<Customer> = mutableListOf(),
        val transactions: MutableList<DailyTransaction> = mutableListOf(),
        val payments: MutableList<Payment> = mutableListOf(),
        val rates: MutableList<MilkRate> = mutableListOf(),
        val settings: MutableList<AppSetting> = mutableListOf(),
        val suppliers: MutableList<Supplier> = mutableListOf(),
        val purchases: MutableList<MilkPurchase> = mutableListOf()
    )

    private fun parseZipEntry(entryName: String, reader: BufferedReader, tables: ParsedBackupTables) {
        when (entryName) {
            "route_group.csv" -> parseRouteCsv(reader, tables.routes)
            "customer.csv" -> parseCustomerCsv(reader, tables.customers)
            "milk_transaction.csv" -> parseTransactionCsv(reader, tables.transactions)
            "payment.csv" -> parsePaymentCsv(reader, tables.payments)
            "global_milk_price.csv" -> parseMilkRateCsv(reader, tables.rates)
            "app_settings.csv" -> parseAppSettingsCsv(reader, tables.settings)
            "supplier.csv" -> parseSupplierCsv(reader, tables.suppliers)
            "milk_purchase.csv" -> parseMilkPurchaseCsv(reader, tables.purchases)
        }
    }

    private fun insertAllBackupTables(
        routes: List<RouteGroup>,
        customers: List<Customer>,
        transactions: List<DailyTransaction>,
        payments: List<Payment>,
        rates: List<MilkRate>,
        settings: List<AppSetting>,
        suppliers: List<Supplier>,
        purchases: List<MilkPurchase>
    ): BackupStats {
        val stats = BackupStats()
        db.runInTransaction {
            stats.routesCount = insertInChunks(routes) { db.routeGroupDao().insertAll(it) }
            stats.customersCount = insertInChunks(customers) { db.customerDao().insertAll(it) }
            stats.transactionsCount = insertInChunks(transactions) { db.dailyTransactionDao().insertAll(it) }
            stats.paymentsCount = insertInChunks(payments) { db.paymentDao().insertAll(it) }
            stats.ratesCount = insertInChunks(rates) { db.milkRateDao().insertAll(it) }
            stats.settingsCount = insertInChunks(settings) { db.appSettingsDao().insertAll(it) }
            stats.suppliersCount = insertInChunks(suppliers) { db.supplierDao().insertAll(it) }
            stats.purchasesCount = insertInChunks(purchases) { db.milkPurchaseDao().insertAll(it) }
        }
        return stats
    }

    private fun <T> insertInChunks(items: List<T>, insertChunk: suspend (List<T>) -> Unit): Int {
        if (items.isEmpty()) return 0
        items.chunked(500).forEach { chunk ->
            kotlinx.coroutines.runBlocking { insertChunk(chunk) }
        }
        return items.size
    }

    // -------------------------------------------------------------------------
    // 3. FULL DATABASE JSON BACKUP & RESTORE
    // -------------------------------------------------------------------------
    /**
     * Serializes the entire database into a single JSON file and writes to the destination URI.
     *
     * @param uri The destination [Uri] chosen by the user.
     * @return [Result] containing [BackupStats] counts of exported entities.
     */
    suspend fun exportFullDatabaseToJson(uri: Uri): Result<BackupStats> = withContext(Dispatchers.IO) {
        try {
            val stats = BackupStats()
            val routes = db.routeGroupDao().getAllRouteGroupsList()
            val customers = db.customerDao().getAllCustomersList()
            val transactions = db.dailyTransactionDao().getAllTransactionsList()
            val payments = db.paymentDao().getAllPaymentsList()
            val rates = db.milkRateDao().getAllRatesList()
            val settings = db.appSettingsDao().getAllSettingsList()
            val suppliers = db.supplierDao().getAllSuppliersList()
            val purchases = db.milkPurchaseDao().getPurchasesForMonthList("") // empty string matches all

            stats.routesCount = routes.size
            stats.customersCount = customers.size
            stats.transactionsCount = transactions.size
            stats.paymentsCount = payments.size
            stats.ratesCount = rates.size
            stats.settingsCount = settings.size
            stats.suppliersCount = suppliers.size
            stats.purchasesCount = purchases.size

            val backup = DatabaseBackupJson(
                version = 1,
                app = "MilkManager2",
                exportTimestamp = System.currentTimeMillis(),
                routes = routes,
                customers = customers,
                transactions = transactions,
                payments = payments,
                rates = rates,
                settings = settings,
                suppliers = suppliers,
                purchases = purchases
            )

            context.contentResolver.openOutputStream(uri)?.use { outStream ->
                BufferedWriter(OutputStreamWriter(outStream, StandardCharsets.UTF_8), 32768).use { writer ->
                    gson.toJson(backup, writer)
                }
            }
            Result.success(stats)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    /**
     * Serializes the entire database into a JSON [java.io.File] on local disk.
     *
     * Typically used for internal automated backups or cloud sync preparation.
     *
     * @param file Target file where JSON data will be written.
     * @return [Result] with [BackupStats] of written records.
     */
    suspend fun exportFullDatabaseToFile(file: java.io.File): Result<BackupStats> = withContext(Dispatchers.IO) {
        try {
            val stats = BackupStats()
            val routes = db.routeGroupDao().getAllRouteGroupsList()
            val customers = db.customerDao().getAllCustomersList()
            val transactions = db.dailyTransactionDao().getAllTransactionsList()
            val payments = db.paymentDao().getAllPaymentsList()
            val rates = db.milkRateDao().getAllRatesList()
            val settings = db.appSettingsDao().getAllSettingsList()
            val suppliers = db.supplierDao().getAllSuppliersList()
            val purchases = db.milkPurchaseDao().getPurchasesForMonthList("") // empty string matches all

            stats.routesCount = routes.size
            stats.customersCount = customers.size
            stats.transactionsCount = transactions.size
            stats.paymentsCount = payments.size
            stats.ratesCount = rates.size
            stats.settingsCount = settings.size
            stats.suppliersCount = suppliers.size
            stats.purchasesCount = purchases.size

            val backup = DatabaseBackupJson(
                version = 1,
                app = "MilkManager2",
                exportTimestamp = System.currentTimeMillis(),
                routes = routes,
                customers = customers,
                transactions = transactions,
                payments = payments,
                rates = rates,
                settings = settings,
                suppliers = suppliers,
                purchases = purchases
            )

            file.outputStream().use { outStream ->
                BufferedWriter(OutputStreamWriter(outStream, StandardCharsets.UTF_8), 32768).use { writer ->
                    gson.toJson(backup, writer)
                }
            }
            Result.success(stats)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    /**
     * Deserializes and restores the entire database from a local JSON [java.io.File].
     *
     * @param file Source file holding the JSON backup.
     * @return [Result] containing [BackupStats] of restored entities.
     */
    suspend fun importFullDatabaseFromFile(file: java.io.File): Result<BackupStats> = withContext(Dispatchers.IO) {
        try {
            val backup: DatabaseBackupJson = BufferedReader(
                InputStreamReader(file.inputStream(), StandardCharsets.UTF_8), 32768
            ).use { reader ->
                gson.fromJson(reader, object : TypeToken<DatabaseBackupJson>() {}.type)
            }

            val stats = insertAllBackupTables(
                routes = backup.routes,
                customers = backup.customers,
                transactions = backup.transactions,
                payments = backup.payments,
                rates = backup.rates,
                settings = backup.settings,
                suppliers = backup.suppliers,
                purchases = backup.purchases
            )
            Result.success(stats)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    /**
     * Deserializes and restores the entire database from a JSON document at the given content [Uri].
     *
     * @param uri Source [Uri] pointing to the JSON backup file.
     * @return [Result] containing [BackupStats] of restored entities.
     */
    suspend fun importFullDatabaseFromJson(uri: Uri): Result<BackupStats> = withContext(Dispatchers.IO) {
        try {
            val rawIn = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(Exception("Cannot open input stream"))

            val backup: DatabaseBackupJson = BufferedReader(
                InputStreamReader(rawIn, StandardCharsets.UTF_8), 32768
            ).use { reader ->
                gson.fromJson(reader, object : TypeToken<DatabaseBackupJson>() {}.type)
            }

            val stats = insertAllBackupTables(
                routes = backup.routes,
                customers = backup.customers,
                transactions = backup.transactions,
                payments = backup.payments,
                rates = backup.rates,
                settings = backup.settings,
                suppliers = backup.suppliers,
                purchases = backup.purchases
            )
            Result.success(stats)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // 4. SINGLE CSV EXPORTS (Customers & Transactions)
    // -------------------------------------------------------------------------
    /**
     * Exports all customers to a single CSV formatted file.
     *
     * @param uri Target [Uri] to write CSV content to.
     * @return [Result] containing the count of exported customers.
     */
    suspend fun exportCustomersToCsv(uri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val customers = db.customerDao().getAllCustomersList()
            context.contentResolver.openOutputStream(uri)?.use { outputStream ->
                BufferedWriter(OutputStreamWriter(outputStream, StandardCharsets.UTF_8), 16384).use { writer ->
                    writer.write("customer_id,customer_name,customer_mobile,route_id_fk,address_detail,default_qty_morning,default_qty_evening,customer_due_balance,sort_order,auto_entry_enabled,seller_id,is_synced,updated_at,remote_id\n")
                    for (c in customers) {
                        writer.write(formatCustomerCsvRow(c))
                    }
                }
            }
            Result.success(customers.size)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    /**
     * Exports all daily transactions to a single CSV formatted file.
     *
     * @param uri Target [Uri] to write CSV content to.
     * @return [Result] containing the count of exported transactions.
     */
    suspend fun exportTransactionsToCsv(uri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val transactions = db.dailyTransactionDao().getAllTransactionsList()
            context.contentResolver.openOutputStream(uri)?.use { outputStream ->
                BufferedWriter(OutputStreamWriter(outputStream, StandardCharsets.UTF_8), 16384).use { writer ->
                    writer.write("transaction_id,customer_id_fk,transaction_date,transaction_session,transaction_quantity,transaction_amount,transaction_timestamp,transaction_milk_type,seller_id,is_synced,updated_at,remote_id\n")
                    for (t in transactions) {
                        writer.write(formatTransactionCsvRow(t))
                    }
                }
            }
            Result.success(transactions.size)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    /**
     * Exports all milk suppliers to a single CSV formatted file.
     *
     * @param uri Target [Uri] to write CSV content to.
     * @return [Result] containing the count of exported suppliers.
     */
    suspend fun exportSuppliersToCsv(uri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val suppliers = db.supplierDao().getAllSuppliersList()
            context.contentResolver.openOutputStream(uri)?.use { outputStream ->
                BufferedWriter(OutputStreamWriter(outputStream, StandardCharsets.UTF_8), 16384).use { writer ->
                    writer.write("supplier_id,supplier_name,supplier_mobile,supplier_address,default_rate,is_active,sort_order,is_synced,updated_at,created_at\n")
                    for (sp in suppliers) {
                        writer.write(formatSupplierCsvRow(sp))
                    }
                }
            }
            Result.success(suppliers.size)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    /**
     * Exports all raw milk purchases to a single CSV formatted file.
     *
     * @param uri Target [Uri] to write CSV content to.
     * @return [Result] containing the count of exported purchases.
     */
    suspend fun exportPurchasesToCsv(uri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val purchases = db.milkPurchaseDao().getPurchasesForMonthList("")
            context.contentResolver.openOutputStream(uri)?.use { outputStream ->
                BufferedWriter(OutputStreamWriter(outputStream, StandardCharsets.UTF_8), 16384).use { writer ->
                    writer.write("purchase_id,supplier_id_fk,purchase_date,purchase_session,quantity,price_per_litre,total_amount,is_paid,payment_date,notes,is_synced,updated_at,created_at\n")
                    for (mp in purchases) {
                        writer.write(formatMilkPurchaseCsvRow(mp))
                    }
                }
            }
            Result.success(purchases.size)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // 5. SMART UNIVERSAL IMPORT
    // Detects ZIP, JSON, or CSV file format automatically and imports safely
    // -------------------------------------------------------------------------
    /**
     * Inspects the file at [uri], automatically detects whether it is a ZIP archive,
     * JSON database dump, or a specific table CSV file, and imports it appropriately.
     *
     * @param uri The source [Uri] pointing to the backup or CSV file to import.
     * @return [Result] containing a status message describing the imported items.
     */
    suspend fun importAnyBackup(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        try {
            val stream = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(Exception("Cannot open selected file"))

            if (hasZipMagicBytes(stream)) {
                return@withContext formatRestoreResult(
                    importAllTablesFromZip(uri),
                    "ZIP Archive restored",
                    "ZIP import failed"
                )
            }

            val firstLine = readFirstTrimmedLine(uri)
            if (firstLine.startsWith("{")) {
                return@withContext formatRestoreResult(
                    importFullDatabaseFromJson(uri),
                    "JSON Backup restored",
                    "JSON restore failed"
                )
            }

            importCsvByHeader(uri, firstLine.lowercase())
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    private fun hasZipMagicBytes(stream: InputStream): Boolean {
        val headerBytes = ByteArray(4)
        val bytesRead = stream.use { it.read(headerBytes) }
        return bytesRead >= 4 &&
            headerBytes[0] == 0x50.toByte() &&
            headerBytes[1] == 0x4B.toByte() &&
            headerBytes[2] == 0x03.toByte() &&
            headerBytes[3] == 0x04.toByte()
    }

    private fun readFirstTrimmedLine(uri: Uri): String {
        return context.contentResolver.openInputStream(uri)?.use {
            BufferedReader(InputStreamReader(it, StandardCharsets.UTF_8)).readLine()?.trim()
        } ?: ""
    }

    private fun formatRestoreResult(
        res: Result<BackupStats>,
        successPrefix: String,
        failureMessage: String
    ): Result<String> {
        return if (res.isSuccess) {
            Result.success("$successPrefix: ${res.getOrNull()?.summary()}")
        } else {
            Result.failure(res.exceptionOrNull() ?: Exception(failureMessage))
        }
    }

    private suspend fun importCsvByHeader(uri: Uri, lowerHeader: String): Result<String> {
        return when {
            lowerHeader.contains("group_name") ->
                importSingleCsv(uri, "routes", ::parseRouteCsv) { db.routeGroupDao().insertAll(it) }
            lowerHeader.contains("customer_name") || lowerHeader.contains("customer") ->
                importSingleCsv(uri, "customers", ::parseCustomerCsv) { db.customerDao().insertAll(it) }
            lowerHeader.contains("transaction_quantity") || lowerHeader.contains("transaction") ->
                importSingleCsv(uri, "transactions", ::parseTransactionCsv) { db.dailyTransactionDao().insertAll(it) }
            lowerHeader.contains("payment_amount") || lowerHeader.contains("payment") ->
                importSingleCsv(uri, "payments", ::parsePaymentCsv) { db.paymentDao().insertAll(it) }
            lowerHeader.contains("price_per_litre") && !lowerHeader.contains("quantity") ->
                importSingleCsv(uri, "milk price records", ::parseMilkRateCsv) { db.milkRateDao().insertAll(it) }
            lowerHeader.contains("supplier_name") ->
                importSingleCsv(uri, "suppliers", ::parseSupplierCsv) { db.supplierDao().insertAll(it) }
            isMilkPurchaseHeader(lowerHeader) ->
                importSingleCsv(uri, "milk purchases", ::parseMilkPurchaseCsv) { db.milkPurchaseDao().insertAll(it) }
            else ->
                Result.failure(Exception("Unrecognized CSV format or unsupported file type"))
        }
    }

    private fun isMilkPurchaseHeader(lowerHeader: String): Boolean {
        return lowerHeader.contains("supplier_id_fk") ||
            (lowerHeader.contains("purchase_date") && lowerHeader.contains("quantity"))
    }

    private suspend fun <T> importSingleCsv(
        uri: Uri,
        label: String,
        parser: (BufferedReader, MutableList<T>) -> Unit,
        insertAll: suspend (List<T>) -> Unit
    ): Result<String> {
        val list = mutableListOf<T>()
        context.contentResolver.openInputStream(uri)?.use {
            parser(BufferedReader(InputStreamReader(it, StandardCharsets.UTF_8)), list)
        }
        if (list.isNotEmpty()) {
            list.chunked(500).forEach { insertAll(it) }
        }
        return Result.success("Imported ${list.size} $label from CSV")
    }

    // -------------------------------------------------------------------------
    // CSV Parsing Helpers
    // -------------------------------------------------------------------------
    private fun escapeCsv(value: Any?): String {
        if (value == null) return ""
        val str = value.toString()
        return if (str.contains(",") || str.contains("\"") || str.contains("\n") || str.contains("\r")) {
            "\"${str.replace("\"", "\"\"")}\""
        } else {
            str
        }
    }

    private fun parseCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            if (inQuotes) {
                val (nextIndex, stillInQuotes) = consumeQuotedCsvChar(line, i, cur)
                i = nextIndex
                inQuotes = stillInQuotes
            } else {
                inQuotes = consumeUnquotedCsvChar(line[i], cur, result)
            }
            i++
        }
        result.add(cur.toString().trim())
        return result
    }

    private fun consumeQuotedCsvChar(line: String, index: Int, cur: StringBuilder): Pair<Int, Boolean> {
        val c = line[index]
        if (c != '"') {
            cur.append(c)
            return index to true
        }
        if (index + 1 < line.length && line[index + 1] == '"') {
            cur.append('"')
            return (index + 1) to true
        }
        return index to false
    }

    private fun consumeUnquotedCsvChar(c: Char, cur: StringBuilder, result: MutableList<String>): Boolean {
        when (c) {
            '"' -> return true
            ',' -> {
                result.add(cur.toString().trim())
                cur.setLength(0)
            }
            else -> cur.append(c)
        }
        return false
    }

    private fun parseRouteCsv(reader: BufferedReader, out: MutableList<RouteGroup>) {
        val header = reader.readLine() ?: return
        var line: String? = reader.readLine()
        while (line != null) {
            val p = parseCsvLine(line)
            if (p.isNotEmpty() && p.any { it.isNotEmpty() }) {
                val route = RouteGroup().apply {
                    id = p.getOrNull(0)?.toLongOrNull()
                    parentId = p.getOrNull(1)?.toLongOrNull()
                    name = p.getOrNull(2)
                    sortOrder = p.getOrNull(3)?.toIntOrNull() ?: 0
                    syncSellerId = p.getOrNull(4)
                    syncIsSynced = p.getOrNull(5)?.toIntOrNull() ?: 0
                    syncUpdatedAt = p.getOrNull(6)?.toLongOrNull() ?: 0L
                    remoteId = p.getOrNull(7)?.toLongOrNull()
                }
                out.add(route)
            }
            line = reader.readLine()
        }
    }

    private fun parseCustomerCsv(reader: BufferedReader, out: MutableList<Customer>) {
        val header = reader.readLine() ?: return
        var line: String? = reader.readLine()
        while (line != null) {
            val p = parseCsvLine(line)
            if (p.isNotEmpty() && p.any { it.isNotEmpty() }) {
                val customer = Customer().apply {
                    id = p.getOrNull(0)?.toLongOrNull()
                    name = p.getOrNull(1)
                    mobile = p.getOrNull(2)
                    routeGroupId = p.getOrNull(3)?.toLongOrNull()
                    address = p.getOrNull(4)
                    defaultQtyMorning = p.getOrNull(5)?.toBigDecimalOrNull() ?: BigDecimal.ZERO
                    defaultQtyEvening = p.getOrNull(6)?.toBigDecimalOrNull() ?: BigDecimal.ZERO
                    currentDue = p.getOrNull(7)?.toBigDecimalOrNull() ?: BigDecimal.ZERO
                    sortOrder = p.getOrNull(8)?.toIntOrNull() ?: 0
                    autoEntryEnabled = (p.getOrNull(9) == "1" || p.getOrNull(9).equals("true", ignoreCase = true))
                    syncSellerId = p.getOrNull(10)
                    syncIsSynced = p.getOrNull(11)?.toIntOrNull() ?: 0
                    syncUpdatedAt = p.getOrNull(12)?.toLongOrNull() ?: 0L
                    remoteId = p.getOrNull(13)?.toLongOrNull()
                }
                out.add(customer)
            }
            line = reader.readLine()
        }
    }

    private fun parseTransactionCsv(reader: BufferedReader, out: MutableList<DailyTransaction>) {
        val header = reader.readLine() ?: return
        var line: String? = reader.readLine()
        while (line != null) {
            val p = parseCsvLine(line)
            if (p.isNotEmpty() && p.any { it.isNotEmpty() }) {
                val txn = DailyTransaction(
                    transactionId = p.getOrNull(0)?.toIntOrNull() ?: 0,
                    customerId = p.getOrNull(1)?.toLongOrNull() ?: 0L,
                    date = p.getOrNull(2),
                    session = p.getOrNull(3),
                    quantity = p.getOrNull(4)?.toBigDecimalOrNull() ?: BigDecimal.ZERO,
                    amount = p.getOrNull(5)?.toBigDecimalOrNull() ?: BigDecimal.ZERO,
                    timestamp = p.getOrNull(6),
                    milkType = p.getOrNull(7) ?: "Regular",
                    syncSellerId = p.getOrNull(8),
                    syncIsSynced = p.getOrNull(9)?.toIntOrNull() ?: 0,
                    syncUpdatedAt = p.getOrNull(10)?.toLongOrNull() ?: 0L,
                    remoteId = p.getOrNull(11)?.toLongOrNull()
                )
                out.add(txn)
            }
            line = reader.readLine()
        }
    }

    private fun parsePaymentCsv(reader: BufferedReader, out: MutableList<Payment>) {
        val header = reader.readLine() ?: return
        var line: String? = reader.readLine()
        while (line != null) {
            val p = parseCsvLine(line)
            if (p.isNotEmpty() && p.any { it.isNotEmpty() }) {
                val payment = Payment(
                    paymentId = p.getOrNull(0)?.toLongOrNull() ?: 0L,
                    customerId = p.getOrNull(1)?.toLongOrNull() ?: 0L,
                    date = p.getOrNull(2) ?: "",
                    amount = p.getOrNull(3)?.toBigDecimalOrNull() ?: BigDecimal.ZERO,
                    paymentMode = p.getOrNull(4) ?: "Cash",
                    reference = p.getOrNull(5),
                    syncSellerId = p.getOrNull(6),
                    syncIsSynced = p.getOrNull(7)?.toIntOrNull() ?: 0,
                    syncUpdatedAt = p.getOrNull(8)?.toLongOrNull() ?: 0L,
                    remoteId = p.getOrNull(9)?.toLongOrNull()
                )
                out.add(payment)
            }
            line = reader.readLine()
        }
    }

    private fun parseMilkRateCsv(reader: BufferedReader, out: MutableList<MilkRate>) {
        val header = reader.readLine() ?: return
        var line: String? = reader.readLine()
        while (line != null) {
            val p = parseCsvLine(line)
            if (p.isNotEmpty() && p.any { it.isNotEmpty() }) {
                val rate = MilkRate(
                    id = p.getOrNull(0)?.toIntOrNull() ?: 0,
                    price = p.getOrNull(1)?.toBigDecimalOrNull() ?: BigDecimal.ZERO,
                    effectiveDate = p.getOrNull(2) ?: "",
                    syncSellerId = p.getOrNull(3),
                    syncIsSynced = p.getOrNull(4)?.toIntOrNull() ?: 0,
                    syncUpdatedAt = p.getOrNull(5)?.toLongOrNull() ?: 0L,
                    remoteId = p.getOrNull(6)?.toLongOrNull()
                )
                out.add(rate)
            }
            line = reader.readLine()
        }
    }

    private fun parseAppSettingsCsv(reader: BufferedReader, out: MutableList<AppSetting>) {
        val header = reader.readLine() ?: return
        var line: String? = reader.readLine()
        while (line != null) {
            val p = parseCsvLine(line)
            if (p.size >= 2) {
                out.add(AppSetting(key = p[0], value = p[1]))
            }
            line = reader.readLine()
        }
    }

    private fun parseSupplierCsv(reader: BufferedReader, out: MutableList<Supplier>) {
        val header = reader.readLine() ?: return
        var line: String? = reader.readLine()
        while (line != null) {
            val p = parseCsvLine(line)
            if (p.size >= 5) {
                val id = p.getOrNull(0)?.toLongOrNull() ?: 0L
                val name = p.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "Supplier"
                val mobile = p.getOrNull(2)?.takeIf { it.isNotBlank() }
                val address = p.getOrNull(3)?.takeIf { it.isNotBlank() }
                val rate = p.getOrNull(4)?.toBigDecimalOrNull() ?: BigDecimal("50.0")
                val isActive = p.getOrNull(5)?.toIntOrNull() ?: 1
                val sortOrder = p.getOrNull(6)?.toIntOrNull() ?: 0
                val isSynced = p.getOrNull(7)?.toIntOrNull() ?: 0
                val updatedAt = p.getOrNull(8)?.toLongOrNull() ?: System.currentTimeMillis()
                val createdAt = p.getOrNull(9)?.toLongOrNull() ?: System.currentTimeMillis()

                out.add(
                    Supplier(
                        id = id,
                        name = name,
                        mobile = mobile,
                        address = address,
                        defaultRate = rate,
                        isActive = isActive,
                        sortOrder = sortOrder,
                        isSynced = isSynced,
                        updatedAt = updatedAt,
                        createdAt = createdAt
                    )
                )
            }
            line = reader.readLine()
        }
    }

    private fun parseMilkPurchaseCsv(reader: BufferedReader, out: MutableList<MilkPurchase>) {
        val header = reader.readLine() ?: return
        var line: String? = reader.readLine()
        while (line != null) {
            val p = parseCsvLine(line)
            if (p.size >= 7) {
                val id = p.getOrNull(0)?.toLongOrNull() ?: 0L
                val supplierId = p.getOrNull(1)?.toLongOrNull() ?: 0L
                val date = p.getOrNull(2) ?: ""
                val session = p.getOrNull(3) ?: "Morning"
                val qty = p.getOrNull(4)?.toBigDecimalOrNull() ?: BigDecimal.ZERO
                val rate = p.getOrNull(5)?.toBigDecimalOrNull() ?: BigDecimal.ZERO
                val amount = p.getOrNull(6)?.toBigDecimalOrNull() ?: BigDecimal.ZERO
                val isPaid = p.getOrNull(7)?.toIntOrNull() ?: 0
                val payDate = p.getOrNull(8)?.takeIf { it.isNotBlank() }
                val notes = p.getOrNull(9)?.takeIf { it.isNotBlank() }
                val isSynced = p.getOrNull(10)?.toIntOrNull() ?: 0
                val updatedAt = p.getOrNull(11)?.toLongOrNull() ?: System.currentTimeMillis()
                val createdAt = p.getOrNull(12)?.toLongOrNull() ?: System.currentTimeMillis()

                if (supplierId > 0 && date.isNotBlank()) {
                    out.add(
                        MilkPurchase(
                            id = id,
                            supplierId = supplierId,
                            purchaseDate = date,
                            session = session,
                            quantity = qty,
                            pricePerLitre = rate,
                            totalAmount = amount,
                            isPaid = isPaid,
                            paymentDate = payDate,
                            notes = notes,
                            isSynced = isSynced,
                            updatedAt = updatedAt,
                            createdAt = createdAt
                        )
                    )
                }
            }
            line = reader.readLine()
        }
    }
}
