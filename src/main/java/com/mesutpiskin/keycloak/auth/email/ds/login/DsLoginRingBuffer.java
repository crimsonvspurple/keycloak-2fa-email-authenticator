package com.mesutpiskin.keycloak.auth.email.ds.login;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Thread-safe per-minute counts covering 26 hours, split by provider and client.
 */
public final class DsLoginRingBuffer {

    public static final int MINUTES = 26 * 60;

    public static final class Counts {
        public int success;
        public int system;
        public int config;
        public int user;
        public int noise;
        public int loginCodeSendFail;
        public int attempts;

        public Counts copy() {
            Counts copy = new Counts();
            copy.success = success;
            copy.system = system;
            copy.config = config;
            copy.user = user;
            copy.noise = noise;
            copy.loginCodeSendFail = loginCodeSendFail;
            copy.attempts = attempts;
            return copy;
        }

        void add(Counts other) {
            success += other.success;
            system += other.system;
            config += other.config;
            user += other.user;
            noise += other.noise;
            loginCodeSendFail += other.loginCodeSendFail;
            attempts += other.attempts;
        }

        public int alertFails() {
            return system + config;
        }

        public double failRatio() {
            int denom = success + system + config;
            return denom == 0 ? 0.0 : (double) alertFails() / denom;
        }

        public double userRatio() {
            int denom = success + user;
            return denom == 0 ? 0.0 : (double) user / denom;
        }
    }

    private static final class Slot {
        long minute = Long.MIN_VALUE;
        final Counts all = new Counts();
        final Map<String, Counts> providers = new HashMap<>();
        final Map<String, Counts> clients = new HashMap<>();

        void reset(long minute) {
            this.minute = minute;
            clear(all);
            providers.clear();
            clients.clear();
        }
    }

    private final Slot[] slots = new Slot[MINUTES];

    public DsLoginRingBuffer() {
        for (int i = 0; i < MINUTES; i++) {
            slots[i] = new Slot();
        }
    }

    public synchronized void add(long epochMillis, DsLoginClassifier.Result result) {
        if (result == null || !result.counted()) {
            return;
        }
        Slot slot = slot(epochMillis);
        apply(slot.all, result);
        apply(slot.providers.computeIfAbsent(result.provider(), key -> new Counts()), result);
        apply(slot.clients.computeIfAbsent(result.client(), key -> new Counts()), result);
    }

    public synchronized void addLoginCodeSendFail(long epochMillis) {
        Slot slot = slot(epochMillis);
        slot.all.loginCodeSendFail++;
        slot.providers.computeIfAbsent("email-code", key -> new Counts()).loginCodeSendFail++;
    }

    public synchronized Counts window(long epochMillis, int minutes) {
        return window(epochMillis, minutes, null, null);
    }

    public synchronized Counts window(long epochMillis, int minutes, String provider, String client) {
        Counts total = new Counts();
        long end = minuteOf(epochMillis);
        long start = end - Math.max(1, minutes) + 1;
        for (Slot slot : slots) {
            if (slot.minute < start || slot.minute > end) {
                continue;
            }
            Counts source = slot.all;
            if (provider != null) {
                source = slot.providers.get(provider);
            } else if (client != null) {
                source = slot.clients.get(client);
            }
            if (source != null) {
                total.add(source);
            }
        }
        return total;
    }

    public synchronized Set<String> providers(long epochMillis, int minutes) {
        return keys(epochMillis, minutes, true);
    }

    public synchronized Set<String> clients(long epochMillis, int minutes) {
        return keys(epochMillis, minutes, false);
    }

    public synchronized long oldestMinute() {
        long oldest = Long.MAX_VALUE;
        for (Slot slot : slots) {
            if (slot.minute != Long.MIN_VALUE && slot.minute < oldest) {
                oldest = slot.minute;
            }
        }
        return oldest == Long.MAX_VALUE ? Long.MIN_VALUE : oldest;
    }

    private Set<String> keys(long epochMillis, int minutes, boolean providers) {
        Set<String> keys = new HashSet<>();
        long end = minuteOf(epochMillis);
        long start = end - Math.max(1, minutes) + 1;
        for (Slot slot : slots) {
            if (slot.minute < start || slot.minute > end) {
                continue;
            }
            keys.addAll(providers ? slot.providers.keySet() : slot.clients.keySet());
        }
        return keys;
    }

    private Slot slot(long epochMillis) {
        long minute = minuteOf(epochMillis);
        int index = (int) Math.floorMod(minute, MINUTES);
        Slot slot = slots[index];
        if (slot.minute != minute) {
            slot.reset(minute);
        }
        return slot;
    }

    static long minuteOf(long epochMillis) {
        return Math.floorDiv(epochMillis, 60_000L);
    }

    private static void apply(Counts counts, DsLoginClassifier.Result result) {
        switch (result.bucket()) {
            case SUCCESS -> {
                counts.success++;
                counts.attempts++;
            }
            case SYSTEM -> {
                counts.system++;
                counts.attempts++;
            }
            case CONFIG -> {
                counts.config++;
                counts.attempts++;
            }
            case USER -> {
                counts.user++;
                counts.attempts++;
            }
            case NOISE -> counts.noise++;
            case IGNORE -> {
            }
        }
    }

    private static void clear(Counts counts) {
        counts.success = 0;
        counts.system = 0;
        counts.config = 0;
        counts.user = 0;
        counts.noise = 0;
        counts.loginCodeSendFail = 0;
        counts.attempts = 0;
    }
}
