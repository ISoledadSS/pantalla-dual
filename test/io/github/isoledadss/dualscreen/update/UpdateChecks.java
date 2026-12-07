// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.update;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.List;
import java.util.Random;

/** Checks of actualizacion.txt, of tools/actualizacion.sh and of the notes; called from SelfTest. */
public final class UpdateChecks {

    public interface Check {
        void check(boolean condition, String what);
    }

    private static final String HASH = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    private UpdateChecks() {
    }

    public static void run(Check c) throws Exception {
        manifest(c);
        rejected(c);
        script(c);
        notes(c);
    }

    private static String sample(String version, String extra) {
        return "version=" + version + "\ncode=7\ntag=v" + version + "\napk=PantallaDual-v" + version + ".apk\n"
                + "size=2585752\nsha256=" + HASH + "\nminsdk=24\n" + extra + "\n## Qué trae\n\n- Algo nuevo.\n";
    }

    private static void manifest(Check c) {
        UpdateInfo u = UpdateInfo.parse(sample("0.7", ""));
        c.check(u.version.equals("0.7") && u.code == 7 && u.tag.equals("v0.7"), "actualizacion.txt: versión");
        c.check(u.apk.equals("PantallaDual-v0.7.apk") && u.size == 2585752 && u.sha256.equals(HASH),
                "actualizacion.txt: APK, tamaño y SHA-256");
        c.check(u.apkUrl().equals("https://github.com/ISoledadSS/pantalla-dual/releases/download/v0.7/PantallaDual-v0.7.apk"),
                "actualizacion.txt: dirección del APK de esa versión");
        c.check(u.notes.equals("## Qué trae\n\n- Algo nuevo."), "actualizacion.txt: notas después de la línea en blanco");
        c.check(u.isNewerThan(6) && !u.isNewerThan(7) && !u.isNewerThan(8), "actualizacion.txt: más nueva por versionCode");
        c.check(u.fits(24) && u.fits(34) && !u.fits(23), "actualizacion.txt: minSdk");

        UpdateInfo crlf = UpdateInfo.parse(sample("1.0.1", "").replace("\n", "\r\n"));
        c.check(crlf.version.equals("1.0.1") && crlf.notes.startsWith("## Qué trae"), "actualizacion.txt: CRLF y tres números");
        UpdateInfo upper = UpdateInfo.parse(sample("0.7", "").replace(HASH, HASH.toUpperCase()));
        c.check(upper.sha256.equals(HASH), "actualizacion.txt: SHA-256 en mayúsculas");
        UpdateInfo extra = UpdateInfo.parse(sample("0.7", "canal=estable\n"));
        c.check(extra.code == 7, "actualizacion.txt: campos nuevos se ignoran");
        UpdateInfo bare = UpdateInfo.parse("version=0.7\ncode=7\ntag=v0.7\napk=PantallaDual-v0.7.apk\nsize=1\nsha256="
                + HASH + "\nminsdk=24");
        c.check(bare.notes.isEmpty(), "actualizacion.txt: sin notas");
    }

    private static void rejected(Check c) {
        String good = sample("0.7", "");
        String[][] bad = {
                {good.replace("code=7\n", ""), "sin versionCode"},
                {good.replace("tag=v0.7", "tag=v0.8"), "etiqueta de otra versión"},
                {good.replace("apk=PantallaDual-v0.7.apk", "apk=../../otra.apk"), "nombre de APK ajeno"},
                {good.replace("version=0.7", "version=0.7/../x"), "versión con ruta"},
                {good.replace(HASH, HASH.substring(1)), "SHA-256 corto"},
                {good.replace(HASH, HASH.replace('0', 'g')), "SHA-256 que no es hexadecimal"},
                {good.replace("size=2585752", "size=0"), "tamaño cero"},
                {good.replace("size=2585752", "size=999999999"), "tamaño enorme"},
                {good.replace("code=7", "code=-7"), "versionCode negativo"},
                {good.replace("code=7", "code=siete"), "versionCode que no es número"},
                {good.replace("minsdk=24", "minsdk=24\nminsdk=21"), "campo repetido"},
                {"<html>Not Found</html>", "una página en lugar del archivo"},
                {"", "archivo vacío"},
        };
        for (String[] b : bad) {
            boolean refused;
            try {
                UpdateInfo.parse(b[0]);
                refused = false;
            } catch (IllegalArgumentException e) {
                refused = e.getMessage() != null && !e.getMessage().isEmpty();
            }
            c.check(refused, "actualizacion.txt rechaza: " + b[1]);
        }
    }

    /** tools/actualizacion.sh writes what UpdateInfo reads, for the version in AndroidManifest.xml. */
    private static void script(Check c) throws Exception {
        File tool = new File("tools/actualizacion.sh");
        File manifest = new File("AndroidManifest.xml");
        if (!tool.isFile() || !manifest.isFile()) {
            System.out.println("(sin tools/actualizacion.sh en esta carpeta: se salta esa prueba)");
            return;
        }
        String xml = new String(Files.readAllBytes(manifest.toPath()), StandardCharsets.UTF_8);
        String version = attribute(xml, "versionName");
        int code = Integer.parseInt(attribute(xml, "versionCode"));
        File dir = Files.createTempDirectory("actualizacion").toFile();
        File apk = new File(dir, "PantallaDual-v" + version + ".apk");
        byte[] data = new byte[123457];
        new Random(7).nextBytes(data);
        FileOutputStream out = new FileOutputStream(apk);
        try {
            out.write(data);
        } finally {
            out.close();
        }
        Process p = new ProcessBuilder("bash", tool.getPath(), apk.getPath(), "v" + version).start();
        String text = new String(readAll(p.getInputStream()), StandardCharsets.UTF_8);
        String errors = new String(readAll(p.getErrorStream()), StandardCharsets.UTF_8);
        c.check(p.waitFor() == 0, "tools/actualizacion.sh termina bien: " + errors.trim());
        UpdateInfo u = UpdateInfo.parse(text);
        c.check(u.version.equals(version) && u.code == code && u.size == data.length,
                "tools/actualizacion.sh: versión, versionCode y tamaño");
        c.check(u.sha256.equals(hex(MessageDigest.getInstance("SHA-256").digest(data))),
                "tools/actualizacion.sh: SHA-256 del APK");
        File notes = new File("notas/v" + version + ".md");
        if (notes.isFile()) {
            String expected = new String(Files.readAllBytes(notes.toPath()), StandardCharsets.UTF_8).trim();
            c.check(u.notes.equals(expected), "tools/actualizacion.sh: notas de la versión");
        }

        Process wrong = new ProcessBuilder("bash", tool.getPath(), apk.getPath(), "v99.0").start();
        readAll(wrong.getInputStream());
        readAll(wrong.getErrorStream());
        c.check(wrong.waitFor() != 0, "tools/actualizacion.sh rechaza una versión distinta a la del manifiesto");
        //noinspection ResultOfMethodCallIgnored
        apk.delete();
        //noinspection ResultOfMethodCallIgnored
        dir.delete();
    }

    private static void notes(Check c) {
        List<Notes.Block> blocks = Notes.parse("Primera línea\nsigue aquí.\n\n## Qué trae\n\n"
                + "- Uno con `código` y [ayuda](https://github.com/ISoledadSS/pantalla-dual/blob/main/FAQ.md#cómo-conecto-sin-cable).\n"
                + "  y una segunda línea.\n- Dos con **negritas** y [raro](javascript:alert).\n\nFin con [http](http://x.y).");
        c.check(blocks.size() == 5, "notas: cinco bloques (" + blocks.size() + ")");
        c.check(blocks.get(0).kind == Notes.PARAGRAPH && blocks.get(0).plain().equals("Primera línea sigue aquí."),
                "notas: párrafo de varias líneas");
        c.check(blocks.get(1).kind == Notes.HEADING && blocks.get(1).plain().equals("Qué trae"), "notas: encabezado");
        Notes.Block one = blocks.get(2);
        c.check(one.kind == Notes.ITEM && one.plain().equals("Uno con código y ayuda. y una segunda línea."),
                "notas: viñeta con su continuación");
        boolean code = false;
        boolean link = false;
        for (Notes.Span s : one.spans) {
            code |= s.kind == Notes.CODE && s.text.equals("código");
            link |= s.kind == Notes.LINK && s.text.equals("ayuda") && s.url.endsWith("#cómo-conecto-sin-cable");
        }
        c.check(code && link, "notas: código y enlace https");
        Notes.Block two = blocks.get(3);
        boolean unsafe = false;
        for (Notes.Span s : two.spans) {
            unsafe |= s.kind == Notes.LINK;
        }
        c.check(!unsafe && two.plain().equals("Dos con negritas y raro."), "notas: sin negritas y sin enlaces javascript:");
        boolean http = false;
        for (Notes.Span s : blocks.get(4).spans) {
            http |= s.kind == Notes.LINK;
        }
        c.check(!http && blocks.get(4).plain().equals("Fin con http."), "notas: un enlace http queda como texto");
        c.check(Notes.isSafeLink("https://github.com/x") && !Notes.isSafeLink("https://")
                && !Notes.isSafeLink("https://a b") && !Notes.isSafeLink("file:///sdcard"), "notas: enlaces aceptados");
        c.check(Notes.parse(null).isEmpty() && Notes.parse("\n\n").isEmpty(), "notas: vacías");
    }

    private static String attribute(String xml, String name) {
        int i = xml.indexOf("android:" + name + "=\"");
        int start = i + name.length() + 10;
        return xml.substring(start, xml.indexOf('"', start));
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n;
        while ((n = in.read(buffer)) >= 0) {
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
