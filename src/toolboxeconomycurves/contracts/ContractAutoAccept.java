package toolboxeconomycurves.contracts;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.log4j.Logger;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignClockAPI;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.econ.CommodityOnMarketAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.ids.Conditions;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.intel.group.GenericRaidFGI;
import com.fs.starfarer.api.impl.campaign.intel.raid.RaidIntel;
import com.fs.starfarer.api.util.Misc;

import data.kaysaar.aotd.tot.plugins.AoTDCommodityEconSpecManager;
import data.kaysaar.aotd.tot.scripts.commoditydata.AoTDCommodityOnMarket;
import data.kaysaar.aotd.tot.scripts.economy.AoTDSectorProductionDemandDataUtils;
import data.kaysaar.aotd.tot.scripts.economy.AoTDWorkerManager;
import data.kaysaar.aotd.tot.scripts.trade.AoTDIsolationUtils;
import data.kaysaar.aotd.tot.scripts.trade.contracts.AoTDIsolatedColonySupplyContract;
import data.kaysaar.aotd.tot.scripts.trade.contracts.AoTDTradeContract;
import data.kaysaar.aotd.tot.scripts.trade.contracts.AoTDTradeContractManager;
import data.kaysaar.aotd.tot.scripts.trade.manager.AoTDTradeManager;
import toolboxeconomycurves.Settings;

/**
 * Contract auto-accept (LunaLib switch, off by default): once a game day, takes the posted Theory of
 * Toolbox trade contracts the player's colonies can fill and that pay more than exporting the goods.
 *
 * Ported from Auto Colonies by Mjolniar (CAContracts), whose licence allows any use but selling. Left
 * out: the parts tied to its autopilot (production floors, the needs ledger) and its guess at whether
 * hostile fleets in a system outweigh the defenses. Added: goods promised to isolated colonies, which
 * Theory of Toolbox's demand figure does not count.
 *
 * Never runs while paused: Theory of Toolbox's contract window keeps the offers it was opened with and
 * breaks if one disappears under it.
 */
public final class ContractAutoAccept implements EveryFrameScript {

    private static final Logger LOG = Global.getLogger(ContractAutoAccept.class);
    /** Where the ledger lives in the save. */
    static final String SAVE_KEY = "$tec_contract_ledger";
    private static final String PLAYER = Factions.PLAYER;
    private static final int MAX_PER_DAY = 3;

    private long lastPass;

    private ContractAutoAccept() {}

    /** Adds the script for this session. Called on every game load. */
    public static void install() {
        ContractAutoAccept script = new ContractAutoAccept();
        script.lastPass = Global.getSector().getClock().getTimestamp();
        Global.getSector().addTransientScript(script);
    }

    @Override
    public boolean isDone() {
        return false;
    }

    @Override
    public boolean runWhilePaused() {
        return false;
    }

    @Override
    public void advance(float amount) {
        CampaignClockAPI clock = Global.getSector().getClock();
        if (clock.getElapsedDaysSince(lastPass) < 1f) return;
        // The figures move while Theory of Toolbox's workers run. The pass stays due until they are done.
        if (AoTDWorkerManager.getRunningWorkers() > 0 || AoTDWorkerManager.isSaveBarrierActive()) return;
        lastPass = clock.getTimestamp();
        if (!Settings.autoAcceptContracts()) return;
        if (AoTDTradeManager.getInstance().getFactionTradeData(PLAYER) == null) return;
        try {
            pass(clock);
        } catch (RuntimeException ex) {
            LOG.error("Contract auto-accept failed today", ex);
        }
    }

    private static void pass(CampaignClockAPI clock) {
        AoTDTradeContractManager manager = AoTDTradeContractManager.getInstance();
        ContractLedger ledger = ledger();
        lookAtHeldContracts(manager, ledger, clock);

        List<Offer> taken = new ArrayList<>();
        while (taken.size() < MAX_PER_DAY) {
            Offer best = bestOffer(manager, ledger, clock);
            if (best == null) break;
            // The same three steps as the Accept button in Theory of Toolbox's contract window.
            manager.getCurrentlyGeneratedInBrowser().remove(best.contract.getId());
            best.contract.setWasTaken(true);
            manager.addContract(best.contract);
            ledger.sign(best.contract.getId(), best.needs, best.spare, clock.getTimestamp());
            taken.add(best);
            LOG.info("Contract taken: " + best.describe() + ", spare before " + best.spare);
        }
        for (Offer offer : taken) {
            Global.getSector().getCampaignUI().addMessage("Contract taken: " + offer.describe(), Misc.getPositiveHighlightColor());
        }
    }

    @SuppressWarnings("unchecked")
    private static ContractLedger ledger() {
        Map<String, Object> saved = Global.getSector().getPersistentData();
        return new ContractLedger((Map<String, Long>) saved.computeIfAbsent(SAVE_KEY, k -> ContractLedger.newMap()));
    }

    /** Forgets ended contracts, reports missed deliveries and writes down contracts taken by hand. */
    private static void lookAtHeldContracts(AoTDTradeContractManager manager, ContractLedger ledger, CampaignClockAPI clock) {
        List<AoTDTradeContract> held = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (AoTDTradeContract contract : manager.getActiveContracts().values()) {
            if (contract == null || contract.isIssuedByPlayer() || !running(contract)) continue;
            held.add(contract);
            ids.add(contract.getId());
        }
        ledger.keepOnly(ids);

        for (AoTDTradeContract contract : held) {
            Map<String, Integer> needs = needs(contract);
            if (ledger.noteMiss(contract.getId(), contract.getMissedTimes(), needs.keySet(), clock.getTimestamp())) {
                Global.getSector().getCampaignUI().addMessage("Contract with " + contract.getNameOfContract() + " missed a delivery ("
                        + contract.getMissedTimes() + " of " + contract.getAllowedMissedTimes() + ")", Misc.getNegativeHighlightColor());
            }
            Map<String, Integer> spare = new LinkedHashMap<>();
            for (String commodity : needs.keySet()) {
                if (!ledger.has(contract.getId(), commodity)) spare.put(commodity, spare(commodity, ledger));
            }
            if (!spare.isEmpty()) ledger.sign(contract.getId(), needs, spare, clock.getTimestamp());
        }
    }

    private static boolean running(AoTDTradeContract contract) {
        return !contract.isExpired() && !contract.isTerminated() && !contract.isContractFrozen();
    }

    private static Map<String, Integer> needs(AoTDTradeContract contract) {
        Map<String, Integer> needs = new LinkedHashMap<>();
        for (AoTDTradeContract.TradeContractData line : contract.getContractData().values()) {
            if (line != null && line.getCommodityId() != null && line.getReqMonthly() > 0) {
                needs.merge(line.getCommodityId(), line.getReqMonthly(), Integer::sum);
            }
        }
        return needs;
    }

    // ---------------- offers ----------------

    private static final class Offer {
        final AoTDTradeContract contract;
        final Map<String, Integer> needs;
        final Map<String, Integer> spare = new LinkedHashMap<>();
        double gain;

        Offer(AoTDTradeContract contract) {
            this.contract = contract;
            this.needs = needs(contract);
        }

        /** "1,258 Luxury Goods, 45,000 credits a month for 5 months". */
        String describe() {
            List<String> goods = new ArrayList<>();
            for (Map.Entry<String, Integer> e : needs.entrySet()) {
                goods.add(Misc.getWithDGS(e.getValue()) + " " + Global.getSettings().getCommoditySpec(e.getKey()).getName());
            }
            int months = contract.getMonthsRemaining();
            return String.join(", ", goods) + ", " + Misc.getDGSCredits(contract.getPredictedMoneyWorthForMonth())
                    + " a month for " + months + (months == 1 ? " month" : " months");
        }
    }

    /** The posted contract that fits and beats exporting by the most, or null. */
    private static Offer bestOffer(AoTDTradeContractManager manager, ContractLedger ledger, CampaignClockAPI clock) {
        Set<String> signedThisMonth = signedThisMonth(ledger, clock);
        Offer best = null;
        for (AoTDTradeContract contract : manager.getCurrentlyGeneratedInBrowser().values()) {
            if (contract == null || contract.itWasTaken() || contract.isIssuedByPlayer()) continue;
            Offer offer = new Offer(contract);
            if (offer.needs.isEmpty() || !fits(offer, ledger, signedThisMonth, clock)) continue;
            if (offer.gain > 0 && (best == null || offer.gain > best.gain)) best = offer;
        }
        return best;
    }

    /** Goods a contract was signed for this month: each good takes one new contract a month. */
    private static Set<String> signedThisMonth(ContractLedger ledger, CampaignClockAPI clock) {
        Set<String> out = new HashSet<>();
        for (ContractLedger.Entry e : ledger.entries()) {
            CampaignClockAPI then = clock.createClock(e.at);
            if (then.getCycle() == clock.getCycle() && then.getMonth() == clock.getMonth()) out.add(e.commodity);
        }
        return out;
    }

    /** Whether the colonies can fill every good of the offer. Fills in the offer's spare and gain. */
    private static boolean fits(Offer offer, ContractLedger ledger, Set<String> signedThisMonth, CampaignClockAPI clock) {
        double lost = 0;
        for (Map.Entry<String, Integer> e : offer.needs.entrySet()) {
            String commodity = e.getKey();
            int need = e.getValue();
            if (signedThisMonth.contains(commodity)) return false;
            Long miss = ledger.lastMiss(commodity);
            if (miss != null && clock.getElapsedDaysSince(miss) < ContractLedger.MISS_HOLD_DAYS) return false;
            int spare = spare(commodity, ledger);
            if (!ledger.fits(commodity, spare, need)) return false;
            if (shortAtHome(commodity) || makerUpgrading(commodity)) return false;
            offer.spare.put(commodity, spare);

            // What the goods would earn as ordinary exports: only as much as the Sector still buys.
            int bought = Math.max(0, AoTDSectorProductionDemandDataUtils
                    .getTotalEffectiveDemandFromSectorOutsideFromFactionIgnoreContracts(commodity, PLAYER));
            double price = Global.getSettings().getCommoditySpec(commodity).getBasePrice()
                    * AoTDCommodityEconSpecManager.getCutForCommodity(commodity, false);
            lost += (Math.min(spare, bought) - Math.min(spare - need, bought)) * price;
        }
        offer.gain = offer.contract.getPredictedMoneyWorthForMonth() - lost;
        return true;
    }

    // ---------------- what the colonies can give ----------------

    /**
     * Production less every use and every contract held, by Theory of Toolbox's figures, less what sits
     * on colonies that can't deliver, never above what the ledger allows.
     */
    private static int spare(String commodity, ContractLedger ledger) {
        int spare = AoTDSectorProductionDemandDataUtils.getTotalProductionFromFaction(commodity, PLAYER)
                - AoTDSectorProductionDemandDataUtils.getTotalDemandFromFaction(commodity, PLAYER);
        for (MarketAPI market : Global.getSector().getEconomy().getMarketsCopy()) {
            if (PLAYER.equals(market.getFactionId()) && !delivers(market)) spare -= Math.max(0, net(market, commodity));
        }
        for (AoTDTradeContract contract : AoTDTradeContractManager.getInstance().getActiveContracts().values()) {
            if (contract instanceof AoTDIsolatedColonySupplyContract && running(contract)) {
                spare -= contract.getMonthlyAmountNeeded(commodity);
            }
        }
        return ledger.allowedSpare(commodity, spare);
    }

    private static int net(MarketAPI market, String commodity) {
        AoTDCommodityOnMarket data = AoTDCommodityOnMarket.getComMarketInstanceSave(market, commodity);
        return data == null ? 0 : data.getSupplyDemandData().getRawNetExport();
    }

    private static boolean delivers(MarketAPI market) {
        return AoTDIsolationUtils.canSupplyContract(market) && !market.hasCondition(Conditions.BLOCKADED)
                && !raidIncoming(market.getStarSystem());
    }

    /** A hostile raid, invasion or blockade is on its way to the system: it may cost the colony its deliveries. */
    private static boolean raidIncoming(StarSystemAPI system) {
        if (system == null) return false;
        for (IntelInfoPlugin intel : Global.getSector().getIntelManager().getIntel()) {
            if (intel.isEnded() || intel.isEnding()) continue;
            if (intel instanceof RaidIntel) {
                RaidIntel raid = (RaidIntel) intel;
                if (raid.getSystem() == system && raid.getFaction() != null && raid.getFaction().isHostileTo(PLAYER)) return true;
            } else if (intel instanceof GenericRaidFGI) {
                GenericRaidFGI raid = (GenericRaidFGI) intel;
                if (!raid.isPlayerTargeted() || raid.isAborted() || raid.isFailed() || raid.isSucceeded()) continue;
                if (raid.getRaidAction() != null && raid.getRaidAction().getWhere() == system) return true;
            }
        }
        return false;
    }

    /** The colonies together use more of the good than they make, or one of them is short of it. */
    private static boolean shortAtHome(String commodity) {
        int net = 0;
        for (MarketAPI market : Misc.getPlayerMarkets(false)) {
            CommodityOnMarketAPI data = market.getCommodityData(commodity);
            if (data != null && data.getDeficitQuantity() > 0) return true;
            net += net(market, commodity);
        }
        return net < 0;
    }

    /** A building that makes the good is being upgraded: the figures still count its old output. */
    private static boolean makerUpgrading(String commodity) {
        for (MarketAPI market : Misc.getPlayerMarkets(false)) {
            for (Industry industry : market.getIndustries()) {
                if (industry.isUpgrading() && industry.getSupply(commodity).getQuantity().getModifiedInt() > 0) return true;
            }
        }
        return false;
    }
}
