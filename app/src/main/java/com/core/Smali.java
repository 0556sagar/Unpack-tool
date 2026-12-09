package com.sagar.sourcepeek.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/** Turns DEX classes into smali-style text (class, fields, methods, Dalvik bytecode, try/catch). */
public final class Smali {
    private Smali() {}

    // ------------------------------------------------------------ opcode table
    private static final String[] NAME = new String[256];
    private static final String[] FMT = new String[256];

    private static void def(int op, String name, String fmt) {
        NAME[op] = name;
        FMT[op] = fmt;
    }

    static {
        for (int i = 0; i < 256; i++) {
            NAME[i] = "unused_" + Integer.toHexString(i);
            FMT[i] = "10x";
        }
        def(0x00, "nop", "10x");
        String[] mv = {"move", "move/from16", "move/16", "move-wide", "move-wide/from16", "move-wide/16",
                "move-object", "move-object/from16", "move-object/16"};
        String[] mvf = {"12x", "22x", "32x", "12x", "22x", "32x", "12x", "22x", "32x"};
        for (int i = 0; i < 9; i++) def(0x01 + i, mv[i], mvf[i]);
        def(0x0a, "move-result", "11x");
        def(0x0b, "move-result-wide", "11x");
        def(0x0c, "move-result-object", "11x");
        def(0x0d, "move-exception", "11x");
        def(0x0e, "return-void", "10x");
        def(0x0f, "return", "11x");
        def(0x10, "return-wide", "11x");
        def(0x11, "return-object", "11x");
        def(0x12, "const/4", "11n");
        def(0x13, "const/16", "21s");
        def(0x14, "const", "31i");
        def(0x15, "const/high16", "21h");
        def(0x16, "const-wide/16", "21s");
        def(0x17, "const-wide/32", "31i");
        def(0x18, "const-wide", "51l");
        def(0x19, "const-wide/high16", "21h");
        def(0x1a, "const-string", "21c");
        def(0x1b, "const-string/jumbo", "31c");
        def(0x1c, "const-class", "21c");
        def(0x1d, "monitor-enter", "11x");
        def(0x1e, "monitor-exit", "11x");
        def(0x1f, "check-cast", "21c");
        def(0x20, "instance-of", "22c");
        def(0x21, "array-length", "12x");
        def(0x22, "new-instance", "21c");
        def(0x23, "new-array", "22c");
        def(0x24, "filled-new-array", "35c");
        def(0x25, "filled-new-array/range", "3rc");
        def(0x26, "fill-array-data", "31t");
        def(0x27, "throw", "11x");
        def(0x28, "goto", "10t");
        def(0x29, "goto/16", "20t");
        def(0x2a, "goto/32", "30t");
        def(0x2b, "packed-switch", "31t");
        def(0x2c, "sparse-switch", "31t");
        String[] cmp = {"cmpl-float", "cmpg-float", "cmpl-double", "cmpg-double", "cmp-long"};
        for (int i = 0; i < 5; i++) def(0x2d + i, cmp[i], "23x");
        String[] cond = {"eq", "ne", "lt", "ge", "gt", "le"};
        for (int i = 0; i < 6; i++) {
            def(0x32 + i, "if-" + cond[i], "22t");
            def(0x38 + i, "if-" + cond[i] + "z", "21t");
        }
        String[] kinds = {"", "-wide", "-object", "-boolean", "-byte", "-char", "-short"};
        for (int i = 0; i < 7; i++) {
            def(0x44 + i, "aget" + kinds[i], "23x");
            def(0x4b + i, "aput" + kinds[i], "23x");
            def(0x52 + i, "iget" + kinds[i], "22c");
            def(0x59 + i, "iput" + kinds[i], "22c");
            def(0x60 + i, "sget" + kinds[i], "21c");
            def(0x67 + i, "sput" + kinds[i], "21c");
        }
        String[] inv = {"virtual", "super", "direct", "static", "interface"};
        for (int i = 0; i < 5; i++) {
            def(0x6e + i, "invoke-" + inv[i], "35c");
            def(0x74 + i, "invoke-" + inv[i] + "/range", "3rc");
        }
        String[] un = {"neg-int", "not-int", "neg-long", "not-long", "neg-float", "neg-double", "int-to-long",
                "int-to-float", "int-to-double", "long-to-int", "long-to-float", "long-to-double", "float-to-int",
                "float-to-long", "float-to-double", "double-to-int", "double-to-long", "double-to-float",
                "int-to-byte", "int-to-char", "int-to-short"};
        for (int i = 0; i < un.length; i++) def(0x7b + i, un[i], "12x");
        String[] ib = {"add", "sub", "mul", "div", "rem", "and", "or", "xor", "shl", "shr", "ushr"};
        String[] fb = {"add", "sub", "mul", "div", "rem"};
        int op = 0x90;
        for (String n : ib) def(op++, n + "-int", "23x");
        for (String n : ib) def(op++, n + "-long", "23x");
        for (String n : fb) def(op++, n + "-float", "23x");
        for (String n : fb) def(op++, n + "-double", "23x");
        op = 0xb0;
        for (String n : ib) def(op++, n + "-int/2addr", "12x");
        for (String n : ib) def(op++, n + "-long/2addr", "12x");
        for (String n : fb) def(op++, n + "-float/2addr", "12x");
        for (String n : fb) def(op++, n + "-double/2addr", "12x");
        String[] l16 = {"add-int/lit16", "rsub-int", "mul-int/lit16", "div-int/lit16", "rem-int/lit16",
                "and-int/lit16", "or-int/lit16", "xor-int/lit16"};
        for (int i = 0; i < 8; i++) def(0xd0 + i, l16[i], "22s");
        String[] l8 = {"add-int/lit8", "rsub-int/lit8", "mul-int/lit8", "div-int/lit8", "rem-int/lit8",
                "and-int/lit8", "or-int/lit8", "xor-int/lit8", "shl-int/lit8", "shr-int/lit8", "ushr-int/lit8"};
        for (int i = 0; i < 11; i++) def(0xd8 + i, l8[i], "22b");
        def(0xfa, "invoke-polymorphic", "45cc");
        def(0xfb, "invoke-polymorphic/range", "4rc");
        def(0xfc, "invoke-custom", "35c");
        def(0xfd, "invoke-custom/range", "3rc");
        def(0xfe, "const-method-handle", "21c");
        def(0xff, "const-method-type", "21c");
    }

    public static String opName(int op) {
        return NAME[op & 0xff];
    }

    public static String opFormat(int op) {
        return FMT[op & 0xff];
    }

    /** Length in 16-bit code units for a format. */
    public static int formatUnits(String f) {
        switch (f) {
            case "10x": case "12x": case "11n": case "11x": case "10t": return 1;
            case "20t": case "22x": case "21t": case "21s": case "21h": case "21c": case "23x":
            case "22b": case "22t": case "22s": case "22c": return 2;
            case "30t": case "32x": case "31i": case "31t": case "31c": case "35c": case "3rc": return 3;
            case "45cc": case "4rc": return 4;
            case "51l": return 5;
            default: return 1;
        }
    }

    // ------------------------------------------------------------ access flags
    private static String flags(int f, int kind) { // kind 0 class, 1 field, 2 method
        StringBuilder sb = new StringBuilder();
        if ((f & 0x1) != 0) sb.append("public ");
        if ((f & 0x2) != 0) sb.append("private ");
        if ((f & 0x4) != 0) sb.append("protected ");
        if ((f & 0x8) != 0) sb.append("static ");
        if ((f & 0x10) != 0) sb.append("final ");
        if ((f & 0x20) != 0 && kind == 2) sb.append("synchronized ");
        if ((f & 0x40) != 0) sb.append(kind == 1 ? "volatile " : "bridge ");
        if ((f & 0x80) != 0) sb.append(kind == 1 ? "transient " : "varargs ");
        if ((f & 0x100) != 0) sb.append("native ");
        if ((f & 0x200) != 0) sb.append("interface ");
        if ((f & 0x400) != 0) sb.append("abstract ");
        if ((f & 0x800) != 0) sb.append("strictfp ");
        if ((f & 0x1000) != 0) sb.append("synthetic ");
        if ((f & 0x2000) != 0) sb.append("annotation ");
        if ((f & 0x4000) != 0) sb.append("enum ");
        if ((f & 0x10000) != 0) sb.append("constructor ");
        if ((f & 0x20000) != 0) sb.append("declared-synchronized ");
        return sb.toString();
    }

    // ------------------------------------------------------------ class output
    public static String disassembleClass(DexFile d, int classIdx) {
        StringBuilder sb = new StringBuilder(4096);
        int cd = d.classDefOff(classIdx);
        int access = d.i32(cd + 4);
        int superIdx = d.i32(cd + 8);
        int ifaceOff = d.i32(cd + 12);
        int srcIdx = d.i32(cd + 16);
        int dataOff = d.i32(cd + 24);

        sb.append(".class ").append(flags(access, 0)).append(d.className(classIdx)).append('\n');
        if (superIdx != -1) sb.append(".super ").append(d.type(superIdx)).append('\n');
        if (srcIdx != -1) sb.append(".source \"").append(escape(d.string(srcIdx))).append("\"\n");
        if (ifaceOff != 0) {
            int n = d.i32(ifaceOff);
            if (n > 0) sb.append('\n');
            for (int i = 0; i < n; i++) sb.append(".implements ").append(d.type(d.u16(ifaceOff + 4 + i * 2))).append('\n');
        }
        if (dataOff == 0) return sb.toString();

        int[] p = {dataOff};
        int sf = d.uleb(p), inf = d.uleb(p), dm = d.uleb(p), vm = d.uleb(p);
        List<int[]> sfl = readFields(d, p, sf);
        List<int[]> ifl = readFields(d, p, inf);
        List<int[]> dml = readMethods(d, p, dm);
        List<int[]> vml = readMethods(d, p, vm);

        if (!sfl.isEmpty()) {
            sb.append("\n# static fields\n");
            for (int[] f : sfl) fieldLine(d, sb, f);
        }
        if (!ifl.isEmpty()) {
            sb.append("\n# instance fields\n");
            for (int[] f : ifl) fieldLine(d, sb, f);
        }
        if (!dml.isEmpty()) {
            sb.append("\n# direct methods\n");
            for (int[] m : dml) method(d, sb, m);
        }
        if (!vml.isEmpty()) {
            sb.append("\n# virtual methods\n");
            for (int[] m : vml) method(d, sb, m);
        }
        return sb.toString();
    }

    private static List<int[]> readFields(DexFile d, int[] p, int n) {
        List<int[]> out = new ArrayList<>();
        int idx = 0;
        for (int i = 0; i < n; i++) {
            idx += d.uleb(p);
            int acc = d.uleb(p);
            out.add(new int[]{idx, acc});
        }
        return out;
    }

    private static List<int[]> readMethods(DexFile d, int[] p, int n) {
        List<int[]> out = new ArrayList<>();
        int idx = 0;
        for (int i = 0; i < n; i++) {
            idx += d.uleb(p);
            int acc = d.uleb(p);
            int code = d.uleb(p);
            out.add(new int[]{idx, acc, code});
        }
        return out;
    }

    private static void fieldLine(DexFile d, StringBuilder sb, int[] f) {
        String ref = d.fieldRef(f[0]);
        String name = ref.substring(ref.indexOf("->") + 2);
        sb.append(".field ").append(flags(f[1], 1)).append(name).append('\n');
    }

    private static void method(DexFile d, StringBuilder sb, int[] m) {
        sb.append("\n.method ").append(flags(m[1], 2)).append(d.methodName(m[0])).append(d.methodProtoSig(m[0])).append('\n');
        if (m[2] != 0) {
            try {
                code(d, sb, m[2]);
            } catch (RuntimeException e) {
                sb.append("    # could not decode method body: ").append(e).append('\n');
            }
        }
        sb.append(".end method\n");
    }

    // ------------------------------------------------------------ method body
    private static final class Ctx {
        DexFile d;
        int[] u;
        int regs, ins;
        TreeSet<Integer> labels = new TreeSet<>();
        Map<Integer, Integer> switchOwner = new HashMap<>();   // payload offset -> switch insn offset
        Map<Integer, String> payloadKind = new HashMap<>();    // payload offset -> label prefix

        String reg(int r) {
            int firstParam = regs - ins;
            return r >= firstParam && ins > 0 ? "p" + (r - firstParam) : "v" + r;
        }

        String label(int off) {
            labels.add(off);
            return ":L_" + Integer.toHexString(off);
        }
    }

    private static void code(DexFile d, StringBuilder out, int codeOff) {
        Ctx c = new Ctx();
        c.d = d;
        c.regs = d.u16(codeOff);
        c.ins = d.u16(codeOff + 2);
        int tries = d.u16(codeOff + 6);
        int size = d.i32(codeOff + 12);
        int base = codeOff + 16;
        if (size < 0 || base + (long) size * 2 > d.b.length) throw new IllegalStateException("bad code size");
        c.u = new int[size];
        for (int i = 0; i < size; i++) c.u[i] = d.u16(base + i * 2);

        // pass 1 discovers switch owners (payloads can be anywhere), pass 2 emits text
        decode(c, null);
        c.labels.clear();   // pass 1 may have produced bogus labels from payloads with unknown owners
        TreeMap<Integer, String> body = new TreeMap<>();
        decode(c, body);

        // try/catch tables
        List<String> catches = new ArrayList<>();
        if (tries > 0) {
            int tp = base + size * 2;
            if ((size & 1) != 0) tp += 2;
            int handlersOff = tp + tries * 8;
            for (int i = 0; i < tries; i++) {
                int start = d.i32(tp + i * 8);
                int count = d.u16(tp + i * 8 + 4);
                int hoff = d.u16(tp + i * 8 + 6);
                int[] hp = {handlersOff + hoff};
                int hs = d.sleb(hp);
                int n = Math.abs(hs);
                String range = "{" + c.label(start) + " .. " + c.label(start + count) + "}";
                for (int k = 0; k < n; k++) {
                    int type = d.uleb(hp);
                    int addr = d.uleb(hp);
                    catches.add(".catch " + d.type(type) + " " + range + " " + c.label(addr));
                }
                if (hs <= 0) {
                    int addr = d.uleb(hp);
                    catches.add(".catchall " + range + " " + c.label(addr));
                }
            }
        }

        out.append("    .registers ").append(c.regs).append('\n');
        for (Map.Entry<Integer, String> e : body.entrySet()) {
            if (c.labels.contains(e.getKey())) out.append("    :L_").append(Integer.toHexString(e.getKey())).append('\n');
            out.append(e.getValue());
        }
        for (int l : c.labels) {
            if (l >= size) out.append("    :L_").append(Integer.toHexString(l)).append('\n');
        }
        for (String s : catches) out.append("    ").append(s).append('\n');
    }

    private static int s16(int v) {
        return (short) v;
    }

    private static String hex(long v) {
        return v < 0 ? "-0x" + Long.toHexString(-v) : "0x" + Long.toHexString(v);
    }

    private static void decode(Ctx c, TreeMap<Integer, String> out) {
        int[] u = c.u;
        int pc = 0;
        while (pc < u.length) {
            int w = u[pc];
            int op = w & 0xff;
            // data payloads masquerade as nops
            if (w == 0x0100 || w == 0x0200 || w == 0x0300) {
                int units = payload(c, pc, out);
                pc += Math.max(units, 1);
                continue;
            }
            String f = FMT[op];
            int n = formatUnits(f);
            if (pc + n > u.length) {
                if (out != null) out.put(pc, "    # truncated instruction\n");
                break;
            }
            String text = insn(c, pc, op, f);
            if (out != null) out.put(pc, "    " + text + "\n");
            pc += n;
        }
    }

    private static int payload(Ctx c, int pc, TreeMap<Integer, String> out) {
        int[] u = c.u;
        int ident = u[pc];
        Integer ownerObj = c.switchOwner.get(pc);
        int owner = ownerObj == null ? pc : ownerObj;
        StringBuilder sb = new StringBuilder();
        int units;
        if (ident == 0x0100) {
            int size = u[pc + 1];
            units = size * 2 + 4;
            int first = u[pc + 2] | (u[pc + 3] << 16);
            sb.append("    :pswitch_data_").append(Integer.toHexString(pc)).append('\n');
            sb.append("    .packed-switch ").append(hex(first)).append('\n');
            for (int i = 0; i < size && pc + 4 + i * 2 + 1 < u.length; i++) {
                int rel = u[pc + 4 + i * 2] | (u[pc + 5 + i * 2] << 16);
                sb.append("        ").append(c.label(owner + rel)).append('\n');
            }
            sb.append("    .end packed-switch\n");
        } else if (ident == 0x0200) {
            int size = u[pc + 1];
            units = size * 4 + 2;
            sb.append("    :sswitch_data_").append(Integer.toHexString(pc)).append('\n');
            sb.append("    .sparse-switch\n");
            int keys = pc + 2, targets = pc + 2 + size * 2;
            for (int i = 0; i < size && targets + i * 2 + 1 < u.length; i++) {
                int key = u[keys + i * 2] | (u[keys + i * 2 + 1] << 16);
                int rel = u[targets + i * 2] | (u[targets + i * 2 + 1] << 16);
                sb.append("        ").append(hex(key)).append(" -> ").append(c.label(owner + rel)).append('\n');
            }
            sb.append("    .end sparse-switch\n");
        } else {
            int width = u[pc + 1];
            int size = u[pc + 2] | (u[pc + 3] << 16);
            units = (int) ((((long) size * width) + 1) / 2) + 4;
            sb.append("    :array_").append(Integer.toHexString(pc)).append('\n');
            sb.append("    .array-data ").append(width).append('\n');
            int bytePos = 0;
            for (int i = 0; i < size && i < 4096; i++) {
                long v = 0;
                for (int k = 0; k < width; k++) {
                    int idx = pc + 4 + (bytePos >> 1);
                    if (idx >= u.length) break;
                    int by = (bytePos & 1) == 0 ? u[idx] & 0xff : (u[idx] >> 8) & 0xff;
                    v |= ((long) by) << (8 * k);
                    bytePos++;
                }
                sb.append("        ").append(hex(v)).append(width == 8 ? "L" : "").append('\n');
            }
            sb.append("    .end array-data\n");
        }
        if (out != null) out.put(pc, sb.toString());
        return units;
    }

    private static String regList(Ctx c, int count, int[] regs) {
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < count; i++) {
            if (i > 0) sb.append(", ");
            sb.append(c.reg(regs[i]));
        }
        return sb.append('}').toString();
    }

    private static String insn(Ctx c, int pc, int op, String f) {
        int[] u = c.u;
        DexFile d = c.d;
        String name = NAME[op];
        int w = u[pc];
        switch (f) {
            case "10x":
                return name;
            case "12x":
                return name + " " + c.reg((w >> 8) & 0xf) + ", " + c.reg(w >> 12);
            case "11n": {
                int v = (w >> 12) & 0xf;
                if (v > 7) v -= 16;
                return name + " " + c.reg((w >> 8) & 0xf) + ", " + hex(v);
            }
            case "11x":
                return name + " " + c.reg(w >> 8);
            case "10t":
                return name + " " + c.label(pc + (byte) (w >> 8));
            case "20t":
                return name + " " + c.label(pc + s16(u[pc + 1]));
            case "30t":
                return name + " " + c.label(pc + (u[pc + 1] | (u[pc + 2] << 16)));
            case "22x":
                return name + " " + c.reg(w >> 8) + ", " + c.reg(u[pc + 1]);
            case "32x":
                return name + " " + c.reg(u[pc + 1]) + ", " + c.reg(u[pc + 2]);
            case "21t":
                return name + " " + c.reg(w >> 8) + ", " + c.label(pc + s16(u[pc + 1]));
            case "21s":
                return name + " " + c.reg(w >> 8) + ", " + hex(s16(u[pc + 1])) + (op == 0x16 ? "L" : "");
            case "21h": {
                long v = (long) s16(u[pc + 1]);
                String lit = op == 0x15 ? hex((int) (v << 16)) : hex(v << 48) + "L";
                return name + " " + c.reg(w >> 8) + ", " + lit;
            }
            case "21c":
                return name + " " + c.reg(w >> 8) + ", " + ref(c, op, u[pc + 1]);
            case "31c":
                return name + " " + c.reg(w >> 8) + ", " + ref(c, op, u[pc + 1] | (u[pc + 2] << 16));
            case "23x":
                return name + " " + c.reg(w >> 8) + ", " + c.reg(u[pc + 1] & 0xff) + ", " + c.reg(u[pc + 1] >> 8);
            case "22b":
                return name + " " + c.reg(w >> 8) + ", " + c.reg(u[pc + 1] & 0xff) + ", " + hex((byte) (u[pc + 1] >> 8));
            case "22t":
                return name + " " + c.reg((w >> 8) & 0xf) + ", " + c.reg(w >> 12) + ", " + c.label(pc + s16(u[pc + 1]));
            case "22s":
                return name + " " + c.reg((w >> 8) & 0xf) + ", " + c.reg(w >> 12) + ", " + hex(s16(u[pc + 1]));
            case "22c":
                return name + " " + c.reg((w >> 8) & 0xf) + ", " + c.reg(w >> 12) + ", " + ref(c, op, u[pc + 1]);
            case "31i": {
                int v = u[pc + 1] | (u[pc + 2] << 16);
                return name + " " + c.reg(w >> 8) + ", " + hex(v) + (op == 0x17 ? "L" : "");
            }
            case "31t": {
                int rel = u[pc + 1] | (u[pc + 2] << 16);
                int target = pc + rel;
                c.switchOwner.put(target, pc);
                String prefix = op == 0x2b ? "pswitch_data_" : op == 0x2c ? "sswitch_data_" : "array_";
                return name + " " + c.reg(w >> 8) + ", :" + prefix + Integer.toHexString(target);
            }
            case "51l": {
                long v = (long) u[pc + 1] | ((long) u[pc + 2] << 16) | ((long) u[pc + 3] << 32) | ((long) u[pc + 4] << 48);
                return name + " " + c.reg(w >> 8) + ", " + hex(v) + "L";
            }
            case "35c":
            case "45cc": {
                int count = w >> 12;
                int g = (w >> 8) & 0xf;
                int idx = u[pc + 1];
                int r = u[pc + 2];
                int[] regs = {r & 0xf, (r >> 4) & 0xf, (r >> 8) & 0xf, (r >> 12) & 0xf, g};
                String s = name + " " + regList(c, Math.min(count, 5), regs) + ", " + ref(c, op, idx);
                if (f.equals("45cc")) s += ", " + d.protoSig(u[pc + 3]);
                return s;
            }
            case "3rc":
            case "4rc": {
                int count = w >> 8;
                int idx = u[pc + 1];
                int first = u[pc + 2];
                String regs = count == 0 ? "{}" : count == 1 ? "{" + c.reg(first) + "}"
                        : "{" + c.reg(first) + " .. " + c.reg(first + count - 1) + "}";
                String s = name + " " + regs + ", " + ref(c, op, idx);
                if (f.equals("4rc")) s += ", " + d.protoSig(u[pc + 3]);
                return s;
            }
            default:
                return name;
        }
    }

    private static String ref(Ctx c, int op, int idx) {
        DexFile d = c.d;
        if (op == 0x1a || op == 0x1b) return "\"" + escape(d.string(idx)) + "\"";
        if (op == 0x1c || op == 0x1f || op == 0x20 || op == 0x22 || op == 0x23 || op == 0x24 || op == 0x25) return d.type(idx);
        if ((op >= 0x52 && op <= 0x6d)) return d.fieldRef(idx);
        if (op == 0xfc || op == 0xfd) return "call_site@" + idx;
        if (op == 0xfe) return "method_handle@" + idx;
        if (op == 0xff) return d.protoSig(idx);
        return d.methodRef(idx);
    }

    static String escape(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                default:
                    if (ch < 0x20 || ch == 0x7f) sb.append(String.format("\\u%04x", (int) ch));
                    else sb.append(ch);
            }
        }
        return sb.toString();
    }
}
