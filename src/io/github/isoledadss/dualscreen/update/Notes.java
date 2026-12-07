// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.update;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The release notes, read as the little Markdown they use: "## " headings, "- " items,
 * paragraphs, `code` and [links](https://...). Bold marks are dropped and anything else is
 * shown as written. Only https links become links; any other kind stays as plain text.
 */
public final class Notes {

    public static final int HEADING = 0;
    public static final int ITEM = 1;
    public static final int PARAGRAPH = 2;

    public static final int TEXT = 0;
    public static final int CODE = 1;
    public static final int LINK = 2;

    public static final class Span {
        public final int kind;
        public final String text;
        /** LINK only. */
        public final String url;

        Span(int kind, String text, String url) {
            this.kind = kind;
            this.text = text;
            this.url = url;
        }
    }

    public static final class Block {
        public final int kind;
        public final List<Span> spans;

        Block(int kind, List<Span> spans) {
            this.kind = kind;
            this.spans = Collections.unmodifiableList(spans);
        }

        /** The text without its marks, as it reads on screen. */
        public String plain() {
            StringBuilder sb = new StringBuilder();
            for (Span s : spans) {
                sb.append(s.text);
            }
            return sb.toString();
        }
    }

    private Notes() {
    }

    public static List<Block> parse(String markdown) {
        List<Block> blocks = new ArrayList<Block>();
        if (markdown == null) {
            return blocks;
        }
        String[] lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        int kind = -1;
        StringBuilder text = new StringBuilder();
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty()) {
                kind = flush(blocks, kind, text);
                continue;
            }
            if (line.startsWith("#")) {
                flush(blocks, kind, text);
                int level = 0;
                while (level < line.length() && line.charAt(level) == '#') {
                    level++;
                }
                text.append(line.substring(level).trim());
                kind = flush(blocks, HEADING, text);
            } else if (line.startsWith("- ") || line.startsWith("* ") || line.startsWith("+ ")) {
                flush(blocks, kind, text);
                kind = ITEM;
                text.append(line.substring(2).trim());
            } else if (kind == -1) {
                kind = PARAGRAPH;
                text.append(line);
            } else {
                // A line that goes on from the one above, in a paragraph or in an item.
                text.append(' ').append(line);
            }
        }
        flush(blocks, kind, text);
        return blocks;
    }

    /** Adds the block being read, if any; returns "no block". */
    private static int flush(List<Block> blocks, int kind, StringBuilder text) {
        if (kind != -1 && text.length() > 0) {
            blocks.add(new Block(kind, inline(text.toString())));
        }
        text.setLength(0);
        return -1;
    }

    static List<Span> inline(String s) {
        s = s.replace("**", "").replace("__", "");
        List<Span> spans = new ArrayList<Span>();
        StringBuilder plain = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '`') {
                int end = s.indexOf('`', i + 1);
                if (end > i + 1) {
                    addText(spans, plain);
                    spans.add(new Span(CODE, s.substring(i + 1, end), null));
                    i = end + 1;
                    continue;
                }
            } else if (c == '[') {
                int close = s.indexOf(']', i + 1);
                if (close > i + 1 && close + 1 < s.length() && s.charAt(close + 1) == '(') {
                    int paren = s.indexOf(')', close + 2);
                    if (paren > close + 2) {
                        String label = s.substring(i + 1, close);
                        String url = s.substring(close + 2, paren).trim();
                        addText(spans, plain);
                        if (isSafeLink(url)) {
                            spans.add(new Span(LINK, label, url));
                        } else {
                            spans.add(new Span(TEXT, label, null));
                        }
                        i = paren + 1;
                        continue;
                    }
                }
            }
            plain.append(c);
            i++;
        }
        addText(spans, plain);
        return spans;
    }

    static boolean isSafeLink(String url) {
        if (!url.startsWith("https://") || url.length() <= "https://".length()) {
            return false;
        }
        for (int i = 0; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c <= ' ' || c == '"' || c == '<' || c == '>' || c == '\\' || c > '~' && c < 0xa0) {
                return false;
            }
        }
        return true;
    }

    private static void addText(List<Span> spans, StringBuilder plain) {
        if (plain.length() > 0) {
            spans.add(new Span(TEXT, plain.toString(), null));
            plain.setLength(0);
        }
    }
}
