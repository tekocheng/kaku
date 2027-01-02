package com.dev.bootkit.data.storage

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.dev.bootkit.data.model.NotifyMode
import com.dev.bootkit.data.model.PushServiceType
import com.dev.bootkit.data.model.ThemePreference
import com.dev.bootkit.data.model.UpdateChannel
import com.dev.bootkit.data.model.WorkflowRunSummary
import com.dev.bootkit.data.network.BootkitHttp
import com.dev.bootkit.data.network.GitHubClient
import com.dev.bootkit.data.notify.WorkflowNotifier
import com.dev.bootkit.data.parser.ReleaseParser
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.security.InvalidKeyException
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class BootkitStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val vaultPrefs: SharedPreferences =
        appContext.getSharedPreferences(VAULT_PREFS_NAME, Context.MODE_PRIVATE)
    private val vaultLock = Any()

    fun getTargetRepo(): String {
        val raw = prefs.getString(KEY_TARGET_REPO, DEFAULT_REPO).orEmpty().trim()
        return if (GitHubClient.isValidRepoSlug(raw)) raw else DEFAULT_REPO
    }

    fun setTargetRepo(repo: String): Boolean {
        val clean = repo.trim().removeSuffix("/").removeSuffix(".git")
        if (!GitHubClient.isValidRepoSlug(clean)) return false
        prefs.edit().putString(KEY_TARGET_REPO, clean).apply()
        return true
    }

    fun getThemePreference(): ThemePreference {
        val raw = prefs.getString(KEY_THEME_MODE, ThemePreference.SYSTEM.name).orEmpty()
        return ThemePreference.entries.firstOrNull { it.name == raw } ?: ThemePreference.SYSTEM
    }

    fun setThemePreference(mode: ThemePreference) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
    }

    fun isDynamicColorEnabled(): Boolean = prefs.getBoolean(KEY_DYNAMIC_COLOR, true)

    fun setDynamicColorEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DYNAMIC_COLOR, enabled).apply()
    }

    fun getWorkflowNotifyMode(): NotifyMode {
        val raw = prefs.getString(KEY_WORKFLOW_NOTIFY_MODE, NotifyMode.OFF.name).orEmpty()
        return NotifyMode.entries.firstOrNull { it.name == raw } ?: NotifyMode.OFF
    }

    fun setWorkflowNotifyMode(mode: NotifyMode) {
        prefs.edit().putString(KEY_WORKFLOW_NOTIFY_MODE, mode.name).apply()
    }

    fun getUpdateChannel(): UpdateChannel {
        val raw = prefs.getString(KEY_UPDATE_CHANNEL, UpdateChannel.STABLE.name).orEmpty()
        return UpdateChannel.entries.firstOrNull { it.name == raw } ?: UpdateChannel.STABLE
    }

    fun setUpdateChannel(channel: UpdateChannel) {
        prefs.edit().putString(KEY_UPDATE_CHANNEL, channel.name).apply()
    }

    fun getUpdateNotifyMode(): NotifyMode {
        val raw = prefs.getString(KEY_UPDATE_NOTIFY_MODE, NotifyMode.OFF.name).orEmpty()
        return NotifyMode.entries.firstOrNull { it.name == raw } ?: NotifyMode.OFF
    }

    fun setUpdateNotifyMode(mode: NotifyMode) {
        prefs.edit().putString(KEY_UPDATE_NOTIFY_MODE, mode.name).apply()
    }

    fun getLastNotifiedUpdateKey(): String =
        prefs.getString(KEY_LAST_NOTIFIED_UPDATE, "").orEmpty()

    fun setLastNotifiedUpdateKey(key: String) {
        prefs.edit().putString(KEY_LAST_NOTIFIED_UPDATE, key).apply()
    }

    fun getPushServiceType(): PushServiceType {
        val raw = prefs.getString(KEY_PUSH_SERVICE_TYPE, PushServiceType.AUTO.name).orEmpty()
        return PushServiceType.entries.firstOrNull { it.name == raw } ?: PushServiceType.AUTO
    }

    fun setPushServiceType(type: PushServiceType) {
        prefs.edit().putString(KEY_PUSH_SERVICE_TYPE, type.name).apply()
    }

    fun getOrCreatePushDeviceId(): String {
        val existing = prefs.getString(KEY_PUSH_DEVICE_ID, "").orEmpty().trim()
        if (existing.length in 16..64) return existing
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        val created = bytes.joinToString("") { "%02x".format(it) }
        prefs.edit().putString(KEY_PUSH_DEVICE_ID, created).apply()
        return created
    }

    fun getPushRelayUrl(): String =
        prefs.getString(KEY_PUSH_RELAY_URL, "").orEmpty().trim().trimEnd('/')

    fun setPushRelayUrl(raw: String): Boolean {
        val clean = raw.trim().trimEnd('/')
        if (clean.isEmpty()) {
            prefs.edit().remove(KEY_PUSH_RELAY_URL).putBoolean(KEY_PUSH_RELAY_REGISTERED, false).apply()
            return true
        }
        val parsed = runCatching { BootkitHttp.parseHttpsUri(clean) }.getOrNull() ?: return false
        if (parsed.host.isNullOrBlank()) return false
        prefs.edit().putString(KEY_PUSH_RELAY_URL, clean).putBoolean(KEY_PUSH_RELAY_REGISTERED, false).apply()
        return true
    }

    fun getUnifiedPushDistributor(): String =
        prefs.getString(KEY_UP_DISTRIBUTOR, "").orEmpty().trim()

    fun setUnifiedPushDistributor(pkg: String) {
        prefs.edit().putString(KEY_UP_DISTRIBUTOR, pkg.trim()).apply()
    }

    fun getUnifiedPushEndpoint(): String =
        prefs.getString(KEY_UP_ENDPOINT, "").orEmpty().trim()

    fun setUnifiedPushEndpoint(endpoint: String) {
        prefs.edit().putString(KEY_UP_ENDPOINT, endpoint.trim()).apply()
    }

    fun getFcmToken(): String =
        prefs.getString(KEY_FCM_TOKEN, "").orEmpty().trim()

    fun setFcmToken(token: String) {
        prefs.edit().putString(KEY_FCM_TOKEN, token.trim()).apply()
    }

    fun isPushRelayRegistered(): Boolean = prefs.getBoolean(KEY_PUSH_RELAY_REGISTERED, false)

    fun setPushRelayRegistered(registered: Boolean) {
        prefs.edit().putBoolean(KEY_PUSH_RELAY_REGISTERED, registered).apply()
    }

    fun getLastPushError(): String = prefs.getString(KEY_PUSH_LAST_ERROR, "").orEmpty()

    fun setLastPushError(msg: String) {
        prefs.edit().putString(KEY_PUSH_LAST_ERROR, msg.trim().take(240)).apply()
    }

    fun getPushRelaySecret(): String = readVaultSecret(KEY_PUSH_RELAY_SECRET)

    fun setPushRelaySecret(secret: String): Boolean {
        val ok = writeVaultSecret(KEY_PUSH_RELAY_SECRET, secret.trim())
        if (ok) prefs.edit().putBoolean(KEY_PUSH_RELAY_REGISTERED, false).apply()
        return ok
    }

    @SuppressLint("ApplySharedPref")
    fun applyWorkflowTransitions(
        repo: String,
        runs: List<WorkflowRunSummary>,
        synchronous: Boolean = false,
    ): List<WorkflowRunSummary> = synchronized(workflowStateLock) {
        val prev = getWorkflowStates(repo)
        val finished = WorkflowNotifier.findTransitionedRuns(prev, runs)
        val merged = WorkflowNotifier.mergeStates(prev, runs)
        val key = "$KEY_WORKFLOW_STATES_PREFIX$repo"
        val encoded = ReleaseParser.json.encodeToString(
            MapSerializer(Long.serializer(), String.serializer()),
            merged,
        )
        val editor = prefs.edit().putString(key, encoded)
        if (synchronous) editor.commit() else editor.apply()
        finished
    }

    fun getWorkflowStates(repo: String): Map<Long, String> {
        val key = "$KEY_WORKFLOW_STATES_PREFIX$repo"
        val raw = prefs.getString(key, "").orEmpty().trim()
        if (raw.isEmpty()) return emptyMap()
        return runCatching {
            ReleaseParser.json.decodeFromString(
                MapSerializer(Long.serializer(), String.serializer()),
                raw,
            )
        }.getOrDefault(emptyMap())
    }

    fun getGitHubPat(): String = readVaultSecret(KEY_GITHUB_PAT)

    fun setGitHubPat(token: String): Boolean =
        writeVaultSecret(KEY_GITHUB_PAT, GitHubClient.sanitizePat(token))

    private fun readVaultSecret(keyName: String): String = synchronized(vaultLock) {
        val encoded = vaultPrefs.getString(keyName, "").orEmpty().trim()
        if (encoded.isEmpty()) return ""
        return runCatching {
            val key = getOrCreateSecretKey()
            decryptAesGcm(encoded, key, keyName)
        }.getOrElse { exc ->
            // Only wipe on permanent corruption; keep secret intact across transient Keystore lock errors.
            if (exc is IllegalArgumentException || exc is AEADBadTagException || exc is InvalidKeyException) {
                vaultPrefs.edit().remove(keyName).apply()
            }
            ""
        }
    }

    @SuppressLint("ApplySharedPref")
    private fun writeVaultSecret(keyName: String, clean: String): Boolean = synchronized(vaultLock) {
        if (clean.isEmpty()) {
            return vaultPrefs.edit().remove(keyName).commit()
        }
        return runCatching {
            val key = getOrCreateSecretKey()
            val encoded = encryptAesGcm(clean, key, keyName)
            vaultPrefs.edit().putString(keyName, encoded).commit()
        }.getOrDefault(false)
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE)
        ks.load(null)
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    private fun encryptAesGcm(plaintext: String, key: SecretKey, aad: String): String {
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val enc = Base64.getEncoder()
        return "${enc.encodeToString(iv)}:${enc.encodeToString(ciphertext)}"
    }

    private fun decryptAesGcm(encoded: String, key: SecretKey, aad: String): String {
        val parts = encoded.split(':')
        require(parts.size == 2) { "Malformed encrypted secret" }
        val dec = Base64.getDecoder()
        val iv = dec.decode(parts[0])
        val ciphertext = dec.decode(parts[1])
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
    }

    companion object {
        const val DEFAULT_REPO = "tekocheng/kernel-builder"
        const val APP_UPDATE_REPO = "tekocheng/bootkit"
        private val workflowStateLock = Any()
        private const val PREFS_NAME = "bootkit_prefs"
        private const val VAULT_PREFS_NAME = "bootkit_vault"
        private const val KEY_ALIAS = "bootkit_vault_key_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEY_TARGET_REPO = "target_repo"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_DYNAMIC_COLOR = "dynamic_color"
        private const val KEY_WORKFLOW_NOTIFY_MODE = "workflow_notify_mode"
        private const val KEY_WORKFLOW_STATES_PREFIX = "workflow_states_"
        private const val KEY_UPDATE_CHANNEL = "update_channel"
        private const val KEY_UPDATE_NOTIFY_MODE = "update_notify_mode"
        private const val KEY_LAST_NOTIFIED_UPDATE = "last_notified_update"
        private const val KEY_PUSH_SERVICE_TYPE = "push_service_type"
        private const val KEY_PUSH_DEVICE_ID = "push_device_id"
        private const val KEY_PUSH_RELAY_URL = "push_relay_url"
        private const val KEY_PUSH_RELAY_REGISTERED = "push_relay_registered"
        private const val KEY_PUSH_LAST_ERROR = "push_last_error"
        private const val KEY_UP_DISTRIBUTOR = "up_distributor"
        private const val KEY_UP_ENDPOINT = "up_endpoint"
        private const val KEY_FCM_TOKEN = "fcm_token"
        private const val KEY_GITHUB_PAT = "github_pat"
        private const val KEY_PUSH_RELAY_SECRET = "push_relay_secret"
    }
}
