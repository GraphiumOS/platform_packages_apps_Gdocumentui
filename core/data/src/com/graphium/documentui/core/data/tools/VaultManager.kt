package com.graphium.documentui.core.data.tools

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.graphium.documentui.core.data.db.GraphiumDatabase
import com.graphium.documentui.core.data.db.VaultEntity
import com.graphium.documentui.core.data.preferences.UserPreferencesRepository
import com.graphium.documentui.core.model.FileTypeRegistry
import com.graphium.documentui.core.model.VaultItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.KeyStore
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

/**
 * Hardware-backed Android Keystore AES-256-GCM encrypted file vault.
 * Files are encrypted at rest inside app-private storage with unique random 12-byte GCM IVs.
 */
class VaultManager(
    private val context: Context,
    private val database: GraphiumDatabase,
    private val preferencesRepository: UserPreferencesRepository
) {
    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "graphium_documentui_vault_aes256"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val PBKDF2_ITERATIONS = 100_000
    }

    val vaultItems: Flow<List<VaultItem>> = database.vaultDao().observeAll().map { list ->
        list.map {
            VaultItem(
                id = it.id,
                displayName = it.displayName,
                originalPath = it.originalPath,
                encryptedFileName = it.encryptedFileName,
                sizeBytes = it.sizeBytes,
                mimeType = it.mimeType,
                addedAtMillis = it.addedAtMillis
            )
        }
    }

    private fun vaultDir(): File = File(context.filesDir, "graphium_vault").apply { mkdirs() }
    private fun previewCacheDir(): File = File(context.cacheDir, "vault_preview").apply { mkdirs() }

    suspend fun hasPinConfigured(): Boolean = preferencesRepository.getVaultPinCredentials() != null

    suspend fun setupPin(pin: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(pin.length >= 4) { "PIN must be at least 4 digits" }
            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val hash = hashPin(pin, salt)
            preferencesRepository.saveVaultPinHash(
                hashBase64 = Base64.encodeToString(hash, Base64.NO_WRAP),
                saltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP)
            )
        }
    }

    suspend fun verifyPin(pin: String): Boolean = withContext(Dispatchers.IO) {
        val creds = preferencesRepository.getVaultPinCredentials() ?: return@withContext false
        val expectedHash = Base64.decode(creds.first, Base64.NO_WRAP)
        val salt = Base64.decode(creds.second, Base64.NO_WRAP)
        val actualHash = hashPin(pin, salt)
        expectedHash.contentEquals(actualHash)
    }

    suspend fun importFileToVault(sourcePath: String, deleteOriginal: Boolean = true): Result<VaultItem> =
        withContext(Dispatchers.IO) {
            runCatching {
                val src = File(sourcePath)
                require(src.exists() && src.isFile) { "Only readable files can be added to the Vault" }
                val encName = "${UUID.randomUUID()}.gvault"
                val dest = File(vaultDir(), encName)
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
                val iv = cipher.iv

                FileOutputStream(dest).use { fos ->
                    fos.write(iv.size)
                    fos.write(iv)
                    CipherOutputStream(fos, cipher).use { cos ->
                        FileInputStream(src).use { fis -> fis.copyTo(cos, bufferSize = 32 * 1024) }
                    }
                }

                val ext = FileTypeRegistry.extensionFromName(src.name)
                val mime = FileTypeRegistry.mimeTypeForExtension(ext)
                val entity = VaultEntity(
                    displayName = src.name,
                    originalPath = src.absolutePath,
                    encryptedFileName = encName,
                    sizeBytes = src.length(),
                    mimeType = mime,
                    addedAtMillis = System.currentTimeMillis()
                )
                val id = database.vaultDao().insert(entity)

                if (deleteOriginal) {
                    src.delete()
                    database.indexedFileDao().deleteByPath(sourcePath)
                }

                VaultItem(
                    id = id,
                    displayName = entity.displayName,
                    originalPath = entity.originalPath,
                    encryptedFileName = entity.encryptedFileName,
                    sizeBytes = entity.sizeBytes,
                    mimeType = entity.mimeType,
                    addedAtMillis = entity.addedAtMillis
                )
            }
        }

    suspend fun decryptToTempFile(item: VaultItem): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val encFile = File(vaultDir(), item.encryptedFileName)
            require(encFile.exists()) { "Encrypted vault file missing" }
            val outFile = File(previewCacheDir(), "${item.id}_${item.displayName}")
            decryptFile(encFile, outFile)
            outFile
        }
    }

    suspend fun exportFromVault(item: VaultItem, destinationDir: File, removeFromVault: Boolean = true): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val encFile = File(vaultDir(), item.encryptedFileName)
                require(encFile.exists()) { "Encrypted vault file missing" }
                destinationDir.mkdirs()
                val outFile = File(destinationDir, item.displayName)
                decryptFile(encFile, outFile)
                if (removeFromVault) {
                    encFile.delete()
                    database.vaultDao().deleteById(item.id)
                }
                outFile
            }
        }

    suspend fun deleteFromVault(item: VaultItem): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            File(vaultDir(), item.encryptedFileName).delete()
            database.vaultDao().deleteById(item.id)
        }
    }

    fun clearPreviewCache() {
        previewCacheDir().listFiles()?.forEach { it.delete() }
    }

    private fun decryptFile(encFile: File, outFile: File) {
        FileInputStream(encFile).use { fis ->
            val ivLen = fis.read()
            require(ivLen in 12..32) { "Corrupted vault header" }
            val iv = ByteArray(ivLen)
            val readIv = fis.read(iv)
            require(readIv == ivLen) { "Incomplete vault IV" }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            CipherInputStream(fis, cipher).use { cis ->
                FileOutputStream(outFile).use { fos -> cis.copyTo(fos, bufferSize = 32 * 1024) }
            }
        }
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    private fun hashPin(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, PBKDF2_ITERATIONS, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }
}
