package com.kathastudio.app;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Saves and restores the character memory (database, faces, backgrounds, shots) as one zip. */
final class Backup {
    static void export(Context c, Uri target) throws IOException {
        Db.reset();
        try (OutputStream raw = c.getContentResolver().openOutputStream(target)) {
            if (raw == null) throw new IOException("The backup file could not be created");
            try (ZipOutputStream zip = new ZipOutputStream(raw)) {
                add(zip, c.getDatabasePath("memory.db"), "memory.db");
                for (String folder : new String[]{"faces", "backgrounds", "shots"}) {
                    File[] files = Files2.dir(c, folder).listFiles();
                    if (files != null) for (File f : files) add(zip, f, folder + "/" + f.getName());
                }
            }
        }
    }

    private static void add(ZipOutputStream zip, File f, String name) throws IOException {
        if (!f.exists()) return;
        zip.putNextEntry(new ZipEntry(name));
        try (InputStream in = new FileInputStream(f)) {
            Files2.copy(in, zip);
        }
        zip.closeEntry();
    }

    static void restore(Context c, Uri source) throws IOException {
        Db.reset();
        int count = 0;
        try (InputStream raw = c.getContentResolver().openInputStream(source)) {
            if (raw == null) throw new IOException("The file could not be opened");
            ZipInputStream zip = new ZipInputStream(raw);
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                String n = e.getName();
                File out;
                // Only the exact names a backup contains, so no path can escape app storage.
                if (n.equals("memory.db")) out = c.getDatabasePath("memory.db");
                else if (n.matches("(faces|backgrounds|shots)/[0-9_]+\\.(png|jpg)")) out = new File(c.getFilesDir(), n);
                else continue;
                out.getParentFile().mkdirs();
                if (n.equals("memory.db")) new File(out.getPath() + "-journal").delete();
                try (OutputStream o = new FileOutputStream(out)) {
                    Files2.copy(zip, o);
                }
                count++;
            }
        }
        if (count == 0) throw new IOException("This is not a backup file");
    }
}
