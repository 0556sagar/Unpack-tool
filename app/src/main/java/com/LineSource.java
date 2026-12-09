package com.sagar.sourcepeek;

import com.sagar.sourcepeek.core.Hex;

import java.util.ArrayList;
import java.util.List;

/** Random-access source of text lines; lets huge dumps (hex) be generated lazily. */
interface LineSource {
    int count();

    String get(int i);

    final class ListSource implements LineSource {
        private final List<String> lines;

        ListSource(List<String> lines) {
            this.lines = lines;
        }

        static ListSource ofText(String text) {
            List<String> out = new ArrayList<>();
            int start = 0, n = text.length();
            while (start <= n) {
                int e = text.indexOf('\n', start);
                if (e < 0) e = n;
                int end = e;
                if (end > start && text.charAt(end - 1) == '\r') end--;
                out.add(text.substring(start, end));
                start = e + 1;
            }
            if (out.size() > 1 && out.get(out.size() - 1).isEmpty()) out.remove(out.size() - 1);
            return new ListSource(out);
        }

        @Override
        public int count() {
            return lines.size();
        }

        @Override
        public String get(int i) {
            return lines.get(i);
        }
    }

    final class HexSource implements LineSource {
        private final byte[] d;

        HexSource(byte[] d) {
            this.d = d;
        }

        @Override
        public int count() {
            return Hex.lineCount(d.length);
        }

        @Override
        public String get(int i) {
            return Hex.line(d, i);
        }
    }
}
