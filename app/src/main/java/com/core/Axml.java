package com.sagar.sourcepeek.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Decoder for Android binary XML (AndroidManifest.xml, res/xml/*.xml, layouts ...). */
public final class Axml {

    /** Minimal DOM node. */
    public static final class Node {
        public String name;
        public final List<String[]> attrs = new ArrayList<>();   // {name, value}
        public final List<String[]> xmlns = new ArrayList<>();   // {prefix, uri}
        public final List<Node> children = new ArrayList<>();
        public String text;                                      // CDATA, may be null

        public String attr(String n) {
            for (String[] a : attrs) {
                if (a[0].equals(n) || a[0].endsWith(":" + n)) return a[1];
            }
            return null;
        }

        public List<Node> find(String tag) {
            List<Node> out = new ArrayList<>();
            collect(tag, out);
            return out;
        }

        private void collect(String tag, List<Node> out) {
            if (name.equals(tag)) out.add(this);
            for (Node c : children) c.collect(tag, out);
        }
    }

    private static final int T_STRING_POOL = 0x0001;
    private static final int T_RES_MAP = 0x0180;
    private static final int T_START_NS = 0x0100;
    private static final int T_END_NS = 0x0101;
    private static final int T_START_EL = 0x0102;
    private static final int T_END_EL = 0x0103;
    private static final int T_CDATA = 0x0104;

    private final byte[] b;
    private String[] strings = new String[0];
    private final Map<String, String> nsPrefix = new HashMap<>();

    private Axml(byte[] data) {
        this.b = data;
    }

    public static boolean looksLikeAxml(byte[] d) {
        return d != null && d.length > 8 && (d[0] & 0xff) == 0x03 && d[1] == 0x00 && (d[2] & 0xff) == 0x08 && d[3] == 0x00;
    }

    /** Parses binary XML into a DOM tree. */
    public static Node parse(byte[] data) {
        return new Axml(data).run();
    }

    /** Parses and renders as indented XML text. */
    public static String toXml(byte[] data) {
        Node root = parse(data);
        StringBuilder sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
        render(root, 0, sb);
        return sb.toString();
    }

    // ------------------------------------------------------------------ parsing

    private int u16(int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8);
    }

    private int i32(int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8) | ((b[o + 2] & 0xff) << 16) | ((b[o + 3] & 0xff) << 24);
    }

    private String str(int idx) {
        if (idx < 0 || idx >= strings.length) return "";
        return strings[idx] == null ? "" : strings[idx];
    }

    private Node run() {
        int pos = u16(2); // file header size (8)
        Node root = null;
        List<Node> stack = new ArrayList<>();
        List<String[]> pendingNs = new ArrayList<>();
        int end = Math.min(b.length, i32(4));
        while (pos + 8 <= end) {
            int type = u16(pos);
            int hdr = u16(pos + 2);
            int size = i32(pos + 4);
            if (size < 8 || pos + size > b.length) break;
            switch (type) {
                case T_STRING_POOL:
                    readStringPool(pos);
                    break;
                case T_RES_MAP:
                    break;
                case T_START_NS: {
                    String prefix = str(i32(pos + 16));
                    String uri = str(i32(pos + 20));
                    nsPrefix.put(uri, prefix);
                    pendingNs.add(new String[]{prefix, uri});
                    break;
                }
                case T_END_NS:
                    break;
                case T_START_EL: {
                    int ext = pos + hdr;
                    Node n = new Node();
                    int nsIdx = i32(ext);
                    n.name = str(i32(ext + 4));
                    int attrStart = u16(ext + 8);
                    int attrSize = u16(ext + 10);
                    int attrCount = u16(ext + 12);
                    if (attrSize < 20) attrSize = 20;
                    n.xmlns.addAll(pendingNs);
                    pendingNs.clear();
                    int ap = ext + attrStart;
                    for (int i = 0; i < attrCount && ap + 20 <= b.length; i++, ap += attrSize) {
                        int ans = i32(ap);
                        String an = str(i32(ap + 4));
                        if (an.isEmpty()) an = "attr_0x" + Integer.toHexString(i32(ap + 4));
                        int raw = i32(ap + 8);
                        int dtype = b[ap + 15] & 0xff;
                        int data = i32(ap + 16);
                        String val = format(dtype, data, raw);
                        String full = an;
                        if (ans >= 0) {
                            String pf = nsPrefix.get(str(ans));
                            if (pf != null && !pf.isEmpty()) full = pf + ":" + an;
                        }
                        n.attrs.add(new String[]{full, val});
                    }
                    if (nsIdx >= 0) {
                        String pf = nsPrefix.get(str(nsIdx));
                        if (pf != null && !pf.isEmpty()) n.name = pf + ":" + n.name;
                    }
                    if (stack.isEmpty()) {
                        if (root == null) root = n;
                    } else {
                        stack.get(stack.size() - 1).children.add(n);
                    }
                    stack.add(n);
                    break;
                }
                case T_END_EL:
                    if (!stack.isEmpty()) stack.remove(stack.size() - 1);
                    break;
                case T_CDATA: {
                    if (!stack.isEmpty()) {
                        Node top = stack.get(stack.size() - 1);
                        String t = str(i32(pos + 16));
                        top.text = top.text == null ? t : top.text + t;
                    }
                    break;
                }
                default:
                    break;
            }
            pos += size;
        }
        if (root == null) {
            root = new Node();
            root.name = "empty";
        }
        return root;
    }

    private void readStringPool(int pos) {
        int hdr = u16(pos + 2);
        int count = i32(pos + 8);
        int flags = i32(pos + 16);
        int stringsStart = i32(pos + 20);
        boolean utf8 = (flags & 0x100) != 0;
        if (count < 0 || count > 2_000_000) return;
        strings = new String[count];
        int offTable = pos + hdr;
        int base = pos + stringsStart;
        for (int i = 0; i < count; i++) {
            int off = base + i32(offTable + i * 4);
            if (off < 0 || off >= b.length) continue;
            strings[i] = utf8 ? readUtf8(off) : readUtf16(off);
        }
    }

    private String readUtf16(int off) {
        int len = u16(off);
        off += 2;
        if ((len & 0x8000) != 0) {
            len = ((len & 0x7fff) << 16) | u16(off);
            off += 2;
        }
        if (off + len * 2 > b.length) len = Math.max(0, (b.length - off) / 2);
        char[] c = new char[len];
        for (int i = 0; i < len; i++) c[i] = (char) u16(off + i * 2);
        return new String(c);
    }

    private String readUtf8(int off) {
        int cl = b[off] & 0xff;
        off += 1;
        if ((cl & 0x80) != 0) {
            off += 1; // two-byte char length, we only need the byte length
        }
        int bl = b[off] & 0xff;
        off += 1;
        if ((bl & 0x80) != 0) {
            bl = ((bl & 0x7f) << 8) | (b[off] & 0xff);
            off += 1;
        }
        if (off + bl > b.length) bl = Math.max(0, b.length - off);
        return new String(b, off, bl, java.nio.charset.StandardCharsets.UTF_8);
    }

    private String format(int type, int data, int raw) {
        switch (type) {
            case 0x00:
                return "";
            case 0x01:
                return data == 0 ? "@null" : "@0x" + Integer.toHexString(data);
            case 0x02:
                return "?0x" + Integer.toHexString(data);
            case 0x03:
                return str(raw >= 0 ? raw : data);
            case 0x04:
                return String.valueOf(Float.intBitsToFloat(data));
            case 0x05:
                return complex(data, false);
            case 0x06:
                return complex(data, true);
            case 0x10:
                return String.valueOf(data);
            case 0x11:
                return "0x" + Integer.toHexString(data);
            case 0x12:
                return data != 0 ? "true" : "false";
            case 0x1c:
            case 0x1d:
            case 0x1e:
            case 0x1f:
                return String.format("#%08x", data);
            default:
                return "0x" + Integer.toHexString(data);
        }
    }

    private static String complex(int v, boolean fraction) {
        float mant = (v & 0xffffff00) * (1.0f / (1 << 8));
        int radix = (v >> 4) & 3;
        float[] radixMul = {1f / (1 << 0), 1f / (1 << 7), 1f / (1 << 15), 1f / (1 << 23)};
        float val = mant * radixMul[radix];
        int unit = v & 0xf;
        String[] dim = {"px", "dip", "sp", "pt", "in", "mm"};
        String num = (val == (long) val) ? String.valueOf((long) val) : String.valueOf(val);
        if (fraction) return num + (unit == 0 ? "%" : "%p");
        return num + (unit < dim.length ? dim[unit] : "");
    }

    // ------------------------------------------------------------------ rendering

    private static void render(Node n, int depth, StringBuilder sb) {
        indent(sb, depth);
        sb.append('<').append(n.name);
        for (String[] ns : n.xmlns) {
            sb.append("\n");
            indent(sb, depth + 2);
            sb.append("xmlns:").append(ns[0]).append("=\"").append(esc(ns[1])).append('"');
        }
        for (String[] a : n.attrs) {
            sb.append("\n");
            indent(sb, depth + 2);
            sb.append(a[0]).append("=\"").append(esc(a[1])).append('"');
        }
        boolean hasBody = !n.children.isEmpty() || (n.text != null && !n.text.trim().isEmpty());
        if (!hasBody) {
            sb.append(" />\n");
            return;
        }
        sb.append(">\n");
        if (n.text != null && !n.text.trim().isEmpty()) {
            indent(sb, depth + 1);
            sb.append(esc(n.text.trim())).append('\n');
        }
        for (Node c : n.children) render(c, depth + 1, sb);
        indent(sb, depth);
        sb.append("</").append(n.name).append(">\n");
    }

    private static void indent(StringBuilder sb, int d) {
        for (int i = 0; i < d; i++) sb.append("    ");
    }

    private static String esc(String s) {
        StringBuilder o = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&': o.append("&amp;"); break;
                case '<': o.append("&lt;"); break;
                case '>': o.append("&gt;"); break;
                case '"': o.append("&quot;"); break;
                default: o.append(c);
            }
        }
        return o.toString();
    }
}
