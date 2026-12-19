package `in`.ignishers.milkmanager2.ui.pos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.ignishers.milkmanager2.database.CustomerRepository
import `in`.ignishers.milkmanager2.database.DailyTransactionRoomDao
import `in`.ignishers.milkmanager2.database.MilkRateRepository
import `in`.ignishers.milkmanager2.database.PaymentRepository
import `in`.ignishers.milkmanager2.database.cleanDecimal
import `in`.ignishers.milkmanager2.models.Customer
import `in`.ignishers.milkmanager2.models.DailyTransaction
import `in`.ignishers.milkmanager2.models.Payment
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Date
import java.util.Locale

import `in`.ignishers.milkmanager2.R
import `in`.ignishers.milkmanager2.ui.BaseViewModel

/**
 * ViewModel managing the Point of Sale (POS) flow for daily milk distribution.
 *
 * Supports fast quantity logging, default quantity delivery, route cycling (next/previous customer),
 * customer statement compilation, payment collections, and PDF invoice generation.
 *
 * @param customerRepository Repository providing customer data.
 * @param transactionDao DAO for recording and querying daily transactions.
 * @param milkRateRepository Repository providing active selling rates.
 * @param paymentRepository Repository for customer payment collections.
 */
class PointOfSaleViewModel(
    private val customerRepository: CustomerRepository,
    private val transactionDao: DailyTransactionRoomDao,
    private val milkRateRepository: MilkRateRepository,
    private val paymentRepository: PaymentRepository
) : BaseViewModel() {

    companion object {
        /**
         * Resolves the current default delivery shift ("Morning" or "Evening") based on local device time.
         *
         * @return "Morning" between 05:00 and 15:59, otherwise "Evening".
         */
        fun determineSessionForTime(): String {
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            return if (hour in 5..15) "Morning" else "Evening"
        }
    }
    
    private val _customer = MutableStateFlow<Customer?>(null)
    /** Current customer being served. */
    val customer: StateFlow<Customer?> = _customer
    
    private val _currentDate = MutableStateFlow(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()))
    /** Active transaction date formatted as YYYY-MM-DD. */
    val currentDate: StateFlow<String> = _currentDate
    
    private var isManualSessionSelected = false

    private val _session = MutableStateFlow(determineSessionForTime())
    /** Active delivery shift session ("Morning" or "Evening"). */
    val session: StateFlow<String> = _session
    
    private val _quantity = MutableStateFlow(BigDecimal.ZERO)
    /** Staged milk quantity in litres. */
    val quantity: StateFlow<BigDecimal> = _quantity
    
    private val _amount = MutableStateFlow(BigDecimal.ZERO)
    /** Calculated cost for the staged quantity based on [milkRate]. */
    val amount: StateFlow<BigDecimal> = _amount
    
    private val _milkRate = MutableStateFlow(BigDecimal("60.0"))
    /** Active milk selling price per litre. */
    val milkRate: StateFlow<BigDecimal> = _milkRate

    /** Transactions logged for the current customer on the selected date. */
    val todayTransactions = MutableStateFlow<List<DailyTransaction>>(emptyList())
    /** Payments logged for the current customer on the selected date. */
    val todayPayments = MutableStateFlow<List<Payment>>(emptyList())

    private val _routeCustomers = MutableStateFlow<List<Customer>>(emptyList())
    /** List of customers on the same route as the active customer. */
    val routeCustomers: StateFlow<List<Customer>> = _routeCustomers

    private var currentRouteId: Long? = null
    private var customerFlowJob: Job? = null
    private var routeCustomersJob: Job? = null

    private val _currentMonthBill = MutableStateFlow(BigDecimal.ZERO)
    /** Total billed amount for the current customer in the active month. */
    val currentMonthBill: StateFlow<BigDecimal> = _currentMonthBill

    /** Outstanding customer due balance carried forward from previous months. */
    val lastMonthDue: StateFlow<BigDecimal> = combine(_customer, _currentMonthBill) { cust, bill ->
        val total = (cust?.currentDue ?: BigDecimal.ZERO).cleanDecimal()
        total.subtract(bill.cleanDecimal()).cleanDecimal()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BigDecimal.ZERO)

    init {
        viewModelScope.launch {
            while (true) {
                delay(30_000L)
                if (!isManualSessionSelected) {
                    val expected = determineSessionForTime()
                    if (_session.value != expected) {
                        setSession(expected, isManual = false)
                    }
                }
            }
        }
    }
    
    /**
     * Loads the customer profile, route peers, active rates, and today's transactions.
     *
     * @param customerId ID of the customer to load.
     */
    fun loadCustomer(customerId: Long) {

        customerFlowJob?.cancel()
        customerFlowJob = viewModelScope.launch {
            val cust = customerRepository.getCustomerById(customerId)
            _customer.value = cust
            val rate = milkRateRepository.getLatestRate()?.price ?: BigDecimal("60.0")
            _milkRate.value = rate
            if (!isManualSessionSelected) {
                _session.value = determineSessionForTime()
            }
            _quantity.value = if (_session.value == "Morning") cust?.defaultQtyMorning ?: BigDecimal.ZERO else cust?.defaultQtyEvening ?: BigDecimal.ZERO
            calculateAmount()

            // Load route customers if route changed or not yet loaded
            val routeId = cust?.routeGroupId?.takeIf { it > 0L }
            if (routeCustomersJob == null || currentRouteId != routeId) {
                currentRouteId = routeId
                routeCustomersJob?.cancel()
                routeCustomersJob = viewModelScope.launch {
                    val flow = if (routeId != null) {
                        customerRepository.getCustomersByRoute(routeId)
                    } else {
                        customerRepository.getRootCustomers()
                    }
                    flow.collect { list ->
                        _routeCustomers.value = list
                    }
                }
            }

            launch {
                transactionDao.getTransactionsByDateFlow(customerId, _currentDate.value).collect {
                    todayTransactions.value = it
                }
            }

            launch {
                paymentRepository.getPaymentsByDate(customerId, _currentDate.value).collect {
                    todayPayments.value = it
                }
            }

            val cal = Calendar.getInstance()
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            try {
                sdf.parse(_currentDate.value)?.let { cal.time = it }
            } catch (_: Exception) {}
            cal.set(Calendar.DAY_OF_MONTH, 1)
            val startOfMonth = sdf.format(cal.time)
            cal.set(Calendar.DAY_OF_MONTH, cal.getActualMaximum(Calendar.DAY_OF_MONTH))
            val endOfMonth = sdf.format(cal.time)

            launch {
                transactionDao.getCurrentMonthMilkTotalFlow(customerId, startOfMonth, endOfMonth).collect { total ->
                    _currentMonthBill.value = (total ?: BigDecimal.ZERO).cleanDecimal()
                }
            }
        }
    }

    /**
     * Cycles to the next or previous customer in the active route sequence.
     *
     * @param isNext True for next customer, false for previous.
     * @return String resource ID if navigation failed, or null if successful.
     */
    fun navigateCustomer(isNext: Boolean): Int? {
        val currentList = _routeCustomers.value
        val currentCust = _customer.value ?: return R.string.customer_not_loaded
        val currentId = currentCust.id ?: return R.string.customer_not_loaded

        if (currentList.isEmpty()) {
            return if (isNext) R.string.no_next_customer else R.string.no_prev_customer
        }

        val currentIndex = currentList.indexOfFirst { it.id == currentId }
        if (currentIndex == -1) {
            return if (isNext) R.string.no_next_customer else R.string.no_prev_customer
        }

        if (isNext) {
            if (currentIndex < currentList.size - 1) {
                val nextCustomer = currentList[currentIndex + 1]
                val nextId = nextCustomer.id ?: return R.string.invalid_customer
                loadCustomer(nextId)
                return null
            } else {
                return R.string.no_next_customer
            }
        } else {
            if (currentIndex > 0) {
                val prevCustomer = currentList[currentIndex - 1]
                val prevId = prevCustomer.id ?: return R.string.invalid_customer
                loadCustomer(prevId)
                return null
            } else {
                return R.string.no_prev_customer
            }
        }
    }
    
    /**
     * Changes the active shift session.
     *
     * @param newSession Session name ("Morning" or "Evening").
     * @param isManual True if manually selected by user (disables auto-switching).
     */
    fun setSession(newSession: String, isManual: Boolean = true) {
        if (isManual) {
            isManualSessionSelected = true
        }
        _session.value = newSession
        val cust = _customer.value
        if (cust != null) {
            _quantity.value = if (newSession == "Morning") cust.defaultQtyMorning ?: BigDecimal.ZERO else cust.defaultQtyEvening ?: BigDecimal.ZERO
            calculateAmount()
        }
    }
    
    /**
     * Manually updates the staged quantity and recalculates the total amount.
     *
     * @param newQuantity New volume in litres.
     */
    fun setQuantity(newQuantity: BigDecimal) {
        _quantity.value = newQuantity
        calculateAmount()
    }
    
    /**
     * Recalculates total billing amount based on current quantity and active rate.
     */
    private fun calculateAmount() {
        _amount.value = _quantity.value.multiply(_milkRate.value).setScale(2, RoundingMode.HALF_UP)
    }
    
    /**
     * Toggles whether the active customer participates in automated background entries.
     *
     * @param enabled True to enable auto-entry, false to disable.
     */
    fun toggleCustomerAutoEntry(enabled: Boolean) {
        launchSafe {
            val cust = _customer.value ?: return@launchSafe
            val custId = cust.id ?: return@launchSafe
            cust.autoEntryEnabled = enabled
            customerRepository.updateAutoEntry(custId, enabled)
            _customer.value = customerRepository.getCustomerById(custId)
        }
    }

    /**
     * Logs a quick delivery entry from one of the preset quick options (e.g. "+1L", "Default", "Custom").
     *
     * @param optionKey Predefined key identifying the quick entry action.
     */
    fun addQuickEntry(optionKey: String) {
        launchSafe {
            val cust = _customer.value ?: return@launchSafe
            val rate = _milkRate.value
            val (qty, amt) = when (optionKey) {
                "10rs" -> {
                    val a = BigDecimal("10")
                    val q = if (rate > BigDecimal.ZERO) a.divide(rate, 2, RoundingMode.HALF_UP) else BigDecimal.ZERO
                    q to a
                }
                "20rs" -> {
                    val a = BigDecimal("20")
                    val q = if (rate > BigDecimal.ZERO) a.divide(rate, 2, RoundingMode.HALF_UP) else BigDecimal.ZERO
                    q to a
                }
                "30rs" -> {
                    val a = BigDecimal("30")
                    val q = if (rate > BigDecimal.ZERO) a.divide(rate, 2, RoundingMode.HALF_UP) else BigDecimal.ZERO
                    q to a
                }
                "50rs" -> {
                    val a = BigDecimal("50")
                    val q = if (rate > BigDecimal.ZERO) a.divide(rate, 2, RoundingMode.HALF_UP) else BigDecimal.ZERO
                    q to a
                }
                "250ml" -> {
                    val q = BigDecimal("0.25")
                    val a = q.multiply(rate).setScale(2, RoundingMode.HALF_UP)
                    q to a
                }
                "500ml" -> {
                    val q = BigDecimal("0.50")
                    val a = q.multiply(rate).setScale(2, RoundingMode.HALF_UP)
                    q to a
                }
                "750ml" -> {
                    val q = BigDecimal("0.75")
                    val a = q.multiply(rate).setScale(2, RoundingMode.HALF_UP)
                    q to a
                }
                "1l" -> {
                    val q = BigDecimal("1.00")
                    val a = q.multiply(rate).setScale(2, RoundingMode.HALF_UP)
                    q to a
                }
                "2l" -> {
                    val q = BigDecimal("2.00")
                    val a = q.multiply(rate).setScale(2, RoundingMode.HALF_UP)
                    q to a
                }
                else -> return@launchSafe
            }

            val custId = cust.id ?: return@launchSafe
            val transaction = DailyTransaction(
                customerId = custId,
                date = _currentDate.value,
                session = _session.value,
                quantity = qty,
                amount = amt,
                milkType = "Extra",
                timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            )
            transactionDao.insert(transaction)
            val freshCust = customerRepository.getCustomerById(custId) ?: return@launchSafe
            freshCust.currentDue = (freshCust.currentDue ?: BigDecimal.ZERO).add(amt).cleanDecimal()
            customerRepository.update(freshCust)
            _customer.value = customerRepository.getCustomerById(custId)
        }
    }

    /**
     * Adds an ad-hoc or extra milk delivery entry manually specifying date, shift, unit, and value.
     *
     * @param date Date formatted as YYYY-MM-DD.
     * @param session Delivery session ("Morning" or "Evening").
     * @param entryType Measurement unit ("Litres", "ml", or "Rupee").
     * @param inputValue Numeric value in the specified unit.
     */
    fun addManualEntry(
        date: String,
        session: String,
        entryType: String,
        inputValue: BigDecimal
    ) {
        launchSafe {
            val cust = _customer.value ?: return@launchSafe
            val rate = _milkRate.value
            val (qty, amt) = when (entryType) {
                "Litres" -> {
                    val q = inputValue.cleanDecimal()
                    val a = q.multiply(rate).cleanDecimal()
                    q to a
                }
                "ml" -> {
                    val q = inputValue.divide(BigDecimal("1000"), 2, RoundingMode.HALF_UP).cleanDecimal()
                    val a = q.multiply(rate).cleanDecimal()
                    q to a
                }
                "Rupee" -> {
                    val a = inputValue.cleanDecimal()
                    val q = if (rate > BigDecimal.ZERO) a.divide(rate, 2, RoundingMode.HALF_UP).cleanDecimal() else BigDecimal.ZERO
                    q to a
                }
                else -> return@launchSafe
            }

            val custId = cust.id ?: return@launchSafe
            val transaction = DailyTransaction(
                customerId = custId,
                date = date,
                session = session,
                quantity = qty,
                amount = amt,
                milkType = "Extra",
                timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            )
            transactionDao.insert(transaction)
            val freshCust = customerRepository.getCustomerById(custId) ?: return@launchSafe
            freshCust.currentDue = (freshCust.currentDue ?: BigDecimal.ZERO).add(amt).cleanDecimal()
            customerRepository.update(freshCust)
            _customer.value = customerRepository.getCustomerById(custId)
        }
    }

    /**
     * Records a payment collection from the active customer and deducts the paid amount from their due.
     *
     * @param amount Payment amount collected.
     * @param mode Payment method ("Cash", "UPI", etc.).
     * @param date Date of collection formatted as YYYY-MM-DD.
     */
    fun addPayment(amount: BigDecimal, mode: String, date: String = _currentDate.value) {
        launchSafe {
            val custId = _customer.value?.id ?: return@launchSafe
            val cleanAmount = amount.cleanDecimal()
            if (cleanAmount <= BigDecimal.ZERO) return@launchSafe
            val payment = Payment(
                customerId = custId,
                date = date,
                amount = cleanAmount,
                paymentMode = mode,
                syncUpdatedAt = System.currentTimeMillis()
            )
            paymentRepository.insert(payment)
            val freshCust = customerRepository.getCustomerById(custId) ?: return@launchSafe
            freshCust.currentDue = (freshCust.currentDue ?: BigDecimal.ZERO).subtract(cleanAmount).cleanDecimal()
            customerRepository.update(freshCust)
            _customer.value = customerRepository.getCustomerById(custId)
        }
    }

    /**
     * Quickly records a standard delivery transaction matching the customer's default scheduled quantity for this session.
     */
    fun addDefaultEntry() {
        launchSafe {
            val custId = _customer.value?.id ?: return@launchSafe
            val freshCust = customerRepository.getCustomerById(custId) ?: return@launchSafe
            val qty = if (_session.value == "Morning") freshCust.defaultQtyMorning else freshCust.defaultQtyEvening
            if (qty == null || qty <= BigDecimal.ZERO) return@launchSafe
            val rate = _milkRate.value
            val amt = qty.multiply(rate).setScale(2, RoundingMode.HALF_UP)

            val transaction = DailyTransaction(
                customerId = custId,
                date = _currentDate.value,
                session = _session.value,
                quantity = qty,
                amount = amt,
                milkType = "Regular",
                timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            )
            transactionDao.insert(transaction)
            freshCust.currentDue = (freshCust.currentDue ?: BigDecimal.ZERO).add(amt).cleanDecimal()
            customerRepository.update(freshCust)
            _customer.value = customerRepository.getCustomerById(custId)
        }
    }

    /**
     * Deletes a milk transaction and reverses its billed charge from the customer's due balance.
     *
     * @param transaction Transaction to remove.
     */
    fun deleteMilkTransaction(transaction: DailyTransaction) {
        launchSafe {
            val custId = _customer.value?.id ?: return@launchSafe
            val deletedRows = transactionDao.delete(transaction.transactionId)
            if (deletedRows <= 0) return@launchSafe
            val freshCust = customerRepository.getCustomerById(custId) ?: return@launchSafe
            val reversedDue = (freshCust.currentDue ?: BigDecimal.ZERO)
                .subtract(transaction.amount ?: BigDecimal.ZERO)
                .cleanDecimal()
            freshCust.currentDue = reversedDue
            customerRepository.update(freshCust)
            _customer.value = customerRepository.getCustomerById(custId)
        }
    }

    /**
     * Deletes a payment record and restores the payment amount back into the customer's due balance.
     *
     * @param payment Payment to delete.
     */
    fun deletePayment(payment: Payment) {
        launchSafe {
            val custId = _customer.value?.id ?: return@launchSafe
            val deletedRows = paymentRepository.delete(payment)
            if (deletedRows <= 0) return@launchSafe
            val freshCust = customerRepository.getCustomerById(custId) ?: return@launchSafe
            val restoredDue = (freshCust.currentDue ?: BigDecimal.ZERO)
                .add(payment.amount)
                .cleanDecimal()
            freshCust.currentDue = restoredDue
            customerRepository.update(freshCust)
            _customer.value = customerRepository.getCustomerById(custId)
        }
    }

    /**
     * Modifies the customer's morning and evening default quota quantities.
     *
     * @param morningQty New morning default in litres.
     * @param eveningQty New evening default in litres.
     */
    fun updateDefaultQuantities(morningQty: BigDecimal, eveningQty: BigDecimal) {
        launchSafe {
            val cust = _customer.value ?: return@launchSafe
            cust.defaultQtyMorning = morningQty
            cust.defaultQtyEvening = eveningQty
            customerRepository.update(cust)
            _customer.value = customerRepository.getCustomerById(cust.id ?: return@launchSafe)
        }
    }

    /**
     * Compiles a monthly billing report statement for a specific year and month.
     *
     * @param yearMonth Target [YearMonth].
     * @return Aggregated [BillReportData], or null if customer is unset.
     */
    suspend fun getMonthlyBillReport(yearMonth: YearMonth): BillReportData? {
        val start = yearMonth.atDay(1).toString()
        val end = yearMonth.atEndOfMonth().toString()
        val title = yearMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
        val isPastMonth = yearMonth.isBefore(YearMonth.now())
        return generateBillReport(start, end, title, isLastMonth = isPastMonth)
    }

    /**
     * Compiles a comprehensive date-range billing statement for the customer.
     *
     * @param startDate Range start date (YYYY-MM-DD) or empty string for all time.
     * @param endDate Range end date (YYYY-MM-DD) or empty string for all time.
     * @param reportTitle Title header for the statement report.
     * @param isLastMonth Whether this report covers a past month with settled payments.
     * @return The aggregated [BillReportData], or null if customer is unset.
     */
    suspend fun generateBillReport(
        startDate: String,
        endDate: String,
        reportTitle: String,
        isLastMonth: Boolean = false
    ): BillReportData? {
        val cust = _customer.value ?: return null
        val custId = cust.id ?: return null

        val transList = if (startDate.isEmpty() && endDate.isEmpty()) {
            transactionDao.getAllTransactionsForCustomer(custId)
        } else {
            transactionDao.getTransactionsByDateRange(custId, startDate, endDate)
        }

        val payList = if (startDate.isEmpty() && endDate.isEmpty()) {
            paymentRepository.getAllPaymentsForCustomer(custId)
        } else {
            paymentRepository.getPaymentsByDateRange(custId, startDate, endDate)
        }

        val postMonthPays = fetchPostMonthPayments(custId, endDate, isLastMonth)
        val sortedMonths = resolveStatementMonths(startDate, endDate, transList, payList)
        val monthDataList = mutableListOf<MonthStatementData>()

        // Calculate initial opening balance for first month in range
        val firstMonthStart = if (startDate.isNotEmpty()) startDate else "${sortedMonths.first()}-01"
        val totalDueNow = cust.currentDue ?: BigDecimal.ZERO
        val milkSinceStart = transactionDao.getTransactionsByDateRange(custId, firstMonthStart, _currentDate.value)
            .sumOf { it.amount ?: BigDecimal.ZERO }
        val paySinceStart = paymentRepository.getPaymentsByDateRange(custId, firstMonthStart, _currentDate.value)
            .sumOf { it.amount }

        var runningOpening = totalDueNow.subtract(milkSinceStart).add(paySinceStart).cleanDecimal()
        val monthFormatter = DateTimeFormatter.ofPattern("MMMM yyyy")

        for (mKey in sortedMonths) {
            val postPaysForThisMonth = if (isLastMonth && mKey == sortedMonths.last()) postMonthPays else emptyList()
            val monthStatement = buildMonthStatement(
                mKey = mKey,
                monthFormatter = monthFormatter,
                transList = transList,
                payList = payList,
                runningOpening = runningOpening,
                postPaysForThisMonth = postPaysForThisMonth
            )
            monthDataList.add(monthStatement)
            runningOpening = runningOpening.add(monthStatement.totalBill).subtract(monthStatement.paidInMonth).cleanDecimal()
        }

        val overallFinalDue = (monthDataList.lastOrNull()?.finalDue ?: cust.currentDue ?: BigDecimal.ZERO).cleanDecimal()

        return BillReportData(
            customer = cust,
            title = reportTitle,
            months = monthDataList,
            overallFinalDue = overallFinalDue,
            allTransactions = transList,
            allPayments = payList,
            postMonthPayments = postMonthPays
        )
    }

    private suspend fun fetchPostMonthPayments(
        custId: Long,
        endDate: String,
        isLastMonth: Boolean
    ): List<Payment> {
        if (!isLastMonth || endDate.isEmpty()) return emptyList()
        return try {
            val nextStart = LocalDate.parse(endDate).plusDays(1).toString()
            val todayStr = _currentDate.value
            if (nextStart <= todayStr) {
                paymentRepository.getPaymentsByDateRange(custId, nextStart, todayStr)
            } else {
                emptyList()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun resolveStatementMonths(
        startDate: String,
        endDate: String,
        transList: List<DailyTransaction>,
        payList: List<Payment>
    ): List<String> {
        if (startDate.length >= 7 && endDate.length >= 7) {
            try {
                val startYm = YearMonth.parse(startDate.substring(0, 7))
                val endYm = YearMonth.parse(endDate.substring(0, 7))
                val list = mutableListOf<String>()
                var curr = startYm
                while (!curr.isAfter(endYm)) {
                    list.add(curr.toString())
                    curr = curr.plusMonths(1)
                }
                return list.ifEmpty { listOf(startYm.toString()) }
            } catch (_: Exception) {
                // Fall back to distinct months present in records
            }
        }
        val monthKeys = mutableSetOf<String>()
        transList.mapNotNull { it.date?.takeIf { d -> d.length >= 7 }?.substring(0, 7) }.forEach { monthKeys.add(it) }
        payList.mapNotNull { it.date.takeIf { d -> d.length >= 7 }?.substring(0, 7) }.forEach { monthKeys.add(it) }
        if (monthKeys.isEmpty()) {
            val defaultKey = if (startDate.length >= 7) startDate.substring(0, 7) else _currentDate.value.substring(0, 7)
            monthKeys.add(defaultKey)
        }
        return monthKeys.sorted()
    }

    private fun buildMonthStatement(
        mKey: String,
        monthFormatter: DateTimeFormatter,
        transList: List<DailyTransaction>,
        payList: List<Payment>,
        runningOpening: BigDecimal,
        postPaysForThisMonth: List<Payment>
    ): MonthStatementData {
        val monthDate = try { LocalDate.parse("$mKey-01") } catch (_: Exception) { LocalDate.now() }
        val mTitle = monthDate.format(monthFormatter)
        val daysInMonth = monthDate.lengthOfMonth()

        val mTrans = transList.filter { it.date?.startsWith(mKey) == true }
        val mPays = payList.filter { it.date.startsWith(mKey) }

        val days = (1..daysInMonth).map { dayNum ->
            val fullDate = "$mKey-${String.format("%02d", dayNum)}"
            val dTrans = mTrans.filter { it.date == fullDate }
            val dPays = mPays.filter { it.date == fullDate }
            val morn = dTrans.filter { it.session.equals("Morning", ignoreCase = true) }
            val eve = dTrans.filter { it.session.equals("Evening", ignoreCase = true) }

            DayStatementItem(
                day = dayNum,
                date = fullDate,
                mornQty = morn.sumOf { it.quantity ?: BigDecimal.ZERO }.cleanDecimal(),
                mornAmt = morn.sumOf { it.amount ?: BigDecimal.ZERO }.cleanDecimal(),
                eveQty = eve.sumOf { it.quantity ?: BigDecimal.ZERO }.cleanDecimal(),
                eveAmt = eve.sumOf { it.amount ?: BigDecimal.ZERO }.cleanDecimal(),
                paymentAmt = dPays.sumOf { it.amount }.cleanDecimal()
            )
        }

        val totalMilk = days.sumOf { it.mornQty + it.eveQty }.cleanDecimal()
        val totalBill = days.sumOf { it.mornAmt + it.eveAmt }.cleanDecimal()
        val paidInMonth = days.sumOf { it.paymentAmt }.cleanDecimal()
        val postPaidTotal = postPaysForThisMonth.sumOf { it.amount }.cleanDecimal()
        val finalDue = runningOpening.add(totalBill).subtract(paidInMonth).subtract(postPaidTotal).cleanDecimal()

        return MonthStatementData(
            monthTitle = mTitle,
            monthKey = mKey,
            days = days,
            openingBalance = runningOpening,
            totalMilk = totalMilk,
            totalBill = totalBill,
            paidInMonth = paidInMonth,
            postMonthPayments = postPaysForThisMonth,
            finalDue = finalDue,
            isPaid = finalDue <= BigDecimal.ZERO
        )
    }
}

/**
 * Per-day breakdown in a customer billing statement.
 *
 * @property day Calendar day of month (1-31).
 * @property date Full date string (YYYY-MM-DD).
 * @property mornQty Litres delivered in morning shift.
 * @property mornAmt Monetary cost of morning delivery.
 * @property eveQty Litres delivered in evening shift.
 * @property eveAmt Monetary cost of evening delivery.
 * @property paymentAmt Total payments received on this day.
 */
data class DayStatementItem(
    val day: Int,
    val date: String,
    val mornQty: BigDecimal = BigDecimal.ZERO,
    val mornAmt: BigDecimal = BigDecimal.ZERO,
    val eveQty: BigDecimal = BigDecimal.ZERO,
    val eveAmt: BigDecimal = BigDecimal.ZERO,
    val paymentAmt: BigDecimal = BigDecimal.ZERO
)

/**
 * Statement metrics and day rows for a single calendar month.
 *
 * @property monthTitle Display header for the month (e.g. "January 2026").
 * @property monthKey Month prefix identifier ("YYYY-MM").
 * @property days List of daily itemized entries.
 * @property openingBalance Balance carried forward at month start.
 * @property totalMilk Total milk volume delivered in litres.
 * @property totalBill Total milk charges billed.
 * @property paidInMonth Payments collected during this calendar month.
 * @property postMonthPayments Payments recorded after this month concluded.
 * @property finalDue Net remaining balance owed at period end.
 * @property isPaid True if the month's net balance is settled (<= 0).
 */
data class MonthStatementData(
    val monthTitle: String,
    val monthKey: String,
    val days: List<DayStatementItem>,
    val openingBalance: BigDecimal,
    val totalMilk: BigDecimal,
    val totalBill: BigDecimal,
    val paidInMonth: BigDecimal,
    val postMonthPayments: List<Payment>,
    val finalDue: BigDecimal,
    val isPaid: Boolean
)

/**
 * Complete billing report model spanning one or multiple statement months.
 *
 * @property customer The [Customer] entity.
 * @property title Report title header.
 * @property months Itemized monthly statements.
 * @property overallFinalDue Total cumulative due across all periods.
 * @property allTransactions All associated transactions.
 * @property allPayments All associated payments.
 * @property postMonthPayments Payments received after the billing cutoff.
 */
data class BillReportData(
    val customer: Customer,
    val title: String,
    val months: List<MonthStatementData>,
    val overallFinalDue: BigDecimal,
    val allTransactions: List<DailyTransaction>,
    val allPayments: List<Payment>,
    val postMonthPayments: List<Payment>
)
