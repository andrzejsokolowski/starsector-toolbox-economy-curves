package toolboxeconomycurves.contracts;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What auto-accept remembers about running contracts, and the rules that decide whether an offer
 * fits. No game classes, tested in test/.
 *
 * Ported from Auto Colonies by Mjolniar (CAContracts), whose licence allows any use but selling.
 * The reason it exists, found there in real campaigns: right after a contract is signed Theory of
 * Toolbox's figures show the goods as spoken for, but some days later its colony figures can climb
 * back up by about the contract's size, and contracts signed on that spare miss deliveries. So the
 * spare seen at signing is written down, and while the contract runs the good never counts as having
 * more than that, less every running contract's need.
 *
 * The backing map lives in the save and holds only strings and numbers, so a save still loads
 * without this mod.
 */
final class ContractLedger {

    /** Share of everything signed for a good, the new offer included, that must be left over. */
    static final double MARGIN = 0.15;
    /** Days a good takes no new contract after one of its contracts missed a delivery. */
    static final float MISS_HOLD_DAYS = 180f;

    private static final String SIGNED = "signed|";
    private static final String MISSED = "missed|";
    private static final String MISS_SEEN = "miss_seen|";

    /** One good of one running contract. */
    static final class Entry {
        final int need;
        /** The spare the good had when this was signed, plus the running contracts' needs for it then. */
        final int base;
        final String commodity;
        final String contract;
        final long at;

        Entry(int need, int base, String commodity, String contract, long at) {
            this.need = need;
            this.base = base;
            this.commodity = commodity;
            this.contract = contract;
            this.at = at;
        }
    }

    private final Map<String, Long> map;

    ContractLedger(Map<String, Long> map) {
        this.map = map;
    }

    List<Entry> entries() {
        List<Entry> out = new ArrayList<>();
        for (Map.Entry<String, Long> e : map.entrySet()) {
            Entry entry = parse(e.getKey(), e.getValue());
            if (entry != null) out.add(entry);
        }
        return out;
    }

    private static Entry parse(String key, long at) {
        if (!key.startsWith(SIGNED)) return null;
        String[] parts = key.substring(SIGNED.length()).split("\\|", 4);
        if (parts.length < 4) return null;
        try {
            return new Entry(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), parts[2], parts[3], at);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** What the running contracts take of the good each month. */
    int running(String commodity) {
        int total = 0;
        for (Entry e : entries()) if (e.commodity.equals(commodity)) total += e.need;
        return total;
    }

    /** Theory of Toolbox's spare, never above what the running contracts left when they were signed. */
    int allowedSpare(String commodity, int toolboxSpare) {
        long lowest = Long.MAX_VALUE;
        long needs = 0;
        for (Entry e : entries()) {
            if (!e.commodity.equals(commodity)) continue;
            lowest = Math.min(lowest, e.base);
            needs += e.need;
        }
        if (lowest == Long.MAX_VALUE) return toolboxSpare;
        return (int) Math.max(Integer.MIN_VALUE, Math.min(toolboxSpare, lowest - needs));
    }

    /** Whether the offer leaves the margin over, counting everything already signed for the good. */
    boolean fits(String commodity, int spare, int need) {
        return (long) spare - need >= Math.ceil(MARGIN * ((long) need + running(commodity)));
    }

    /** Writes down a contract's goods. A good it already has, or without a known spare, is left alone. */
    void sign(String contract, Map<String, Integer> needs, Map<String, Integer> spare, long now) {
        for (Map.Entry<String, Integer> e : needs.entrySet()) {
            String commodity = e.getKey();
            Integer left = spare.get(commodity);
            if (left == null || e.getValue() <= 0 || has(contract, commodity)) continue;
            int base = left + running(commodity);
            map.put(SIGNED + e.getValue() + "|" + base + "|" + commodity + "|" + contract, now);
        }
    }

    boolean has(String contract, String commodity) {
        for (Entry e : entries()) if (e.contract.equals(contract) && e.commodity.equals(commodity)) return true;
        return false;
    }

    /** Forgets contracts that no longer run. */
    void keepOnly(Set<String> runningContracts) {
        map.entrySet().removeIf(e -> {
            String key = e.getKey();
            if (key.startsWith(MISS_SEEN)) return !runningContracts.contains(key.substring(key.indexOf('|', MISS_SEEN.length()) + 1));
            if (!key.startsWith(SIGNED)) return false;
            Entry entry = parse(key, e.getValue());
            return entry == null || !runningContracts.contains(entry.contract);
        });
    }

    /** Notes a contract's missed deliveries. True the first time this count is seen: its goods are then on hold. */
    boolean noteMiss(String contract, int misses, Set<String> commodities, long now) {
        if (misses <= 0 || map.putIfAbsent(MISS_SEEN + misses + "|" + contract, now) != null) return false;
        for (String commodity : commodities) map.put(MISSED + commodity, now);
        return true;
    }

    /** When a contract for the good last missed a delivery, or null. Game timestamps can be negative. */
    Long lastMiss(String commodity) {
        return map.get(MISSED + commodity);
    }

    /** The map a new campaign starts with. */
    static Map<String, Long> newMap() {
        return new LinkedHashMap<>();
    }
}
