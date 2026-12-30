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
import net.jpountz.lz4.LZ4Exception
import net.jpountz.lz4.LZ4Factory
import java.io.IOException
import java.nio.ByteBuffer

private const val ROOT = "/api/v1/android-companion"
private const val PAIR = "$ROOT/pair"
private const val PAIR_HEADER = "X-LiquidBounce-Pair-Code"
private const val FRAME_FORMAT_HEADER = "X-LiquidBounce-Frame-Format"
private const val LZ4_RGBA = "application/x-lbng-lz4-rgba"
private const val RGBA_BYTES_PER_PIXEL = 4
private val lz4 by lazy { LZ4Factory.fastestJavaInstance() }

internal fun ApplicationCall.isCompanionPairRequest() = ClientPlatform.current == ClientPlatform.ANDROID &&
    request.local.method == HttpMethod.Post && request.path() == PAIR &&
    request.headers[HttpHeaders.Origin] == null && request.headers[PAIR_HEADER]?.length == 8

internal fun Route.androidCompanionRoutes() {
    if (ClientPlatform.current != ClientPlatform.ANDROID) return

    post(PAIR) {
        val supportsLz4 = call.request.headers[FRAME_FORMAT_HEADER] == LZ4_RGBA
        if (!call.isCompanionPairRequest() || !CompanionSession.pair(call.request.headers[PAIR_HEADER], supportsLz4)) {
            call.respond(HttpStatusCode.Forbidden)
            return@post
        }
        call.response.header(HttpHeaders.CacheControl, "no-store")
        val format = if (supportsLz4) LZ4_RGBA else "image/png"
        call.respond(Pairing(ClientInteropServer.AUTH_CODE, "${ThemeManager.ROUTE}/#/title?static", format))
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
        val length = call.request.headers[HttpHeaders.ContentLength]?.toIntOrNull() ?: 0
        if (call.request.headers[HttpHeaders.ContentType] == LZ4_RGBA) {
            call.receiveLz4Frame(size, length)
            return@post
        }
        if (length !in 33..CompanionSession.MAX_PNG_BYTES) {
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
        call.submitFrame(size, image)
    }
}

private suspend fun ApplicationCall.receiveLz4Frame(view: CompanionSession.Viewport, length: Int) {
    val pixelBytes = view.width * view.height * RGBA_BYTES_PER_PIXEL
    if (length !in 1..lz4.fastCompressor().maxCompressedLength(pixelBytes)) {
        respond(HttpStatusCode.BadRequest, "A bounded LZ4 frame is required")
        return
    }

    val compressed = ByteArray(length)
    receiveChannel().readFully(compressed, 0, length)
    val image = NativeImage(view.width, view.height, false)
    val valid = try {
        lz4.safeDecompressor().decompress(
            ByteBuffer.wrap(compressed), 0, length, image.pixelBytes, 0, pixelBytes
        ) == pixelBytes
    } catch (_: LZ4Exception) {
        false
    }
    if (!valid) {
        image.close()
        respond(HttpStatusCode.BadRequest, "The LZ4 frame does not match the menu viewport")
        return
    }
    submitFrame(view, image)
}

private suspend fun ApplicationCall.submitFrame(view: CompanionSession.Viewport, image: NativeImage) {
    respond(if (CompanionSession.submitFrame(view, image)) HttpStatusCode.NoContent else HttpStatusCode.Conflict)
}

private const val PNG_SIGNATURE = -8552249625308161526L
private const val PNG_IHDR = 0x49484452
private data class Pairing(val auth: String, val page: String, val frameFormat: String)
