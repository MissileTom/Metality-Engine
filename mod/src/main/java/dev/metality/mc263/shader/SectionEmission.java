package dev.metality.mc263.shader;

import java.util.function.Supplier;

/** Emission of the block currently being tessellated by this section compiler. */
public final class SectionEmission {
    private static final ScopedValue<SectionEmission> CURRENT = ScopedValue.newInstance();
    private int bits;

    private SectionEmission() {}

    public static <T> T compile(Supplier<T> build) {
        return ScopedValue.where(CURRENT, new SectionEmission()).call(build::get);
    }

    public static void set(int emission) {
        SectionEmission current = CURRENT.isBound() ? CURRENT.get() : null;
        if (current != null) current.bits = (emission & 15) << 24;
    }

    public static int pack(int xyz) {
        // 26.4.1 writes three unsigned position bytes in a 32-bit word.
        SectionEmission current = CURRENT.isBound() ? CURRENT.get() : null;
        return current == null ? xyz : xyz | current.bits;
    }
}
