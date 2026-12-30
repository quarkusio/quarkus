package io.quarkus.awt.deployment;

import java.lang.constant.ClassDesc;

import io.quarkus.bootstrap.classloading.QuarkusClassLoader;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.BytecodeTransformerBuildItem;
import io.quarkus.deployment.pkg.NativeConfig;
import io.smallrye.classfile.ClassFile;
import io.smallrye.classfile.ClassTransform;
import io.smallrye.classfile.instruction.ConstantInstruction;

class PdfBoxProcessor {

    private static final String SECURITY_HANDLER_FACTORY = "org.apache.pdfbox.pdmodel.encryption.SecurityHandlerFactory";
    private static final ClassDesc PUBLIC_KEY_HANDLER = ClassDesc
            .of("org.apache.pdfbox.pdmodel.encryption.PublicKeySecurityHandler");

    @BuildStep
    void disablePublicKeyHandlerWithoutBouncyCastle(NativeConfig nativeConfig,
            BuildProducer<BytecodeTransformerBuildItem> transformers) {
        // Leave JVM builds untouched and only transform applications that include PDFBox at runtime.
        // The public-key handler needs ASN.1 classes from bcprov and CMS classes from bcpkix.
        // bcpkix normally brings in bcprov transitively, but an application can have bcprov alone
        // for unrelated crypto. Check for both classes on the application classpath, not the deployment classpath.
        if (!nativeConfig.enabled() || !QuarkusClassLoader.isClassPresentAtRuntime(SECURITY_HANDLER_FACTORY)
                || (QuarkusClassLoader.isClassPresentAtRuntime("org.bouncycastle.asn1.ASN1Encodable")
                        && QuarkusClassLoader.isClassPresentAtRuntime("org.bouncycastle.cms.CMSEnvelopedData"))) {
            return;
        }
        transformers.produce(new BytecodeTransformerBuildItem.Builder()
                .setClassToTransform(SECURITY_HANDLER_FACTORY)
                .setInputTransformer((name, bytes) -> disablePublicKeyHandler(bytes))
                .build());
    }

    private static byte[] disablePublicKeyHandler(byte[] bytes) {
        // PDFBox creates the factory singleton during class initialization. Its constructor stores handler
        // class literals in maps that can end up in the image heap. Native Image can then link the public-key
        // handler even if no encrypted PDF is ever opened.
        // A GraalVM substitution for a lookup would run too late, and a constructor substitution would not
        // change the original bytecode used for hosted class initialization. Transform the constructor before
        // Native Image sees it instead of moving initialization of the whole factory to runtime.
        ClassFile classFile = ClassFile.of();
        return classFile.transformClass(classFile.parse(bytes),
                ClassTransform.transformingMethodBodies(method -> method.methodName().equalsString("<init>"),
                        (builder, element) -> {
                            if (element instanceof ConstantInstruction constant
                                    && PUBLIC_KEY_HANDLER.equals(constant.constantValue())) {
                                // Both the filter and policy lookups already treat a null handler as unavailable.
                                // Leave the standard handler and the rest of the constructor untouched.
                                builder.aconst_null();
                            } else {
                                builder.with(element);
                            }
                        }));
    }
}
