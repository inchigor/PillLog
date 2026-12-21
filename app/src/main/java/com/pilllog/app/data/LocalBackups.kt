package com.pilllog.app.data

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pilllog.app.PillLogApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.backupSettings by preferencesDataStore("local_backups")
private val stateKey = stringPreferencesKey("settings")
private const val JOB_ID = 8546
private const val KEY_ALIAS = "pilllog-local-backup"

enum class BackupFrequency(val days: Long) { OFF(0), DAILY(1), WEEKLY(7) }

@Serializable
data class LocalBackupSettings(
    val frequency: BackupFrequency = BackupFrequency.OFF,
    val folder: String? = null,
    val retention: Int = 7,
    val wrappedPassword: String? = null,
    val lastSuccess: Long? = null,
    val files: List<String> = emptyList(),
)

class LocalBackups(private val app: PillLogApplication) {
    private val lock = Mutex()
    private val resolver = app.contentResolver
    private val scheduler = app.getSystemService(JobScheduler::class.java)
    val settings = app.backupSettings.data.map { stored ->
        stored[stateKey]?.let { Json.decodeFromString<LocalBackupSettings>(it) } ?: LocalBackupSettings()
    }

    suspend fun configure(change: (LocalBackupSettings) -> LocalBackupSettings) = withContext(Dispatchers.IO) {
        lock.withLock {
            val old = settings.first()
            val new = change(old)
            require(new.retention in listOf(3, 7, 14))
            if (new.frequency != BackupFrequency.OFF) require(new.folder != null && new.wrappedPassword != null)
            save(new)
            if (new.frequency != old.frequency || (new.frequency != BackupFrequency.OFF && scheduler.getPendingJob(JOB_ID) == null)) {
                try {
                    schedule(new.frequency)
                } catch (error: Exception) {
                    save(old)
                    throw error
                }
            }
        }
    }

    suspend fun selectFolder(uri: Uri) {
        require(uri.authority == "com.android.externalstorage.documents" && DocumentsContract.isTreeUri(uri))
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        resolver.takePersistableUriPermission(uri, flags)
        var previous: String? = null
        configure { old ->
            previous = old.folder
            if (old.folder == uri.toString()) old else old.copy(folder = uri.toString(), files = emptyList(), lastSuccess = null)
        }
        previous?.takeUnless { it == uri.toString() }?.let {
            runCatching { resolver.releasePersistableUriPermission(Uri.parse(it), flags) }
        }
    }

    suspend fun setPassword(password: String) = withContext(Dispatchers.IO) {
        configure { it.copy(wrappedPassword = wrap(password)) }
    }

    suspend fun create(automatic: Boolean = false) = withContext(Dispatchers.IO) {
        lock.withLock {
            val current = settings.first()
            if (automatic && current.frequency == BackupFrequency.OFF) return@withLock
            val tree = Uri.parse(requireNotNull(current.folder))
            val password = unwrap(requireNotNull(current.wrappedPassword))
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val instant = System.currentTimeMillis()
            val name = "PillLog-local-$instant-${UUID.randomUUID().toString().take(8)}.json"
            val snapshot = app.repository.snapshot()
            Backup.validate(snapshot)
            val document = requireNotNull(DocumentsContract.createDocument(resolver, parent, "application/json", name))
            try {
                requireNotNull(resolver.openOutputStream(document, "wt")).use { Backup.write(snapshot, it, password) }
                val bytes = requireNotNull(resolver.openInputStream(document)).use { Backup.inspect(it) }
                check(Backup.decode(bytes, password) == snapshot)
            } catch (error: Exception) {
                runCatching { DocumentsContract.deleteDocument(resolver, document) }
                throw error
            }

            val committed = current.copy(lastSuccess = instant, files = listOf(document.toString()) + current.files)
            save(committed)
            val undeleted = committed.files.drop(current.retention).filter { file ->
                !runCatching { DocumentsContract.deleteDocument(resolver, Uri.parse(file)) }.getOrDefault(false)
            }
            save(committed.copy(files = committed.files.take(current.retention) + undeleted))
        }
    }

    private suspend fun save(value: LocalBackupSettings) {
        app.backupSettings.edit { it[stateKey] = Json.encodeToString(value) }
    }

    private fun schedule(frequency: BackupFrequency) {
        if (frequency == BackupFrequency.OFF) {
            scheduler.cancel(JOB_ID)
            return
        }
        val job = JobInfo.Builder(JOB_ID, ComponentName(app, LocalBackupJob::class.java))
            .setPersisted(true).setPeriodic(frequency.days * 86_400_000L).build()
        check(scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS)
    }

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }

    private fun wrap(password: String): String {
        require(password.length in 8..256)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
        val bytes = password.encodeToByteArray()
        return try {
            Base64.encodeToString(cipher.iv + cipher.doFinal(bytes), Base64.NO_WRAP)
        } finally {
            bytes.fill(0)
        }
    }

    private fun unwrap(wrapped: String): String {
        val bytes = Base64.decode(wrapped, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, bytes, 0, 12))
        val clear = cipher.doFinal(bytes, 12, bytes.size - 12)
        return try {
            clear.decodeToString()
        } finally {
            clear.fill(0)
        }
    }
}

class LocalBackupJob : JobService() {
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as PillLogApplication
        running = app.background.launch {
            try {
                app.localBackups.create(automatic = true)
                jobFinished(params, false)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                jobFinished(params, true)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        running = null
        return true
    }
}
