package toolboxeconomycurves;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.ModSpecAPI;

/**
 * The game can only ask for one exact version of a required mod: it turns this mod off when the
 * installed copy is any other version. So mod_info.json names Theory of Toolbox and OddiszCommons
 * without a version, and the lowest version that works is checked here instead.
 */
final class RequiredVersions {

    private RequiredVersions() {}

    /** Stops the game at start with a clear message when a required mod is too old. */
    static void require() {
        require("aotd_theory_of_toolbox", "AoTD - Theory of Toolbox", 2, 0, 1, null);
        // 0.2.0 has the shared ledger.
        require("oddisz_commons", "OddiszCommons", 0, 2, 0,
                "https://fractalsoftworks.com/forum/index.php?topic=36282");
    }

    private static void require(String id, String name, int major, int minor, int patch, String link) {
        ModSpecAPI spec = Global.getSettings().getModManager().getModSpec(id);
        if (spec == null) return; // The launcher already refuses to start without it.
        if (atLeast(spec.getVersion(), major, minor, patch)) return;
        throw new RuntimeException("Toolbox Economy Curves needs " + name + " " + major + "." + minor + "."
                + patch + " or newer, but " + spec.getVersion() + " is installed. Update it"
                + (link == null ? "." : ": " + link));
    }

    /**
     * Reads the version text itself ("0.2.1"). The game's own split cannot be used: it reads a
     * version that starts with 0 as major "0.2", minor "1". A missing part counts as 0.
     */
    static boolean atLeast(String version, int major, int minor, int patch) {
        if (version == null) return true;
        String[] parts = version.trim().split("[.]");
        int[] want = {major, minor, patch};
        for (int i = 0; i < want.length; i++) {
            Integer have = i < parts.length ? number(parts[i]) : Integer.valueOf(0);
            // A version this check cannot read is let through rather than blocking the game.
            if (have == null) return true;
            if (have.intValue() != want[i]) return have.intValue() > want[i];
        }
        return true;
    }

    private static Integer number(String text) {
        int end = 0;
        while (end < text.length() && Character.isDigit(text.charAt(end))) end++;
        if (end == 0) return null;
        try {
            return Integer.valueOf(text.substring(0, end));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
