package io.quarkus.deployment.lambda;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.DirectMethodHandleDesc;
import java.lang.constant.DynamicCallSiteDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.LambdaMetafactory;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import io.quarkus.gizmo2.ClassOutput;
import io.quarkus.gizmo2.Expr;
import io.quarkus.gizmo2.Gizmo;
import io.quarkus.gizmo2.ParamVar;
import io.quarkus.gizmo2.StaticFieldVar;
import io.quarkus.gizmo2.This;
import io.quarkus.gizmo2.creator.BlockCreator;
import io.quarkus.gizmo2.creator.ExecutableCreator;
import io.quarkus.gizmo2.desc.ClassMethodDesc;
import io.quarkus.gizmo2.desc.ConstructorDesc;
import io.quarkus.gizmo2.desc.FieldDesc;
import io.quarkus.gizmo2.desc.InterfaceMethodDesc;
import io.quarkus.gizmo2.desc.MethodDesc;
import io.smallrye.classfile.AccessFlags;
import io.smallrye.classfile.ClassFile;
import io.smallrye.classfile.ClassHierarchyResolver;
import io.smallrye.classfile.ClassModel;
import io.smallrye.classfile.CodeModel;
import io.smallrye.classfile.MethodModel;
import io.smallrye.classfile.MethodTransform;
import io.smallrye.classfile.constantpool.InvokeDynamicEntry;
import io.smallrye.classfile.extras.reflect.AccessFlag;
import io.smallrye.classfile.instruction.InvokeDynamicInstruction;

/**
 * Rewrites the lambdas and method references of a class into ordinary classes generated at build time.
 * <p>
 * The JVM implements a lambda with an {@code invokedynamic} call site bootstrapped by
 * {@link java.lang.invoke.LambdaMetafactory}, which spins a hidden class the first time the call site is reached.
 * Spinning costs a few hundred microseconds per lambda, and the hidden class cannot come from the AOT cache unless
 * it was spun during the training run, on the same thread shape. For a class on the startup path, this rewrites each
 * such call site into a static call to a factory method of a generated class that implements the functional
 * interface, holds the captured arguments in fields and calls the implementation method, exactly as an anonymous
 * class would. The generated classes are regular classes of the application, loaded from the archive like any
 * other.
 * <p>
 * The implementation method of a lambda is a private synthetic method of the host class. The generated class lives
 * in the same package, so that method is made package-private (public for an interface host, whose methods cannot
 * be package-private). Call sites that cannot be rewritten are left untouched: serializable lambdas, and method
 * references to a method of a superclass ({@code super::method}).
 * <p>
 * The host class is read and rewritten with the ClassFile API, the generated classes are written with Gizmo.
 */
public final class LambdaMaterializer {

    private static final ClassDesc CD_LambdaMetafactory = ClassDesc.of(LambdaMetafactory.class.getName());
    private static final String FACTORY_METHOD = "create";

    /**
     * The result of a rewrite: the new bytes of the host class and the number of classes generated, one per distinct
     * lambda. Zero means nothing was rewritten and the host bytes are the original ones.
     */
    public record Result(byte[] hostClass, int generatedClasses) {
    }

    private LambdaMaterializer() {
    }

    /**
     * Rewrites the lambda call sites of a class and generates the classes they are rewritten to.
     *
     * @param classBytes the class to rewrite
     * @param output where the generated classes are written
     * @param classHierarchyResolver resolves the classes the rewritten methods refer to, to compute their stack maps
     * @return the rewritten class and the number of classes generated
     * @throws IllegalArgumentException if a class the stack maps depend on cannot be resolved
     */
    public static Result materialize(byte[] classBytes, ClassOutput output,
            ClassHierarchyResolver classHierarchyResolver) {
        ClassFile classFile = classFile(classHierarchyResolver);
        ClassModel host = classFile.parse(classBytes);
        Map<InvokeDynamicEntry, Site> sites = sites(host);
        if (sites.isEmpty()) {
            return new Result(classBytes, 0);
        }
        // the host first: nothing is generated for a class that cannot be rewritten
        byte[] rewritten = rewrite(classFile, host, sites);
        Gizmo gizmo = Gizmo.create(output)
                .withDebugInfo(false)
                .withParameters(false);
        for (Site site : sites.values()) {
            generate(gizmo, site);
        }
        return new Result(rewritten, sites.size());
    }

    /**
     * Rewrites the lambda call sites of a class, without generating the classes they are rewritten to: those are
     * the ones {@link #materialize(byte[], ClassOutput, ClassHierarchyResolver)} generates for the same class.
     *
     * @param classBytes the class to rewrite
     * @param classHierarchyResolver resolves the classes the rewritten methods refer to, to compute their stack maps
     * @return the rewritten class, or {@code classBytes} itself when there is nothing to rewrite
     * @throws IllegalArgumentException if a class the stack maps depend on cannot be resolved
     */
    public static byte[] rewrite(byte[] classBytes, ClassHierarchyResolver classHierarchyResolver) {
        ClassFile classFile = classFile(classHierarchyResolver);
        ClassModel host = classFile.parse(classBytes);
        Map<InvokeDynamicEntry, Site> sites = sites(host);
        return sites.isEmpty() ? classBytes : rewrite(classFile, host, sites);
    }

    private static ClassFile classFile(ClassHierarchyResolver classHierarchyResolver) {
        return ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(classHierarchyResolver));
    }

    /**
     * A lambda: what its call sites ask the metafactory for, and the class generated in its place. Call sites that
     * share a constant pool entry share the generated class.
     *
     * @param generatedClass the class generated for the lambda
     * @param hostIsInterface whether the class containing the call site is an interface
     * @param methodName the name of the functional method
     * @param factoryType the type of the call site: the captured arguments to the functional interface
     * @param samType the erased type of the functional method
     * @param impl the implementation method
     * @param implIsPrivate whether the implementation is a private method of the host, to be opened up
     * @param instantiatedType the type of the functional method, with the type arguments of the call site applied
     * @param markers the other interfaces the lambda implements
     * @param bridges the other erased types the functional method is reachable under
     */
    private record Site(ClassDesc generatedClass, boolean hostIsInterface, String methodName, MethodTypeDesc factoryType,
            MethodTypeDesc samType, DirectMethodHandleDesc impl, boolean implIsPrivate, MethodTypeDesc instantiatedType,
            List<ClassDesc> markers, List<MethodTypeDesc> bridges) {
    }

    /**
     * The lambdas of a class this rewrites, by the constant pool entry of their call sites, in the order the call
     * sites appear in the class, which is what numbers the generated classes.
     */
    private static Map<InvokeDynamicEntry, Site> sites(ClassModel host) {
        Set<String> privateMethods = host.methods().stream()
                .filter(method -> method.flags().has(AccessFlag.PRIVATE))
                .map(LambdaMaterializer::key)
                .collect(Collectors.toSet());
        List<InvokeDynamicEntry> entries = host.methods().stream()
                .flatMap(method -> method.code().stream())
                .flatMap(CodeModel::elementStream)
                .filter(InvokeDynamicInstruction.class::isInstance)
                .map(element -> ((InvokeDynamicInstruction) element).invokedynamic())
                .distinct()
                .toList();
        Map<InvokeDynamicEntry, Site> sites = new LinkedHashMap<>();
        for (InvokeDynamicEntry entry : entries) {
            Site site = site(host, privateMethods, entry.asSymbol(), sites.size());
            if (site != null) {
                sites.put(entry, site);
            }
        }
        return sites;
    }

    /** Reads a call site; null when it is not one this class rewrites. */
    private static Site site(ClassModel host, Set<String> privateMethods, DynamicCallSiteDesc callSite, int index) {
        DirectMethodHandleDesc bootstrap = (DirectMethodHandleDesc) callSite.bootstrapMethod();
        if (!bootstrap.owner().equals(CD_LambdaMetafactory)) {
            return null;
        }
        ConstantDesc[] args = callSite.bootstrapArgs();
        List<ClassDesc> markers = new ArrayList<>();
        List<MethodTypeDesc> bridges = new ArrayList<>();
        if (bootstrap.methodName().equals("altMetafactory")) {
            int flags = (Integer) args[3];
            if ((flags & LambdaMetafactory.FLAG_SERIALIZABLE) != 0) {
                return null;
            }
            int next = 4;
            if ((flags & LambdaMetafactory.FLAG_MARKERS) != 0) {
                for (int count = (Integer) args[next++]; count > 0; count--) {
                    markers.add((ClassDesc) args[next++]);
                }
            }
            if ((flags & LambdaMetafactory.FLAG_BRIDGES) != 0) {
                for (int count = (Integer) args[next++]; count > 0; count--) {
                    bridges.add((MethodTypeDesc) args[next++]);
                }
            }
        } else if (!bootstrap.methodName().equals("metafactory")) {
            return null;
        }
        MethodTypeDesc samType = (MethodTypeDesc) args[0];
        DirectMethodHandleDesc impl = (DirectMethodHandleDesc) args[1];
        ClassDesc hostClass = host.thisClass().asSymbol();
        boolean implIsPrivate = impl.owner().equals(hostClass)
                && privateMethods.contains(impl.methodName() + impl.lookupDescriptor());
        if (isSpecial(impl) && !implIsPrivate) {
            // super::method, which only the host itself may call
            return null;
        }
        bridges.remove(samType);
        return new Site(hostClass.nested("QuarkusLambda$" + index), host.flags().has(AccessFlag.INTERFACE),
                callSite.invocationName(), callSite.invocationType(), samType, impl, implIsPrivate,
                (MethodTypeDesc) args[2], markers, bridges);
    }

    private static boolean isSpecial(DirectMethodHandleDesc handle) {
        return handle.kind() == DirectMethodHandleDesc.Kind.SPECIAL
                || handle.kind() == DirectMethodHandleDesc.Kind.INTERFACE_SPECIAL;
    }

    private static String key(MethodModel method) {
        return method.methodName().stringValue() + method.methodType().stringValue();
    }

    /** The call sites become static calls to the generated factories, the private implementations open up. */
    private static byte[] rewrite(ClassFile classFile, ClassModel host, Map<InvokeDynamicEntry, Site> sites) {
        boolean hostIsInterface = host.flags().has(AccessFlag.INTERFACE);
        Set<String> opened = sites.values().stream()
                .filter(Site::implIsPrivate)
                .map(site -> site.impl().methodName() + site.impl().lookupDescriptor())
                .collect(Collectors.toSet());
        MethodTransform callFactories = MethodTransform.transformingCode((code, element) -> {
            if (element instanceof InvokeDynamicInstruction indy && sites.get(indy.invokedynamic()) instanceof Site site) {
                code.invokestatic(site.generatedClass(), FACTORY_METHOD, site.factoryType());
            } else {
                code.with(element);
            }
        });
        MethodTransform open = (method, element) -> {
            if (element instanceof AccessFlags flags) {
                // an interface method is either private or public
                method.withFlags(flags.flagsMask() & ~ClassFile.ACC_PRIVATE | (hostIsInterface ? ClassFile.ACC_PUBLIC : 0));
            } else {
                method.with(element);
            }
        };
        return classFile.transformClass(host, (hostBuilder, element) -> {
            if (element instanceof MethodModel method) {
                hostBuilder.transformMethod(method, opened.contains(key(method)) ? open.andThen(callFactories) : callFactories);
            } else {
                hostBuilder.with(element);
            }
        });
    }

    /**
     * The class standing for one lambda: fields for the captured arguments, a constructor, a static factory with
     * the signature of the call site (which replaces it), the functional method and its bridges.
     */
    private static void generate(Gizmo gizmo, Site site) {
        ClassDesc self = site.generatedClass();
        ClassDesc[] captured = site.factoryType().parameterArray();
        ClassDesc functionalInterface = site.factoryType().returnType();

        gizmo.class_(self, cc -> {
            cc.packagePrivate();
            cc.final_();
            cc.synthetic();
            cc.implements_(functionalInterface);
            for (ClassDesc marker : site.markers()) {
                cc.implements_(marker);
            }
            This this_ = cc.this_();

            FieldDesc[] fields = new FieldDesc[captured.length];
            for (int i = 0; i < captured.length; i++) {
                ClassDesc type = captured[i];
                fields[i] = cc.field("arg$" + i, fc -> {
                    fc.private_();
                    fc.final_();
                    fc.setType(type);
                });
            }

            ConstructorDesc ctor = cc.constructor(MethodTypeDesc.of(ConstantDescs.CD_void, captured), con -> {
                con.private_();
                ParamVar[] params = parameters(con, captured);
                con.body(b -> {
                    b.invokeSpecial(ConstructorDesc.of(ConstantDescs.CD_Object), this_);
                    for (int i = 0; i < fields.length; i++) {
                        b.set(this_.field(fields[i]), params[i]);
                    }
                    b.return_();
                });
            });

            // the factory that replaces the call site, and a shared instance when nothing is captured, as the
            // metafactory does
            if (captured.length == 0) {
                StaticFieldVar instance = cc.staticField("INSTANCE", fc -> {
                    fc.private_();
                    fc.final_();
                    fc.setType(self);
                });
                cc.staticInitializer(b -> b.set(instance, b.new_(ctor, List.of())));
                cc.staticMethod(FACTORY_METHOD, mc -> {
                    mc.packagePrivate();
                    mc.returning(functionalInterface);
                    mc.body(b -> b.return_(b.get(instance)));
                });
            } else {
                cc.staticMethod(FACTORY_METHOD, mc -> {
                    mc.packagePrivate();
                    mc.returning(functionalInterface);
                    ParamVar[] params = parameters(mc, captured);
                    mc.body(b -> b.return_(b.new_(ctor, List.of(params))));
                });
            }

            // the functional method, and the bridges: the other erasures it is reachable under. As the
            // metafactory does, each one calls the implementation itself.
            List<MethodTypeDesc> methodTypes = new ArrayList<>(site.bridges().size() + 1);
            methodTypes.add(site.samType());
            methodTypes.addAll(site.bridges());
            for (MethodTypeDesc methodType : methodTypes) {
                cc.method(site.methodName(), mc -> {
                    mc.public_();
                    mc.returning(methodType.returnType());
                    ParamVar[] params = parameters(mc, methodType.parameterArray());
                    mc.body(b -> {
                        Expr result = invokeImplementation(b, site, this_, fields, params);
                        if (methodType.returnType().equals(ConstantDescs.CD_void)) {
                            // an unused value is dropped by the block
                            b.return_();
                        } else {
                            b.return_(result);
                        }
                    });
                });
            }
        });
    }

    private static ParamVar[] parameters(ExecutableCreator creator, ClassDesc[] types) {
        ParamVar[] params = new ParamVar[types.length];
        for (int i = 0; i < types.length; i++) {
            ClassDesc type = types[i];
            params[i] = creator.parameter("p" + i, pc -> pc.setType(type));
        }
        return params;
    }

    /**
     * Calls the implementation method with the captured arguments, then the arguments of the functional method.
     * <p>
     * Gizmo converts the arguments of an invocation and a returned value: boxing, unboxing, widening, and narrowing
     * from {@code Object}. The one thing it cannot know is the type an erased parameter has at the call site, an
     * {@code Object} or a {@code Number} that is an {@code Integer} there, so a parameter is cast to that type
     * first, as the metafactory does.
     */
    private static Expr invokeImplementation(BlockCreator b, Site site, This this_, FieldDesc[] captured,
            ParamVar[] params) {
        DirectMethodHandleDesc impl = site.impl();
        DirectMethodHandleDesc.Kind kind = impl.kind();
        ClassDesc owner = impl.owner();
        MethodTypeDesc implType = MethodTypeDesc.ofDescriptor(impl.lookupDescriptor());
        boolean hasReceiver = kind != DirectMethodHandleDesc.Kind.STATIC
                && kind != DirectMethodHandleDesc.Kind.INTERFACE_STATIC
                && kind != DirectMethodHandleDesc.Kind.CONSTRUCTOR;

        List<Expr> args = new ArrayList<>(captured.length + params.length);
        for (FieldDesc field : captured) {
            args.add(this_.field(field));
        }
        for (int i = 0; i < params.length; i++) {
            ClassDesc instantiated = site.instantiatedType().parameterType(i);
            args.add(instantiated.equals(params[i].type()) ? params[i] : b.cast(params[i], instantiated));
        }

        if (kind == DirectMethodHandleDesc.Kind.CONSTRUCTOR) {
            return b.new_(ConstructorDesc.of(owner, implType), args);
        }
        // a private method of the host is accessible by now and invoked like any other method
        boolean ownerIsInterface = impl.isOwnerInterface() || site.implIsPrivate() && site.hostIsInterface();
        MethodDesc method = ownerIsInterface ? InterfaceMethodDesc.of(owner, impl.methodName(), implType)
                : ClassMethodDesc.of(owner, impl.methodName(), implType);
        if (!hasReceiver) {
            return b.invokeStatic(method, args);
        }
        Expr receiver = args.remove(0);
        return ownerIsInterface ? b.invokeInterface(method, receiver, args) : b.invokeVirtual(method, receiver, args);
    }
}
