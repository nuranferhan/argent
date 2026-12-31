package com.argent.android

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Debug
import java.io.File
import java.security.MessageDigest

/**
 * Best-effort root, debugger, hooking and repackaging checks. A determined owner of a rooted phone can bypass
 * any on-device check; this raises the cost. Real secrets therefore stay on the gateway, never in the APK.
 */
internal object DeviceIntegrity {
    private val SU_PATHS = listOf(
        "/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su", "/system/app/Superuser.apk",
        "/data/local/su", "/data/local/bin/su", "/data/local/xbin/su", "/system/sd/xbin/su",
        "/system/bin/failsafe/su",
    )

    /** Must match the <queries> entries in the manifest, otherwise Android 11+ hides these packages. */
    private val ROOT_PACKAGES = listOf("com.topjohnwu.magisk", "me.weishu.kernelsu", "me.bmax.apatch")
    private val HOOK_MARKERS = listOf("frida", "xposed", "lsposed", "libsubstrate")

    fun isCompromised(context: Context): Boolean =
        isRooted(context) || isDebugged(context) || isHooked() || !isSignatureExpected(context)

    private fun isRooted(context: Context): Boolean =
        Build.TAGS?.contains("test-keys") == true ||
            SU_PATHS.any { File(it).exists() } ||
            ROOT_PACKAGES.any { name -> runCatching { context.packageManager.getPackageInfo(name, 0) }.isSuccess }

    private fun isDebugged(context: Context): Boolean =
        Debug.isDebuggerConnected() || context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    private fun isHooked(): Boolean =
        runCatching {
            File("/proc/self/maps").useLines { lines ->
                lines.any { line -> HOOK_MARKERS.any { line.contains(it, ignoreCase = true) } }
            }
        }.getOrDefault(false)

    /** Skipped until ARGENT_SIGNER_SHA256 is supplied at build time. */
    private fun isSignatureExpected(context: Context): Boolean {
        val expected = BuildConfig.SIGNER_SHA256
        if (expected.isEmpty()) return true
        return runCatching {
            val manager = context.packageManager
            val signatures =
                if (Build.VERSION.SDK_INT >= 28) {
                    manager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                        .signingInfo?.apkContentsSigners
                } else {
                    @Suppress("DEPRECATION")
                    manager.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures
                }
            signatures.orEmpty().any { signature ->
                MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
                    .joinToString("") { "%02x".format(it) } == expected
            }
        }.getOrDefault(false)
    }
}
