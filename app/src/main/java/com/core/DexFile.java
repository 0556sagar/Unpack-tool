package com.sagar.sourcepeek.core;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Read-only parser for Dalvik .dex files (header, string/type/proto/field/method/class tables). */
public final class DexFile {
    public final byte[] b;
    public final int stringCount, typeCount, protoCount, fieldCount, methodCount, classCount;
    final int stringIdsOff, typeIdsOff, protoIdsOff, fieldIdsOff, methodIdsOff, classDefsOff;
    private final String[] strCache;
    private Map<String, Integer> classIndex;

    public DexFile(byte[] data) throws IOException {
        if (data == null || data.length < 0x70 || data[0] != 'd' || data[1] != 'e' || data[2] != 'x' || data[3] != '\n') {
            throw new IOException("not a DEX file");
        }
        b = data;
        stringCount = i32(0x38);
        stringIdsOff = i32(0x3c);
        typeCount = i32(0x40);
        typeIdsOff = i32(0x44);
        protoCount = i32(0x48);
        protoIdsOff = i32(0x4c);
        fieldCount = i32(0x50);
        fieldIdsOff = i32(0x54);
        methodCount = i32(0x58);
        methodIdsOff = i32(0x5c);
        classCount = i32(0x60);
        classDefsOff = i32(0x64);
        if (stringCount < 0 || typeCount < 0 || protoCount < 0 || fieldCount < 0 || methodCount < 0 || classCount < 0
                || stringIdsOff < 0 || stringIdsOff + 4L * stringCount > b.length
                || classDefsOff < 0 || classDefsOff + 32L * classCount > b.length) {
            throw new IOException("corrupt DEX header");
        }
        strCache = new String[stringCount];
    }

    /** {classes, methods, strings} from a header-only read (first 0x70 bytes), or null if not a DEX. */
    public static int[] headerCounts(byte[] h) {
        if (h == null || h.length < 0x70 || h[0] != 'd' || h[1] != 'e' || h[2] != 'x' || h[3] != '\n') return null;
        int c = (h[0x60] & 0xff) | ((h[0x61] & 0xff) << 8) | ((h[0x62] & 0xff) << 16) | ((h[0x63] & 0xff) << 24);
        int m = (h[0x58] & 0xff) | ((h[0x59] & 0xff) << 8) | ((h[0x5a] & 0xff) << 16) | ((h[0x5b] & 0xff) << 24);
        int st = (h[0x38] & 0xff) | ((h[0x39] & 0xff) << 8) | ((h[0x3a] & 0xff) << 16) | ((h[0x3b] & 0xff) << 24);
        return new int[]{c, m, st};
    }

    public String version() {
        return new String(b, 4, 3, java.nio.charset.StandardCharsets.ISO_8859_1);
    }

    // ---- primitive readers
    public int u8(int o) {
        return b[o] & 0xff;
    }

    public int u16(int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8);
    }

    public int i32(int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8) | ((b[o + 2] & 0xff) << 16) | ((b[o + 3] & 0xff) << 24);
    }

    /** Reads an unsigned LEB128; p[0] is advanced. */
    public int uleb(int[] p) {
        int result = 0, shift = 0, v;
        do {
            v = b[p[0]++] & 0xff;
            result |= (v & 0x7f) << shift;
            shift += 7;
        } while ((v & 0x80) != 0 && shift < 35);
        return result;
    }

    /** Reads a signed LEB128; p[0] is advanced. */
    public int sleb(int[] p) {
        int result = 0, shift = 0, v;
        do {
            v = b[p[0]++] & 0xff;
            result |= (v & 0x7f) << shift;
            shift += 7;
        } while ((v & 0x80) != 0 && shift < 35);
        if (shift < 32 && (v & 0x40) != 0) result |= -(1 << shift);
        return result;
    }

    // ---- tables
    public String string(int idx) {
        if (idx < 0 || idx >= stringCount) return "<bad-string-" + idx + ">";
        String s = strCache[idx];
        if (s != null) return s;
        int[] p = {i32(stringIdsOff + idx * 4)};
        uleb(p); // utf16 length, not needed
        StringBuilder sb = new StringBuilder();
        while (p[0] < b.length) {
            int a = b[p[0]++] & 0xff;
            if (a == 0) break;
            if (a < 0x80) {
                sb.append((char) a);
            } else if ((a & 0xe0) == 0xc0) {
                int c2 = b[p[0]++] & 0x3f;
                sb.append((char) (((a & 0x1f) << 6) | c2));
            } else {
                int c2 = b[p[0]++] & 0x3f;
                int c3 = b[p[0]++] & 0x3f;
                sb.append((char) (((a & 0x0f) << 12) | (c2 << 6) | c3));
            }
        }
        return strCache[idx] = sb.toString();
    }

    public String type(int idx) {
        if (idx < 0 || idx >= typeCount) return "<bad-type-" + idx + ">";
        return string(i32(typeIdsOff + idx * 4));
    }

    /** Parameter type descriptors of a proto. */
    public List<String> protoParams(int protoIdx) {
        List<String> out = new ArrayList<>();
        int off = i32(protoIdsOff + protoIdx * 12 + 8);
        if (off != 0) {
            int n = i32(off);
            for (int i = 0; i < n; i++) out.add(type(u16(off + 4 + i * 2)));
        }
        return out;
    }

    public String protoReturn(int protoIdx) {
        return type(i32(protoIdsOff + protoIdx * 12 + 4));
    }

    /** e.g. (ILjava/lang/String;)V */
    public String protoSig(int protoIdx) {
        if (protoIdx < 0 || protoIdx >= protoCount) return "(<bad-proto>)V";
        StringBuilder sb = new StringBuilder("(");
        for (String p : protoParams(protoIdx)) sb.append(p);
        return sb.append(')').append(protoReturn(protoIdx)).toString();
    }

    public String fieldRef(int idx) {
        if (idx < 0 || idx >= fieldCount) return "<bad-field-" + idx + ">";
        int o = fieldIdsOff + idx * 8;
        return type(u16(o)) + "->" + string(i32(o + 4)) + ":" + type(u16(o + 2));
    }

    public String methodRef(int idx) {
        if (idx < 0 || idx >= methodCount) return "<bad-method-" + idx + ">";
        int o = methodIdsOff + idx * 8;
        return type(u16(o)) + "->" + string(i32(o + 4)) + protoSig(u16(o + 2));
    }

    public String methodName(int idx) {
        return string(i32(methodIdsOff + idx * 8 + 4));
    }

    public String methodProtoSig(int idx) {
        return protoSig(u16(methodIdsOff + idx * 8 + 2));
    }

    public int classDefOff(int i) {
        return classDefsOff + i * 32;
    }

    /** Descriptor of class i, e.g. Lcom/foo/Bar; */
    public String className(int i) {
        return type(i32(classDefOff(i)));
    }

    public int findClass(String descriptor) {
        if (classIndex == null) {
            classIndex = new HashMap<>();
            for (int i = 0; i < classCount; i++) classIndex.put(className(i), i);
        }
        Integer r = classIndex.get(descriptor);
        return r == null ? -1 : r;
    }

    /** Human readable name: Lcom/foo/Bar; to com.foo.Bar */
    public static String pretty(String desc) {
        if (desc.startsWith("L") && desc.endsWith(";")) return desc.substring(1, desc.length() - 1).replace('/', '.');
        return desc;
    }
}
