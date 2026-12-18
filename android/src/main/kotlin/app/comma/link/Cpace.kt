package app.comma.link

import java.math.BigInteger

/**
 * CPACE-X25519-SHA512 (draft-irtf-cfrg-cpace), as sunnypilot's `system/ble/cpace.py` runs it. The phone is
 * party A. [prs] is the eight ASCII digits the comma shows, [adA] the phone's start body, [adB] the comma's
 * window body.
 */
internal class Cpace(private val initiator: Boolean, prs: ByteArray, private val sid: ByteArray,
                     private val adA: ByteArray, private val adB: ByteArray,
                     private val scalar: ByteArray = Crypto.random(32)) {
    val public: ByteArray = Crypto.x25519(scalar, generator(prs, CI, sid))

    fun isk(peer: ByteArray): ByteArray {
        val k = Crypto.x25519(scalar, peer)
        val (ya, yb) = if (initiator) public to peer else peer to public
        return Crypto.sha512(lv(DSI + "_ISK".toByteArray()), lv(sid), lv(k), lv(ya), lv(adA), lv(yb), lv(adB))
    }

    fun tag(isk: ByteArray) = mac(isk, public, if (initiator) adA else adB)

    fun check(isk: ByteArray, peer: ByteArray, peerTag: ByteArray) =
        java.security.MessageDigest.isEqual(mac(isk, peer, if (initiator) adB else adA), peerTag)

    private fun mac(isk: ByteArray, share: ByteArray, ad: ByteArray) =
        Crypto.hmac512(Crypto.sha512("CPaceMac".toByteArray(), sid, isk), lv(share), lv(ad))

    companion object {
        val DSI = "CPace255".toByteArray()
        val CI = "sunnylink-ble-connect-v1".toByteArray()
        private val TWO: BigInteger = BigInteger.valueOf(2)
        private val P: BigInteger = TWO.pow(255) - BigInteger.valueOf(19)
        private val J = BigInteger.valueOf(486662)
        private val C3: BigInteger = TWO.modPow((P - BigInteger.ONE) / BigInteger.valueOf(4), P)
        private val C4: BigInteger = (P - BigInteger.valueOf(5)) / BigInteger.valueOf(8)
        private val MASK: BigInteger = BigInteger.ONE.shiftLeft(255) - BigInteger.ONE

        /** The draft's prepend_len: a LEB128 length, then the bytes. */
        fun lv(data: ByteArray): ByteArray {
            val head = java.io.ByteArrayOutputStream()
            var n = data.size
            do {
                head.write((n and 0x7F) or (if (n shr 7 != 0) 0x80 else 0))
                n = n shr 7
            } while (n != 0)
            return head.toByteArray() + data
        }

        fun generator(prs: ByteArray, ci: ByteArray, sid: ByteArray): ByteArray {
            val zpad = maxOf(0, 128 - lv(prs).size - lv(DSI).size - 1)
            val gen = lv(DSI) + lv(prs) + lv(ByteArray(zpad)) + lv(ci) + lv(sid)
            val u = little(Crypto.sha512(gen).copyOf(32)).and(MASK)
            return toLittle(elligator(u.mod(P)))
        }

        /** RFC 9380 G.2.1 straight-line map with Z = 2, returning only x, line for line as cpace.py. */
        fun elligator(u: BigInteger): BigInteger {
            fun m(a: BigInteger, b: BigInteger) = a.multiply(b).mod(P)
            val tv1 = m(TWO.multiply(u), u)
            val xd = (tv1 + BigInteger.ONE).mod(P)
            val x1n = J.negate().mod(P)
            var tv2 = m(xd, xd)
            val gxd = m(tv2, xd)
            var gx1 = m(m(J, tv1), x1n)
            gx1 = m((gx1 + tv2).mod(P), x1n)
            var tv3 = m(gxd, gxd)
            tv2 = m(tv3, tv3)
            tv3 = m(tv3, gxd)
            tv3 = m(tv3, gx1)
            tv2 = m(tv2, tv3)
            val y11 = m(tv2.modPow(C4, P), tv3)
            val y12 = m(y11, C3)
            val e1 = (m(m(y11, y11), gxd) - gx1).mod(P).signum() == 0
            val y1 = if (e1) y11 else y12
            val x2n = m(x1n, tv1)
            val e3 = (m(m(y1, y1), gxd) - gx1).mod(P).signum() == 0
            val xn = if (e3) x1n else x2n
            return m(xn, xd.modPow(P - TWO, P))
        }

        private fun little(bytes: ByteArray) = BigInteger(1, bytes.reversedArray())
        private fun toLittle(n: BigInteger): ByteArray {
            val big = n.toByteArray().dropWhile { it.toInt() == 0 }.toByteArray()
            return ByteArray(32).also { out -> big.reversedArray().copyInto(out) }
        }
    }
}
