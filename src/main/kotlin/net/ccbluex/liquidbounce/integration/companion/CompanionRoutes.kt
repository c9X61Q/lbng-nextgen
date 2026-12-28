/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.integration.companion

import com.mojang.blaze3d.platform.NativeImage
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveChannel
import io.ktor.server.request.path
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.utils.io.readFully
import net.ccbluex.liquidbounce.integration.interop.ClientInteropServer
import net.ccbluex.liquidbounce.integration.theme.ThemeManager
import net.ccbluex.liquidbounce.utils.client.ClientPlatform
import java.io.IOException
import java.nio.ByteBuffer

private const val ROOT = "/api/v1/android-companion"
private const val PAIR = "$ROOT/pair"
private const val PAIR_HEADER = "X-LiquidBounce-Pair-Code"

internal fun ApplicationCall.isCompanionPairRequest() = ClientPlatform.current == ClientPlatform.ANDROID &&
    request.local.method == HttpMethod.Post && request.path() == PAIR &&
    request.headers[HttpHeaders.Origin] == null && request.headers[PAIR_HEADER]?.length == 8

internal fun Route.androidCompanionRoutes() {
    if (ClientPlatform.current != ClientPlatform.ANDROID) return

    post(PAIR) {
        if (!call.isCompanionPairRequest() || !CompanionSession.pair(call.request.headers[PAIR_HEADER])) {
            call.respond(HttpStatusCode.Forbidden)
            return@post
        }
        call.response.header(HttpHeaders.CacheControl, "no-store")
        call.respond(Pairing(ClientInteropServer.AUTH_CODE, "${ThemeManager.ROUTE}/#/title?static"))
    }

    get("$ROOT/state") {
        call.response.header(HttpHeaders.CacheControl, "no-store")
        val after = call.request.queryParameters["after"]?.toLongOrNull() ?: 0L
        call.respond(CompanionSession.state(after))
    }

    post("$ROOT/frame") {
        val size = call.request.queryParameters["view"]?.toLongOrNull()?.let(CompanionSession::viewport)
        if (size == null) {
            call.respond(HttpStatusCode.Conflict)
            return@post
        }
        val length = call.request.headers[HttpHeaders.ContentLength]?.toIntOrNull()
        if (length == null || length !in 33..CompanionSession.MAX_FRAME_BYTES) {
            call.respond(HttpStatusCode.BadRequest, "A menu viewport and a bounded PNG body are required")
            return@post
        }
        // Verify the PNG header and dimensions before the decoder allocates native memory.
        val bytes = ByteArray(length)
        val channel = call.receiveChannel()
        channel.readFully(bytes, 0, 24)
        val header = ByteBuffer.wrap(bytes)
        if (header.long != PNG_SIGNATURE || header.int != 13 || header.int != PNG_IHDR ||
            header.int != size.width || header.int != size.height
        ) {
            call.respond(HttpStatusCode.BadRequest, "The PNG does not match the menu viewport")
            return@post
        }
        // Ktor takes an exclusive end index. Subtracting the header here truncates the PNG's tail.
        channel.readFully(bytes, 24, bytes.size)
        val image = try {
            bytes.inputStream().use(NativeImage::read)
        } catch (_: IOException) {
            call.respond(HttpStatusCode.BadRequest, "Could not decode the menu PNG")
            return@post
        }
        call.respond(if (CompanionSession.submitFrame(size, image)) HttpStatusCode.NoContent else HttpStatusCode.Conflict)
    }
}

private const val PNG_SIGNATURE = -8552249625308161526L
private const val PNG_IHDR = 0x49484452
private data class Pairing(val auth: String, val page: String)
