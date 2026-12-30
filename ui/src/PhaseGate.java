import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EStructuralFeature;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * PhaseGate enforces strict phase-level gating for TrickCardDSL Zwanzigerrufen.
 * It inspects the live EMF Game/Round state and returns only the allowed Henshin rules/units.
 */
public class PhaseGate {

    public enum Phase {
        SETUP,
        BIDDING,
        DECLARATIONS,
        PLAY,
        SCORING
    }

    private static final Set<String> FULL_SIMULATORS = new HashSet<>(Arrays.asList(
        "simulateRound",
        "simulateAdditionalRound",
        "simulateTwoRounds"
    ));

    private static final List<String> SETUP_UNITS = Collections.unmodifiableList(Arrays.asList(
        "initScoreEntry",
        "initScoreBoard",
        "initRoundAndDealNormal",
        "initRoundAndDealDoubled",
        "initNextRoundAndDealNormal",
        "initNextRoundAndDealDoubled",
        "initFirstRoundNormal",
        "initFirstRoundDoubled",
        "initNextRoundNormal",
        "initNextRoundDoubled",
        "populateDeck",
        "dealCardRoundRobin",
        "dealAllCards",
        "redealMandatoryAndDeal",
        "redealOptionalAndDeal",
        "declareOptionalRedeal",
        "executeMandatoryRedeal",
        "executeOptionalRedeal",
        "setupAndDealSim",
        "setupAndDealNextRoundSim",
        "startBiddingPhase"
    ));

    private static final List<String> BIDDING_UNITS = Collections.unmodifiableList(Arrays.asList(
        "openCallXX",
        "openCallXIX",
        "openCallXVIII",
        "openCallXVII",
        "openCallXVI",
        "openSolo",
        "openSuitSolo",
        "forehandHalten",
        "overbidContract",
        "passAuction",
        "finishAuctionCall",
        "finishAuctionTrumpSolo",
        "finishAuctionNoTrumpFarberl",
        "biddingStepSim",
        "loopBiddingSim",
        "finishAuctionSim",
        "runAuctionSim"
    ));

    private static final List<String> DECLARATIONS_UNITS = Collections.unmodifiableList(Arrays.asList(
        "announceBonusDazu_Bidder",
        "announceBonusDazu_Partner",
        "announceBonusDazu",
        "announceBonusDagegen",
        "kontraBid",
        "rekontraBid",
        "supreBid",
        "resupreBid",
        "kontraBonus",
        "autoKontraOnDagegen",
        "startPlayPhase",
        "declarationsSim",
        "runDeclarationsSim"
    ));

    private static final List<String> PLAY_UNITS = Collections.unmodifiableList(Arrays.asList(
        "playLeadStandard",
        "playFollow1_Suit",
        "playFollow1_Trump",
        "playFollow1_Discard",
        "playFollow2_Suit",
        "playFollow2_Trump",
        "playFollow2_Discard",
        "playFollow3_Suit",
        "playFollow3_Trump",
        "playFollow3_Discard",
        "resolveTrickMaerchenstichP1",
        "resolveTrickMaerchenstichP2",
        "resolveTrickMaerchenstichP3",
        "resolveTrickMaerchenstichP4",
        "resolveTrickWinP1",
        "resolveTrickWinP2",
        "resolveTrickWinP3",
        "resolveTrickWinP4",
        "advanceToNextTrick",
        "transitionToScoringPhase",
        "playOneTrickSim",
        "playCard",
        "playFollow1",
        "playFollow2",
        "playFollow3",
        "resolveTrickSim",
        "playTrick1Sim",
        "playTrick2Sim",
        "playTrick3Sim",
        "playTrick4Sim",
        "playTrick5Sim",
        "playTrick6Sim",
        "playTrick7Sim",
        "playTrick8Sim",
        "playTrick9Sim",
        "playTrick10Sim",
        "runTrickPlaySim"
    ));

    private static final List<String> SCORING_UNITS = Collections.unmodifiableList(Arrays.asList(
        "runScoringAndSettlementSim",
        "initPlayerResult",
        "tallyPlayedCardPoints",
        "evaluateFourKings",
        "evaluateTrull",
        "evaluateMondfang",
        "settleResults2v2Win",
        "settleResults2v2Win_Kontra_TwoBonuses",
        "settleResults2v2Win_Kontra_OneBonus",
        "settleResults2v2Win_Kontra_OneBonus_Opp",
        "settleResults2v2Win_Kontra_Base",
        "settleResults2v2Win_TriggerKontra_TwoBonuses",
        "settleResults2v2Win_TriggerKontra_OneBonus",
        "settleResults2v2Win_TriggerKontra_OneBonus_Opp",
        "settleResults2v2Win_TriggerKontra_Base",
        "settleResults2v2Win_TwoBonuses",
        "settleResults2v2Win_OneBonus",
        "settleResults2v2Win_OneBonus_Opp",
        "settleResults2v2Win_Base",
        "settleResults2v2Loss",
        "settleResults2v2Loss_Kontra_TwoBonuses",
        "settleResults2v2Loss_Kontra_OneBonus",
        "settleResults2v2Loss_Kontra_OneBonus_Opp",
        "settleResults2v2Loss_Kontra_Base",
        "settleResults2v2Loss_TriggerKontra_TwoBonuses",
        "settleResults2v2Loss_TriggerKontra_OneBonus",
        "settleResults2v2Loss_TriggerKontra_OneBonus_Opp",
        "settleResults2v2Loss_TriggerKontra_Base",
        "settleResults2v2Loss_TwoBonuses",
        "settleResults2v2Loss_OneBonus",
        "settleResults2v2Loss_OneBonus_Opp",
        "settleResults2v2Loss_Base",
        "settleResults1v3Win",
        "settleResults1v3Win_Kontra_OneBonus",
        "settleResults1v3Win_Doubled_Kontra",
        "settleResults1v3Win_OneBonus",
        "settleResults1v3Win_Base",
        "settleResults1v3Loss",
        "settleResults1v3Loss_Kontra_OneBonus",
        "settleResults1v3Loss_Doubled_Kontra",
        "settleResults1v3Loss_OneBonus",
        "settleResults1v3Loss_Base",
        "settleScoreBoardFromResults",
        "loopInitPlayerResults",
        "loopTallyCardPoints",
        "loopEvalFourKings",
        "loopEvalTrull",
        "loopEvalMondfang",
        "evaluateBonusesSim",
        "settleDeltasSim"
    ));

    /**
     * Inspects the live Game EObject and determines the current Phase.
     */
    public static Phase determinePhase(EObject game) {
        if (game == null) {
            return Phase.SETUP;
        }

        EStructuralFeature gamesessionFeat = game.eClass().getEStructuralFeature("gamesession");
        if (gamesessionFeat == null) {
            return Phase.SETUP;
        }

        List<?> rounds = (List<?>) game.eGet(gamesessionFeat);
        if (rounds == null || rounds.isEmpty()) {
            return Phase.SETUP;
        }

        // Latest round
        EObject latestRound = (EObject) rounds.get(rounds.size() - 1);
        if (latestRound == null) {
            return Phase.SETUP;
        }

        // If the round is marked settled, we are ready for next round setup
        EStructuralFeature settledFeat = latestRound.eClass().getEStructuralFeature("settled");
        if (settledFeat != null) {
            Object settledVal = latestRound.eGet(settledFeat);
            if (Boolean.TRUE.equals(settledVal)) {
                return Phase.SETUP;
            }
        }

        // Check phase reference
        EStructuralFeature phaseFeat = latestRound.eClass().getEStructuralFeature("phase");
        if (phaseFeat == null) {
            return Phase.SETUP;
        }

        EObject phaseObj = (EObject) latestRound.eGet(phaseFeat);
        if (phaseObj == null) {
            return Phase.SETUP;
        }

        EStructuralFeature nameFeat = phaseObj.eClass().getEStructuralFeature("name");
        String phaseName = nameFeat != null ? (String) phaseObj.eGet(nameFeat) : null;
        if (phaseName == null) {
            return Phase.SETUP;
        }

        if ("Bidding".equalsIgnoreCase(phaseName)) {
            EStructuralFeature winningBidFeat = latestRound.eClass().getEStructuralFeature("winningBid");
            Object winningBid = winningBidFeat != null ? latestRound.eGet(winningBidFeat) : null;
            if (winningBid == null) {
                return Phase.BIDDING;
            } else {
                return Phase.DECLARATIONS;
            }
        } else if ("Play".equalsIgnoreCase(phaseName)) {
            return Phase.PLAY;
        } else if ("Scoring".equalsIgnoreCase(phaseName)) {
            return Phase.SCORING;
        }

        return Phase.SETUP;
    }

    /**
     * Returns the allowed rules and units for the given phase,
     * filtering out full-round simulator units.
     */
    public static List<String> getAllowedUnits(Phase phase) {
        List<String> list;
        switch (phase) {
            case SETUP:
                list = SETUP_UNITS;
                break;
            case BIDDING:
                list = BIDDING_UNITS;
                break;
            case DECLARATIONS:
                list = DECLARATIONS_UNITS;
                break;
            case PLAY:
                list = PLAY_UNITS;
                break;
            case SCORING:
                list = SCORING_UNITS;
                break;
            default:
                list = Collections.emptyList();
                break;
        }

        List<String> filtered = new ArrayList<>();
        for (String u : list) {
            if (!isSimulatorUnit(u)) {
                filtered.add(u);
            }
        }
        return filtered;
    }

    public static boolean isSimulatorUnit(String unitName) {
        return unitName != null && FULL_SIMULATORS.contains(unitName);
    }
}
