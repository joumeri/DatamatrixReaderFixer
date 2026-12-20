package fi.dmfixer.core

/** Purkaa ECC 200 -datakoodisanat tekstiksi (ASCII, C40, Text, X12, EDIFACT, Base256). */
object DataDecoder {
    private const val C40_S2 = "!\"#$%&'()*+,-./:;<=>?@[\\]^_"

    class Decoded(val text: String, val modes: List<String>)

    private fun unpack(a: Int, b: Int): IntArray {
        val v = a * 256 + b - 1
        return intArrayOf(v / 1600, (v % 1600) / 40, v % 40)
    }

    /** Base256:n 255-state-satunnaistuksen purku. p on koodisanan 1-pohjainen sijainti. */
    private fun unrandomize(v: Int, p: Int): Int = (v - (149 * p) % 255 - 1).mod(256)

    fun decode(cw: IntArray): Decoded {
        val out = StringBuilder()
        val modes = ArrayList<String>()
        var i = 0
        while (i < cw.size) {
            val c = cw[i++]
            when {
                c == 0 -> Unit
                c <= 128 -> out.append((c - 1).toChar())
                c == 129 -> {
                    modes.add("PAD")
                    break
                }
                c <= 229 -> out.append("%02d".format(c - 130))
                c == 230 || c == 239 -> {
                    val text = c == 239
                    modes.add(if (text) "TEXT" else "C40")
                    var shift = 0
                    var up = false
                    while (i + 1 < cw.size && cw[i] != 254) {
                        for (v in unpack(cw[i], cw[i + 1])) {
                            var ch: String
                            when (shift) {
                                0 -> {
                                    if (v < 3) {
                                        shift = v + 1
                                        continue
                                    }
                                    ch = when {
                                        v == 3 -> " "
                                        v <= 13 -> (v - 4).toString()
                                        else -> ((if (text) 97 else 65) + v - 14).toChar().toString()
                                    }
                                }
                                1 -> ch = v.toChar().toString()
                                2 -> when {
                                    v <= 26 -> ch = C40_S2[v].toString()
                                    v == 27 -> ch = "<FNC1>"
                                    v == 30 -> {
                                        up = true
                                        shift = 0
                                        continue
                                    }
                                    else -> ch = "?"
                                }
                                else -> {
                                    val base = if (text) 65 else 97
                                    ch = when {
                                        v == 0 -> "`"
                                        v in 1..26 -> (base + v - 1).toChar().toString()
                                        v == 27 -> "{"
                                        v == 28 -> "|"
                                        v == 29 -> "}"
                                        v == 30 -> "~"
                                        v == 31 -> "\u007f"
                                        else -> "?"
                                    }
                                }
                            }
                            if (up && ch.length == 1) {
                                ch = (ch[0].code + 128).toChar().toString()
                                up = false
                            }
                            out.append(ch)
                            shift = 0
                        }
                        i += 2
                    }
                    if (i < cw.size && cw[i] == 254) i++
                }
                c == 238 -> {
                    modes.add("X12")
                    while (i + 1 < cw.size && cw[i] != 254) {
                        for (v in unpack(cw[i], cw[i + 1])) {
                            out.append(when {
                                v == 0 -> '\r'
                                v == 1 -> '*'
                                v == 2 -> '>'
                                v == 3 -> ' '
                                v <= 13 -> ('0' + (v - 4))
                                else -> ('A' + (v - 14))
                            })
                        }
                        i += 2
                    }
                    if (i < cw.size && cw[i] == 254) i++
                }
                c == 240 -> {
                    modes.add("EDIFACT")
                    val bits = StringBuilder()
                    var done = false
                    while (i < cw.size && !done) {
                        bits.append(Integer.toBinaryString(cw[i++] or 0x100).substring(1))
                        while (bits.length >= 6) {
                            val v = bits.substring(0, 6).toInt(2)
                            bits.delete(0, 6)
                            if (v == 31) {
                                done = true
                                break
                            }
                            out.append((if (v >= 32) v else v + 64).toChar())
                        }
                    }
                }
                c == 231 -> {
                    modes.add("BASE256")
                    if (i >= cw.size) break
                    val d1 = unrandomize(cw[i], i + 1)
                    i++
                    val len = when {
                        d1 == 0 -> cw.size - i
                        d1 < 250 -> d1
                        else -> {
                            if (i >= cw.size) break
                            val l = 250 * (d1 - 249) + unrandomize(cw[i], i + 1)
                            i++
                            l
                        }
                    }
                    for (k in 0 until len) {
                        if (i >= cw.size) break
                        out.append(unrandomize(cw[i], i + 1).toChar())
                        i++
                    }
                }
                c == 232 -> out.append("<FNC1>")
                c == 235 -> if (i < cw.size) {
                    out.append((cw[i] - 1 + 128).toChar())
                    i++
                }
                else -> modes.add("CW$c")
            }
        }
        return Decoded(out.toString(), modes)
    }
}
