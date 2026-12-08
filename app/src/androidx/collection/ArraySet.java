package androidx.collection;

import java.util.HashSet;

/**
 * Minimal compatibility shim for the single AndroidX Collection class the
 * WireGuard tunnel library (com.wireguard.android:tunnel) links against:
 * GoBackend.getRunningTunnelNames() constructs an ArraySet and only uses
 * add(). The upstream androidx.collection AAR could not be fetched in the
 * build environment used for this project, so this drop-in — written for
 * FPN Tunnel, honouring the java.util.Set contract for that call site —
 * is compiled in its place. It is NOT Google's implementation.
 */
public class ArraySet<E> extends HashSet<E> {
    public ArraySet() {
        super();
    }

    public ArraySet(final int capacity) {
        super(capacity);
    }
}
