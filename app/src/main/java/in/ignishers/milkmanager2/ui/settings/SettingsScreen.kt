package `in`.ignishers.milkmanager2.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.ignishers.milkmanager2.BuildConfig
import `in`.ignishers.milkmanager2.R
import `in`.ignishers.milkmanager2.database.AppDatabase
import `in`.ignishers.milkmanager2.database.AppSettingsRepository
import `in`.ignishers.milkmanager2.drive.DriveBackupItem
import `in`.ignishers.milkmanager2.drive.GoogleDriveManager
import `in`.ignishers.milkmanager2.scheduler.AutoEntryManager
import `in`.ignishers.milkmanager2.utils.DatabaseBackupManager
import `in`.ignishers.milkmanager2.utils.LocaleHelper
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Application Settings and configuration screen.
 *
 * Provides controls for:
 * - Google Drive cloud backup, automatic sync, and restore.
 * - Local file backups (universal ZIP, JSON, and single-table CSVs).
 * - Multi-language localization selection ([LocaleHelper]).
 * - Automated transaction entry switches.
 * - Selling milk rate updates.
 * - Database reset and diagnostic crash logs.
 *
 * @param onBack Callback when navigating back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val db = remember { AppDatabase.getDatabase(context) }
    val backupManager = remember { DatabaseBackupManager(context, db) }
    val appSettingsRepo = remember { AppSettingsRepository(db.appSettingsDao()) }

    var selectedLangCode by remember { mutableStateOf(LocaleHelper.getSelectedLanguageCode()) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }

    var googleAccount by remember { mutableStateOf(GoogleDriveManager.getSignedInAccount(context)) }
    var isDriveLoading by remember { mutableStateOf(false) }
    var driveLoadingMessage by remember { mutableStateOf("") }
    var driveBackupsList by remember { mutableStateOf<List<DriveBackupItem>?>(null) }
    var showDriveRestoreDialog by remember { mutableStateOf(false) }
    var showGoogleSetupGuideDialog by remember { mutableStateOf(false) }

    val launchGoogleSignIn = rememberGoogleSignInAction(
        context = context,
        onSignedIn = { googleAccount = it },
        onDeveloperError = { showGoogleSetupGuideDialog = true }
    )

    val launchExportZip = rememberStatsExportAction(
        context = context,
        coroutineScope = coroutineScope,
        mimeType = "application/zip",
        fileNameProvider = { "MilkManager_AllTables_${currentExportTimestamp()}.zip" },
        exportBlock = { backupManager.exportAllTablesToZip(it) },
        summaryProvider = { it.summary() }
    )
    val launchExportJson = rememberStatsExportAction(
        context = context,
        coroutineScope = coroutineScope,
        mimeType = "application/json",
        fileNameProvider = { "MilkManager_Backup_${currentExportTimestamp()}.json" },
        exportBlock = { backupManager.exportFullDatabaseToJson(it) },
        summaryProvider = { it.summary() }
    )
    val launchExportCustomers = rememberCsvExportAction(
        context = context,
        coroutineScope = coroutineScope,
        fileName = "customers_export.csv",
        exportBlock = { backupManager.exportCustomersToCsv(it) }
    )
    val launchExportTransactions = rememberCsvExportAction(
        context = context,
        coroutineScope = coroutineScope,
        fileName = "transactions_export.csv",
        exportBlock = { backupManager.exportTransactionsToCsv(it) }
    )
    val launchExportSuppliers = rememberCsvExportAction(
        context = context,
        coroutineScope = coroutineScope,
        fileName = "suppliers_export.csv",
        exportBlock = { backupManager.exportSuppliersToCsv(it) }
    )
    val launchExportPurchases = rememberCsvExportAction(
        context = context,
        coroutineScope = coroutineScope,
        fileName = "milk_purchases_export.csv",
        exportBlock = { backupManager.exportPurchasesToCsv(it) }
    )
    val launchImportUniversal = rememberUniversalImportAction(
        context = context,
        coroutineScope = coroutineScope,
        backupManager = backupManager
    )

    val currentLanguageItem = LocaleHelper.getLanguageByCode(selectedLangCode)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.settings),
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f)
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        }
    ) { paddingValues ->
        val configuration = LocalConfiguration.current
        val horizontalPadding = if (configuration.screenWidthDp < 360) 12.dp else 16.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = horizontalPadding, vertical = 14.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SettingsSectionLabel(title = "PREFERENCES")

            LanguageSettingsCard(
                nativeName = currentLanguageItem.nativeName,
                englishName = currentLanguageItem.englishName,
                onSelectLanguageClick = { showLanguageDialog = true }
            )

            SettingsSectionLabel(title = "CLOUD & BACKUP")

            GoogleDriveBackupCard(
                isSignedIn = googleAccount != null,
                accountEmail = googleAccount?.email,
                isDriveLoading = isDriveLoading,
                driveLoadingMessage = driveLoadingMessage,
                onSetupGuideClick = { showGoogleSetupGuideDialog = true },
                onSignInClick = launchGoogleSignIn,
                onDisconnectClick = {
                    coroutineScope.launch {
                        GoogleDriveManager.signOut(context)
                        googleAccount = null
                        Toast.makeText(context, "Disconnected from Google Drive", Toast.LENGTH_SHORT).show()
                    }
                },
                onBackupNowClick = {
                    performDriveBackup(
                        context = context,
                        coroutineScope = coroutineScope,
                        account = googleAccount,
                        onLoadingChange = { loading, message ->
                            isDriveLoading = loading
                            driveLoadingMessage = message
                        }
                    )
                },
                onRestoreClick = {
                    loadDriveBackups(
                        context = context,
                        coroutineScope = coroutineScope,
                        account = googleAccount,
                        onLoadingChange = { loading, message ->
                            isDriveLoading = loading
                            driveLoadingMessage = message
                        },
                        onBackupsLoaded = { list ->
                            driveBackupsList = list
                            showDriveRestoreDialog = true
                        }
                    )
                }
            )

            BackupAndRestoreCard(
                onExportClick = { showExportDialog = true },
                onImportClick = launchImportUniversal,
                onTestNotificationClick = {
                    AutoEntryManager.sendAutoEntryNotification(
                        context = context,
                        session = "Morning",
                        processedCount = 3,
                        totalMilk = BigDecimal("6.5"),
                        totalAmount = BigDecimal("390.0")
                    )
                    Toast.makeText(context, "Notification sent! Check system tray.", Toast.LENGTH_SHORT).show()
                }
            )

            SettingsSectionLabel(title = "ABOUT")

            AboutIgnishersCard(
                onVisitWebsiteClick = { openIgnishersWebsite(context) }
            )

            Spacer(modifier = Modifier.height(8.dp))
        }

        if (showLanguageDialog) {
            LanguageSelectionDialog(
                selectedLangCode = selectedLangCode,
                onDismiss = { showLanguageDialog = false },
                onLanguageSelected = { code, nativeName, englishName ->
                    selectedLangCode = code
                    LocaleHelper.setLocale(code)
                    coroutineScope.launch {
                        appSettingsRepo.setLanguage(code)
                    }
                    Toast.makeText(
                        context,
                        context.getString(R.string.language_changed_toast, "$nativeName ($englishName)"),
                        Toast.LENGTH_SHORT
                    ).show()
                    showLanguageDialog = false
                }
            )
        }

        if (showExportDialog) {
            ExportFormatDialog(
                onDismiss = { showExportDialog = false },
                onExportZip = {
                    showExportDialog = false
                    launchExportZip()
                },
                onExportJson = {
                    showExportDialog = false
                    launchExportJson()
                },
                onExportCustomers = {
                    showExportDialog = false
                    launchExportCustomers()
                },
                onExportTransactions = {
                    showExportDialog = false
                    launchExportTransactions()
                },
                onExportSuppliers = {
                    showExportDialog = false
                    launchExportSuppliers()
                },
                onExportPurchases = {
                    showExportDialog = false
                    launchExportPurchases()
                }
            )
        }

        if (showDriveRestoreDialog && driveBackupsList != null) {
            DriveRestoreDialog(
                backups = driveBackupsList!!,
                onDismiss = { showDriveRestoreDialog = false },
                onBackupSelected = { item ->
                    showDriveRestoreDialog = false
                    performDriveRestore(
                        context = context,
                        coroutineScope = coroutineScope,
                        account = googleAccount,
                        backupItem = item,
                        onLoadingChange = { loading, message ->
                            isDriveLoading = loading
                            driveLoadingMessage = message
                        }
                    )
                }
            )
        }

        if (showGoogleSetupGuideDialog) {
            GoogleSetupGuideDialog(
                onDismiss = { showGoogleSetupGuideDialog = false }
            )
        }
    }
}

private fun currentExportTimestamp(): String =
    SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())

private fun openIgnishersWebsite(context: Context) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://ignishers.in"))
        context.startActivity(intent)
    } catch (e: Exception) {
        Toast.makeText(context, "Could not open browser: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
    }
}

private fun performDriveBackup(
    context: Context,
    coroutineScope: CoroutineScope,
    account: GoogleSignInAccount?,
    onLoadingChange: (Boolean, String) -> Unit
) {
    account ?: return
    onLoadingChange(true, context.getString(R.string.drive_backup_in_progress))
    coroutineScope.launch {
        val res = GoogleDriveManager.uploadBackup(context, account)
        onLoadingChange(false, "")
        if (res.isSuccess) {
            val item = res.getOrNull()
            Toast.makeText(
                context,
                context.getString(R.string.drive_backup_success, item?.name ?: ""),
                Toast.LENGTH_LONG
            ).show()
        } else {
            Toast.makeText(
                context,
                "Backup failed: ${res.exceptionOrNull()?.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}

private fun loadDriveBackups(
    context: Context,
    coroutineScope: CoroutineScope,
    account: GoogleSignInAccount?,
    onLoadingChange: (Boolean, String) -> Unit,
    onBackupsLoaded: (List<DriveBackupItem>) -> Unit
) {
    account ?: return
    onLoadingChange(true, "Loading backups from Google Drive...")
    coroutineScope.launch {
        val res = GoogleDriveManager.listBackups(context, account)
        onLoadingChange(false, "")
        if (res.isSuccess) {
            val list = res.getOrNull() ?: emptyList()
            if (list.isEmpty()) {
                Toast.makeText(
                    context,
                    context.getString(R.string.no_backups_found_on_drive),
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                onBackupsLoaded(list)
            }
        } else {
            Toast.makeText(
                context,
                "Failed: ${res.exceptionOrNull()?.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}

private fun performDriveRestore(
    context: Context,
    coroutineScope: CoroutineScope,
    account: GoogleSignInAccount?,
    backupItem: DriveBackupItem,
    onLoadingChange: (Boolean, String) -> Unit
) {
    account ?: return
    onLoadingChange(true, context.getString(R.string.drive_restore_in_progress))
    coroutineScope.launch {
        val res = GoogleDriveManager.restoreBackup(context, account, backupItem.id)
        onLoadingChange(false, "")
        if (res.isSuccess) {
            val stats = res.getOrNull()
            Toast.makeText(
                context,
                "Restore complete: ${stats?.summary() ?: ""}",
                Toast.LENGTH_LONG
            ).show()
        } else {
            Toast.makeText(
                context,
                "Restore failed: ${res.exceptionOrNull()?.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}

private fun handleGoogleSignInResult(
    context: Context,
    data: Intent?,
    onSignedIn: (GoogleSignInAccount) -> Unit,
    onDeveloperError: () -> Unit
) {
    val task = GoogleSignIn.getSignedInAccountFromIntent(data)
    try {
        val account = task.getResult(ApiException::class.java)
        onSignedIn(account)
        Toast.makeText(context, context.getString(R.string.connected_as, account.email ?: ""), Toast.LENGTH_SHORT).show()
    } catch (e: ApiException) {
        if (e.statusCode == CommonStatusCodes.DEVELOPER_ERROR) {
            onDeveloperError()
        } else {
            val errorMsg = CommonStatusCodes.getStatusCodeString(e.statusCode)
            Toast.makeText(context, "Google Sign-In error (${e.statusCode}: $errorMsg)", Toast.LENGTH_LONG).show()
        }
    } catch (e: Exception) {
        Toast.makeText(context, "Sign-in error: ${e.localizedMessage ?: e.message}", Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun rememberGoogleSignInAction(
    context: Context,
    onSignedIn: (GoogleSignInAccount) -> Unit,
    onDeveloperError: () -> Unit
): () -> Unit {
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        handleGoogleSignInResult(context, result.data, onSignedIn, onDeveloperError)
    }
    return {
        val client = GoogleDriveManager.getSignInClient(context)
        launcher.launch(client.signInIntent)
    }
}

@Composable
private fun <T> rememberStatsExportAction(
    context: Context,
    coroutineScope: CoroutineScope,
    mimeType: String,
    fileNameProvider: () -> String,
    exportBlock: suspend (Uri) -> Result<T>,
    summaryProvider: (T) -> String
): () -> Unit {
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(mimeType)
    ) { uri: Uri? ->
        uri?.let { targetUri ->
            coroutineScope.launch {
                val result = exportBlock(targetUri)
                if (result.isSuccess) {
                    val summary = result.getOrNull()?.let(summaryProvider) ?: ""
                    Toast.makeText(
                        context,
                        context.getString(R.string.export_success_stats, summary),
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    Toast.makeText(context, context.getString(R.string.export_failed), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    return { launcher.launch(fileNameProvider()) }
}

@Composable
private fun rememberCsvExportAction(
    context: Context,
    coroutineScope: CoroutineScope,
    fileName: String,
    exportBlock: suspend (Uri) -> Result<*>
): () -> Unit {
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        uri?.let { targetUri ->
            coroutineScope.launch {
                val result = exportBlock(targetUri)
                val msgRes = if (result.isSuccess) R.string.export_success else R.string.export_failed
                Toast.makeText(context, context.getString(msgRes), Toast.LENGTH_SHORT).show()
            }
        }
    }
    return { launcher.launch(fileName) }
}

@Composable
private fun rememberUniversalImportAction(
    context: Context,
    coroutineScope: CoroutineScope,
    backupManager: DatabaseBackupManager
): () -> Unit {
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { targetUri ->
            coroutineScope.launch {
                val result = backupManager.importAnyBackup(targetUri)
                val message = if (result.isSuccess) {
                    result.getOrNull() ?: ""
                } else {
                    result.exceptionOrNull()?.message ?: context.getString(R.string.import_failed)
                }
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        }
    }
    return {
        launcher.launch(
            arrayOf("application/zip", "application/json", "text/csv", "text/comma-separated-values", "*/*")
        )
    }
}

@Composable
private fun SettingsSectionLabel(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = 1.sp,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
    )
}

@Composable
private fun LanguageSettingsCard(
    nativeName: String,
    englishName: String,
    onSelectLanguageClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.size(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_language),
                            contentDescription = stringResource(R.string.language),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.language),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.choose_language),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onSelectLanguageClick),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = nativeName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = englishName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.select_language),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BackupAndRestoreCard(
    onExportClick: () -> Unit,
    onImportClick: () -> Unit,
    onTestNotificationClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.size(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_download_24),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.backup_restore),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.import_backup_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onExportClick,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 11.dp)
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_download_24),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.export_data),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onImportClick,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 11.dp)
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_move_to_inbox),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.import_data),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onTestNotificationClick),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Notifications,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.test_notification),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun GoogleDriveBackupCard(
    isSignedIn: Boolean,
    accountEmail: String?,
    isDriveLoading: Boolean,
    driveLoadingMessage: String,
    onSetupGuideClick: () -> Unit,
    onSignInClick: () -> Unit,
    onDisconnectClick: () -> Unit,
    onBackupNowClick: () -> Unit,
    onRestoreClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.size(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_google_drive),
                            contentDescription = "Google Drive",
                            modifier = Modifier.size(24.dp),
                            tint = Color.Unspecified
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.google_drive_backup),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.google_drive_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    onClick = onSetupGuideClick,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.google_setup_guide),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (!isSignedIn) {
                Button(
                    onClick = onSignInClick,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_google_drive),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = Color.Unspecified
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.sign_in_google), fontWeight = FontWeight.Bold)
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF10B981))
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Connected Account",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = accountEmail ?: "Connected",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(onClick = onDisconnectClick) {
                            Text(
                                text = stringResource(R.string.disconnect_account),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (isDriveLoading) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Text(
                            text = driveLoadingMessage,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onBackupNowClick,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 11.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.backup_to_drive_now),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = onRestoreClick,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 11.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.restore_from_drive),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AboutIgnishersCard(onVisitWebsiteClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "IG",
                            fontWeight = FontWeight.Black,
                            fontSize = 19.sp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.about_ignishers),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.ignishers_community_tagline),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Text(
                text = stringResource(R.string.ignishers_community_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 18.sp
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AboutTagPill(text = stringResource(R.string.open_source), modifier = Modifier.weight(1f))
                AboutTagPill(text = stringResource(R.string.cybersecurity), modifier = Modifier.weight(1f))
                AboutTagPill(text = stringResource(R.string.offline_first), modifier = Modifier.weight(1f))
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            FilledTonalButton(
                onClick = onVisitWebsiteClick,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(vertical = 11.dp)
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_language),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.visit_website), fontWeight = FontWeight.Bold)
            }

            Text(
                text = "Milk Manager 2 • v${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        }
    }
}

@Composable
private fun AboutTagPill(text: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun LanguageSelectionDialog(
    selectedLangCode: String,
    onDismiss: () -> Unit,
    onLanguageSelected: (code: String, nativeName: String, englishName: String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_language),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(R.string.select_language),
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(LocaleHelper.SUPPORTED_LANGUAGES) { lang ->
                    val isSelected = lang.code.equals(selectedLangCode, ignoreCase = true)
                    val selectLanguage = { onLanguageSelected(lang.code, lang.nativeName, lang.englishName) }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = selectLanguage),
                        shape = RoundedCornerShape(8.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                        } else {
                            MaterialTheme.colorScheme.surface
                        }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = selectLanguage
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = lang.nativeName,
                                    fontSize = 17.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = lang.englishName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
private fun ExportFormatDialog(
    onDismiss: () -> Unit,
    onExportZip: () -> Unit,
    onExportJson: () -> Unit,
    onExportCustomers: () -> Unit,
    onExportTransactions: () -> Unit,
    onExportSuppliers: () -> Unit,
    onExportPurchases: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.choose_export_format),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ExportFormatOption(
                    title = stringResource(R.string.export_all_tables_zip),
                    description = stringResource(R.string.export_all_tables_zip_desc),
                    highlighted = true,
                    onClick = onExportZip
                )
                ExportFormatOption(
                    title = stringResource(R.string.export_full_json),
                    description = stringResource(R.string.export_full_json_desc),
                    onClick = onExportJson
                )
                ExportFormatOption(
                    title = stringResource(R.string.export_customers_csv),
                    onClick = onExportCustomers
                )
                ExportFormatOption(
                    title = stringResource(R.string.export_transactions_csv),
                    onClick = onExportTransactions
                )
                ExportFormatOption(
                    title = stringResource(R.string.export_suppliers_csv),
                    onClick = onExportSuppliers
                )
                ExportFormatOption(
                    title = stringResource(R.string.export_purchases_csv),
                    onClick = onExportPurchases
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
private fun ExportFormatOption(
    title: String,
    description: String? = null,
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    val containerColor = if (highlighted) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    }
    val borderColor = if (highlighted) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = title,
                fontWeight = FontWeight.Bold,
                color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            if (description != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun DriveRestoreDialog(
    backups: List<DriveBackupItem>,
    onDismiss: () -> Unit,
    onBackupSelected: (DriveBackupItem) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.select_backup_to_restore),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(backups) { item ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onBackupSelected(item) }
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = item.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val dateStr = if (item.modifiedTimeMillis > 0) {
                                    SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())
                                        .format(Date(item.modifiedTimeMillis))
                                } else {
                                    "Unknown date"
                                }
                                Text(
                                    text = dateStr,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${(item.sizeBytes / 1024).coerceAtLeast(1)} KB",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
private fun GoogleSetupGuideDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val sha1 = remember { GoogleDriveManager.getAppSha1Fingerprint(context) }
    val packageName = context.packageName

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                painter = painterResource(id = R.drawable.ic_google_drive),
                contentDescription = null,
                modifier = Modifier.size(36.dp),
                tint = androidx.compose.ui.graphics.Color.Unspecified
            )
        },
        title = {
            Text(
                text = stringResource(R.string.google_auth_setup_title),
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.google_auth_error_10_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                CopyableInfoCard(
                    label = stringResource(R.string.google_app_package),
                    value = packageName,
                    onCopy = {
                        clipboardManager.setText(AnnotatedString(packageName))
                        Toast.makeText(context, context.getString(R.string.copied), Toast.LENGTH_SHORT).show()
                    }
                )

                CopyableInfoCard(
                    label = stringResource(R.string.google_app_sha1),
                    value = sha1,
                    isMonospace = true,
                    onCopy = {
                        clipboardManager.setText(AnnotatedString(sha1))
                        Toast.makeText(context, context.getString(R.string.copied), Toast.LENGTH_SHORT).show()
                    }
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Setup Steps:",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.google_setup_step1),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = stringResource(R.string.google_setup_step2),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = stringResource(R.string.google_setup_step3),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = stringResource(R.string.google_setup_step4),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text(stringResource(R.string.got_it))
            }
        }
    )
}

@Composable
private fun CopyableInfoCard(
    label: String,
    value: String,
    isMonospace: Boolean = false,
    onCopy: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = value,
                    style = if (isMonospace) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                    fontFamily = if (isMonospace) FontFamily.Monospace else null,
                    fontWeight = if (isMonospace) FontWeight.SemiBold else FontWeight.Bold
                )
            }
            TextButton(onClick = onCopy) {
                Text(stringResource(R.string.copy_to_clipboard))
            }
        }
    }
}
