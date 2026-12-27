package com.mesutpiskin.keycloak.auth.email.ds.login;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Seven-day same-window averages rebuilt from {@code keycloak.login-stats.log}
 * hourly lines. Missing history leaves the averages empty so rules D–F stay quiet.
 */
public final class DsLoginBaseline {

    public record Sample(
            Instant ts,
            String window,
            String scope,
            String name,
            int success,
            int user,
            int system,
            int config) {
    }

    /** Seven days back, plus the longest window, with a day to spare. */
    private static final Duration KEEP = Duration.ofDays(9);

    private final List<Sample> samples = new ArrayList<>();

    public synchronized void load(Path logFile) {
        samples.clear();
        if (logFile == null) {
            return;
        }
        readFile(logFile);
        Path dir = logFile.getParent();
        String fileName = logFile.getFileName() == null ? "" : logFile.getFileName().toString();
        if (dir == null || fileName.isBlank() || !Files.isDirectory(dir)) {
            return;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, fileName + ".*")) {
            for (Path rotated : stream) {
                readFile(rotated);
            }
        } catch (IOException ignored) {
            // A missing directory is normal on first boot.
        }
    }

    public synchronized void add(Sample sample) {
        if (sample != null && "1h".equals(sample.window())) {
            samples.add(sample);
        }
    }

    public synchronized void dropOld(Instant now) {
        Instant oldest = now.minus(KEEP);
        samples.removeIf(sample -> sample.ts().isBefore(oldest));
    }

    public synchronized boolean hasHistory() {
        return !samples.isEmpty();
    }

    /**
     * The average over the days that have rollups. An hour gets a line for a
     * provider only when that provider had an event, so a day without one
     * counts as 0 as long as its "all" lines are there.
     */
    public synchronized double sameWindowAverage(Instant now, int windowHours, String scope, String name, String field) {
        if (samples.isEmpty() || windowHours <= 0) {
            return Double.NaN;
        }
        ZonedDateTime end = now.atZone(DsLoginStatsConfig.ZONE);
        double total = 0;
        int days = 0;
        for (int day = 1; day <= 7; day++) {
            ZonedDateTime dayEnd = end.minusDays(day);
            ZonedDateTime dayStart = dayEnd.minusHours(windowHours);
            int sum = 0;
            boolean any = false;
            for (Sample sample : samples) {
                ZonedDateTime at = sample.ts().atZone(DsLoginStatsConfig.ZONE);
                if (at.isBefore(dayStart) || !at.isBefore(dayEnd)) {
                    continue;
                }
                if ("all".equals(sample.scope())) {
                    any = true;
                }
                if (scope.equals(sample.scope()) && name.equals(sample.name())) {
                    sum += value(sample, field);
                }
            }
            if (any) {
                total += sum;
                days++;
            }
        }
        if (days == 0) {
            return Double.NaN;
        }
        return total / days;
    }

    public synchronized int sampleCount() {
        return samples.size();
    }

    static Sample parse(String line) {
        Map<String, String> fields = DsLoginJson.parseObject(line);
        if (fields.isEmpty() || !"1h".equals(fields.get("window"))) {
            return null;
        }
        Instant ts = parseTs(fields.get("ts"));
        if (ts == null) {
            return null;
        }
        return new Sample(
                ts,
                fields.get("window"),
                or(fields.get("scope"), "all"),
                or(fields.get("name"), "all"),
                integer(fields.get("success")),
                integer(fields.get("user")),
                integer(fields.get("system")),
                integer(fields.get("config")));
    }

    private void readFile(Path path) {
        if (path == null || !Files.isRegularFile(path)) {
            return;
        }
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                Sample sample = parse(line);
                if (sample != null) {
                    samples.add(sample);
                }
            }
        } catch (IOException ignored) {
            // Stats keep running without a baseline.
        }
    }

    private static int value(Sample sample, String field) {
        return switch (field) {
            case "user" -> sample.user();
            case "system" -> sample.system();
            case "config" -> sample.config();
            default -> sample.success();
        };
    }

    private static Instant parseTs(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(raw);
        } catch (DateTimeParseException ex) {
            try {
                return ZonedDateTime.parse(raw).toInstant();
            } catch (DateTimeParseException ignored) {
                try {
                    return LocalDate.parse(raw).atStartOfDay(DsLoginStatsConfig.ZONE).toInstant();
                } catch (DateTimeParseException ignoredAgain) {
                    return null;
                }
            }
        }
    }

    private static int integer(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0;
        }
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private static String or(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
