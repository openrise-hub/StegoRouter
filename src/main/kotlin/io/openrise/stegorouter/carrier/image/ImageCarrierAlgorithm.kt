package io.openrise.stegorouter.carrier.image

import io.openrise.stegorouter.carrier.CarrierAlgorithm
import io.openrise.stegorouter.config.ImageStegoConfig
import java.util.concurrent.ThreadLocalRandom

abstract class ImageCarrierAlgorithm(
    protected val config: ImageStegoConfig = ImageStegoConfig()
) : CarrierAlgorithm {
    init {
        require(config.bitsPerChannel in 1..2) {
            "bitsPerChannel must be 1 or 2, got ${config.bitsPerChannel}"
        }
    }

    protected fun modifyPixelValue(
        pixel: Byte,
        bit: Int,
        channelBit: Int
    ): Byte {
        require(channelBit in 0 until config.bitsPerChannel) {
            "Invalid channel bit index: $channelBit"
        }

        val value = pixel.toInt() and 0xFF
        val normalizedBit = bit and 1

        val modified =
            when (config.lsbMode) {
                LsbMode.REPLACEMENT -> {
                    val cleared = value and (1 shl channelBit).inv()
                    cleared or (normalizedBit shl channelBit)
                }
                LsbMode.MATCHING -> {
                    val currentBit = (value ushr channelBit) and 1
                    if (currentBit != normalizedBit) {
                        val step = 1 shl channelBit
                        when {
                            value < step -> value + step
                            value > 255 - step -> value - step
                            ThreadLocalRandom.current().nextBoolean() -> value + step
                            else -> value - step
                        }
                    } else {
                        value
                    }
                }
            }

        return modified.toByte()
    }

    protected fun extractBit(
        pixel: Byte,
        channelBit: Int
    ): Int {
        val value = pixel.toInt() and 0xFF
        return (value ushr channelBit) and 1
    }

    protected fun calculateCapacityBits(
        width: Long,
        height: Long,
        channels: Int
    ): Long = width * height * channels.toLong() * config.bitsPerChannel.toLong()
}
