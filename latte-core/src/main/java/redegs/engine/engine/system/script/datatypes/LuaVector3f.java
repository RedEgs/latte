package redegs.engine.engine.system.script.datatypes;

import org.joml.Vector3f;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaString;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;
import org.luaj.vm2.lib.OneArgFunction;
import org.luaj.vm2.lib.ThreeArgFunction;
import org.luaj.vm2.lib.TwoArgFunction;
import org.luaj.vm2.lib.VarArgFunction;

import java.util.Locale;
import java.util.function.BinaryOperator;

/**
 * A Lua view of a JOML Vector3f.
 *
 * Reads and writes go straight through to the Java vector, so the vector returned by
 * transform:getPosition() is the transform's position:
 * <pre>
 *   local p = t:getPosition()
 *   p.y = p.y + 1            -- moves the entity
 *   p:add(vec3(0, 0, 1))     -- in-place helpers: set, add, sub, scale, normalize
 *   local q = p + vec3(1,0,0) -- operators (+ - * / unary-) always return a NEW, detached vector
 * </pre>
 */
public final class LuaVector3f {
    private static final LuaString JAVA = LuaValue.valueOf("__java");
    private static final LuaTable METHODS = new LuaTable();
    private static final LuaTable META = new LuaTable();

    private LuaVector3f() {}

    /** Names of the vector methods (v:length() etc.), for tools. */
    public static java.util.List<String> methodNames() {
        java.util.List<String> names = new java.util.ArrayList<>();
        for (LuaValue k : METHODS.keys()) names.add(k.tojstring());
        return names;
    }

    public static LuaValue create(Vector3f v) {
        LuaTable t = new LuaTable();
        t.rawset(JAVA, LuaValue.userdataOf(v));
        t.setmetatable(META);
        return t;
    }

    /** The Java vector behind a Lua vector, or null if the value isn't one. */
    public static Vector3f backing(LuaValue value) {
        if (!value.istable()) return null;
        LuaValue raw = value.rawget(JAVA);
        return raw.isuserdata(Vector3f.class) ? (Vector3f) raw.touserdata(Vector3f.class) : null;
    }

    private static Vector3f self(Varargs args, String method) {
        Vector3f v = backing(args.arg(1));
        if (v == null) {
            throw new LuaError("vec3." + method + " must be called with ':' (e.g. v:" + method + "(...))");
        }
        return v;
    }

    /** A vec3, or a plain {x=, y=, z=} table, as a (possibly temporary) Vector3f. */
    private static Vector3f toVec(LuaValue value, String op) {
        Vector3f v = backing(value);
        if (v != null) return v;
        if (value.istable()) {
            return new Vector3f(
                    (float) value.get("x").optdouble(0),
                    (float) value.get("y").optdouble(0),
                    (float) value.get("z").optdouble(0));
        }
        throw new LuaError("vec3 " + op + ": expected a vec3, got " + value.typename());
    }

    private static String format(Vector3f v) {
        return String.format(Locale.ROOT, "vec3(%.3f, %.3f, %.3f)", v.x, v.y, v.z);
    }

    private static String toText(LuaValue value) {
        Vector3f v = backing(value);
        return v != null ? format(v) : value.tojstring();
    }

    /** vec op vec (component-wise), vec op number, number op vec. Always returns a new vector. */
    private static LuaValue arith(LuaValue a, LuaValue b, String op, BinaryOperator<Float> f) {
        if (a.isnumber() || b.isnumber()) {
            boolean scalarFirst = a.isnumber();
            Vector3f v = toVec(scalarFirst ? b : a, op);
            float s = (float) (scalarFirst ? a : b).todouble();
            return scalarFirst
                    ? create(new Vector3f(f.apply(s, v.x), f.apply(s, v.y), f.apply(s, v.z)))
                    : create(new Vector3f(f.apply(v.x, s), f.apply(v.y, s), f.apply(v.z, s)));
        }
        Vector3f x = toVec(a, op);
        Vector3f y = toVec(b, op);
        return create(new Vector3f(f.apply(x.x, y.x), f.apply(x.y, y.y), f.apply(x.z, y.z)));
    }

    private static void method(String name, VarArgFunction fn) {
        METHODS.set(name, fn);
    }

    static {
        // ---- fields: x, y, z read/write through to Java ----
        META.set(LuaValue.INDEX, new TwoArgFunction() {
            @Override
            public LuaValue call(LuaValue table, LuaValue key) {
                Vector3f v = backing(table);
                if (v != null && key.isstring()) {
                    switch (key.tojstring()) {
                        case "x": return LuaValue.valueOf(v.x);
                        case "y": return LuaValue.valueOf(v.y);
                        case "z": return LuaValue.valueOf(v.z);
                    }
                }
                return METHODS.get(key);
            }
        });
        META.set(LuaValue.NEWINDEX, new ThreeArgFunction() {
            @Override
            public LuaValue call(LuaValue table, LuaValue key, LuaValue value) {
                Vector3f v = backing(table);
                if (v != null && key.isstring()) {
                    switch (key.tojstring()) {
                        case "x": v.x = (float) value.checkdouble(); return LuaValue.NONE;
                        case "y": v.y = (float) value.checkdouble(); return LuaValue.NONE;
                        case "z": v.z = (float) value.checkdouble(); return LuaValue.NONE;
                    }
                }
                table.rawset(key, value);
                return LuaValue.NONE;
            }
        });

        // ---- operators (return new vectors) ----
        META.set(LuaValue.ADD, new TwoArgFunction() {
            @Override public LuaValue call(LuaValue a, LuaValue b) { return arith(a, b, "+", Float::sum); }
        });
        META.set(LuaValue.SUB, new TwoArgFunction() {
            @Override public LuaValue call(LuaValue a, LuaValue b) { return arith(a, b, "-", (x, y) -> x - y); }
        });
        META.set(LuaValue.MUL, new TwoArgFunction() {
            @Override public LuaValue call(LuaValue a, LuaValue b) { return arith(a, b, "*", (x, y) -> x * y); }
        });
        META.set(LuaValue.DIV, new TwoArgFunction() {
            @Override public LuaValue call(LuaValue a, LuaValue b) { return arith(a, b, "/", (x, y) -> x / y); }
        });
        META.set(LuaValue.UNM, new OneArgFunction() {
            @Override public LuaValue call(LuaValue a) { return create(new Vector3f(toVec(a, "-")).negate()); }
        });
        META.set(LuaValue.EQ, new TwoArgFunction() {
            @Override public LuaValue call(LuaValue a, LuaValue b) {
                Vector3f x = backing(a), y = backing(b);
                return LuaValue.valueOf(x != null && y != null && x.equals(y));
            }
        });
        META.set(LuaValue.TOSTRING, new OneArgFunction() {
            @Override public LuaValue call(LuaValue a) { return LuaValue.valueOf(toText(a)); }
        });
        META.set(LuaValue.CONCAT, new TwoArgFunction() {
            @Override public LuaValue call(LuaValue a, LuaValue b) { return LuaValue.valueOf(toText(a) + toText(b)); }
        });

        // ---- in-place methods (mutate and return self) ----
        method("set", new VarArgFunction() {
            @Override public Varargs invoke(Varargs args) {
                Vector3f v = self(args, "set");
                if (args.arg(2).istable()) {
                    v.set(toVec(args.arg(2), "set"));
                } else {
                    v.set((float) args.arg(2).optdouble(v.x), (float) args.arg(3).optdouble(v.y), (float) args.arg(4).optdouble(v.z));
                }
                return args.arg(1);
            }
        });
        method("add", new VarArgFunction() {
            @Override public Varargs invoke(Varargs args) {
                self(args, "add").add(toVec(args.arg(2), "add"));
                return args.arg(1);
            }
        });
        method("sub", new VarArgFunction() {
            @Override public Varargs invoke(Varargs args) {
                self(args, "sub").sub(toVec(args.arg(2), "sub"));
                return args.arg(1);
            }
        });
        method("scale", new VarArgFunction() {
            @Override public Varargs invoke(Varargs args) {
                self(args, "scale").mul((float) args.arg(2).checkdouble());
                return args.arg(1);
            }
        });
        method("normalize", new VarArgFunction() {
            @Override public Varargs invoke(Varargs args) {
                Vector3f v = self(args, "normalize");
                if (v.lengthSquared() > 0) v.normalize();
                return args.arg(1);
            }
        });

        // ---- queries (return numbers or new vectors) ----
        method("get", new VarArgFunction() {
            @Override public Varargs invoke(Varargs args) {
                Vector3f v = self(args, "get");
                return LuaValue.varargsOf(LuaValue.valueOf(v.x), LuaValue.valueOf(v.y), LuaValue.valueOf(v.z));
            }
        });
        method("copy", new VarArgFunction() {
            @Override public Varargs invoke(Varargs args) {
                return create(new Vector3f(self(args, "copy")));
            }
        });
        METHODS.set("clone", METHODS.get("copy"));
        method("length", new VarArgFunction() {
            @Override public Varargs invoke(Varargs args) {
                return LuaValue.valueOf(self(args, "length").length());
            }
        });
        method("normalized", new VarArgFunction() {
            @Override public Varargs invoke(Varargs args) {
                Vector3f v = new Vector3f(self(args, "normalized"));
                if (v.lengthSquared() > 0) v.normalize();
                return create(v);
            }
        });
        method("dot", new VarArgFunction() {
            @Override public Varargs invoke(Varargs args) {
                return LuaValue.valueOf(self(args, "dot").dot(toVec(args.arg(2), "dot")));
            }
        });
        method("cross", new VarArgFunction() {
            @Override public Varargs invoke(Varargs args) {
                return create(new Vector3f(self(args, "cross")).cross(toVec(args.arg(2), "cross")));
            }
        });
        method("distance", new VarArgFunction() {
            @Override public Varargs invoke(Varargs args) {
                return LuaValue.valueOf(self(args, "distance").distance(toVec(args.arg(2), "distance")));
            }
        });
        method("lerp", new VarArgFunction() {
            @Override public Varargs invoke(Varargs args) {
                Vector3f from = self(args, "lerp");
                return create(new Vector3f(from).lerp(toVec(args.arg(2), "lerp"), (float) args.arg(3).checkdouble()));
            }
        });
        method("toString", new VarArgFunction() {
            @Override public Varargs invoke(Varargs args) {
                return LuaValue.valueOf(format(self(args, "toString")));
            }
        });
    }
}
