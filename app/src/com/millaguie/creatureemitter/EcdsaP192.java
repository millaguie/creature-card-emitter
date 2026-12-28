package com.millaguie.creatureemitter;

import java.math.BigInteger;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** ECDSA P-192 / SHA-256 verification against the official MysteryHack public key. */
public final class EcdsaP192 {
    private EcdsaP192() {}

    private static final int CACHE_SIZE = 512;
    private static final Map<String, Boolean> CACHE = new LinkedHashMap<String, Boolean>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > CACHE_SIZE;
        }
    };

    /** Cached verification keyed by the full signed card bytes. */
    public static boolean verifyCached(byte[] payload) {
        if (payload == null || payload.length < 857) return false;
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            String key = new BigInteger(1, sha.digest(Arrays.copyOf(payload, 857))).toString(16);
            synchronized (CACHE) {
                Boolean cached = CACHE.get(key);
                if (cached != null) return cached;
            }
            boolean result = verify(payload);
            synchronized (CACHE) {
                CACHE.put(key, result);
            }
            return result;
        } catch (Exception e) {
            return false;
        }
    }

    private static final BigInteger P = new BigInteger(
        "fffffffffffffffffffffffffffffffeffffffffffffffff", 16);
    private static final BigInteger A = P.subtract(BigInteger.valueOf(3));
    private static final BigInteger B = new BigInteger(
        "64210519e59c80e70fa7e9ab72243049feb8deecc146b9b1", 16);
    private static final BigInteger N = new BigInteger(
        "ffffffffffffffffffffffff99def836146bc9b1b4d22831", 16);
    private static final BigInteger GX = new BigInteger(
        "188da80eb03090f67cbf20eb43a18800f4ff0afd82ff1012", 16);
    private static final BigInteger GY = new BigInteger(
        "07192b95ffc8da78631011ed6b24cdd573f977a11e794811", 16);
    // Official MysteryHack P-192 public key point.
    private static final BigInteger QX = new BigInteger(
        "49ab5f341eca435bb3e1bf721a09e0f68e24c8b4b8a3dcfd", 16);
    private static final BigInteger QY = new BigInteger(
        "0a360edb16c0b4404c636897f2522ae97bc77ff1d66e684e", 16);

    private static final Point G = new Point(GX, GY);
    private static final Point Q = new Point(QX, QY);
    private static final Point INFINITY = new Point();

    private static final class Point {
        final BigInteger x;
        final BigInteger y;
        final boolean infinity;

        Point() {
            this.x = BigInteger.ZERO;
            this.y = BigInteger.ZERO;
            this.infinity = true;
        }

        Point(BigInteger x, BigInteger y) {
            this.x = x;
            this.y = y;
            this.infinity = false;
        }
    }

    /** Verifies bytes 0..808 with the raw r||s signature at 809..856. */
    public static boolean verify(byte[] payload) {
        try {
            if (payload == null || payload.length < 857) return false;
            BigInteger r = new BigInteger(1, Arrays.copyOfRange(payload, 809, 833));
            BigInteger s = new BigInteger(1, Arrays.copyOfRange(payload, 833, 857));
            if (r.signum() <= 0 || r.compareTo(N) >= 0) return false;
            if (s.signum() <= 0 || s.compareTo(N) >= 0) return false;

            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            byte[] hash = sha.digest(Arrays.copyOfRange(payload, 0, 809));
            // n is 192 bits; take the leftmost 192 bits of SHA-256.
            BigInteger z = new BigInteger(1, Arrays.copyOf(hash, 24));
            BigInteger w = s.modInverse(N);
            BigInteger u1 = z.multiply(w).mod(N);
            BigInteger u2 = r.multiply(w).mod(N);
            Point sum = add(multiply(G, u1), multiply(Q, u2));
            if (sum.infinity) return false;
            return sum.x.mod(N).equals(r);
        } catch (Exception e) {
            return false;
        }
    }

    private static Point add(Point p, Point q) {
        if (p.infinity) return q;
        if (q.infinity) return p;
        if (p.x.equals(q.x)) {
            if (p.y.equals(q.y)) return doublePoint(p);
            return INFINITY;
        }
        BigInteger lambda = q.y.subtract(p.y)
            .multiply(q.x.subtract(p.x).modInverse(P)).mod(P);
        BigInteger x3 = lambda.multiply(lambda).subtract(p.x).subtract(q.x).mod(P);
        BigInteger y3 = lambda.multiply(p.x.subtract(x3)).subtract(p.y).mod(P);
        return new Point(x3, y3);
    }

    private static Point doublePoint(Point p) {
        if (p.infinity || p.y.signum() == 0) return INFINITY;
        BigInteger lambda = p.x.multiply(p.x).multiply(BigInteger.valueOf(3))
            .add(A)
            .multiply(p.y.shiftLeft(1).modInverse(P)).mod(P);
        BigInteger x3 = lambda.multiply(lambda)
            .subtract(p.x.shiftLeft(1)).mod(P);
        BigInteger y3 = lambda.multiply(p.x.subtract(x3)).subtract(p.y).mod(P);
        return new Point(x3, y3);
    }

    private static Point multiply(Point p, BigInteger k) {
        Point result = INFINITY;
        Point addend = p;
        BigInteger n = k;
        while (n.signum() > 0) {
            if (n.testBit(0)) result = add(result, addend);
            addend = doublePoint(addend);
            n = n.shiftRight(1);
        }
        return result;
    }
}
