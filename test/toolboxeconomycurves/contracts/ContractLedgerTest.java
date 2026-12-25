package toolboxeconomycurves.contracts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

class ContractLedgerTest {

    private final Map<String, Long> saved = ContractLedger.newMap();
    private final ContractLedger ledger = new ContractLedger(saved);

    private void sign(String contract, String commodity, int need, int spare) {
        ledger.sign(contract, Map.of(commodity, need), Map.of(commodity, spare), -5000L);
    }

    @Test
    void offerNeedsFifteenPercentToSpare() {
        assertTrue(ledger.fits("ore", 1150, 1000));
        assertFalse(ledger.fits("ore", 1149, 1000));
    }

    @Test
    void marginCoversEveryContractForTheGood() {
        // Auto Colonies' case: 80,400 spare, two contracts of 35,172 a month apart both missed.
        assertTrue(ledger.fits("metals", 80400, 35172));
        sign("a", "metals", 35172, 80400);
        assertFalse(ledger.fits("metals", 45228, 35172));
        assertTrue(ledger.fits("ore", 45228, 35172));
    }

    @Test
    void spareNeverClimbsAboveWhatWasLeftAtSigning() {
        assertEquals(33000, ledger.allowedSpare("ore", 33000));
        sign("a", "ore", 12949, 33000);
        assertEquals(20051, ledger.allowedSpare("ore", 20051));
        assertEquals(20051, ledger.allowedSpare("ore", 33000));
        assertEquals(500, ledger.allowedSpare("ore", 500));
    }

    @Test
    void endedContractGivesItsShareBack() {
        sign("a", "ore", 1000, 10000);
        sign("b", "ore", 2000, 9000);
        assertEquals(3000, ledger.running("ore"));
        assertEquals(7000, ledger.allowedSpare("ore", 50000));
        ledger.keepOnly(Set.of("b"));
        assertEquals(8000, ledger.allowedSpare("ore", 50000));
        ledger.keepOnly(Set.of());
        assertEquals(50000, ledger.allowedSpare("ore", 50000));
        assertTrue(saved.isEmpty());
    }

    @Test
    void signingTwiceCountsOnce() {
        sign("a", "ore", 1000, 10000);
        sign("a", "ore", 1000, 4000);
        assertEquals(1, ledger.entries().size());
        assertEquals(10000, ledger.entries().get(0).base);
        assertEquals(-5000L, ledger.entries().get(0).at);
    }

    @Test
    void eachMissIsReportedOnceAndHoldsTheGood() {
        assertFalse(ledger.noteMiss("a", 0, Set.of("ore"), 10L));
        assertNull(ledger.lastMiss("ore"));
        assertTrue(ledger.noteMiss("a", 1, Set.of("ore"), 10L));
        assertFalse(ledger.noteMiss("a", 1, Set.of("ore"), 20L));
        assertEquals(10L, ledger.lastMiss("ore"));
        assertTrue(ledger.noteMiss("a", 2, Set.of("ore"), 30L));
        assertEquals(30L, ledger.lastMiss("ore"));
        // The hold outlives the contract.
        ledger.keepOnly(Set.of());
        assertEquals(30L, ledger.lastMiss("ore"));
        assertEquals(1, saved.size());
    }
}
