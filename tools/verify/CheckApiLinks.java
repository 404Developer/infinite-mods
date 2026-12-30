import java.io.File;
import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.InterfaceMethodRefEntry;
import java.lang.classfile.constantpool.MemberRefEntry;
import java.lang.classfile.constantpool.MethodHandleEntry;
import java.lang.classfile.constantpool.MethodTypeEntry;
import java.lang.classfile.constantpool.NameAndTypeEntry;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.DirectMethodHandleDesc.Kind;
import java.lang.constant.MethodHandleDesc;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarFile;
import java.util.regex.Pattern;

import static java.lang.invoke.MethodHandleInfo.*;

/**
 * Resolve the API symbols in the finished mod jars with the JVM, without starting plugins.
 * The parent class path contains the game only. The first argument is the minimum API jar.
 */
public final class CheckApiLinks {
    private static final String API = "com/hytaleinfinite/api/";
    private static final Pattern TYPE = Pattern.compile("L(" + API + "[^;]+);");
    private final ClassLoader loader;
    private final Set<String> errors = new TreeSet<>();
    private final Set<String> types = new HashSet<>();
    private int references;

    private CheckApiLinks(ClassLoader loader) {
        this.loader = loader;
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) throw new IllegalArgumentException("Expected API jar followed by mod jars");
        URL[] path = new URL[args.length];
        for (int i = 0; i < args.length; i++) path[i] = new File(args[i]).toURI().toURL();
        try (var loader = new URLClassLoader(path, CheckApiLinks.class.getClassLoader())) {
            var check = new CheckApiLinks(loader);
            var origin = check.load(API + "InfiniteApiPlugin").getProtectionDomain().getCodeSource().getLocation();
            if (!origin.equals(path[0])) throw new IllegalStateException("Unexpected API on class path " + origin);
            for (int i = 1; i < args.length; i++) check.jar(new File(args[i]));
            if (!check.errors.isEmpty()) {
                check.errors.forEach(System.err::println);
                throw new IllegalStateException(check.errors.size() + " API linkage errors against " + args[0]);
            }
        }
    }

    private void jar(File file) throws IOException {
        int start = references;
        try (var jar = new JarFile(file)) {
            for (var entry : jar.stream().filter(e -> e.getName().endsWith(".class")).toList()) {
                if (entry.getName().startsWith(API)) throw new IOException(file + " contains " + entry.getName());
                try (var stream = jar.getInputStream(entry)) {
                    check(ClassFile.of().parse(stream.readAllBytes()));
                }
            }
        }
        if (references == start) throw new IOException("No API calls found in " + file);
        System.out.println(file.getName() + " checked " + (references - start) + " API references");
    }

    private Class<?> load(String name) throws ClassNotFoundException {
        return Class.forName(name.replace('/', '.'), false, loader);
    }

    private void type(String owner, String name) {
        if (!name.startsWith(API) || !types.add(name)) return;
        try {
            load(name);
        } catch (ClassNotFoundException | LinkageError e) {
            errors.add(owner + " requires " + name + " (" + e + ")");
        }
    }

    private void descriptor(String owner, String value) {
        var matches = TYPE.matcher(value);
        while (matches.find()) type(owner, matches.group(1));
    }

    private void check(ClassModel model) {
        String caller = model.thisClass().asInternalName();
        model.fields().forEach(f -> descriptor(caller, f.fieldType().stringValue()));
        model.methods().forEach(m -> descriptor(caller, m.methodType().stringValue()));
        for (var entry : model.constantPool()) {
            if (entry instanceof ClassEntry cls) {
                if (cls.asInternalName().startsWith("[")) descriptor(caller, cls.asInternalName());
                else type(caller, cls.asInternalName());
            } else if (entry instanceof NameAndTypeEntry pair) descriptor(caller, pair.type().stringValue());
            else if (entry instanceof MethodTypeEntry mt) descriptor(caller, mt.descriptor().stringValue());
            else if (entry instanceof MethodHandleEntry handle) link(caller, handle.reference(), handle.kind());
        }
        for (var method : model.methods()) method.code().ifPresent(code -> {
            for (var op : code) {
                if (op instanceof InvokeInstruction call) link(caller, call.method(), switch (call.opcode()) {
                    case INVOKESPECIAL -> REF_invokeSpecial;
                    case INVOKEINTERFACE -> REF_invokeInterface;
                    case INVOKEVIRTUAL -> REF_invokeVirtual;
                    case INVOKESTATIC -> REF_invokeStatic;
                    default -> throw new AssertionError(call);
                });
                if (op instanceof FieldInstruction field) link(caller, field.field(), switch (field.opcode()) {
                    case GETFIELD -> REF_getField;
                    case GETSTATIC -> REF_getStatic;
                    case PUTFIELD -> REF_putField;
                    case PUTSTATIC -> REF_putStatic;
                    default -> throw new AssertionError(field);
                });
            }
        });
    }

    private void link(String caller, MemberRefEntry member, int opcode) {
        if (!member.owner().asInternalName().startsWith(API)) return;
        references++;
        boolean init = opcode == REF_invokeSpecial && member.name().equalsString("<init>");
        var symbol = MethodHandleDesc.of(Kind.valueOf(init ? REF_newInvokeSpecial : opcode, member instanceof InterfaceMethodRefEntry),
            member.owner().asSymbol(), member.name().stringValue(), member.type().stringValue());
        try {
            // A direct super(...) call is legal even when a standalone constructor
            // handle would grant the subclass more access than it is entitled to.
            var client = load(caller);
            if (init && client.getSuperclass() == load(member.owner().asInternalName())) {
                var params = MethodType.fromMethodDescriptorString(symbol.lookupDescriptor(), loader);
                var parent = client.getSuperclass().getDeclaredConstructor(params.parameterArray());
                if (Modifier.isProtected(parent.getModifiers())) return;
            }
            // The calling class matters for protected members and super calls.
            symbol.resolveConstantDesc(MethodHandles.privateLookupIn(client, MethodHandles.lookup()));
        } catch (ReflectiveOperationException | LinkageError e) {
            errors.add(caller + " requires " + symbol + " (" + e + ")");
        }
    }
}
