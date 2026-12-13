package io.openrise.stegorouter.carrier

class PayloadCapacityException(
    message: String,
    val requiredBytes: Long = 0L,
    val availableBytes: Long = 0L,
    val carrierType: String = ""
) : RuntimeException(message)

object BoundaryValidator {
    fun validateCapacity(
        payloadSize: Int,
        capacityBytes: Long,
        carrierType: String
    ) {
        require(payloadSize >= 0) { "Payload size cannot be negative" }
        require(capacityBytes >= 0) { "Capacity cannot be negative" }

        if (payloadSize > capacityBytes) {
            throw PayloadCapacityException(
                message = "Payload too large for $carrierType: $payloadSize bytes > $capacityBytes bytes capacity",
                requiredBytes = payloadSize.toLong(),
                availableBytes = capacityBytes,
                carrierType = carrierType
            )
        }
    }

    fun validateCarrierSize(
        carrierSize: Int,
        minSize: Int,
        carrierType: String
    ) {
        require(carrierSize >= minSize) {
            "$carrierType carrier too small: $carrierSize bytes < $minSize bytes minimum"
        }
    }

    fun clampPixelValue(
        value: Int,
        min: Int = 0,
        max: Int = 255
    ): Int = value.coerceIn(min, max)
}
