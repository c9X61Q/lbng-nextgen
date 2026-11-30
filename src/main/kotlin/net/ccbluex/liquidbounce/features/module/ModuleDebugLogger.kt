/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * LiquidBounce is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LiquidBounce. If not, see <https://www.gnu.org/licenses/>.
 */
package net.ccbluex.liquidbounce.features.module

import net.ccbluex.liquidbounce.config.ConfigSystem
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.time.Instant

object ModuleDebugLogger {

    private val output by lazy {
        ConfigSystem.rootFolder.resolve("debuglog.txt").apply {
            writeText("")
        }
    }
    private val lastWrites = HashMap<String, Long>()

    @Synchronized
    fun log(source: String, message: String) {
        val line = "${Instant.now()} [${Thread.currentThread().name}] [$source] $message" +
            System.lineSeparator()
        runCatching {
            Files.writeString(
                output.toPath(),
                line,
                StandardOpenOption.CREATE,
                StandardOpenOption.APPEND,
            )
        }
    }

    fun throttled(source: String, key: String, intervalMs: Long = 1_000L, message: () -> String) {
        val now = System.nanoTime()
        val shouldWrite = synchronized(this) {
            val last = lastWrites[key] ?: Long.MIN_VALUE
            val elapsedMs = (now - last) / 1_000_000L
            if (last != Long.MIN_VALUE && elapsedMs < intervalMs) {
                false
            } else {
                lastWrites[key] = now
                true
            }
        }
        if (shouldWrite) {
            log(source, message())
        }
    }

}
