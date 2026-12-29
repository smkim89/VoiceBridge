package dev.voicebridge;

import java.io.*;
import java.security.*;
import java.nio.file.*;
import java.util.UUID;

final class Recording {
    static final int LIMIT = 4 * 1024 * 1024;
    static boolean valid(String id) {
        try { return id != null && UUID.fromString(id).toString().equals(id); }
        catch (IllegalArgumentException badId) { return false; }
    }

    static byte[] hash(File file) throws IOException {
        MessageDigest digest;
        try { digest = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[16384];
            for (int n; (n = in.read(buffer)) != -1;) digest.update(buffer, 0, n);
        }
        return digest.digest();
    }

    static boolean matches(File file, byte[] expected) throws IOException {
        return file.isFile() && file.length() > 0 && expected != null
                && MessageDigest.isEqual(hash(file), expected);
    }

    // Single writer. Publish only complete files on the same filesystem.
    static void save(File dest, InputStream in, byte[] expected, long time) throws IOException {
        File tmp = new File(dest.getPath() + ".part");
        try {
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buffer = new byte[16384];
                int size = 0;
                for (int n; (n = in.read(buffer)) != -1;) {
                    size += n;
                    if (size > LIMIT) throw new IOException("Oversized recording");
                    out.write(buffer, 0, n);
                }
                out.getFD().sync();
            }
            if (!matches(tmp, expected)) throw new IOException("Recording mismatch");
            tmp.setLastModified(time);
            Files.move(tmp.toPath(), dest.toPath(), StandardCopyOption.ATOMIC_MOVE);
        } finally { tmp.delete(); }
    }
}
