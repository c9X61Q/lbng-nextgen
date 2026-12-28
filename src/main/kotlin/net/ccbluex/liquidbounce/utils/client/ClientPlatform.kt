/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.utils.client

import java.io.File

internal enum class ClientPlatform {
    ANDROID, DESKTOP, OTHER;

    companion object {
        val current: ClientPlatform = detect()

        private fun detect(): ClientPlatform {
            val os = System.getProperty("os.name", "").lowercase()
            // Zalith reports Linux and sets os.version to Android-<release>. Other launchers can
            // inherit Android's system environment while using an unmodified OpenJDK OS version.
            val androidVersion = System.getProperty("os.version", "").startsWith("Android-", ignoreCase = true)
            val androidEnvironment = System.getenv("ANDROID_ROOT") != null && System.getenv("ANDROID_DATA") != null
            if (os == "android" || os == "linux" &&
                (androidVersion || androidEnvironment || File("/system/bin/app_process").isFile)
            ) {
                return ANDROID
            }
            return when {
                os == "linux" || os.startsWith("windows") || os.startsWith("mac") || os == "darwin" -> DESKTOP
                else -> OTHER
            }
        }
    }
}
