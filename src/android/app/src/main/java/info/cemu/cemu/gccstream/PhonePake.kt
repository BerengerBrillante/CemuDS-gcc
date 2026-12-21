// SPDX-License-Identifier: MPL-2.0
// Copied from Gaming Control Center (core/.../data/PhonePake.kt), same author; keep both identical.

package info.cemu.cemu.gccstream

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * (0.98.49, audit externe du 12/12 S3 / N158b) L'APPAIRAGE DU TÉLÉPHONE PAR SPAKE2, côté téléphone.
 *
 * Avec le défi/réponse HMAC (0.97.963), quiconque capturait UN échange pouvait essayer les 900 000
 * codes hors ligne. Avec SPAKE2, un échange ne permet qu'UN essai, en ligne, et la console bloque
 * l'adresse après 5 échecs.
 *
 * ⚠️ MÊMES OCTETS que `tools/phone_pake.py` (la référence) et `phone_pake.h` (le moteur) :
 * PhonePakeTest (JVM) vérifie les vecteurs fixes, le contrôle 38 vérifie le C.
 *
 * ⚠️ (0.98.55, audit externe du 13/12 S3) TEMPS CONSTANT. Avant, l'arithmétique passait par
 * java.math.BigInteger, dont la durée dépend des valeurs (et la multiplication scalaire sautait
 * l'addition sur les bits à 0 du secret). C'est maintenant la transcription ligne à ligne de
 * phone_pake.h, lui-même repris de TweetNaCl (domaine public) : corps 2^255-19 en 16 mots de 16 bits,
 * échange conditionnel par masque, réduction modulo L sans branche sur le secret. L'ancienne version
 * reste dans les tests (PhonePakeReference) et les deux doivent donner les mêmes octets.
 */
object PhonePake {
    private fun gf(): LongArray = LongArray(16)
    private fun gfOctets(b: IntArray): LongArray { val o = gf(); for (i in 0 until 16) o[i] = (b[2 * i] + (b[2 * i + 1] shl 8)).toLong(); return o }

    private val D_B = intArrayOf(0xa3,0x78,0x59,0x13,0xca,0x4d,0xeb,0x75,0xab,0xd8,0x41,0x41,0x4d,0x0a,0x70,0x00,
        0x98,0xe8,0x79,0x77,0x79,0x40,0xc7,0x8c,0x73,0xfe,0x6f,0x2b,0xee,0x6c,0x03,0x52)
    private val D2_B = intArrayOf(0x59,0xf1,0xb2,0x26,0x94,0x9b,0xd6,0xeb,0x56,0xb1,0x83,0x82,0x9a,0x14,0xe0,0x00,
        0x30,0xd1,0xf3,0xee,0xf2,0x80,0x8e,0x19,0xe7,0xfc,0xdf,0x56,0xdc,0xd9,0x06,0x24)
    private val I_B = intArrayOf(0xb0,0xa0,0x0e,0x4a,0x27,0x1b,0xee,0xc4,0x78,0xe4,0x2f,0xad,0x06,0x18,0x43,0x2f,
        0xa7,0xd7,0xfb,0x3d,0x99,0x00,0x4d,0x2b,0x0b,0xdf,0xc1,0x4f,0x80,0x24,0x83,0x2b)
    private val G_B = ByteArray(32) { if (it == 0) 0x58 else 0x66 }
    private val M_B = hexOctets("dd8999d8ab350f80fe73c81761de4bd80b7bec11ca4503ba7e52a0279f6a9394")
    private val N_B = hexOctets("f163809c81847c9d4ab0f2f3e98a622acf9d9961f24552c18fe67a82dd94a11b")
    private val L = longArrayOf(237,211,245,92,26,99,18,88,214,156,247,162,222,249,222,20,
        0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,16)
    private val D = gfOctets(D_B); private val D2 = gfOctets(D2_B); private val SQRTM1 = gfOctets(I_B)

    private fun hexOctets(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    private fun u(b: Byte): Long = (b.toInt() and 0xFF).toLong()

    // ── Corps 2^255-19 ────────────────────────────────────────────────────────────────
    private fun set(r: LongArray, a: LongArray) { System.arraycopy(a, 0, r, 0, 16) }
    private fun car(o: LongArray) {
        for (i in 0 until 16) {
            o[i] += 1L shl 16
            val c = o[i] shr 16
            if (i < 15) o[i + 1] += c - 1 else o[0] += 38 * (c - 1)
            o[i] -= c * 65536
        }
    }
    private fun sel(p: LongArray, q: LongArray, b: Int) {
        val c = (b.toLong() - 1).inv()
        for (i in 0 until 16) { val t = c and (p[i] xor q[i]); p[i] = p[i] xor t; q[i] = q[i] xor t }
    }
    private fun pack(o: ByteArray, n: LongArray) {
        val m = gf(); val t = gf(); set(t, n)
        car(t); car(t); car(t)
        for (j in 0 until 2) {
            m[0] = t[0] - 0xffed
            for (i in 1 until 15) { m[i] = t[i] - 0xffff - ((m[i - 1] shr 16) and 1); m[i - 1] = m[i - 1] and 0xffff }
            m[15] = t[15] - 0x7fff - ((m[14] shr 16) and 1)
            val b = ((m[15] shr 16) and 1).toInt()
            m[14] = m[14] and 0xffff
            sel(t, m, 1 - b)
        }
        for (i in 0 until 16) { o[2 * i] = (t[i] and 0xff).toByte(); o[2 * i + 1] = ((t[i] shr 8) and 0xff).toByte() }
    }
    private fun packe(n: LongArray): ByteArray = ByteArray(32).also { pack(it, n) }
    private fun neq(a: LongArray, b: LongArray): Boolean = !MessageDigest.isEqual(packe(a), packe(b))
    private fun par(a: LongArray): Int = packe(a)[0].toInt() and 1
    private fun unpack(o: LongArray, n: ByteArray) {
        for (i in 0 until 16) o[i] = u(n[2 * i]) + (u(n[2 * i + 1]) shl 8)
        o[15] = o[15] and 0x7fff
    }
    private fun A(o: LongArray, a: LongArray, b: LongArray) { for (i in 0 until 16) o[i] = a[i] + b[i] }
    private fun Z(o: LongArray, a: LongArray, b: LongArray) { for (i in 0 until 16) o[i] = a[i] - b[i] }
    private fun M(o: LongArray, a: LongArray, b: LongArray) {
        val t = LongArray(31)
        for (i in 0 until 16) for (j in 0 until 16) t[i + j] += a[i] * b[j]
        for (i in 0 until 15) t[i] += 38 * t[i + 16]
        for (i in 0 until 16) o[i] = t[i]
        car(o); car(o)
    }
    private fun S(o: LongArray, a: LongArray) = M(o, a, a)
    private fun inv(o: LongArray, i: LongArray) {
        val c = gf(); set(c, i)
        for (a in 253 downTo 0) { S(c, c); if (a != 2 && a != 4) M(c, c, i) }
        set(o, c)
    }
    private fun pow2523(o: LongArray, i: LongArray) {
        val c = gf(); set(c, i)
        for (a in 250 downTo 0) { S(c, c); if (a != 1) M(c, c, i) }
        set(o, c)
    }

    // ── Points (X, Y, Z, T) étendus ──────────────────────────────────────────────────
    private fun pt(): Array<LongArray> = Array(4) { gf() }
    private fun zero(p: Array<LongArray>) { for (k in 0 until 4) p[k].fill(0); p[1][0] = 1; p[2][0] = 1 }
    private fun copy(r: Array<LongArray>, p: Array<LongArray>) { for (k in 0 until 4) set(r[k], p[k]) }
    private fun add(p: Array<LongArray>, q: Array<LongArray>) {
        val a = gf(); val b = gf(); val c = gf(); val d = gf(); val t = gf()
        val e = gf(); val f = gf(); val g = gf(); val h = gf()
        Z(a, p[1], p[0]); Z(t, q[1], q[0]); M(a, a, t)
        A(b, p[0], p[1]); A(t, q[0], q[1]); M(b, b, t)
        M(c, p[3], q[3]); M(c, c, D2)
        M(d, p[2], q[2]); A(d, d, d)
        Z(e, b, a); Z(f, d, c); A(g, d, c); A(h, b, a)
        M(p[0], e, f); M(p[1], h, g); M(p[2], g, f); M(p[3], e, h)
    }
    private fun neg(p: Array<LongArray>) { val z = gf(); Z(p[0], z, p[0]); Z(p[3], z, p[3]) }
    private fun cswap(p: Array<LongArray>, q: Array<LongArray>, b: Int) { for (k in 0 until 4) sel(p[k], q[k], b) }
    /** r = s·q0, s scalaire 32 octets petit-boutiste, temps constant (256 tours, échange par masque). */
    private fun mul(r: Array<LongArray>, s: ByteArray, q0: Array<LongArray>) {
        val q = pt(); copy(q, q0); zero(r)
        for (i in 255 downTo 0) {
            val b = (u(s[i / 8]).toInt() shr (i and 7)) and 1
            cswap(r, q, b); add(q, r); add(r, r); cswap(r, q, b)
        }
    }
    private fun mul8(p: Array<LongArray>) { add(p, p); add(p, p); add(p, p) }
    private fun encode(p: Array<LongArray>): ByteArray {
        val tx = gf(); val ty = gf(); val zInv = gf()
        inv(zInv, p[2]); M(tx, p[0], zInv); M(ty, p[1], zInv)
        val r = packe(ty)
        r[31] = (r[31].toInt() xor (par(tx) shl 7)).toByte()
        return r
    }
    private fun estNeutre(p: Array<LongArray>): Boolean =
        MessageDigest.isEqual(encode(p), ByteArray(32).also { it[0] = 1 })
    /** Comme tools/phone_pake.py : refuse y non canonique (>= p), x² sans racine, x = 0 avec signe à 1. */
    private fun decode(p: ByteArray): Array<LongArray>? {
        if (p.size != 32) return null
        val r = pt()
        val t = gf(); val chk = gf(); val num = gf(); val den = gf(); val den2 = gf(); val den4 = gf()
        val den6 = gf(); val un = gf().also { it[0] = 1 }; val z = gf()
        val y = p.copyOf(); y[31] = (y[31].toInt() and 0x7f).toByte()
        set(r[2], un); unpack(r[1], p)
        if (!MessageDigest.isEqual(packe(r[1]), y)) return null
        S(num, r[1]); M(den, num, D); Z(num, num, r[2]); A(den, r[2], den)
        S(den2, den); S(den4, den2); M(den6, den4, den2); M(t, den6, num); M(t, t, den)
        pow2523(t, t); M(t, t, num); M(t, t, den); M(t, t, den); M(r[0], t, den)
        S(chk, r[0]); M(chk, chk, den); if (neq(chk, num)) M(r[0], r[0], SQRTM1)
        S(chk, r[0]); M(chk, chk, den); if (neq(chk, num)) return null
        val signe = (p[31].toInt() shr 7) and 1
        if (!neq(r[0], z) && signe != 0) return null
        if (par(r[0]) != signe) Z(r[0], z, r[0])
        M(r[3], r[0], r[1])
        return r
    }

    // ── Scalaires modulo L (TweetNaCl modL) ─────────────────────────────────────────
    private fun modL(x: LongArray): ByteArray {
        val r = ByteArray(32)
        var carry: Long
        for (i in 63 downTo 32) {
            carry = 0
            var j = i - 32
            while (j < i - 12) {
                x[j] += carry - 16 * x[i] * L[j - (i - 32)]
                carry = (x[j] + 128) shr 8
                x[j] -= carry * 256
                j++
            }
            x[j] += carry
            x[i] = 0
        }
        carry = 0
        for (j in 0 until 32) {
            x[j] += carry - (x[31] shr 4) * L[j]
            carry = x[j] shr 8
            x[j] = x[j] and 255
        }
        for (j in 0 until 32) x[j] -= carry * L[j]
        for (i in 0 until 32) { x[i + 1] += x[i] shr 8; r[i] = (x[i] and 255).toByte() }
        return r
    }
    private fun scalaire64(b: ByteArray): ByteArray = modL(LongArray(64) { u(b[it]) })

    private fun sha256(vararg parts: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        for (p in parts) md.update(p)
        return md.digest()
    }

    private fun hmac(cle: ByteArray, vararg parts: ByteArray): ByteArray {
        val m = Mac.getInstance("HmacSHA256")
        m.init(SecretKeySpec(cle, "HmacSHA256"))
        for (p in parts) m.update(p)
        return m.doFinal()
    }

    private fun point(b: ByteArray): Array<LongArray> = decode(b) ?: error("point public invalide")

    internal fun encodeM(): ByteArray = encode(point(M_B))
    internal fun encodeN(): ByteArray = encode(point(N_B))

    /** w = (SHA-256("GCC-PAKE-w0" ‖ code) ‖ SHA-256("GCC-PAKE-w1" ‖ code)) mod L. */
    fun wDuCode(code: Int): ByteArray {
        val c = code.toString().toByteArray(Charsets.US_ASCII)
        return scalaire64(sha256("GCC-PAKE-w0".toByteArray(Charsets.US_ASCII), c) + sha256("GCC-PAKE-w1".toByteArray(Charsets.US_ASCII), c))
    }

    /** s·G + w·(M ou N). */
    private fun message(s: ByteArray, w: ByteArray, mn: ByteArray): ByteArray {
        val a = pt(); val b = pt()
        mul(a, s, point(G_B)); mul(b, w, point(mn)); add(a, b)
        return encode(a)
    }

    /** Un appairage en cours côté téléphone (rôle A). */
    class Echange internal constructor(private val x: ByteArray, private val w: ByteArray, val pA: ByteArray) {
        /**
         * Reçu pB de la console : rend les clés (kmac, cA à envoyer, cB attendu), ou null si le
         * point de la console est invalide ou d'ordre faible.
         */
        fun finir(but: Int, pB: ByteArray): Cles? {
            val k = secret(x, w, pB, cote = 'A') ?: return null
            return cles(but, pA, pB, k)
        }
    }

    class Cles(val kmac: ByteArray, val cA: ByteArray, val cB: ByteArray)

    /** Démarre l'échange : alea64 = 64 octets aléatoires (SecureRandom en vrai, fixes en test). */
    fun demarrer(code: Int, alea64: ByteArray): Echange {
        val w = wDuCode(code)
        val x = scalaire64(alea64)
        return Echange(x, w, message(x, w, M_B))
    }

    /** Côté console (rôle B) : seulement pour les tests, le vrai est dans phone_pake.h. */
    internal fun messageB(code: Int, alea64: ByteArray): Pair<ByteArray, ByteArray> {
        val w = wDuCode(code); val y = scalaire64(alea64)
        return y to message(y, w, N_B)
    }

    internal fun secretB(y: ByteArray, code: Int, pA: ByteArray): ByteArray? = secret(y, wDuCode(code), pA, cote = 'B')

    /** (0.98.58) Le rôle B en Kotlin, pour le transfert de SAVEs entre deux consoles (celle qui affiche le code). */
    class Reponse(val pB: ByteArray, val cles: Cles)

    /** Reçu pA : rend pB à envoyer et les clés, ou null si le point reçu est invalide ou d'ordre faible. */
    fun repondre(code: Int, alea64: ByteArray, but: Int, pA: ByteArray): Reponse? {
        val (y, pB) = messageB(code, alea64)
        val k = secret(y, wDuCode(code), pA, cote = 'B') ?: return null
        return Reponse(pB, cles(but, pA, pB, k))
    }

    /** K = 8·s·(autre − w·(N côté téléphone, M côté console)) ; null si invalide, d'ordre faible ou neutre. */
    private fun secret(s: ByteArray, w: ByteArray, autre: ByteArray, cote: Char): ByteArray? {
        val q = decode(autre) ?: return null
        val q8 = pt(); copy(q8, q); mul8(q8)
        if (estNeutre(q8)) return null
        val wmn = pt(); mul(wmn, w, point(if (cote == 'A') N_B else M_B)); neg(wmn)
        val r = pt(); copy(r, q); add(r, wmn)
        val k = pt(); mul(k, s, r); mul8(k)
        if (estNeutre(k)) return null
        return encode(k)
    }

    internal fun cles(but: Int, pA: ByteArray, pB: ByteArray, k: ByteArray): Cles {
        val s = sha256("GCCP-PAKE1".toByteArray(Charsets.US_ASCII), byteArrayOf(but.toByte()), pA, pB, k)
        val kcA = hmac(s, "confA".toByteArray(Charsets.US_ASCII))
        val kcB = hmac(s, "confB".toByteArray(Charsets.US_ASCII))
        val kmac = hmac(s, "mac".toByteArray(Charsets.US_ASCII))
        return Cles(kmac, hmac(kcA, pA, pB).copyOf(16), hmac(kcB, pA, pB).copyOf(16))
    }

    /** Paquet signé : 28 octets ‖ compteur (4, petit-boutiste) ‖ HMAC(kmac, 28 ‖ compteur)[:8]. */
    fun signer(kmac: ByteArray, p28: ByteArray, compteur: Long): ByteArray {
        val out = ByteArray(40)
        System.arraycopy(p28, 0, out, 0, 28)
        for (i in 0 until 4) out[28 + i] = ((compteur shr (8 * i)) and 0xFF).toByte()
        System.arraycopy(hmac(kmac, out.copyOf(32)), 0, out, 32, 8)
        return out
    }

    /** (0.98.53, N174) Clé de la vibration (console → téléphone), différente de [signer] : voir phone_pake.h. */
    fun cleVibration(kmac: ByteArray): ByteArray = hmac(kmac, "rumble".toByteArray(Charsets.US_ASCII))

    /** Le compteur du paquet si sa signature est bonne et s'il est plus récent que [dernier], sinon null. */
    fun verifier(cle: ByteArray, p: ByteArray, dernier: Long): Long? {
        if (p.size < 40) return null
        if (!egal(hmac(cle, p.copyOf(32)).copyOf(8), p.copyOfRange(32, 40))) return null
        var c = 0L
        for (i in 0 until 4) c = c or ((p[28 + i].toLong() and 0xFF) shl (8 * i))
        return if (c > dernier) c else null
    }

    /** (0.98.61, N224) Clés des apps de l'hôte : demande et lancement (téléphone → console), liste
     *  (console → téléphone). Voir pp_cle_apps / pp_cle_catalogue dans phone_pake.h. */
    fun cleApps(kmac: ByteArray): ByteArray = hmac(kmac, "apps".toByteArray(Charsets.US_ASCII))
    fun cleCatalogue(kmac: ByteArray): ByteArray = hmac(kmac, "catalogue".toByteArray(Charsets.US_ASCII))

    /** Paquet long : en-tête 28 ‖ charge ‖ compteur (4) ‖ HMAC(clé, tout ce qui précède)[:8]. */
    fun signerLong(cle: ByteArray, entete28: ByteArray, charge: ByteArray, compteur: Long): ByteArray {
        val n = 28 + charge.size
        val out = ByteArray(n + 12)
        System.arraycopy(entete28, 0, out, 0, 28)
        System.arraycopy(charge, 0, out, 28, charge.size)
        for (i in 0 until 4) out[n + i] = ((compteur shr (8 * i)) and 0xFF).toByte()
        System.arraycopy(hmac(cle, out.copyOf(n + 4)), 0, out, n + 4, 8)
        return out
    }

    /** Le paquet long sans sa signature (en-tête + charge) si la signature est bonne, sinon null. */
    fun verifierLong(cle: ByteArray, p: ByteArray): ByteArray? {
        if (p.size < 40) return null
        val n = p.size - 8
        if (!egal(hmac(cle, p.copyOf(n)).copyOf(8), p.copyOfRange(n, p.size))) return null
        return p.copyOf(n - 4)
    }

    /** Comparaison en temps constant. */
    fun egal(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(a, b)
}
