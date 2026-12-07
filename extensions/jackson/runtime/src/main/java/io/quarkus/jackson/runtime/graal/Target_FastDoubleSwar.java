package io.quarkus.jackson.runtime.graal;

import com.oracle.svm.core.annotate.Alias;
import com.oracle.svm.core.annotate.Substitute;
import com.oracle.svm.core.annotate.TargetClass;

/**
 * Jackson bundles FastDoubleParser to convert numeric text into numbers. Its SWAR (SIMD within a register)
 * helpers pack four UTF-16 code units into a {@code long} so they can check or parse several digits at once.
 * On Java 23 and later, the {@code char[]} helpers wrap the array in a {@code MemorySegment} and load each
 * packed chunk through a layout-backed {@code VarHandle}.
 * <p>
 * In Native Image, reaching those segment {@code VarHandle} implementations can cause their methods to be
 * registered for reflection. That keeps code for access modes such as atomic updates in the executable even
 * though the parser only reads the array. The temporary segment wrapper can also cause allocation in the
 * native parsing hot path if the compiler cannot eliminate it.
 * <p>
 * These substitutions pack the characters directly, as FastDoubleParser's Java 21 implementation does, and
 * pass the same packed values to the existing SWAR algorithms. Only the four {@code char[]} helpers that use
 * segment loads are replaced: the rest of Jackson's parser, including its byte-array helpers, is unchanged.
 * The substitutions apply only to native images, so ordinary JVM builds keep Jackson's Java 23+ fast path.
 *
 * @see <a href="https://github.com/quarkusio/quarkus/issues/58807">Quarkus issue #58807</a>
 */
@TargetClass(className = "tools.jackson.core.internal.shaded.fdp.FastDoubleSwar")
final class Target_FastDoubleSwar {
    @Substitute
    static boolean isEightDigits(char[] input, int offset) {
        return isEightDigitsUtf16(Utf16Chunk.read(input, offset), Utf16Chunk.read(input, offset + 4));
    }

    @Substitute
    static boolean isEightZeroes(char[] input, int offset) {
        return isEightZeroesUtf16(Utf16Chunk.read(input, offset), Utf16Chunk.read(input, offset + 4));
    }

    @Substitute
    static int tryToParseEightDigits(char[] input, int offset) {
        return tryToParseEightDigitsUtf16(Utf16Chunk.read(input, offset), Utf16Chunk.read(input, offset + 4));
    }

    @Substitute
    static int tryToParseFourDigits(char[] input, int offset) {
        return tryToParseFourDigitsUtf16(Utf16Chunk.read(input, offset));
    }

    @Alias
    static native boolean isEightDigitsUtf16(long first, long second);

    @Alias
    static native boolean isEightZeroesUtf16(long first, long second);

    @Alias
    static native int tryToParseEightDigitsUtf16(long first, long second);

    @Alias
    static native int tryToParseFourDigitsUtf16(long chunk);
}

final class Utf16Chunk {
    private Utf16Chunk() {
    }

    static long read(char[] input, int offset) {
        return (long) input[offset] | (long) input[offset + 1] << 16
                | (long) input[offset + 2] << 32 | (long) input[offset + 3] << 48;
    }
}
