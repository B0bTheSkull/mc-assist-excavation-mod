package com.b0btheskull.assistExcavation.client.autoclear;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;

import java.lang.classfile.ClassFile;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.TypeKind;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static java.lang.constant.ConstantDescs.CD_Object;
import static java.lang.constant.ConstantDescs.CD_void;

/**
 * Implements a Baritone interface at runtime, for interfaces {@link java.lang.reflect.Proxy} refuses.
 *
 * <p>Obfuscated Baritone builds give {@code ISchematic} both {@code void a()} ({@code reset}) and
 * {@code int a()} ({@code widthX}). The JVM allows methods that differ only in return type, but
 * {@code Proxy} rejects such an interface outright. So this generates the class a proxy would have
 * been, with the JDK class-file API: every interface method boxes its arguments and forwards to an
 * {@link InvocationHandler}, and the handler tells methods apart by their {@link Method} object.
 *
 * <p>The class is defined as a hidden class in this package, so it resolves Baritone's interface
 * through the same class loader this mod does, and never needs a name of its own.
 */
@Environment(EnvType.CLIENT)
final class InterfaceImplementor {
    private static final ClassDesc CD_HANDLER = desc(InvocationHandler.class);
    private static final ClassDesc CD_METHODS = desc(Method[].class);
    private static final MethodTypeDesc MTD_INVOKE =
            MethodTypeDesc.of(CD_Object, CD_Object, desc(Method.class), CD_Object.arrayType());

    private final Method[] methods;
    private final MethodHandle constructor;

    InterfaceImplementor(Class<?> iface) throws ReflectiveOperationException {
        List<Method> found = new ArrayList<>();
        Set<String> signatures = new HashSet<>();
        for (Method m : iface.getMethods()) {
            if (!Modifier.isStatic(m.getModifiers()) && signatures.add(m.getName() + typeOf(m).descriptorString())) {
                found.add(m);
            }
        }
        this.methods = found.toArray(new Method[0]);

        ClassDesc self = ClassDesc.of(InterfaceImplementor.class.getPackageName(), "Generated" + iface.getSimpleName());
        byte[] bytes = ClassFile.of().build(self, cb -> {
            cb.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL | ClassFile.ACC_SYNTHETIC);
            cb.withSuperclass(CD_Object);
            cb.withInterfaceSymbols(desc(iface));
            cb.withField("handler", CD_HANDLER, ClassFile.ACC_PRIVATE | ClassFile.ACC_FINAL);
            cb.withField("methods", CD_METHODS, ClassFile.ACC_PRIVATE | ClassFile.ACC_FINAL);
            cb.withMethodBody("<init>", MethodTypeDesc.of(CD_void, CD_HANDLER, CD_METHODS), ClassFile.ACC_PUBLIC, code -> {
                code.aload(0).invokespecial(CD_Object, "<init>", MethodTypeDesc.of(CD_void));
                code.aload(0).aload(1).putfield(self, "handler", CD_HANDLER);
                code.aload(0).aload(2).putfield(self, "methods", CD_METHODS);
                code.return_();
            });
            for (int i = 0; i < methods.length; i++) {
                Method m = methods[i];
                int index = i;
                cb.withMethodBody(m.getName(), typeOf(m), ClassFile.ACC_PUBLIC, code -> forward(code, self, m, index));
            }
        });

        MethodHandles.Lookup hidden = MethodHandles.lookup().defineHiddenClass(bytes, true);
        this.constructor = hidden.findConstructor(hidden.lookupClass(),
                MethodType.methodType(void.class, InvocationHandler.class, Method[].class));
    }

    /** A new instance of the interface whose every call goes to {@code handler}. */
    Object newInstance(InvocationHandler handler) {
        try {
            return constructor.invoke(handler, methods);
        } catch (Throwable t) {
            throw new IllegalStateException("instantiating generated implementation failed", t);
        }
    }

    /** Body: return (R) handler.invoke(this, methods[index], new Object[]{args...}). */
    private static void forward(CodeBuilder code, ClassDesc self, Method m, int index) {
        Class<?>[] params = m.getParameterTypes();
        code.aload(0).getfield(self, "handler", CD_HANDLER);
        code.aload(0);
        code.aload(0).getfield(self, "methods", CD_METHODS).loadConstant(index).aaload();
        if (params.length == 0) {
            code.aconst_null();
        } else {
            code.loadConstant(params.length).anewarray(CD_Object);
            for (int j = 0; j < params.length; j++) {
                code.dup().loadConstant(j);
                code.loadLocal(TypeKind.from(desc(params[j])), code.parameterSlot(j));
                if (params[j].isPrimitive()) {
                    Class<?> box = MethodType.methodType(params[j]).wrap().returnType();
                    code.invokestatic(desc(box), "valueOf", MethodTypeDesc.of(desc(box), desc(params[j])));
                }
                code.aastore();
            }
        }
        code.invokeinterface(CD_HANDLER, "invoke", MTD_INVOKE);

        Class<?> ret = m.getReturnType();
        if (ret == void.class) {
            code.pop().return_();
        } else if (ret.isPrimitive()) {
            Class<?> box = MethodType.methodType(ret).wrap().returnType();
            code.checkcast(desc(box)).invokevirtual(desc(box), ret.getName() + "Value", MethodTypeDesc.of(desc(ret)));
            code.return_(TypeKind.from(desc(ret)));
        } else {
            code.checkcast(desc(ret)).return_(TypeKind.from(desc(ret)));
        }
    }

    private static MethodTypeDesc typeOf(Method m) {
        return MethodType.methodType(m.getReturnType(), m.getParameterTypes()).describeConstable().orElseThrow();
    }

    private static ClassDesc desc(Class<?> type) {
        return type.describeConstable().orElseThrow();
    }
}
