package dev.voicebridge;

import java.io.File;
import java.util.*;
import java.util.function.Predicate;

final class MailBatch {
    static final long CAP = 15_000_000L;

    static List<List<File>> plan(File inbox, String clip, long after, long until, Predicate<String> skip) {
        File[] files = inbox.listFiles(f -> f.isFile() && f.getName().endsWith(".m4a"));
        List<List<File>> batches = new ArrayList<>();
        if (files == null) return batches;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified).thenComparing(File::getName));
        long size = 0;
        List<File> part = null;
        for (File file : files) {
            String name = file.getName();
            if (!Recording.valid(name.substring(0, name.length() - 4))) continue;
            if (clip != null ? !clip.equals(name) : file.lastModified() <= after || file.lastModified() > until) continue;
            if (skip.test(name) || file.length() <= 0 || file.length() > Recording.LIMIT) continue;
            if (part == null || size + file.length() > CAP) {
                part = new ArrayList<>();
                batches.add(part);
                size = 0;
            }
            part.add(file);
            size += file.length();
        }
        return batches;
    }
}
