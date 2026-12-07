package com.fpn.tunnel;

import java.math.BigInteger;
import java.security.MessageDigest;
import java.util.Arrays;

/**
 * Ed25519 signature verification in pure Java (research S9).
 *
 * The app supports API 25+, and neither the platform nor Conscrypt
 * offers Ed25519 below API 33, so the remote-config channel carries
 * its own verifier: field arithmetic on BigInteger, extended twisted
 * Edwards coordinates (a = -1), one SHA-512 per verification. It
 * runs once per config fetch on a background thread over a few KB —
 * the ~50 ms it costs is irrelevant there, and correctness is pinned
 * by the RFC 8032 test vectors in the off-device test harness.
 *
 * Verify-only: there is deliberately no signing code in the app.
 * Anything malformed — wrong lengths, S out of range, a point that
 * does not decode — is a plain {@code false}, never an exception.
 */
public final class Ed25519Verify {
    private Ed25519Verify() {}

    private static final BigInteger P =
            BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19));
    private static final BigInteger L = BigInteger.ONE.shiftLeft(252).add(
            new BigInteger("27742317777372353535851937790883648493"));
    private static final BigInteger D = new BigInteger(
            "37095705934669439343138083508754565189542113879843219016388785533085940283555");
    private static final BigInteger I = new BigInteger(
            "19681161376707505956807079304988542015446066515923890162744021073123829784752");
    private static final BigInteger BX = new BigInteger(
            "15112221349535400772501151409588531511454012693041857206046113283949847762202");
    private static final BigInteger BY = new BigInteger(
            "46316835694926478169428394003475163141307993866256225615783033603165251855960");
    private static final BigInteger TWO = BigInteger.valueOf(2);

    /** Extended point (X, Y, Z, T) with x = X/Z, y = Y/Z, T = XY/Z. */
    private static final class Pt {
        final BigInteger x, y, z, t;
        Pt(BigInteger x, BigInteger y, BigInteger z, BigInteger t) {
            this.x = x; this.y = y; this.z = z; this.t = t;
        }
    }

    private static final Pt IDENTITY =
            new Pt(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO);
    private static final Pt BASE =
            new Pt(BX, BY, BigInteger.ONE, BX.multiply(BY).mod(P));

    private static BigInteger mod(BigInteger v) { return v.mod(P); }

    private static Pt add(Pt a, Pt b) {
        BigInteger A = mod(a.y.subtract(a.x)).multiply(mod(b.y.subtract(b.x)));
        BigInteger B = mod(a.y.add(a.x)).multiply(mod(b.y.add(b.x)));
        BigInteger C = a.t.multiply(b.t).multiply(D).multiply(TWO).mod(P);
        BigInteger Dd = a.z.multiply(b.z).multiply(TWO).mod(P);
        BigInteger E = mod(B.subtract(A));
        BigInteger F = mod(Dd.subtract(C));
        BigInteger G = mod(Dd.add(C));
        BigInteger H = mod(B.add(A));
        return new Pt(E.multiply(F).mod(P), G.multiply(H).mod(P),
                F.multiply(G).mod(P), E.multiply(H).mod(P));
    }

    private static Pt dbl(Pt a) {
        BigInteger A = a.x.multiply(a.x).mod(P);
        BigInteger B = a.y.multiply(a.y).mod(P);
        BigInteger C = a.z.multiply(a.z).multiply(TWO).mod(P);
        BigInteger Dd = A.negate().mod(P);
        BigInteger E = mod(a.x.add(a.y)).multiply(mod(a.x.add(a.y)))
                .subtract(A).subtract(B).mod(P);
        BigInteger G = mod(Dd.add(B));
        BigInteger F = mod(G.subtract(C));
        BigInteger H = mod(Dd.subtract(B));
        return new Pt(E.multiply(F).mod(P), G.multiply(H).mod(P),
                F.multiply(G).mod(P), E.multiply(H).mod(P));
    }

    private static Pt mul(Pt p, BigInteger s) {
        Pt r = IDENTITY;
        int bits = s.bitLength();
        for (int i = bits - 1; i >= 0; i--) {
            r = dbl(r);
            if (s.testBit(i)) r = add(r, p);
        }
        return r;
    }

    private static boolean eq(Pt a, Pt b) {
        return a.x.multiply(b.z).subtract(b.x.multiply(a.z)).mod(P).signum() == 0
                && a.y.multiply(b.z).subtract(b.y.multiply(a.z)).mod(P).signum() == 0;
    }

    /** Little-endian unsigned decode, as everywhere in RFC 8032. */
    private static BigInteger le(byte[] b, int off, int len) {
        byte[] be = new byte[len];
        for (int i = 0; i < len; i++) be[i] = b[off + len - 1 - i];
        return new BigInteger(1, be);
    }

    /** Decode a 32-byte point encoding; null when it is not a point. */
    private static Pt decode(byte[] enc, int off) {
        byte[] yb = Arrays.copyOfRange(enc, off, off + 32);
        boolean xSign = (yb[31] & 0x80) != 0;
        yb[31] &= 0x7f;
        BigInteger y = le(yb, 0, 32);
        if (y.compareTo(P) >= 0) return null;
        // x² = (y² − 1) / (d·y² + 1)
        BigInteger y2 = y.multiply(y).mod(P);
        BigInteger xx = mod(y2.subtract(BigInteger.ONE)).multiply(
                mod(D.multiply(y2).add(BigInteger.ONE)).modInverse(P)).mod(P);
        // p ≡ 5 (mod 8): candidate root xx^((p+3)/8), corrected by I.
        BigInteger x = xx.modPow(P.add(BigInteger.valueOf(3))
                .divide(BigInteger.valueOf(8)), P);
        if (!x.multiply(x).subtract(xx).mod(P).equals(BigInteger.ZERO)) {
            x = x.multiply(I).mod(P);
            if (!x.multiply(x).subtract(xx).mod(P).equals(BigInteger.ZERO))
                return null;
        }
        if (x.signum() == 0 && xSign) return null;
        if (x.testBit(0) != xSign) x = P.subtract(x);
        return new Pt(x, y, BigInteger.ONE, x.multiply(y).mod(P));
    }

    /**
     * RFC 8032 verification: {@code sig} is R (32 B) ‖ S (32 B),
     * {@code pub} the 32-byte public key, {@code msg} the signed
     * bytes. Returns false on any malformed input.
     */
    public static boolean verify(byte[] pub, byte[] msg, byte[] sig) {
        try {
            if (pub == null || msg == null || sig == null) return false;
            if (pub.length != 32 || sig.length != 64) return false;
            BigInteger s = le(sig, 32, 32);
            if (s.compareTo(L) >= 0) return false;
            Pt a = decode(pub, 0);
            if (a == null) return false;
            Pt r = decode(sig, 0);
            if (r == null) return false;
            MessageDigest sha = MessageDigest.getInstance("SHA-512");
            sha.update(sig, 0, 32);
            sha.update(pub, 0, 32);
            sha.update(msg);
            BigInteger k = le(sha.digest(), 0, 64).mod(L);
            Pt left = mul(BASE, s);
            Pt right = add(r, mul(a, k));
            return eq(left, right);
        } catch (Exception e) {
            return false;
        }
    }
}
