package fi.dmfixer.core

/** Reed–Solomon-korjauksen tulos: korjattu koodisana ja löydettyjen virheiden/poistojen määrä. */
class RsCorrection(val codeword: IntArray, val errors: Int)

/**
 * Reed–Solomon GF(256):n yli, generaattorin juuret alpha^1 .. alpha^nec (ECC 200).
 * Dekoodaus tukee sekä tuntemattomia virheitä että tunnettuja poistoja (erasures).
 */
object ReedSolomon {

    fun syndromes(cw: IntArray, nec: Int): IntArray {
        val s = IntArray(nec)
        for (j in 1..nec) {
            val a = Gf256.exp[j]
            var acc = 0
            for (c in cw) acc = Gf256.mul(acc, a) xor c
            s[j - 1] = acc
        }
        return s
    }

    private fun berlekampMassey(s: IntArray): Pair<IntArray, Int> {
        var c = intArrayOf(1)
        var b = intArrayOf(1)
        var l = 0
        var m = 1
        var bb = 1
        for (n in s.indices) {
            var d = s[n]
            for (i in 1..l) if (i < c.size) d = d xor Gf256.mul(c[i], s[n - i])
            if (d == 0) {
                m++
                continue
            }
            val t = c.copyOf()
            val coef = Gf256.mul(d, Gf256.inv(bb))
            val need = b.size + m
            if (c.size < need) c = c.copyOf(need)
            for (i in b.indices) c[i + m] = c[i + m] xor Gf256.mul(coef, b[i])
            if (2 * l <= n) {
                l = n + 1 - l
                b = t
                bb = d
                m = 1
            } else {
                m++
            }
        }
        return Pair(c.copyOf(l + 1), l)
    }

    /**
     * Korjaa koodisanan.
     * @param cw koodisana (data + ecc), ensimmäinen symboli on korkein aste
     * @param nec ecc-symbolien määrä
     * @param erasures tunnetut epäluotettavat paikat (indeksit cw:ssä)
     * @param spare vaadittu varakapasiteetti: hyväksytään vain jos 2*virheet + poistot <= nec - spare
     *              (suoja vääriä positiivisia vastaan)
     * @return korjaus tai null, jos korjaus ei onnistu
     */
    fun correct(cw: IntArray, nec: Int, erasures: Collection<Int> = emptyList(), spare: Int = 0): RsCorrection? {
        val n = cw.size
        val er = erasures.toSortedSet().toList()
        val e = er.size
        if (e > nec) return null
        val s = syndromes(cw, nec)
        if (s.all { it == 0 }) return RsCorrection(cw.copyOf(), 0)

        var g = intArrayOf(1)
        for (p in er) g = Gf256.polyMul(g, intArrayOf(1, Gf256.exp[(n - 1 - p) % 255]))
        val t = Gf256.polyMul(s, g).copyOf(nec)
        val (sigma, l) = berlekampMassey(t.copyOfRange(e, nec))
        if (2 * l + e > nec - spare) return null

        var lam = Gf256.polyMul(g, sigma)
        var len = lam.size
        while (len > 1 && lam[len - 1] == 0) len--
        lam = lam.copyOf(len)
        val deg = len - 1

        val roots = ArrayList<Int>()
        for (p in 0 until n) {
            val xinv = Gf256.exp[(255 - (n - 1 - p) % 255) % 255]
            if (Gf256.polyEval(lam, xinv) == 0) roots.add(p)
        }
        if (roots.size != deg) return null

        val om = Gf256.polyMul(s, lam).copyOf(nec)
        val dl = IntArray(len - 1) { j -> if ((j + 1) % 2 == 1) lam[j + 1] else 0 }
        val out = cw.copyOf()
        for (p in roots) {
            val xinv = Gf256.exp[(255 - (n - 1 - p) % 255) % 255]
            val num = Gf256.polyEval(om, xinv)
            val den = Gf256.polyEval(dl, xinv)
            if (den == 0) return null
            out[p] = out[p] xor Gf256.mul(num, Gf256.inv(den))
        }
        if (syndromes(out, nec).any { it != 0 }) return null
        return RsCorrection(out, roots.size)
    }

    private fun generator(nec: Int): IntArray {
        var g = intArrayOf(1)
        for (i in 1..nec) g = Gf256.polyMul(g, intArrayOf(Gf256.exp[i], 1))
        return g
    }

    /** Laskee nec ecc-symbolia datalle. */
    fun encode(data: IntArray, nec: Int): IntArray {
        val g = generator(nec)
        var rem = IntArray(nec)
        for (c in data) {
            val f = c xor rem[0]
            rem = rem.copyOfRange(1, nec) + 0
            if (f != 0) for (j in 0 until nec) rem[j] = rem[j] xor Gf256.mul(f, g[nec - 1 - j])
        }
        return rem
    }
}
