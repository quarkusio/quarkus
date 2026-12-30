package io.quarkus.core.deployment.service.impl;

import java.lang.constant.MethodTypeDesc;
import java.util.function.Consumer;

import io.smallrye.classfile.CodeBuilder;

/**
 * Emits bytecode that loads a captured value onto the operand stack.
 * <p>
 * Every captured value in a service action lambda resolves to a {@code CaptureEmitter}
 * during extraction. For simple constants this wraps a single {@code ldc} instruction;
 * for compound values (collections, maps) it may emit an entire instruction sequence
 * that reconstructs the value inline.
 */
@FunctionalInterface
public interface CaptureEmitter {

    /**
     * Emit bytecode that pushes this captured value onto the operand stack.
     *
     * @param code the code builder to emit into (never {@code null})
     * @param helpers the helper methods of the generated class (never {@code null})
     */
    void emit(CodeBuilder code, HelperMethods helpers);

    /**
     * Adds helper methods to the generated class.
     * <p>
     * A large captured value does not fit into one method. Its emitter moves parts of its
     * code into helper methods.
     */
    @FunctionalInterface
    interface HelperMethods {

        /**
         * Add a private static method to the generated class, and emit a call to it.
         *
         * @param code the code builder of the calling method (never {@code null})
         * @param type the type of the helper method (never {@code null})
         * @param body the body of the helper method (never {@code null})
         */
        void invoke(CodeBuilder code, MethodTypeDesc type, Consumer<CodeBuilder> body);
    }
}
