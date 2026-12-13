package io.openrise.stegorouter.carrier

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class BoundaryValidatorTest {
    @Test
    fun `validateCapacity allows payload equal to capacity and rejects excess`() {
        BoundaryValidator.validateCapacity(100, 100L, "PNG")
        BoundaryValidator.validateCapacity(0, 0L, "PNG")

        assertThatThrownBy { BoundaryValidator.validateCapacity(101, 100L, "PNG") }
            .isInstanceOf(PayloadCapacityException::class.java)
            .satisfies({ ex ->
                val capEx = ex as PayloadCapacityException
                assertThat(capEx.requiredBytes).isEqualTo(101L)
                assertThat(capEx.availableBytes).isEqualTo(100L)
                assertThat(capEx.carrierType).isEqualTo("PNG")
            })
    }

    @Test
    fun `validateCapacity rejects negative values`() {
        assertThatThrownBy { BoundaryValidator.validateCapacity(-1, 100L, "BMP") }
            .isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { BoundaryValidator.validateCapacity(10, -1L, "BMP") }
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `validateCarrierSize enforces minimum size`() {
        BoundaryValidator.validateCarrierSize(64, 64, "ELF")
        assertThatThrownBy { BoundaryValidator.validateCarrierSize(63, 64, "ELF") }
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `clampPixelValue bounds pixel values to valid range`() {
        assertThat(BoundaryValidator.clampPixelValue(-10)).isEqualTo(0)
        assertThat(BoundaryValidator.clampPixelValue(0)).isEqualTo(0)
        assertThat(BoundaryValidator.clampPixelValue(128)).isEqualTo(128)
        assertThat(BoundaryValidator.clampPixelValue(255)).isEqualTo(255)
        assertThat(BoundaryValidator.clampPixelValue(300)).isEqualTo(255)
    }
}
