import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EStructuralFeature;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * StateJson serializes the live EMF Game model into a structured JSON string
 * that the web card table can render.
 */
public class StateJson {

    public static String serialize(EObject game, PhaseGate.Phase phase, List<String> history) {
        StringBuilder sb = new StringBuilder();
        sb.append("{");

        sb.append("\"phase\":").append(quote(phase != null ? phase.name() : "SETUP")).append(",");

        // Persistent match players only. Game.players also contains round-local copies
        // that point at the match roster through matchPlayer.
        sb.append("\"matchPlayers\":[");
        List<?> allPlayers = getListFeature(game, "players");
        Map<String, Integer> scoreMap = extractScores(game);
        int emitted = 0;
        if (allPlayers != null) {
            for (int i = 0; i < allPlayers.size(); i++) {
                EObject mp = (EObject) allPlayers.get(i);
                List<?> matchLinks = getListFeature(mp, "matchPlayer");
                if (matchLinks != null && !matchLinks.isEmpty()) {
                    continue;
                }
                if (emitted > 0) sb.append(",");
                emitted++;
                EStructuralFeature idFeat = mp.eClass().getEStructuralFeature("id");
                String xmiId = idFeat != null ? getStringFeature(mp, "id") : "mp" + emitted;
                String name = getStringFeature(mp, "name");
                String seat = getStringFeature(mp, "seat");
                int score = scoreMap.getOrDefault(xmiId, scoreMap.getOrDefault(name, 0));

                sb.append("{")
                  .append("\"id\":").append(quote(xmiId)).append(",")
                  .append("\"name\":").append(quote(name)).append(",")
                  .append("\"seat\":").append(quote(seat)).append(",")
                  .append("\"score\":").append(score)
                  .append("}");
            }
        }
        sb.append("],");

        int doubleRoundsRemaining = getIntFeature(game, "doubleRoundsRemaining", 0);
        sb.append("\"doubleRoundsRemaining\":").append(doubleRoundsRemaining).append(",");
        String doubleRoundReason = computeDoubleRoundReason(game, doubleRoundsRemaining);
        sb.append("\"doubleRoundReason\":").append(quote(doubleRoundReason)).append(",");

        // Inspect latest round
        List<?> rounds = getListFeature(game, "gamesession");
        EObject latestRound = (rounds != null && !rounds.isEmpty()) ? (EObject) rounds.get(rounds.size() - 1) : null;

        sb.append("\"round\":");
        if (latestRound == null) {
            sb.append("null,");
        } else {
            sb.append(serializeRound(latestRound)).append(",");
        }

        // 4 Seats arrangement
        sb.append("\"players\":").append(serializePlayers(game, latestRound)).append(",");

        // History
        sb.append("\"history\":[");
        if (history != null) {
            for (int i = 0; i < history.size(); i++) {
                if (i > 0) sb.append(",");
                sb.append(quote(history.get(i)));
            }
        }
        sb.append("]");

        sb.append("}");
        return sb.toString();
    }

    private static String serializeRound(EObject round) {
        StringBuilder sb = new StringBuilder();
        sb.append("{");

        int number = getIntFeature(round, "number", 1);
        boolean isDoubled = getBooleanFeature(round, "isDoubledRound", false);
        boolean settled = getBooleanFeature(round, "settled", false);
        int consecutivePasses = getIntFeature(round, "consecutivePasses", 0);

        sb.append("\"number\":").append(number).append(",");
        sb.append("\"isDoubled\":").append(isDoubled).append(",");
        sb.append("\"settled\":").append(settled).append(",");
        sb.append("\"consecutivePasses\":").append(consecutivePasses).append(",");

        // Determine contract Kontra multiplier ladder
        int kontraMultiplier = 1;
        String highestResponse = null;
        List<?> announcements = getListFeature(round, "announcements");
        if (announcements != null) {
            for (Object aObj : announcements) {
                if (aObj instanceof EObject) {
                    EObject a = (EObject) aObj;
                    EObject respDef = getEObjectFeature(a, "response");
                    if (respDef != null) {
                        int factor = getIntFeature(respDef, "value", 1);
                        if (factor > kontraMultiplier) {
                            kontraMultiplier = factor;
                            highestResponse = getStringFeature(respDef, "name");
                        }
                    }
                }
            }
        }

        int totalMultiplier = (isDoubled ? 2 : 1) * kontraMultiplier;
        String multiplierDesc = "1x (Normal)";
        if (kontraMultiplier > 1 && isDoubled) {
            multiplierDesc = totalMultiplier + "x (Doubled + " + (highestResponse != null ? highestResponse : "Kontra") + ")";
        } else if (kontraMultiplier > 1) {
            multiplierDesc = totalMultiplier + "x (" + (highestResponse != null ? highestResponse : "Kontra") + ")";
        } else if (isDoubled) {
            multiplierDesc = "2x (Doubled Round)";
        }

        sb.append("\"multiplier\":").append(totalMultiplier).append(",");
        sb.append("\"multiplierDescription\":").append(quote(multiplierDesc)).append(",");

        // Phase & Step
        EObject phaseObj = getEObjectFeature(round, "phase");
        String phaseName = phaseObj != null ? getStringFeature(phaseObj, "name") : null;
        sb.append("\"phaseName\":").append(quote(phaseName)).append(",");

        EObject stepObj = getEObjectFeature(round, "step");
        String stepName = stepObj != null ? getStringFeature(stepObj, "name") : null;
        sb.append("\"stepName\":").append(quote(stepName)).append(",");

        // Deck & dealt card counts
        List<?> decks = getListFeature(round, "deck");
        EObject deckObj = (decks != null && !decks.isEmpty()) ? (EObject) decks.get(0) : getEObjectFeature(round, "deck");
        List<?> deckCards = deckObj != null ? getListFeature(deckObj, "card") : null;
        int deckCardCount = deckCards != null ? deckCards.size() : 0;
        int dealtCardCount = 0;
        List<?> rPlayersForCount = getListFeature(round, "player");
        if (rPlayersForCount != null) {
            for (Object rpObj : rPlayersForCount) {
                if (rpObj instanceof EObject) {
                    EObject hObj = getEObjectFeature((EObject) rpObj, "hand");
                    List<?> hCards = hObj != null ? getListFeature(hObj, "card") : null;
                    if (hCards != null) dealtCardCount += hCards.size();
                }
            }
        }
        sb.append("\"deckCardCount\":").append(deckCardCount).append(",");
        sb.append("\"dealtCardCount\":").append(dealtCardCount).append(",");

        // Active player & Dealer
        EObject activePlayer = getEObjectFeature(round, "activePlayer");
        sb.append("\"activePlayer\":").append(serializePlayerRef(activePlayer)).append(",");

        EObject dealer = getEObjectFeature(round, "dealer");
        sb.append("\"dealer\":").append(serializePlayerRef(dealer)).append(",");

        // Winning Bid & High Bid
        EObject winningBid = getEObjectFeature(round, "winningBid");
        sb.append("\"winningBid\":").append(serializeBid(winningBid)).append(",");

        EObject highBid = getEObjectFeature(round, "highBid");
        sb.append("\"highBid\":").append(serializeBid(highBid)).append(",");

        // Teams
        sb.append("\"teams\":[");
        List<?> teams = getListFeature(round, "team");
        if (teams != null) {
            for (int i = 0; i < teams.size(); i++) {
                if (i > 0) sb.append(",");
                EObject tm = (EObject) teams.get(i);
                String tName = getStringFeature(tm, "name");
                List<?> members = getListFeature(tm, "members");
                sb.append("{")
                  .append("\"name\":").append(quote(tName)).append(",")
                  .append("\"members\":[");
                if (members != null) {
                    for (int m = 0; m < members.size(); m++) {
                        if (m > 0) sb.append(",");
                        EObject mem = (EObject) members.get(m);
                        sb.append(quote(getStringFeature(mem, "name")));
                    }
                }
                sb.append("]}");
            }
        }
        sb.append("],");

        // Announcements
        sb.append("\"announcements\":[");
        if (announcements != null) {
            for (int i = 0; i < announcements.size(); i++) {
                if (i > 0) sb.append(",");
                EObject a = (EObject) announcements.get(i);
                EObject p = getEObjectFeature(a, "player");
                String pName = p != null ? getStringFeature(p, "name") : null;
                EObject bDef = getEObjectFeature(a, "bonus");
                String bName = bDef != null ? getStringFeature(bDef, "name") : null;
                String allegiance = getStringFeature(a, "allegiance");
                EObject respDef = getEObjectFeature(a, "response");
                String respName = respDef != null ? getStringFeature(respDef, "name") : null;
                int respVal = respDef != null ? getIntFeature(respDef, "value", 1) : 1;

                sb.append("{")
                  .append("\"player\":").append(quote(pName)).append(",")
                  .append("\"bonus\":").append(quote(bName)).append(",")
                  .append("\"allegiance\":").append(quote(allegiance)).append(",")
                  .append("\"response\":").append(quote(respName)).append(",")
                  .append("\"responseValue\":").append(respVal)
                  .append("}");
            }
        }
        sb.append("],");

        // Current trick
        EObject currentTrick = findCurrentTrick(round);
        sb.append("\"currentTrick\":").append(serializeTrick(currentTrick)).append(",");

        // Total tricks count
        List<?> tricks = getListFeature(round, "tricks");
        sb.append("\"tricksCount\":").append(tricks != null ? tricks.size() : 0).append(",");

        Map<String, Integer> tricksWon = computeTricksWon(round);
        Map<String, Integer> capturedPoints = computeCapturedPoints(round);

        // Team scores
        sb.append("\"teamScores\":[");
        if (teams != null) {
            for (int i = 0; i < teams.size(); i++) {
                if (i > 0) sb.append(",");
                EObject tm = (EObject) teams.get(i);
                String tName = getStringFeature(tm, "name");
                List<?> members = getListFeature(tm, "members");
                int teamTricks = 0;
                int teamPoints = 0;
                List<String> memberNames = new ArrayList<>();
                if (members != null) {
                    for (Object mObj : members) {
                        EObject mem = (EObject) mObj;
                        String mName = getStringFeature(mem, "name");
                        if (mName != null) {
                            memberNames.add(mName);
                            teamTricks += tricksWon.getOrDefault(mName, 0);
                            teamPoints += capturedPoints.getOrDefault(mName, 0);
                        }
                    }
                }
                boolean thresholdMet = teamPoints >= 45;
                sb.append("{")
                  .append("\"name\":").append(quote(tName)).append(",")
                  .append("\"members\":[");
                for (int m = 0; m < memberNames.size(); m++) {
                    if (m > 0) sb.append(",");
                    sb.append(quote(memberNames.get(m)));
                }
                sb.append("],")
                  .append("\"tricksWon\":").append(teamTricks).append(",")
                  .append("\"cardPoints\":").append(teamPoints).append(",")
                  .append("\"thresholdMet\":").append(thresholdMet)
                  .append("}");
            }
        }
        sb.append("],");

        // Results
        sb.append("\"results\":[");
        List<?> results = getListFeature(round, "result");
        if (results != null) {
            for (int i = 0; i < results.size(); i++) {
                if (i > 0) sb.append(",");
                EObject res = (EObject) results.get(i);
                EObject p = getEObjectFeature(res, "player");
                String pName = p != null ? getStringFeature(p, "name") : null;
                String seat = p != null ? getStringFeature(p, "seat") : null;
                EObject t = getEObjectFeature(res, "team");
                String tName = t != null ? getStringFeature(t, "name") : null;
                int pts = getIntFeature(res, "points", 0);
                int delta = getIntFeature(res, "gamePointsDelta", 0);

                sb.append("{")
                  .append("\"playerName\":").append(quote(pName)).append(",")
                  .append("\"seat\":").append(quote(seat)).append(",")
                  .append("\"team\":").append(quote(tName)).append(",")
                  .append("\"points\":").append(pts).append(",")
                  .append("\"gamePointsDelta\":").append(delta)
                  .append("}");
            }
        }
        sb.append("],");

        // Bonus evaluations
        sb.append("\"bonusEvaluations\":").append(serializeBonusEvaluations(round));

        sb.append("}");
        return sb.toString();
    }

    private static String serializeBonusEvaluations(EObject round) {
        StringBuilder sb = new StringBuilder("[");
        if (round != null) {
            List<?> bonusEvals = getListFeature(round, "bonusEvaluations");
            if (bonusEvals != null) {
                for (int i = 0; i < bonusEvals.size(); i++) {
                    if (i > 0) sb.append(",");
                    EObject be = (EObject) bonusEvals.get(i);
                    EObject bDef = getEObjectFeature(be, "bonus");
                    String bName = bDef != null ? getStringFeature(bDef, "name") : null;
                    EObject bt = getEObjectFeature(be, "beneficiaryTeam");
                    String btName = bt != null ? getStringFeature(bt, "name") : null;
                    int awarded = getIntFeature(be, "awardedGamePoints", 0);
                    int triggers = bDef != null ? getIntFeature(bDef, "numberOfDoubleRounds", 0) : 0;
                    boolean achieved = awarded > 0 || bt != null;

                    sb.append("{")
                      .append("\"name\":").append(quote(bName)).append(",")
                      .append("\"bonus\":").append(quote(bName)).append(",")
                      .append("\"beneficiaryTeam\":").append(quote(btName)).append(",")
                      .append("\"teamName\":").append(quote(btName)).append(",")
                      .append("\"awardedGamePoints\":").append(awarded).append(",")
                      .append("\"pointsAwarded\":").append(awarded).append(",")
                      .append("\"achieved\":").append(achieved).append(",")
                      .append("\"numberOfDoubleRounds\":").append(triggers)
                      .append("}");
                }
            }
        }
        sb.append("]");
        return sb.toString();
    }

    private static String computeDoubleRoundReason(EObject game, int doubleRoundsRemaining) {
        if (doubleRoundsRemaining <= 0 || game == null) return null;
        List<?> rounds = getListFeature(game, "gamesession");
        if (rounds != null) {
            for (int i = rounds.size() - 1; i >= 0; i--) {
                EObject r = (EObject) rounds.get(i);
                int rNum = getIntFeature(r, "number", i + 1);
                List<?> bonusEvals = getListFeature(r, "bonusEvaluations");
                if (bonusEvals != null) {
                    for (Object beObj : bonusEvals) {
                        EObject be = (EObject) beObj;
                        EObject bDef = getEObjectFeature(be, "bonus");
                        if (bDef != null) {
                            int triggers = getIntFeature(bDef, "numberOfDoubleRounds", 0);
                            int pts = getIntFeature(be, "awardedGamePoints", 0);
                            if (triggers > 0 && pts > 0) {
                                String bName = getStringFeature(bDef, "name");
                                return "Triggered by " + bName + " in Round " + rNum + " (" + doubleRoundsRemaining + " double round" + (doubleRoundsRemaining > 1 ? "s" : "") + " remaining)";
                            }
                        }
                    }
                }
            }
        }
        return doubleRoundsRemaining + " double round" + (doubleRoundsRemaining > 1 ? "s" : "") + " remaining";
    }

    private static Map<String, Integer> computeTricksWon(EObject round) {
        Map<String, Integer> tricksWon = new HashMap<>();
        if (round != null) {
            List<?> tricks = getListFeature(round, "tricks");
            if (tricks != null) {
                for (Object trObj : tricks) {
                    EObject tr = (EObject) trObj;
                    if (getBooleanFeature(tr, "resolved", false)) {
                        EObject w = getEObjectFeature(tr, "winner");
                        if (w != null) {
                            String wName = getStringFeature(w, "name");
                            if (wName != null) {
                                tricksWon.put(wName, tricksWon.getOrDefault(wName, 0) + 1);
                            }
                        }
                    }
                }
            }
        }
        return tricksWon;
    }

    private static Map<String, Integer> computeCapturedPoints(EObject round) {
        Map<String, Integer> captured = new HashMap<>();
        if (round != null) {
            List<?> tricks = getListFeature(round, "tricks");
            if (tricks != null) {
                for (Object trObj : tricks) {
                    EObject tr = (EObject) trObj;
                    if (getBooleanFeature(tr, "resolved", false)) {
                        EObject w = getEObjectFeature(tr, "winner");
                        if (w != null) {
                            String wName = getStringFeature(w, "name");
                            if (wName != null) {
                                int trickPts = 0;
                                List<?> playedCards = getListFeature(tr, "playedcard");
                                if (playedCards != null) {
                                    for (Object pcObj : playedCards) {
                                        EObject pc = (EObject) pcObj;
                                        EObject card = getEObjectFeature(pc, "card");
                                        EObject cardDef = card != null ? getEObjectFeature(card, "carddefinition") : null;
                                        if (cardDef != null) {
                                            trickPts += getIntFeature(cardDef, "points", 0);
                                        }
                                    }
                                }
                                captured.put(wName, captured.getOrDefault(wName, 0) + trickPts);
                            }
                        }
                    }
                }
            }
        }
        return captured;
    }

    private static EObject findCurrentTrick(EObject round) {
        List<?> tricks = getListFeature(round, "tricks");
        if (tricks == null) return null;
        EObject last = null;
        for (Object tObj : tricks) {
            if (!(tObj instanceof EObject)) continue;
            EObject trick = (EObject) tObj;
            last = trick;
            if (!getBooleanFeature(trick, "resolved", false)) {
                return trick;
            }
        }
        return last;
    }

    private static String serializeTrick(EObject trick) {
        if (trick == null) return "null";
        StringBuilder sb = new StringBuilder();
        sb.append("{");

        int number = getIntFeature(trick, "number", 1);
        boolean resolved = getBooleanFeature(trick, "resolved", false);
        EObject leader = getEObjectFeature(trick, "leader");
        EObject winner = getEObjectFeature(trick, "winner");
        EObject ledSuit = getEObjectFeature(trick, "ledSuit");

        sb.append("\"number\":").append(number).append(",");
        sb.append("\"resolved\":").append(resolved).append(",");
        sb.append("\"leader\":").append(serializePlayerRef(leader)).append(",");
        sb.append("\"winner\":").append(serializePlayerRef(winner)).append(",");
        sb.append("\"ledSuit\":").append(quote(ledSuit != null ? getStringFeature(ledSuit, "name") : null)).append(",");

        sb.append("\"playedCards\":[");
        List<?> playedCards = getListFeature(trick, "playedcard");
        if (playedCards != null) {
            for (int i = 0; i < playedCards.size(); i++) {
                if (i > 0) sb.append(",");
                EObject pc = (EObject) playedCards.get(i);
                int order = getIntFeature(pc, "playOrder", i + 1);
                EObject player = getEObjectFeature(pc, "player");
                String pName = player != null ? getStringFeature(player, "name") : null;
                String seat = player != null ? getStringFeature(player, "seat") : null;

                EObject card = getEObjectFeature(pc, "card");
                EObject cardDef = card != null ? getEObjectFeature(card, "carddefinition") : null;
                String cName = cardDef != null ? getStringFeature(cardDef, "name") : null;
                int points = cardDef != null ? getIntFeature(cardDef, "points", 0) : 0;
                int trickOrder = cardDef != null ? getIntFeature(cardDef, "trickOrder", 0) : 0;
                EObject suitObj = cardDef != null ? getEObjectFeature(cardDef, "suit") : null;
                String suit = suitObj != null ? getStringFeature(suitObj, "name") : null;

                sb.append("{")
                  .append("\"playOrder\":").append(order).append(",")
                  .append("\"playerName\":").append(quote(pName)).append(",")
                  .append("\"seat\":").append(quote(seat)).append(",")
                  .append("\"cardName\":").append(quote(cName)).append(",")
                  .append("\"suit\":").append(quote(suit)).append(",")
                  .append("\"points\":").append(points).append(",")
                  .append("\"trickOrder\":").append(trickOrder)
                  .append("}");
            }
        }
        sb.append("]");

        sb.append("}");
        return sb.toString();
    }

    private static String serializeBid(EObject bid) {
        if (bid == null) return "null";
        StringBuilder sb = new StringBuilder();
        sb.append("{");

        EObject player = getEObjectFeature(bid, "player");
        String pName = player != null ? getStringFeature(player, "name") : null;
        String seat = player != null ? getStringFeature(player, "seat") : null;
        boolean isPass = getBooleanFeature(bid, "isPass", false);

        EObject cDef = getEObjectFeature(bid, "contract");
        String cName = cDef != null ? getStringFeature(cDef, "name") : null;

        EObject calledCard = getEObjectFeature(bid, "calledCard");
        String cardName = calledCard != null ? getStringFeature(calledCard, "name") : null;

        sb.append("\"playerName\":").append(quote(pName)).append(",")
          .append("\"seat\":").append(quote(seat)).append(",")
          .append("\"isPass\":").append(isPass).append(",")
          .append("\"contract\":").append(quote(cName)).append(",")
          .append("\"contractName\":").append(quote(cName)).append(",")
          .append("\"calledCard\":").append(quote(cardName)).append(",")
          .append("\"calledCardName\":").append(quote(cardName))
          .append("}");

        return sb.toString();
    }

    private static String serializePlayerRef(EObject player) {
        if (player == null) return "null";
        String name = getStringFeature(player, "name");
        String seat = getStringFeature(player, "seat");
        return "{\"name\":" + quote(name) + ",\"seat\":" + quote(seat) + "}";
    }

    private static String serializePlayers(EObject game, EObject round) {
        // Collect round players if round exists, otherwise game match players
        List<?> rPlayers = round != null ? getListFeature(round, "player") : null;
        List<?> mPlayers = getListFeature(game, "players");

        EObject activeP = round != null ? getEObjectFeature(round, "activePlayer") : null;
        String activePName = activeP != null ? getStringFeature(activeP, "name") : null;

        EObject dealerP = round != null ? getEObjectFeature(round, "dealer") : null;
        String dealerPName = dealerP != null ? getStringFeature(dealerP, "name") : null;

        // Build team lookup
        Map<String, String> playerTeam = new HashMap<>();
        if (round != null) {
            List<?> teams = getListFeature(round, "team");
            if (teams != null) {
                for (Object tObj : teams) {
                    EObject t = (EObject) tObj;
                    String tName = getStringFeature(t, "name");
                    List<?> mems = getListFeature(t, "members");
                    if (mems != null) {
                        for (Object mObj : mems) {
                            EObject m = (EObject) mObj;
                            String mName = getStringFeature(m, "name");
                            if (mName != null) {
                                playerTeam.put(mName, tName);
                            }
                        }
                    }
                }
            }
        }

        Map<String, Integer> tricksWon = computeTricksWon(round);
        Map<String, Integer> capturedPoints = computeCapturedPoints(round);

        StringBuilder sb = new StringBuilder();
        sb.append("[");

        // Standard 4 seats order: North, East, South, West
        String[] seatOrder = { "North", "East", "South", "West" };
        for (int i = 0; i < seatOrder.length; i++) {
            if (i > 0) sb.append(",");
            String seat = seatOrder[i];
            EObject pObj = findBySeat(rPlayers, seat);
            if (pObj == null) {
                pObj = findBySeat(mPlayers, seat);
            }

            String name = pObj != null ? getStringFeature(pObj, "name") : "Player " + (i + 1);
            boolean isActive = name != null && name.equals(activePName);
            boolean isDealer = name != null && name.equals(dealerPName);
            String team = playerTeam.get(name);
            int won = tricksWon.getOrDefault(name, 0);

            sb.append("{")
              .append("\"seat\":").append(quote(seat)).append(",")
              .append("\"name\":").append(quote(name)).append(",")
              .append("\"isActive\":").append(isActive).append(",")
              .append("\"isDealer\":").append(isDealer).append(",")
              .append("\"team\":").append(quote(team)).append(",")
              .append("\"tricksWon\":").append(won).append(",")
              .append("\"capturedPoints\":").append(capturedPoints.getOrDefault(name, 0)).append(",")
              .append("\"hand\":");

            // Extract hand cards
            EObject handObj = pObj != null ? getEObjectFeature(pObj, "hand") : null;
            List<?> cards = handObj != null ? getListFeature(handObj, "card") : null;
            sb.append("[");
            if (cards != null) {
                for (int c = 0; c < cards.size(); c++) {
                    if (c > 0) sb.append(",");
                    EObject card = (EObject) cards.get(c);
                    EObject cardDef = getEObjectFeature(card, "carddefinition");
                    String cName = cardDef != null ? getStringFeature(cardDef, "name") : null;
                    int points = cardDef != null ? getIntFeature(cardDef, "points", 0) : 0;
                    int trickOrder = cardDef != null ? getIntFeature(cardDef, "trickOrder", 0) : 0;
                    EObject suitObj = cardDef != null ? getEObjectFeature(cardDef, "suit") : null;
                    String suit = suitObj != null ? getStringFeature(suitObj, "name") : null;

                    sb.append("{")
                      .append("\"name\":").append(quote(cName)).append(",")
                      .append("\"suit\":").append(quote(suit)).append(",")
                      .append("\"points\":").append(points).append(",")
                      .append("\"trickOrder\":").append(trickOrder)
                      .append("}");
                }
            }
            sb.append("],");
            sb.append("\"cardCount\":").append(cards != null ? cards.size() : 0);
            sb.append("}");
        }

        sb.append("]");
        return sb.toString();
    }

    private static EObject findBySeat(List<?> players, String seat) {
        if (players == null || seat == null) return null;
        for (Object p : players) {
            if (p instanceof EObject) {
                EObject eo = (EObject) p;
                if (seat.equalsIgnoreCase(getStringFeature(eo, "seat"))) {
                    return eo;
                }
            }
        }
        return null;
    }

    private static Map<String, Integer> extractScores(EObject game) {
        Map<String, Integer> map = new HashMap<>();
        if (game == null) return map;
        EObject scoreBoard = getEObjectFeature(game, "score");
        if (scoreBoard == null) return map;
        List<?> scores = getListFeature(scoreBoard, "scores");
        if (scores == null) return map;
        for (Object sObj : scores) {
            EObject s = (EObject) sObj;
            int score = getIntFeature(s, "score", 0);
            EObject player = getEObjectFeature(s, "player");
            if (player != null) {
                String pName = getStringFeature(player, "name");
                if (pName != null) map.put(pName, score);
            }
            // In case player is referenced by xmi:id or string
            EStructuralFeature pf = s.eClass().getEStructuralFeature("player");
            if (pf != null) {
                Object pVal = s.eGet(pf, false);
                if (pVal != null) {
                    map.put(pVal.toString(), score);
                }
            }
        }
        return map;
    }

    public static String quote(String string) {
        if (string == null || string.isEmpty()) {
            return "\"\"";
        }

        int len = string.length();
        StringBuilder sb = new StringBuilder(len + 4);
        sb.append('"');
        for (int i = 0; i < len; i += 1) {
            char c = string.charAt(i);
            switch (c) {
                case '\\':
                case '"':
                    sb.append('\\');
                    sb.append(c);
                    break;
                case '/':
                    sb.append(c);
                    break;
                case '\b':
                    sb.append("\\b");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\f':
                    sb.append("\\f");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                default:
                    if (c < ' ') {
                        String t = "000" + Integer.toHexString(c);
                        sb.append("\\u").append(t.substring(t.length() - 4));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
        return sb.toString();
    }

    private static String getStringFeature(EObject obj, String featureName) {
        if (obj == null) return null;
        EStructuralFeature f = obj.eClass().getEStructuralFeature(featureName);
        if (f == null) return null;
        Object val = obj.eGet(f);
        return val != null ? val.toString() : null;
    }

    private static int getIntFeature(EObject obj, String featureName, int defaultVal) {
        if (obj == null) return defaultVal;
        EStructuralFeature f = obj.eClass().getEStructuralFeature(featureName);
        if (f == null) return defaultVal;
        Object val = obj.eGet(f);
        if (val instanceof Number) {
            return ((Number) val).intValue();
        }
        return defaultVal;
    }

    private static boolean getBooleanFeature(EObject obj, String featureName, boolean defaultVal) {
        if (obj == null) return defaultVal;
        EStructuralFeature f = obj.eClass().getEStructuralFeature(featureName);
        if (f == null) return defaultVal;
        Object val = obj.eGet(f);
        if (val instanceof Boolean) {
            return ((Boolean) val).booleanValue();
        }
        return defaultVal;
    }

    private static EObject getEObjectFeature(EObject obj, String featureName) {
        if (obj == null) return null;
        EStructuralFeature f = obj.eClass().getEStructuralFeature(featureName);
        if (f == null) return null;
        Object val = obj.eGet(f);
        return (val instanceof EObject) ? (EObject) val : null;
    }

    private static List<?> getListFeature(EObject obj, String featureName) {
        if (obj == null) return null;
        EStructuralFeature f = obj.eClass().getEStructuralFeature(featureName);
        if (f == null) return null;
        Object val = obj.eGet(f);
        return (val instanceof List<?>) ? (List<?>) val : null;
    }
}
