package fi.dmfixer.core

/** Galois-kunta GF(256), alkeispolynomi 0x12D (DataMatrix ECC 200). */
object Gf256 {
    val exp = IntArray(512)
    val log = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            exp[i] = x
            log[x] = i
            x = x shl 1
            if ((x and 0x100) != 0) x = x xor 0x12D
        }
        for (i in 255 until 512) exp[i] = exp[i - 255]
    }

    fun mul(a: Int, b: Int): Int = if (a == 0 || b == 0) 0 else exp[log[a] + log[b]]

    fun inv(a: Int): Int {
        require(a != 0) { "0:lla ei ole käänteislukua" }
        return exp[255 - log[a]]
    }

    /** Polynomien tulo; kertoimet matalimmasta korkeimpaan. */
    fun polyMul(a: IntArray, b: IntArray): IntArray {
        val out = IntArray(a.size + b.size - 1)
        for (i in a.indices) {
            val x = a[i]
            if (x == 0) continue
            for (j in b.indices) out[i + j] = out[i + j] xor mul(x, b[j])
        }
        return out
    }

    /** Polynomin arvo pisteessä x (x != 0); kertoimet matalimmasta korkeimpaan. */
    fun polyEval(p: IntArray, x: Int): Int {
        var r = 0
        val lx = log[x]
        for (i in p.indices) {
            val c = p[i]
            if (c != 0) r = r xor exp[(log[c] + lx * i) % 255]
        }
        return r
    }
}
