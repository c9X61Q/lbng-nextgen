package net.ccbluex.liquidbounce.features.hud.live2d

import java.awt.Color
import java.awt.Graphics2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The masks as the mascot draws them.
 *
 * `MaskClipTest` pins the clipper's geometry; this pins the result on the bundled artwork: the cat's body reaches below
 * the desk's top edge in model space, so without clipping it paints over the desk. Rendering the same instance twice -
 * once masked, once not - shows exactly how much of the picture the masks own, and it has to be a visible amount or the
 * masks are not doing anything.
 */
class MaskRenderTest {

    private fun loadModel(): Moc3Model {
        val bytes = javaClass.getResourceAsStream(
            "/assets/liquidbounce/live2d/bongocat/standard/demomodel.moc3",
        )?.use { it.readBytes() }
        assertNotNull(bytes, "missing the bundled mascot")
        return Moc3Model.parse(bytes)
    }

    @Test
    fun `the masks cut a visible part of the picture`() {
        val model = loadModel()
        val instance = Moc3Instance(model)

        val masked = render(instance, model, size = 160, applyMasks = true)
        val unmasked = render(instance, model, size = 160, applyMasks = false)

        val dir = File("build/reports")
        dir.mkdirs()
        ImageIO.write(masked, "png", File(dir, "desk-pet-masked.png"))
        ImageIO.write(unmasked, "png", File(dir, "desk-pet-unmasked.png"))

        var maskedPixels = 0
        var unmaskedPixels = 0
        var cutPixels = 0
        for (y in 0 until masked.height) {
            for (x in 0 until masked.width) {
                val a = masked.getRGB(x, y) ushr 24
                val b = unmasked.getRGB(x, y) ushr 24
                if (a > 32) maskedPixels++
                if (b > 32) unmaskedPixels++
                // A pixel the unmasked pass paints and the masked pass does not is a pixel a mask cut away.
                if (b > 32 && a <= 32) cutPixels++
            }
        }

        println("MASKED=$maskedPixels UNMASKED=$unmaskedPixels CUT=$cutPixels")
        assertTrue(cutPixels > 200, "the masks cut only $cutPixels pixels - they are not clipping the artwork")
        assertTrue(
            maskedPixels < unmaskedPixels,
            "the masked render has $maskedPixels pixels, not fewer than the unmasked $unmaskedPixels",
        )
    }

    private fun render(instance: Moc3Instance, model: Moc3Model, size: Int, applyMasks: Boolean): BufferedImage {
        val image = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val unit = min(size / model.canvasWidth, size / model.canvasHeight) * model.pixelsPerUnit
        val centreX = size / 2f - (model.canvasWidth / 2f - model.originX) / model.pixelsPerUnit * unit
        val centreY = size / 2f + (model.originY - model.canvasHeight / 2f) / model.pixelsPerUnit * unit

        val graphics = image.createGraphics()
        graphics.color = Color(230, 120, 90)
        for (position in instance.renderOrder.indices) {
            val mesh = instance.renderOrder[position]
            if (!isPainted(instance, mesh)) continue
            val masks = model.meshMasks[mesh]
            if (applyMasks && masks.isNotEmpty()) {
                paintClipped(graphics, instance, model, mesh, masks, centreX, centreY, unit)
            } else {
                paintWhole(graphics, instance, model, mesh, centreX, centreY, unit)
            }
        }
        graphics.dispose()
        return image
    }

    /**
     * Whether a mesh reaches the picture at all.
     *
     * As in the renderer: a mesh Cubism keeps invisible (its opacity is effectively zero) is never painted. The desk
     * and the other masks are exactly that kind of mesh - they exist to be stencils, not to be seen.
     */
    private fun isPainted(instance: Moc3Instance, mesh: Int): Boolean =
        instance.meshVisible[mesh] && instance.meshOpacity[mesh] > 0.001f

    private fun paintWhole(
        graphics: Graphics2D,
        instance: Moc3Instance,
        model: Moc3Model,
        mesh: Int,
        centreX: Float,
        centreY: Float,
        unit: Float,
    ) {
        val triangles = model.meshTriangles[mesh]
        val vertices = instance.meshVertices[mesh]
        var index = 0
        while (index + 2 < triangles.size) {
            val xs = IntArray(3)
            val ys = IntArray(3)
            if (cornersOf(triangles, index, vertices, centreX, centreY, unit, xs, ys)) {
                graphics.fillPolygon(xs, ys, 3)
            }
            index += 3
        }
    }

    private fun cornersOf(
        triangles: ShortArray,
        index: Int,
        vertices: FloatArray,
        centreX: Float,
        centreY: Float,
        unit: Float,
        xs: IntArray,
        ys: IntArray,
    ): Boolean {
        for (corner in 0..2) {
            val at = 2 * (triangles[index + corner].toInt() and 0xFFFF)
            if (at + 1 >= vertices.size) return false
            xs[corner] = (centreX + unit * vertices[at]).toInt()
            ys[corner] = (centreY - unit * vertices[at + 1]).toInt()
        }
        return true
    }

    private fun paintClipped(
        graphics: Graphics2D,
        instance: Moc3Instance,
        model: Moc3Model,
        mesh: Int,
        masks: IntArray,
        centreX: Float,
        centreY: Float,
        unit: Float,
    ) {
        fun px(value: Float) = centreX + unit * value
        fun py(value: Float) = centreY - unit * value
        val outlines = masks.map { mask ->
            val vertices = instance.meshVertices[mask]
            val projected = FloatArray(vertices.size)
            var i = 0
            while (i + 1 < vertices.size) {
                projected[i] = px(vertices[i])
                projected[i + 1] = py(vertices[i + 1])
                i += 2
            }
            MaskClipper.convexOutline(projected)
        }
        fillClipped(graphics, instance, model, mesh, outlines, ::px, ::py)
    }

    @Suppress("LongParameterList")
    private fun fillClipped(
        graphics: Graphics2D,
        instance: Moc3Instance,
        model: Moc3Model,
        mesh: Int,
        outlines: List<FloatArray>,
        px: (Float) -> Float,
        py: (Float) -> Float,
    ) {
        val triangles = model.meshTriangles[mesh]
        val vertices = instance.meshVertices[mesh]
        var index = 0
        while (index + 2 < triangles.size) {
            val corner = IntArray(3) { triangles[index + it].toInt() and 0xFFFF }
            index += 3
            if (corner.any { 2 * it + 1 >= vertices.size }) continue
            val ax = px(vertices[2 * corner[0]])
            val ay = py(vertices[2 * corner[0] + 1])
            val bx = px(vertices[2 * corner[1]])
            val by = py(vertices[2 * corner[1] + 1])
            val cx = px(vertices[2 * corner[2]])
            val cy = py(vertices[2 * corner[2] + 1])
            val clipped = MaskClipper.clip(ax, ay, bx, by, cx, cy, outlines)
            if (clipped.size < 6) continue
            val xs = IntArray(clipped.size / 2) { clipped[2 * it].toInt() }
            val ys = IntArray(clipped.size / 2) { clipped[2 * it + 1].toInt() }
            graphics.fillPolygon(xs, ys, xs.size)
        }
    }
}
