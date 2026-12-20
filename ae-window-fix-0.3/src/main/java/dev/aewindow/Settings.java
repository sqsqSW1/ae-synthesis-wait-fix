package dev.aewindow;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public record Settings(boolean enabled, int nodesPerTick, long jobNanos, long serverNanos,
                       int maxDistance, boolean preferLong, boolean itemHints, boolean trace) {
    private static final Settings OFF = new Settings(false, 0, 0, 0, 0, false, false, false);
    public static volatile Settings current = bootstrap();

    private static Settings bootstrap() {
        try {
            return read(new Properties());
        } catch (IllegalArgumentException badOption) {
            // Config installation logs the offending option. Never fail class loading.
            return OFF;
        }
    }

    public static void install(Path directory) {
        Path file = directory.resolve("aewindowfix.properties");
        Properties properties = new Properties();
        try {
            if (Files.notExists(file)) {
                Files.createDirectories(directory);
                try (InputStream source = Settings.class.getResourceAsStream("/aewindowfix-default.properties")) {
                    if (source == null) throw new IOException("missing defaults");
                    Files.copy(source, file);
                }
            }
            try (InputStream in = Files.newInputStream(file)) { properties.load(in); }
            current = read(properties);
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("[AEWindow] cannot read config, using original scheduling: " + e);
            current = OFF;
        }
        System.out.println("[AEWindow] 0.3.0 " + current);
    }

    public static Settings read(Properties p) {
        return new Settings(flag(p, "enabled", true), number(p, "nodesPerTick", 192, 8, 1024),
                number(p, "jobMicros", 220, 25, 1000) * 1000L,
                number(p, "serverMicros", 900, 50, 5000) * 1000L,
                number(p, "maxDistance", 4096, 16, 16384),
                flag(p, "preferLong", true), flag(p, "itemHints", true), flag(p, "trace", false));
    }

    private static String value(Properties p, String key, String fallback) {
        return System.getProperty("aewindow." + key, p.getProperty(key, fallback)).trim();
    }
    private static boolean flag(Properties p, String key, boolean fallback) {
        String input = value(p, key, Boolean.toString(fallback));
        if (input.equalsIgnoreCase("true")) return true;
        if (input.equalsIgnoreCase("false")) return false;
        throw new IllegalArgumentException("Bad boolean " + key);
    }
    private static int number(Properties p, String key, int fallback, int min, int max) {
        int n = Integer.parseInt(value(p, key, Integer.toString(fallback)));
        return Math.max(min, Math.min(max, n));
    }
}
