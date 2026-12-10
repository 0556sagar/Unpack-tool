package com.sagar.sourcepeek.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Regex based per-line syntax highlighter. Returns flat [start, end, type, ...] triples. */
public final class Highlighter {
    public static final int PLAIN = 0, XML = 1, SMALI = 2, SHELL = 3, REPORT = 4, JSON = 5, SYMBOLS = 6, JAVA = 7;

    // token types
    public static final int T_COMMENT = 1, T_STRING = 2, T_KEYWORD = 3, T_NUMBER = 4, T_VAR = 5, T_HEAD = 6, T_TYPE = 7,
            T_HIGH = 8, T_MEDIUM = 9, T_LOW = 10, T_INFO = 11;

    private static final Pattern P_SMALI = Pattern.compile(
            "(#.*)|(\"(?:[^\"\\\\]|\\\\.)*\")|(^\\s*\\.[a-z][\\w-]*)|(:[\\w]+)|(L[\\w/$]+;)|(\\b[vp]\\d+\\b)|(-?0x[0-9a-fA-F]+L?)|(^\\s+[a-z][\\w/-]*)");
    private static final Pattern P_SHELL = Pattern.compile(
            "((?<![\\w$\\\\])#.*)|(\"(?:[^\"\\\\]|\\\\.)*\"|'[^']*')|(\\$\\{[^}]*\\}|\\$[\\w@*#?!$-]+)"
                    + "|(\\b(?:if|then|else|elif|fi|for|while|until|do|done|case|esac|in|function|return|exit|break|continue|local|export|source|set|unset|shift|trap|eval|exec|echo|printf|test|read|cd|mkdir|rm|cp|mv|chmod|chown|su|mount|umount|sleep)\\b)|(\\b\\d+\\b)");
    private static final Pattern P_XML = Pattern.compile(
            "(<!--.*?-->)|(\"[^\"]*\")|(</?[\\w:.-]+)|(\\s[\\w:.-]+(?==))|(\\?>|/?>)");
    private static final Pattern P_JSON = Pattern.compile(
            "(\"(?:[^\"\\\\]|\\\\.)*\")|(\\b(?:true|false|null)\\b)|(-?\\b\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?\\b)");
    private static final Pattern P_REPORT = Pattern.compile(
            "(^==.*==$)|(\\[HIGH\\s*\\])|(\\[MEDIUM\\s*\\])|(\\[LOW\\s*\\])|(\\[INFO\\s*\\])");
    private static final Pattern P_SYMBOLS = Pattern.compile(
            "(^==.*==$)|(\\b(?:FUNC|OBJECT|NOTYPE|TLS|IFUNC)\\b)|(\\b(?:GLOBAL|WEAK|LOCAL)\\b)|(\\(undefined\\))|(\\[\\.symtab\\])");

    private static final Pattern P_JAVA = Pattern.compile(
            "(//.*|/\\*.*?\\*/|^\\s*\\*.*)|(\"(?:[^\"\\\\]|\\\\.)*\"|'(?:[^'\\\\]|\\\\.)')|(@\\w+)"
                    + "|(\\b(?:abstract|assert|boolean|break|byte|case|catch|char|class|continue|default|do|double|else|enum|extends|final|finally|float|for|if|implements|import|instanceof|int|interface|long|native|new|package|private|protected|public|return|short|static|super|switch|synchronized|this|throw|throws|transient|try|void|volatile|while|null|true|false)\\b)"
                    + "|(\\b\\d[\\dxXa-fA-FL._]*\\b)|(\\b[A-Z][A-Za-z0-9_]*\\b)");

    private Highlighter() {}

    public static String langName(int lang) {
        switch (lang) {
            case XML: return "XML";
            case SMALI: return "Smali";
            case SHELL: return "Shell";
            case JSON: return "JSON";
            case JAVA: return "Java";
            case REPORT: return "Report";
            case SYMBOLS: return "Symbols";
            default: return "Text";
        }
    }

    public static int[] tokens(String line, int lang) {
        if (lang == PLAIN || line.length() > 2000) return new int[0];
        Pattern p;
        switch (lang) {
            case SMALI: p = P_SMALI; break;
            case SHELL: p = P_SHELL; break;
            case XML: p = P_XML; break;
            case JSON: p = P_JSON; break;
            case REPORT: p = P_REPORT; break;
            case SYMBOLS: p = P_SYMBOLS; break;
            case JAVA: p = P_JAVA; break;
            default: return new int[0];
        }
        List<Integer> out = new ArrayList<>();
        Matcher m = p.matcher(line);
        while (m.find()) {
            for (int g = 1; g <= m.groupCount(); g++) {
                if (m.start(g) >= 0) {
                    int type = typeFor(lang, g);
                    if (type != 0) {
                        out.add(m.start(g));
                        out.add(m.end(g));
                        out.add(type);
                    }
                    break;
                }
            }
        }
        int[] r = new int[out.size()];
        for (int i = 0; i < r.length; i++) r[i] = out.get(i);
        return r;
    }

    private static int typeFor(int lang, int g) {
        switch (lang) {
            case SMALI:
                return new int[]{0, T_COMMENT, T_STRING, T_HEAD, T_HEAD, T_TYPE, T_VAR, T_NUMBER, T_KEYWORD}[g];
            case SHELL:
                return new int[]{0, T_COMMENT, T_STRING, T_VAR, T_KEYWORD, T_NUMBER}[g];
            case XML:
                return new int[]{0, T_COMMENT, T_STRING, T_KEYWORD, T_VAR, T_INFO}[g];
            case JSON:
                return new int[]{0, T_STRING, T_KEYWORD, T_NUMBER}[g];
            case REPORT:
                return new int[]{0, T_HEAD, T_HIGH, T_MEDIUM, T_LOW, T_INFO}[g];
            case SYMBOLS:
                return new int[]{0, T_HEAD, T_KEYWORD, T_TYPE, T_LOW, T_INFO}[g];
            case JAVA:
                return new int[]{0, T_COMMENT, T_STRING, T_VAR, T_KEYWORD, T_NUMBER, T_TYPE}[g];
            default:
                return 0;
        }
    }

    /** Picks a language from a file name. */
    public static int langFor(String name) {
        String n = name.toLowerCase();
        if (n.endsWith(".xml") || n.endsWith(".html") || n.endsWith(".htm") || n.endsWith(".svg") || n.endsWith(".plist")) return XML;
        if (n.endsWith(".sh") || n.endsWith(".rc") || n.endsWith(".bash") || n.endsWith(".mk") || n.contains("service") && n.endsWith(".d")
                || n.equals("update-binary") || n.endsWith("updater-script") || n.endsWith(".prop")) return SHELL;
        if (n.endsWith(".smali")) return SMALI;
        if (n.endsWith(".java") || n.endsWith(".kt")) return JAVA;
        if (n.endsWith(".json")) return JSON;
        return PLAIN;
    }
}
