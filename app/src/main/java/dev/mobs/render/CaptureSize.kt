package dev.mobs.render

import dev.mobs.scene.SceneSource

internal data class CaptureSize(val width: Int, val height: Int) {
    val pixels: Long get() = width.toLong() * height
}

/**
 * Capture enough pixels for the center-cropped viewport, not an entire output-sized
 * image for every inset. Preserve the output aspect ratio, and
 * use only advertised sizes. A 640x360 floor avoids tiny, low-detail camera modes.
 */
internal fun cameraCaptureSize(
    supported: List<CaptureSize>,
    fallback: CaptureSize,
    output: CaptureSize,
    source: SceneSource,
    mainCamera: Boolean = false,
): CaptureSize {
    // Try full resolution for the main front camera. SceneRenderer validates the pair
    // and can still retry the original rear 1080p + front 720p configuration.
    val ceiling = if (mainCamera && output in supported) output else fallback
    val rotated = source.rotation == 90 || source.rotation == 270
    val viewportWidth = output.width * source.bounds.width
    val viewportHeight = output.height * source.bounds.height
    val scale = maxOf(
        (if (rotated) viewportHeight else viewportWidth) / ceiling.width,
        (if (rotated) viewportWidth else viewportHeight) / ceiling.height,
        minOf(640, ceiling.width).toFloat() / ceiling.width,
        minOf(360, ceiling.height).toFloat() / ceiling.height,
    ).coerceAtMost(1f)
    return supported.filter {
        it.width <= ceiling.width && it.height <= ceiling.height &&
            it.width.toLong() * ceiling.height == it.height.toLong() * ceiling.width &&
            it.width >= ceiling.width * scale && it.height >= ceiling.height * scale
    }.minByOrNull { it.pixels } ?: ceiling
}

/** Avoid a downscale/upscale round trip on 1080p screens. Keep the 720p budget under heat. */
internal fun previewBufferSize(width: Int, height: Int, reduced: Boolean = false): CaptureSize {
    require(width > 0 && height > 0)
    val longEdge = if (reduced) 1280 else 1920
    val shortEdge = if (reduced) 720 else 1080
    val scale = minOf(1.0, longEdge.toDouble() / maxOf(width, height), shortEdge.toDouble() / minOf(width, height))
    return CaptureSize((width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1))
}
