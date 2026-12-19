package com.graphium.documentui.core.data.tools

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.graphium.documentui.core.model.ApkMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

class ApkInspector(private val context: Context) {

    @Suppress("DEPRECATION")
    suspend fun inspect(apkPath: String): Result<ApkMetadata> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(apkPath)
            require(file.exists() && file.isFile) { "APK file not found" }
            val pm = context.packageManager

            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNATURES
            }

            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(apkPath, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                pm.getPackageArchiveInfo(apkPath, flags)
            } ?: error("Invalid or corrupted APK package")

            val appInfo = pkgInfo.applicationInfo?.apply {
                sourceDir = apkPath
                publicSourceDir = apkPath
            }

            val label = appInfo?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() }
                ?: pkgInfo.packageName

            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode
            } else {
                pkgInfo.versionCode.toLong()
            }

            val minSdk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                appInfo?.minSdkVersion ?: 0
            } else 0

            val sigBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
            } else {
                pkgInfo.signatures?.firstOrNull()?.toByteArray()
            }

            val sigSha256 = if (sigBytes != null) {
                MessageDigest.getInstance("SHA-256")
                    .digest(sigBytes)
                    .joinToString(":") { "%02X".format(it) }
            } else {
                "Unavailable"
            }

            var dexCount = 0
            val nativeAbis = linkedSetOf<String>()
            runCatching {
                ZipFile(file).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val name = entries.nextElement().name
                        if (name.endsWith(".dex")) dexCount++
                        if (name.startsWith("lib/") && name.endsWith(".so")) {
                            val parts = name.split('/')
                            if (parts.size >= 3) nativeAbis += parts[1]
                        }
                    }
                }
            }

            ApkMetadata(
                packageName = pkgInfo.packageName,
                appName = label,
                versionName = pkgInfo.versionName ?: "Unknown",
                versionCode = versionCode,
                minSdk = minSdk,
                targetSdk = appInfo?.targetSdkVersion ?: 0,
                permissions = pkgInfo.requestedPermissions?.toList().orEmpty().sorted(),
                signatureSha256 = sigSha256,
                dexCount = dexCount,
                nativeLibs = nativeAbis.toList(),
                fileSizeBytes = file.length()
            )
        }
    }
}
