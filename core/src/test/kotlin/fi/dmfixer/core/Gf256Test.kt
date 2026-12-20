package fi.dmfixer.core

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class Gf256Test {
    @Test
    fun expLogRoundTrip() {
        for (x in 1..255) assertEquals(x, Gf256.exp[Gf256.log[x]])
    }

    @Test
    fun mulAndInverse() {
        for (a in 1..255) assertEquals(1, Gf256.mul(a, Gf256.inv(a)))
        assertEquals(0, Gf256.mul(0, 77))
    }

    @Test
    fun primitivePolynomialIs0x12D() {
        // alpha^8 = alpha^5 + alpha^3 + alpha^2 + 1 (0x12D & 0xFF = 0x2D)
        assertEquals(0x2D, Gf256.exp[8])
    }
}
