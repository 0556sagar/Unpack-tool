package com.sagar.sourcepeek.core;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Parser for ELF binaries / shared objects: headers, sections, segments, symbols, dynamic info. */
public final class Elf {
    public static final class Section {
        public String name;
        public int type, flags, link, info;
        public long addr, off, size, entsize;
    }

    public static final class Segment {
        public int type, flags;
        public long off, vaddr, filesz, memsz, align;
    }

    public static final class Symbol {
        public String name;
        public int type, bind, shndx;
        public long value, size;
        public boolean dynamic;

        public boolean isImport() {
            return shndx == 0 && name != null && !name.isEmpty();
        }
    }

    public final byte[] b;
    public final boolean is64, little;
    public int type, machine;
    public long entry, phoff, shoff;
    public int phnum, shnum, shstrndx, flagsHdr;
    public final List<Section> sections = new ArrayList<>();
    public final List<Segment> segments = new ArrayList<>();
    public final List<Symbol> symbols = new ArrayList<>();
    public final List<String> needed = new ArrayList<>();
    public String soname, rpath, runpath, interp;

    public static boolean isElf(byte[] d) {
        return d != null && d.length > 20 && d[0] == 0x7f && d[1] == 'E' && d[2] == 'L' && d[3] == 'F';
    }

    public Elf(byte[] data) throws IOException {
        if (!isElf(data)) throw new IOException("not an ELF file");
        b = data;
        is64 = b[4] == 2;
        little = b[5] != 2;
        type = u16(16);
        machine = u16(18);
        if (is64) {
            entry = u64(24);
            phoff = u64(32);
            shoff = u64(40);
            flagsHdr = u32(48);
            phnum = u16(56);
            shnum = u16(60);
            shstrndx = u16(62);
        } else {
            entry = u32l(24);
            phoff = u32l(28);
            shoff = u32l(32);
            flagsHdr = u32(36);
            phnum = u16(44);
            shnum = u16(48);
            shstrndx = u16(50);
        }
        try {
            readSegments();
            readSections();
            readSymbols();
            readDynamic();
        } catch (RuntimeException e) {
            // truncated / stripped-section files: keep whatever was parsed
        }
    }

    // ---- readers honouring endianness
    private int u16(long o) {
        int i = (int) o;
        if (i < 0 || i + 2 > b.length) throw new ArrayIndexOutOfBoundsException();
        return little ? (b[i] & 0xff) | ((b[i + 1] & 0xff) << 8) : ((b[i] & 0xff) << 8) | (b[i + 1] & 0xff);
    }

    private int u32(long o) {
        int i = (int) o;
        if (i < 0 || i + 4 > b.length) throw new ArrayIndexOutOfBoundsException();
        if (little) return (b[i] & 0xff) | ((b[i + 1] & 0xff) << 8) | ((b[i + 2] & 0xff) << 16) | ((b[i + 3] & 0xff) << 24);
        return ((b[i] & 0xff) << 24) | ((b[i + 1] & 0xff) << 16) | ((b[i + 2] & 0xff) << 8) | (b[i + 3] & 0xff);
    }

    private long u32l(long o) {
        return u32(o) & 0xffffffffL;
    }

    private long u64(long o) {
        long lo = u32l(little ? o : o + 4), hi = u32l(little ? o + 4 : o);
        return (hi << 32) | lo;
    }

    private String cstr(long off) {
        int i = (int) off;
        if (i < 0 || i >= b.length) return "";
        int e = i;
        while (e < b.length && b[e] != 0) e++;
        return new String(b, i, e - i, java.nio.charset.StandardCharsets.UTF_8);
    }

    private void readSegments() {
        for (int i = 0; i < phnum; i++) {
            long o = phoff + (long) i * (is64 ? 56 : 32);
            Segment s = new Segment();
            s.type = u32(o);
            if (is64) {
                s.flags = u32(o + 4);
                s.off = u64(o + 8);
                s.vaddr = u64(o + 16);
                s.filesz = u64(o + 32);
                s.memsz = u64(o + 40);
                s.align = u64(o + 48);
            } else {
                s.off = u32l(o + 4);
                s.vaddr = u32l(o + 8);
                s.filesz = u32l(o + 16);
                s.memsz = u32l(o + 20);
                s.flags = u32(o + 24);
                s.align = u32l(o + 28);
            }
            segments.add(s);
            if (s.type == 3 && s.off + s.filesz <= b.length) interp = cstr(s.off);
        }
    }

    private void readSections() {
        if (shoff == 0 || shnum == 0) return;
        List<long[]> raw = new ArrayList<>();
        for (int i = 0; i < shnum; i++) {
            long o = shoff + (long) i * (is64 ? 64 : 40);
            Section s = new Section();
            long nameIdx = u32l(o);
            s.type = u32(o + 4);
            if (is64) {
                s.flags = (int) u64(o + 8);
                s.addr = u64(o + 16);
                s.off = u64(o + 24);
                s.size = u64(o + 32);
                s.link = u32(o + 40);
                s.info = u32(o + 44);
                s.entsize = u64(o + 56);
            } else {
                s.flags = u32(o + 8);
                s.addr = u32l(o + 12);
                s.off = u32l(o + 16);
                s.size = u32l(o + 20);
                s.link = u32(o + 24);
                s.info = u32(o + 28);
                s.entsize = u32l(o + 36);
            }
            sections.add(s);
            raw.add(new long[]{nameIdx});
        }
        if (shstrndx > 0 && shstrndx < sections.size()) {
            long strOff = sections.get(shstrndx).off;
            for (int i = 0; i < sections.size(); i++) sections.get(i).name = cstr(strOff + raw.get(i)[0]);
        }
    }

    private void readSymbols() {
        for (Section s : sections) {
            if ((s.type != 2 && s.type != 11) || s.link <= 0 || s.link >= sections.size()) continue; // SYMTAB / DYNSYM
            long strOff = sections.get(s.link).off;
            int ent = is64 ? 24 : 16;
            long n = s.size / ent;
            for (long i = 1; i < n && i < 400000; i++) {
                long o = s.off + i * ent;
                Symbol y = new Symbol();
                y.dynamic = s.type == 11;
                if (is64) {
                    y.name = cstr(strOff + u32l(o));
                    int info = b[(int) o + 4] & 0xff;
                    y.type = info & 0xf;
                    y.bind = info >> 4;
                    y.shndx = u16(o + 6);
                    y.value = u64(o + 8);
                    y.size = u64(o + 16);
                } else {
                    y.name = cstr(strOff + u32l(o));
                    y.value = u32l(o + 4);
                    y.size = u32l(o + 8);
                    int info = b[(int) o + 12] & 0xff;
                    y.type = info & 0xf;
                    y.bind = info >> 4;
                    y.shndx = u16(o + 14);
                }
                symbols.add(y);
            }
        }
    }

    private void readDynamic() {
        for (Section s : sections) {
            if (s.type != 6 || s.link <= 0 || s.link >= sections.size()) continue; // SHT_DYNAMIC
            long strOff = sections.get(s.link).off;
            int ent = is64 ? 16 : 8;
            for (long o = s.off; o + ent <= s.off + s.size; o += ent) {
                long tag = is64 ? u64(o) : u32(o);
                long val = is64 ? u64(o + 8) : u32l(o + 4);
                if (tag == 0) break;
                if (tag == 1) needed.add(cstr(strOff + val));
                else if (tag == 14) soname = cstr(strOff + val);
                else if (tag == 15) rpath = cstr(strOff + val);
                else if (tag == 29) runpath = cstr(strOff + val);
            }
        }
    }

    // ------------------------------------------------------------ names
    public String machineName() {
        switch (machine) {
            case 3: return "x86 (i386)";
            case 8: return "MIPS";
            case 40: return "ARM (32-bit)";
            case 62: return "x86-64";
            case 183: return "AArch64 (ARM64)";
            case 243: return "RISC-V";
            default: return "machine " + machine;
        }
    }

    public String typeName() {
        switch (type) {
            case 1: return "REL (relocatable)";
            case 2: return "EXEC (executable)";
            case 3: return "DYN (shared object / PIE)";
            case 4: return "CORE";
            default: return "type " + type;
        }
    }

    static String segType(int t) {
        switch (t) {
            case 0: return "NULL";
            case 1: return "LOAD";
            case 2: return "DYNAMIC";
            case 3: return "INTERP";
            case 4: return "NOTE";
            case 6: return "PHDR";
            case 7: return "TLS";
            case 0x6474e550: return "GNU_EH_FRAME";
            case 0x6474e551: return "GNU_STACK";
            case 0x6474e552: return "GNU_RELRO";
            case 0x6474e553: return "GNU_PROPERTY";
            default: return "0x" + Integer.toHexString(t);
        }
    }

    static String secType(int t) {
        switch (t) {
            case 0: return "NULL";
            case 1: return "PROGBITS";
            case 2: return "SYMTAB";
            case 3: return "STRTAB";
            case 4: return "RELA";
            case 5: return "HASH";
            case 6: return "DYNAMIC";
            case 7: return "NOTE";
            case 8: return "NOBITS";
            case 9: return "REL";
            case 11: return "DYNSYM";
            case 14: return "INIT_ARRAY";
            case 15: return "FINI_ARRAY";
            case 0x6ffffff6: return "GNU_HASH";
            case 0x6fffffff: return "VERSYM";
            case 0x6ffffffe: return "VERNEED";
            default: return "0x" + Integer.toHexString(t);
        }
    }

    static String symType(int t) {
        switch (t) {
            case 0: return "NOTYPE";
            case 1: return "OBJECT";
            case 2: return "FUNC";
            case 3: return "SECTION";
            case 4: return "FILE";
            case 6: return "TLS";
            case 10: return "IFUNC";
            default: return String.valueOf(t);
        }
    }

    static String bindName(int t) {
        return t == 0 ? "LOCAL" : t == 1 ? "GLOBAL" : t == 2 ? "WEAK" : String.valueOf(t);
    }

    private boolean hasImport(String n) {
        for (Symbol s : symbols) if (s.isImport() && s.name.equals(n)) return true;
        return false;
    }

    private Segment seg(int t) {
        for (Segment s : segments) if (s.type == t) return s;
        return null;
    }

    // ------------------------------------------------------------ reports
    public List<String> infoLines() {
        List<String> o = new ArrayList<>();
        o.add("File size      : " + String.format("%,d", b.length) + " bytes");
        o.add("Class          : " + (is64 ? "ELF64" : "ELF32") + ", " + (little ? "little" : "big") + "-endian");
        o.add("Type           : " + typeName());
        o.add("Architecture   : " + machineName());
        o.add("Entry point    : 0x" + Long.toHexString(entry));
        o.add("SONAME         : " + (soname == null ? "(none)" : soname));
        o.add("Interpreter    : " + (interp == null ? "(none)" : interp));
        if (rpath != null) o.add("RPATH          : " + rpath);
        if (runpath != null) o.add("RUNPATH        : " + runpath);
        boolean hasSymtab = false;
        for (Section s : sections) if (s.type == 2) hasSymtab = true;
        o.add("Symbols        : " + (hasSymtab ? ".symtab present (not stripped)" : "stripped (no .symtab)"));
        o.add("");
        o.add("Hardening");
        Segment stack = seg(0x6474e551);
        o.add("  NX stack     : " + (stack == null ? "unknown" : (stack.flags & 1) == 0 ? "enabled" : "DISABLED (executable stack)"));
        o.add("  RELRO        : " + (seg(0x6474e552) != null ? "present" : "missing"));
        o.add("  Stack canary : " + (hasImport("__stack_chk_fail") ? "used" : "not detected"));
        o.add("  PIE          : " + (type == 3 ? "yes" : "no"));
        o.add("  FORTIFY      : " + (anyImportContains("_chk") ? "used" : "not detected"));
        o.add("");
        o.add("Needed libraries (" + needed.size() + ")");
        for (String n : needed) o.add("  " + n);
        o.add("");
        int exp = 0, imp = 0;
        boolean jni = false;
        for (Symbol s : symbols) {
            if (!s.dynamic) continue;
            if (s.isImport()) imp++;
            else if (s.shndx != 0 && s.name != null && !s.name.isEmpty()) {
                exp++;
                if (s.name.equals("JNI_OnLoad")) jni = true;
            }
        }
        o.add("Dynamic exports : " + exp);
        o.add("Dynamic imports : " + imp);
        o.add("JNI_OnLoad      : " + (jni ? "present" : "absent"));
        int jniCount = 0;
        for (Symbol s : symbols) if (s.name != null && s.name.startsWith("Java_") && !s.isImport()) jniCount++;
        o.add("JNI functions   : " + jniCount + " (Java_*)");
        return o;
    }

    private boolean anyImportContains(String t) {
        for (Symbol s : symbols) if (s.isImport() && s.name.endsWith(t)) return true;
        return false;
    }

    public List<String> sectionLines() {
        List<String> o = new ArrayList<>();
        o.add(String.format("%-3s %-22s %-11s %-10s %-10s %-9s %s", "#", "Name", "Type", "Addr", "Offset", "Size", "Flags"));
        for (int i = 0; i < sections.size(); i++) {
            Section s = sections.get(i);
            String fl = ((s.flags & 2) != 0 ? "A" : "-") + ((s.flags & 1) != 0 ? "W" : "-") + ((s.flags & 4) != 0 ? "X" : "-");
            o.add(String.format("%-3d %-22s %-11s %-10s %-10s %-9d %s", i, s.name == null ? "" : s.name, secType(s.type),
                    Long.toHexString(s.addr), Long.toHexString(s.off), s.size, fl));
        }
        if (sections.isEmpty()) o.add("(no section headers: stripped or packed file)");
        return o;
    }

    public List<String> segmentLines() {
        List<String> o = new ArrayList<>();
        o.add(String.format("%-14s %-10s %-10s %-9s %-9s %s", "Type", "Offset", "VirtAddr", "FileSz", "MemSz", "Flags"));
        for (Segment s : segments) {
            String fl = ((s.flags & 4) != 0 ? "R" : "-") + ((s.flags & 2) != 0 ? "W" : "-") + ((s.flags & 1) != 0 ? "X" : "-");
            o.add(String.format("%-14s %-10s %-10s %-9d %-9d %s", segType(s.type), Long.toHexString(s.off),
                    Long.toHexString(s.vaddr), s.filesz, s.memsz, fl));
        }
        return o;
    }

    /** Symbol table listing; imports first, then exports/definitions. */
    public List<String> symbolLines() {
        List<String> imports = new ArrayList<>(), defined = new ArrayList<>();
        for (Symbol s : symbols) {
            if (s.name == null || s.name.isEmpty()) continue;
            if (!s.dynamic && s.isImport()) continue; // already listed from .dynsym
            String line = String.format("%-16s %-7s %-6s %6d  %s%s", s.isImport() ? "(undefined)" : "0x" + Long.toHexString(s.value),
                    symType(s.type), bindName(s.bind), s.size, s.name, s.dynamic ? "" : "   [.symtab]");
            if (s.isImport()) imports.add(line);
            else defined.add(line);
        }
        List<String> o = new ArrayList<>();
        o.add("== Imported symbols (" + imports.size() + ") ==");
        o.addAll(imports);
        o.add("");
        o.add("== Defined / exported symbols (" + defined.size() + ") ==");
        o.addAll(defined);
        return o;
    }

    public List<String> importNames() {
        List<String> r = new ArrayList<>();
        for (Symbol s : symbols) if (s.isImport() && s.dynamic) r.add(s.name);
        return r;
    }
}
