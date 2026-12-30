import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.henshin.interpreter.EGraph;
import org.eclipse.emf.henshin.interpreter.Engine;
import org.eclipse.emf.henshin.interpreter.Match;
import org.eclipse.emf.henshin.model.Attribute;
import org.eclipse.emf.henshin.model.Edge;
import org.eclipse.emf.henshin.model.LoopUnit;
import org.eclipse.emf.henshin.model.Module;
import org.eclipse.emf.henshin.model.Node;
import org.eclipse.emf.henshin.model.Parameter;
import org.eclipse.emf.henshin.model.PriorityUnit;
import org.eclipse.emf.henshin.model.Rule;
import org.eclipse.emf.henshin.model.SequentialUnit;
import org.eclipse.emf.henshin.model.Unit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * ActionFinder queries the Henshin Engine for rules matching the live model state,
 * restricted strictly to the units permitted by the current phase.
 * It deduplicates effect-equivalent matches (e.g. from existential witness cards or symmetry permutations)
 * and extracts structured attribute variants.
 */
public class ActionFinder {

    public static class ActionInfo {
        public final String id;
        public final String ruleName;
        public final String label;
        public final String category;
        public final boolean isRule;
        public final boolean isAdvanced;
        public final Match match;
        public final String cardName;
        public final String suitName;
        public final String playerName;
        public final Map<String, String> attributes;
        public final Map<String, String> params;

        public ActionInfo(String id, String ruleName, String label, String category, boolean isRule, boolean isAdvanced, Match match,
                          String cardName, String suitName, String playerName,
                          Map<String, String> attributes, Map<String, String> params) {
            this.id = id;
            this.ruleName = ruleName;
            this.label = label;
            this.category = category;
            this.isRule = isRule;
            this.isAdvanced = isAdvanced;
            this.match = match;
            this.cardName = cardName;
            this.suitName = suitName;
            this.playerName = playerName;
            this.attributes = attributes != null ? Collections.unmodifiableMap(new LinkedHashMap<>(attributes)) : Collections.emptyMap();
            this.params = params != null ? Collections.unmodifiableMap(new LinkedHashMap<>(params)) : Collections.emptyMap();
        }

        public ActionInfo(String id, String ruleName, String label, String category, boolean isRule, Match match,
                          String cardName, String suitName, String playerName,
                          Map<String, String> attributes, Map<String, String> params) {
            this(id, ruleName, label, category, isRule, isAdvancedAction(ruleName), match, cardName, suitName, playerName, attributes, params);
        }

        public ActionInfo(String id, String ruleName, String label, String category, boolean isRule, Match match,
                          String cardName, String suitName, String playerName) {
            this(id, ruleName, label, category, isRule, isAdvancedAction(ruleName), match, cardName, suitName, playerName, null, null);
        }

        @Override
        public String toString() {
            return "[" + category + "] " + label + " (" + id + ")" + (isAdvanced ? " [Advanced]" : "");
        }
    }

    /**
     * Finds all currently available actions on the given graph for the active phase.
     */
    public static List<ActionInfo> findActions(Module module, EGraph egraph, Engine engine, PhaseGate.Phase phase) {
        if (module == null || egraph == null || engine == null || phase == null) {
            return Collections.emptyList();
        }

        List<String> allowedUnits = PhaseGate.getAllowedUnits(phase);
        List<ActionInfo> actions = new ArrayList<>();

        for (String unitName : allowedUnits) {
            if (phase == PhaseGate.Phase.SETUP && !isSetupUnitAllowedInCurrentRoundState(unitName, egraph)) {
                continue;
            }
            Unit unit = module.getUnit(unitName);
            if (unit == null) {
                continue;
            }

            if (unit instanceof Rule) {
                Rule rule = (Rule) unit;
                try {
                    Iterable<Match> matches = engine.findMatches(rule, egraph, null);
                    Set<String> seenSignatures = new HashSet<>();
                    int matchIdx = 0;
                    for (Match match : matches) {
                        ExtractedBindings bindings = extractBindings(rule, match);
                        String sig = computeEffectSignature(rule, match, bindings);
                        if (!seenSignatures.add(sig)) {
                            continue;
                        }

                        String id = rule.getName() + "_" + matchIdx;
                        String category = determineCategory(rule.getName(), phase);
                        String label = createRuleLabel(rule.getName(), bindings);
                        Map<String, String> attrs = createAttributes(rule, bindings, null);
                        actions.add(new ActionInfo(id, rule.getName(), label, category, true, match,
                            bindings.cardName, bindings.suitName, bindings.playerName, attrs, Collections.emptyMap()));
                        matchIdx++;

                        // startBiddingPhase transitions the active Round from Setup to Bidding once
                        if ("startBiddingPhase".equals(rule.getName())) {
                            break;
                        }
                    }
                } catch (Exception e) {
                    // Skip rule if matching throws or is unsupported in current state
                }
            } else {
                // Composite unit
                if (isUnitApplicable(unit, egraph, engine)) {
                    String id = unit.getName();
                    String category = determineCategory(unit.getName(), phase);
                    String label = createCompositeUnitLabel(unit.getName());
                    actions.add(new ActionInfo(id, unit.getName(), label, category, false, null, null, null, null,
                        Collections.emptyMap(), Collections.emptyMap()));
                }
            }
        }

        return actions;
    }

    public static boolean isSetupUnitAllowedInCurrentRoundState(String unitName, EGraph egraph) {
        if (unitName == null || egraph == null) return true;
        EObject round = getLatestUnsettledRound(egraph);
        int deckCards = getDeckCardCount(round);
        int handCards = getTotalHandCardCount(round);

        if ("populateDeck".equals(unitName) || "populateDeckCard".equals(unitName)) {
            return round != null && handCards == 0 && deckCards < 40;
        }
        if ("dealCardRoundRobin".equals(unitName) || "dealAllCards".equals(unitName)) {
            return round != null && (deckCards + handCards == 40) && deckCards > 0;
        }
        if ("redealMandatoryAndDeal".equals(unitName) || "redealOptionalAndDeal".equals(unitName)
            || "executeMandatoryRedeal".equals(unitName) || "executeOptionalRedeal".equals(unitName)
            || "declareOptionalRedeal".equals(unitName) || "startBiddingPhase".equals(unitName)) {
            return round != null && handCards == 40 && deckCards == 0;
        }
        return true;
    }

    private static EObject getLatestUnsettledRound(EGraph egraph) {
        if (egraph == null) return null;
        for (EObject root : egraph.getRoots()) {
            if (root == null || root.eClass() == null) continue;
            EStructuralFeature gsFeat = root.eClass().getEStructuralFeature("gamesession");
            if (gsFeat != null) {
                Object roundsObj = root.eGet(gsFeat);
                if (roundsObj instanceof List) {
                    List<?> rounds = (List<?>) roundsObj;
                    if (!rounds.isEmpty()) {
                        Object latest = rounds.get(rounds.size() - 1);
                        if (latest instanceof EObject) {
                            EObject r = (EObject) latest;
                            EStructuralFeature settledFeat = r.eClass().getEStructuralFeature("settled");
                            Boolean settled = settledFeat != null ? (Boolean) r.eGet(settledFeat) : Boolean.FALSE;
                            if (!Boolean.TRUE.equals(settled)) {
                                return r;
                            }
                        }
                    }
                }
            }
        }
        return null;
    }

    public static int getDeckCardCount(EObject round) {
        if (round == null || round.eClass() == null) return 0;
        EStructuralFeature deckFeat = round.eClass().getEStructuralFeature("deck");
        if (deckFeat == null) return 0;
        Object deckObj = round.eGet(deckFeat);
        EObject deck = null;
        if (deckObj instanceof List) {
            List<?> list = (List<?>) deckObj;
            if (!list.isEmpty() && list.get(0) instanceof EObject) {
                deck = (EObject) list.get(0);
            }
        } else if (deckObj instanceof EObject) {
            deck = (EObject) deckObj;
        }
        if (deck == null) return 0;
        EStructuralFeature cardFeat = deck.eClass().getEStructuralFeature("card");
        if (cardFeat == null) return 0;
        Object cardsObj = deck.eGet(cardFeat);
        return (cardsObj instanceof List) ? ((List<?>) cardsObj).size() : 0;
    }

    public static int getTotalHandCardCount(EObject round) {
        if (round == null || round.eClass() == null) return 0;
        EStructuralFeature playerFeat = round.eClass().getEStructuralFeature("player");
        if (playerFeat == null) return 0;
        Object playersObj = round.eGet(playerFeat);
        if (!(playersObj instanceof List)) return 0;
        int total = 0;
        for (Object pObj : (List<?>) playersObj) {
            if (pObj instanceof EObject) {
                EObject p = (EObject) pObj;
                EStructuralFeature handFeat = p.eClass().getEStructuralFeature("hand");
                if (handFeat != null) {
                    Object hObj = p.eGet(handFeat);
                    if (hObj instanceof EObject) {
                        EObject h = (EObject) hObj;
                        EStructuralFeature cardFeat = h.eClass().getEStructuralFeature("card");
                        if (cardFeat != null) {
                            Object cObj = h.eGet(cardFeat);
                            if (cObj instanceof List) {
                                total += ((List<?>) cObj).size();
                            }
                        }
                    }
                }
            }
        }
        return total;
    }

    public static boolean isUnitApplicable(Unit unit, EGraph egraph, Engine engine) {
        if (unit == null) return false;
        String name = unit.getName();
        if (name != null) {
            if (name.startsWith("playTrick") && name.endsWith("Sim") && !name.equals("runTrickPlaySim")) {
                try {
                    int trickNum = Integer.parseInt(name.substring("playTrick".length(), name.length() - "Sim".length()));
                    Integer currentTrick = getCurrentActiveTrickNumber(egraph);
                    if (currentTrick == null || currentTrick.intValue() != trickNum) {
                        return false;
                    }
                } catch (NumberFormatException ignored) {}
            } else if ("playOneTrickSim".equals(name)) {
                if (getCurrentActiveTrickNumber(egraph) == null) {
                    return false;
                }
            }
        }
        try {
            if (unit instanceof Rule) {
                Iterable<Match> matches = engine.findMatches((Rule) unit, egraph, null);
                return matches != null && matches.iterator().hasNext();
            } else if (unit instanceof SequentialUnit) {
                SequentialUnit seq = (SequentialUnit) unit;
                if (seq.getSubUnits().isEmpty()) return false;
                // Check if the very first sub-unit is applicable
                return isUnitApplicable(seq.getSubUnits().get(0), egraph, engine);
            } else if (unit instanceof PriorityUnit) {
                PriorityUnit prio = (PriorityUnit) unit;
                for (Unit sub : prio.getSubUnits()) {
                    if (isUnitApplicable(sub, egraph, engine)) {
                        return true;
                    }
                }
                return false;
            } else if (unit instanceof LoopUnit) {
                LoopUnit loop = (LoopUnit) unit;
                return isUnitApplicable(loop.getSubUnit(), egraph, engine);
            }
        } catch (Exception e) {
            return false;
        }
        return false;
    }

    public static Integer getCurrentActiveTrickNumber(EGraph egraph) {
        if (egraph == null) return null;
        for (EObject root : egraph.getRoots()) {
            if (root == null) continue;
            EStructuralFeature gsFeat = root.eClass() != null ? root.eClass().getEStructuralFeature("gamesession") : null;
            if (gsFeat != null) {
                Object roundsObj = root.eGet(gsFeat);
                if (roundsObj instanceof List) {
                    List<?> rounds = (List<?>) roundsObj;
                    if (!rounds.isEmpty()) {
                        Object latest = rounds.get(rounds.size() - 1);
                        if (latest instanceof EObject) {
                            Integer num = getActiveTrickNumberFromRound((EObject) latest);
                            if (num != null) return num;
                        }
                    }
                }
            }
            if (root.eClass() != null && "Round".equals(root.eClass().getName())) {
                Integer num = getActiveTrickNumberFromRound(root);
                if (num != null) return num;
            }
        }
        for (EObject obj : egraph) {
            if (obj != null && obj.eClass() != null && "Round".equals(obj.eClass().getName())) {
                Integer num = getActiveTrickNumberFromRound(obj);
                if (num != null) return num;
            }
        }
        return null;
    }

    private static Integer getActiveTrickNumberFromRound(EObject round) {
        if (round == null) return null;
        EStructuralFeature tricksFeat = round.eClass().getEStructuralFeature("tricks");
        if (tricksFeat != null) {
            Object tricksObj = round.eGet(tricksFeat);
            if (tricksObj instanceof List) {
                for (Object tObj : (List<?>) tricksObj) {
                    if (!(tObj instanceof EObject)) continue;
                    EObject trick = (EObject) tObj;
                    EStructuralFeature resFeat = trick.eClass().getEStructuralFeature("resolved");
                    Boolean resolved = resFeat != null ? (Boolean) trick.eGet(resFeat) : false;
                    if (!Boolean.TRUE.equals(resolved)) {
                        EStructuralFeature numFeat = trick.eClass().getEStructuralFeature("number");
                        if (numFeat != null) {
                            Object numVal = trick.eGet(numFeat);
                            if (numVal instanceof Number) {
                                return ((Number) numVal).intValue();
                            }
                        }
                    }
                }
            }
        }
        return null;
    }

    private static Map<String, String> createAttributes(Rule rule, ExtractedBindings b, String allegiance) {
        Map<String, String> attrs = new LinkedHashMap<>();
        String rName = rule != null && rule.getName() != null ? rule.getName() : "";

        if (b.seat != null || b.playerName != null) {
            String seatDisplay = b.seat != null && b.playerName != null
                ? b.seat + " (" + b.playerName + ")"
                : (b.seat != null ? b.seat : b.playerName);
            attrs.put("seat", seatDisplay);
            if (b.playerName != null) {
                attrs.put("player", b.playerName);
            }
        }

        if (b.suitName != null && !b.suitName.isEmpty()) {
            attrs.put("suit", b.suitName);
        }

        if (b.cardName != null && !b.cardName.isEmpty()) {
            if ("bidCall".equals(rName)) {
                attrs.put("calledCard", b.cardName);
            } else {
                attrs.put("card", b.cardName);
            }
        }

        if (b.contractName != null && !b.contractName.isEmpty()) {
            attrs.put("contract", b.contractName);
        }

        if (b.bonusName != null && !b.bonusName.isEmpty()) {
            attrs.put("bonus", b.bonusName);
        }

        if (b.rank != null && !b.rank.isEmpty()) {
            attrs.put("rank", b.rank);
        }

        if (b.trickNum != null && !b.trickNum.isEmpty()) {
            attrs.put("trick", b.trickNum);
        }

        if (allegiance != null) {
            attrs.put("allegiance", allegiance);
        } else if (rName.startsWith("announceBonusDazu")) {
            attrs.put("allegiance", "with");
        } else if (rName.equals("announceBonusDagegen")) {
            attrs.put("allegiance", "against");
        }

        return attrs;
    }

    private static class ExtractedBindings {
        String playerName = null;
        String seat = null;
        String cardName = null;
        String suitName = null;
        String contractName = null;
        String bonusName = null;
        String rank = null;
        String trickNum = null;
    }

    private static String getNodeIdentifier(Node node) {
        if (node == null) return "";
        if (node.getName() != null && !node.getName().isEmpty()) {
            return node.getName();
        }
        if (node.eResource() != null) {
            String frag = node.eResource().getURIFragment(node);
            if (frag != null) return frag;
        }
        return "";
    }

    private static String getObjectSignature(EObject obj) {
        if (obj == null) return "null";
        if (obj.eResource() != null) {
            String frag = obj.eResource().getURIFragment(obj);
            if (frag != null && !frag.isEmpty()) {
                String resName = obj.eResource().getURI() != null ? obj.eResource().getURI().lastSegment() : "";
                return resName + "#" + frag;
            }
        }
        return obj.eClass().getName() + "@" + System.identityHashCode(obj);
    }

    private static String resolveAttrValue(Attribute rhsAttr, Match match, Rule rule) {
        if (rhsAttr == null || rhsAttr.getValue() == null) return "";
        String expr = rhsAttr.getValue().trim();
        if (expr.startsWith("\"") && expr.endsWith("\"") && expr.length() >= 2) {
            return expr.substring(1, expr.length() - 1);
        }
        if (rule != null && match != null) {
            Parameter directP = rule.getParameter(expr);
            if (directP != null && match.getParameterValue(directP) != null) {
                return String.valueOf(match.getParameterValue(directP));
            }
            for (Parameter p : rule.getParameters()) {
                Object val = match.getParameterValue(p);
                if (val != null && expr.contains(p.getName())) {
                    expr = expr.replace(p.getName(), String.valueOf(val));
                }
            }
            try {
                if (expr.contains("+")) {
                    String[] parts = expr.split("\\+");
                    int sum = 0;
                    for (String pt : parts) sum += Integer.parseInt(pt.trim());
                    return String.valueOf(sum);
                } else if (expr.contains("-") && !expr.startsWith("-")) {
                    String[] parts = expr.split("-");
                    int diff = Integer.parseInt(parts[0].trim());
                    for (int i = 1; i < parts.length; i++) diff -= Integer.parseInt(parts[i].trim());
                    return String.valueOf(diff);
                }
            } catch (Exception ignored) {}
        }
        return expr;
    }

    private static String computeEffectSignature(Rule rule, Match match, ExtractedBindings b) {
        if (rule == null || match == null) return "";

        List<String> mutations = new ArrayList<>();

        // 1. Deleted LHS nodes
        for (Node lhsNode : rule.getLhs().getNodes()) {
            Node rhsNode = rule.getMappings().getImage(lhsNode, null);
            if (rhsNode == null) {
                EObject target = match.getNodeTarget(lhsNode);
                if (target != null) {
                    mutations.add("DEL:" + getObjectSignature(target));
                }
            }
        }

        // 2. Preserved LHS nodes (modified attributes, deleted edges, created edges between preserved nodes)
        for (Node lhsNode : rule.getLhs().getNodes()) {
            Node rhsNode = rule.getMappings().getImage(lhsNode, null);
            if (rhsNode == null) continue;
            EObject target = match.getNodeTarget(lhsNode);
            if (target == null) continue;
            String targetSig = getObjectSignature(target);

            // A. Modified attributes
            for (Attribute rhsAttr : rhsNode.getAttributes()) {
                Attribute lhsAttr = lhsNode.getAttribute(rhsAttr.getType());
                String rhsVal = resolveAttrValue(rhsAttr, match, rule);
                if (lhsAttr == null || !java.util.Objects.equals(rhsAttr.getValue(), lhsAttr.getValue())) {
                    mutations.add("ATTR:" + targetSig + "." + rhsAttr.getType().getName() + "=" + rhsVal);
                }
            }

            // B. Deleted edges
            for (Edge lhsEdge : lhsNode.getOutgoing()) {
                Node lhsTarget = lhsEdge.getTarget();
                Node rhsTarget = rule.getMappings().getImage(lhsTarget, null);
                if (rhsTarget != null && rhsNode.getOutgoing(lhsEdge.getType(), rhsTarget) == null) {
                    EObject targetObj = match.getNodeTarget(lhsTarget);
                    if (targetObj != null) {
                        mutations.add("-EDGE:" + targetSig + "->" + lhsEdge.getType().getName() + "->" + getObjectSignature(targetObj));
                    }
                }
            }

            // C. Created edges to preserved nodes
            for (Edge rhsEdge : rhsNode.getOutgoing()) {
                Node rhsTarget = rhsEdge.getTarget();
                Node lhsTarget = rule.getMappings().getOrigin(rhsTarget);
                if (lhsTarget != null && lhsNode.getOutgoing(rhsEdge.getType(), lhsTarget) == null) {
                    EObject targetObj = match.getNodeTarget(lhsTarget);
                    if (targetObj != null) {
                        mutations.add("+EDGE:" + targetSig + "->" + rhsEdge.getType().getName() + "->" + getObjectSignature(targetObj));
                    }
                }
            }
        }

        // 3. Created RHS nodes (and edges connecting to preserved nodes, with sets sorted)
        for (Node rhsNode : rule.getRhs().getNodes()) {
            if (rule.getMappings().getOrigin(rhsNode) != null) continue; // Preserved

            StringBuilder nodeDesc = new StringBuilder("NEW:" + rhsNode.getType().getName() + "{");

            // Attributes
            List<String> attrList = new ArrayList<>();
            for (Attribute attr : rhsNode.getAttributes()) {
                attrList.add(attr.getType().getName() + "=" + resolveAttrValue(attr, match, rule));
            }
            Collections.sort(attrList);
            nodeDesc.append("attrs=").append(attrList);

            // Outgoing edges to preserved nodes
            Map<String, List<String>> outEdges = new LinkedHashMap<>();
            for (Edge e : rhsNode.getOutgoing()) {
                Node lhsTarget = rule.getMappings().getOrigin(e.getTarget());
                if (lhsTarget != null) {
                    EObject targetObj = match.getNodeTarget(lhsTarget);
                    if (targetObj != null) {
                        outEdges.computeIfAbsent(e.getType().getName(), k -> new ArrayList<>())
                                .add(getObjectSignature(targetObj));
                    }
                }
            }
            for (Map.Entry<String, List<String>> entry : outEdges.entrySet()) {
                Collections.sort(entry.getValue());
                nodeDesc.append(",out:").append(entry.getKey()).append("=").append(entry.getValue());
            }

            // Incoming edges from preserved nodes
            Map<String, List<String>> inEdges = new LinkedHashMap<>();
            for (Edge e : rhsNode.getIncoming()) {
                Node lhsSource = rule.getMappings().getOrigin(e.getSource());
                if (lhsSource != null) {
                    EObject sourceObj = match.getNodeTarget(lhsSource);
                    if (sourceObj != null) {
                        inEdges.computeIfAbsent(e.getType().getName(), k -> new ArrayList<>())
                               .add(getObjectSignature(sourceObj));
                    }
                }
            }
            for (Map.Entry<String, List<String>> entry : inEdges.entrySet()) {
                Collections.sort(entry.getValue());
                nodeDesc.append(",in:").append(entry.getKey()).append("=").append(entry.getValue());
            }
            nodeDesc.append("}");
            mutations.add(nodeDesc.toString());
        }

        // 4. Bound parameters used in RHS
        for (Parameter p : rule.getParameters()) {
            Object val = match.getParameterValue(p);
            if (val != null) {
                boolean usedInRhs = false;
                for (Node rhsNode : rule.getRhs().getNodes()) {
                    for (Attribute attr : rhsNode.getAttributes()) {
                        if (attr.getValue() != null && attr.getValue().contains(p.getName())) {
                            usedInRhs = true;
                            break;
                        }
                    }
                    if (usedInRhs) break;
                }
                if (usedInRhs) {
                    mutations.add("PARAM:" + p.getName() + "=" + val);
                }
            }
        }

        // 5. Fallback for pure read-only check rules
        if (mutations.isEmpty()) {
            return "CHECK:" + rule.getName() + ":" + (b.seat != null ? b.seat : (b.playerName != null ? b.playerName : ""))
                + ":" + (b.cardName != null ? b.cardName : (b.rank != null ? b.rank : ""));
        }

        Collections.sort(mutations);
        return rule.getName() + ": " + String.join(" | ", mutations);
    }

    private static ExtractedBindings extractBindings(Rule rule, Match match) {
        ExtractedBindings b = new ExtractedBindings();
        if (rule == null || match == null) return b;

        String rName = rule.getName() != null ? rule.getName() : "";

        // Extract from rule parameters first
        for (Parameter p : rule.getParameters()) {
            Object val = match.getParameterValue(p);
            if (val != null) {
                String pName = p.getName();
                if ("rank".equals(pName)) {
                    b.rank = val.toString();
                } else if ("seat".equals(pName) && b.seat == null) {
                    b.seat = val.toString();
                } else if ("calledCardName".equals(pName)) {
                    b.cardName = val.toString();
                } else if ("contractName".equals(pName) && b.contractName == null) {
                    b.contractName = val.toString();
                } else if ("bonusName".equals(pName) && b.bonusName == null) {
                    b.bonusName = val.toString();
                } else if ("suitName".equals(pName) && b.suitName == null) {
                    b.suitName = val.toString();
                } else if ("cardName".equals(pName) && b.cardName == null) {
                    b.cardName = val.toString();
                }
            }
        }

        for (Node node : rule.getLhs().getNodes()) {
            EObject target = match.getNodeTarget(node);
            if (target == null) continue;
            EClass eClass = target.eClass();
            String typeName = eClass.getName();

            if ("Player".equals(typeName)) {
                String id = getNodeIdentifier(node).toLowerCase();

                boolean isWinnerNode = false;
                if (rName.startsWith("resolveTrickWin") || rName.startsWith("resolveTrickMaerchenstich")) {
                    if (rName.endsWith("P1") && id.contains("p1")) isWinnerNode = true;
                    else if (rName.endsWith("P2") && id.contains("p2")) isWinnerNode = true;
                    else if (rName.endsWith("P3") && id.contains("p3")) isWinnerNode = true;
                    else if (rName.endsWith("P4") && id.contains("p4")) isWinnerNode = true;
                }

                boolean isActingPlayer = id.contains("act") || id.contains("_p_") || id.startsWith("_lhs_p_") || id.contains("ap_");
                boolean isNextPlayer = id.contains("next");

                if (isWinnerNode) {
                    b.playerName = getStringFeature(target, "name");
                    b.seat = getStringFeature(target, "seat");
                } else if (!isNextPlayer && (b.playerName == null || isActingPlayer)) {
                    b.playerName = getStringFeature(target, "name");
                    b.seat = getStringFeature(target, "seat");
                }
            } else if ("CardDefinition".equals(typeName)) {
                String cName = getStringFeature(target, "name");
                if (cName != null && b.cardName == null) {
                    b.cardName = cName;
                }
                EObject suitObj = getEObjectFeature(target, "suit");
                if (suitObj != null && b.suitName == null) {
                    b.suitName = getStringFeature(suitObj, "name");
                }
            } else if ("SuitDefinition".equals(typeName)) {
                if (b.suitName == null) {
                    b.suitName = getStringFeature(target, "name");
                }
            } else if ("ContractDefinition".equals(typeName)) {
                String id = getNodeIdentifier(node).toLowerCase();
                if ("overbidContract".equals(rName)) {
                    if (id.contains("high")) {
                        b.contractName = getStringFeature(target, "name");
                    }
                } else if (b.contractName == null) {
                    b.contractName = getStringFeature(target, "name");
                }
            } else if ("BonusDefinition".equals(typeName)) {
                if (b.bonusName == null) {
                    b.bonusName = getStringFeature(target, "name");
                }
            } else if ("Trick".equals(typeName)) {
                Integer num = getIntFeature(target, "number");
                if (num != null) {
                    b.trickNum = String.valueOf(num);
                }
            }
        }

        return b;
    }

    private static String getStringFeature(EObject obj, String featureName) {
        if (obj == null) return null;
        EStructuralFeature f = obj.eClass().getEStructuralFeature(featureName);
        if (f == null) return null;
        Object val = obj.eGet(f);
        return val != null ? val.toString() : null;
    }

    private static Integer getIntFeature(EObject obj, String featureName) {
        if (obj == null) return null;
        EStructuralFeature f = obj.eClass().getEStructuralFeature(featureName);
        if (f == null) return null;
        Object val = obj.eGet(f);
        if (val instanceof Number) return ((Number) val).intValue();
        return null;
    }

    private static EObject getEObjectFeature(EObject obj, String featureName) {
        if (obj == null) return null;
        EStructuralFeature f = obj.eClass().getEStructuralFeature(featureName);
        if (f == null) return null;
        Object val = obj.eGet(f);
        return (val instanceof EObject) ? (EObject) val : null;
    }

    private static String determineCategory(String unitName, PhaseGate.Phase phase) {
        if (unitName.startsWith("playTrick") || unitName.equals("playOneTrickSim") || unitName.equals("resolveTrickSim")) {
            return "Trick Simulation";
        }
        if (unitName.startsWith("playLead") || unitName.startsWith("playFollow") || unitName.startsWith("playSpecific")) {
            return "Legal Plays";
        }
        if (unitName.startsWith("openCall") || unitName.startsWith("openSolo") || unitName.startsWith("openSuitSolo")
            || unitName.startsWith("bid") || unitName.startsWith("pass") || unitName.equals("forehandHalten")
            || unitName.equals("overbidContract")) {
            return "Bidding Choices";
        }
        if (unitName.startsWith("finishAuction")) {
            return "Auction Resolution";
        }
        if (unitName.startsWith("announceBonus") || unitName.contains("kontra") || unitName.contains("rekontra")
            || unitName.contains("supre")) {
            return "Declarations & Kontra";
        }
        if (unitName.startsWith("resolveTrick")) {
            return "Trick Resolution";
        }
        if (unitName.equals("startBiddingPhase") || unitName.equals("startPlayPhase")
            || unitName.equals("advanceToNextTrick") || unitName.equals("transitionToScoringPhase")) {
            return "Phase Transitions";
        }
        if (phase == PhaseGate.Phase.SETUP) {
            return "Setup & Deal";
        }
        if (phase == PhaseGate.Phase.SCORING) {
            return "Scoring & Settlement";
        }
        return "Actions";
    }

    private static String createRuleLabel(String ruleName, ExtractedBindings b) {
        String actor = b.playerName != null ? b.playerName : (b.seat != null ? b.seat : "Player");
        String cardDesc = b.cardName != null ? b.cardName : "Card";
        if (b.suitName != null && !b.suitName.equalsIgnoreCase("Tarock") && b.cardName != null) {
            cardDesc = b.cardName + " of " + b.suitName;
        }

        if (ruleName.equals("initScoreEntry")) {
            return "Step: Initialize Scoreboard Entry (" + actor + ")";
        }
        if (ruleName.equals("initFirstRoundNormal")) {
            return "Step 1: Initialize Round 1 (Normal) & Empty Deck";
        }
        if (ruleName.equals("initFirstRoundDoubled")) {
            return "Step 1: Initialize Round 1 (Doubled) & Empty Deck";
        }
        if (ruleName.equals("initNextRoundNormal")) {
            return "Step 1: Initialize Next Round (Normal) & Empty Deck";
        }
        if (ruleName.equals("initNextRoundDoubled")) {
            return "Step 1: Initialize Next Round (Doubled) & Empty Deck";
        }
        if (ruleName.equals("populateDeckCard")) {
            return "Step 2: Populate Deck Card (" + cardDesc + ")";
        }
        if (ruleName.equals("dealCardRoundRobin")) {
            return "Step 3: Deal " + cardDesc + " to " + actor + "'s Hand";
        }
        if (ruleName.equals("returnCardToDeck")) {
            return "Step: Return " + cardDesc + " from " + actor + " to Deck";
        }
        if (ruleName.equals("resetActivePlayerToForehand")) {
            return "Step: Reset Active Player to Forehand (" + actor + ")";
        }
        if (ruleName.equals("dealSpecificCard")) {
            return "Deal: " + cardDesc + " to " + actor;
        }
        if (ruleName.equals("playLeadStandard") || ruleName.equals("playSpecificLead")) {
            return "Lead: " + cardDesc + " (" + actor + ")";
        }
        if (ruleName.startsWith("playFollow") || ruleName.equals("playSpecificFollow")) {
            return "Play: " + cardDesc + " (" + actor + ")";
        }
        if (ruleName.startsWith("openCall")) {
            String card = ruleName.substring(8);
            return "Open Call: Call " + card + " (" + actor + ")";
        }
        if (ruleName.equals("openSolo")) {
            return "Open Solo (" + actor + ")";
        }
        if (ruleName.equals("openSuitSolo")) {
            return "Open Suit Solo / Farberl (" + actor + ")";
        }
        if (ruleName.equals("forehandHalten")) {
            return "Forehand Halten / Hold (" + actor + ")";
        }
        if (ruleName.equals("overbidContract")) {
            return "Overbid: " + (b.contractName != null ? b.contractName : "Contract") + " (" + actor + ")";
        }
        if (ruleName.equals("passAuction")) {
            return "Pass Auction (" + actor + ")";
        }
        if (ruleName.equals("passBid")) {
            return "Pass Bid (" + actor + ")";
        }
        if (ruleName.equals("bidCall")) {
            return "Bid Call: " + cardDesc + " (" + actor + ")";
        }
        if (ruleName.equals("bidContract")) {
            return "Bid Contract: " + (b.contractName != null ? b.contractName : "Contract") + " (" + actor + ")";
        }
        if (ruleName.equals("finishAuctionCall")) {
            return "Finish Auction: Partner Called";
        }
        if (ruleName.equals("finishAuctionTrumpSolo")) {
            return "Finish Auction: Trump Solo";
        }
        if (ruleName.equals("finishAuctionNoTrumpFarberl")) {
            return "Finish Auction: Suit Solo (Farberl)";
        }
        if (ruleName.equals("announceBonusDazu") || ruleName.startsWith("announceBonusDazu_")) {
            return "Announce Dazu: " + (b.bonusName != null ? b.bonusName : "Bonus") + " (" + actor + ")";
        }
        if (ruleName.equals("announceBonusDagegen")) {
            return "Announce Dagegen: " + (b.bonusName != null ? b.bonusName : "Bonus") + " (" + actor + ")";
        }
        if (ruleName.equals("kontraBid")) {
            return "Call Kontra on Game (" + actor + ")";
        }
        if (ruleName.equals("rekontraBid")) {
            return "Call Rekontra on Game (" + actor + ")";
        }
        if (ruleName.equals("supreBid")) {
            return "Call Subre on Game (" + actor + ")";
        }
        if (ruleName.equals("resupreBid")) {
            return "Call Resupre on Game (" + actor + ")";
        }
        if (ruleName.equals("kontraBonus")) {
            return "Call Kontra on " + (b.bonusName != null ? b.bonusName : "Bonus") + " (" + actor + ")";
        }
        if (ruleName.equals("autoKontraOnDagegen")) {
            return "Auto-Kontra on Dagegen";
        }
        if (ruleName.equals("startPlayPhase")) {
            return "Start Play Phase (Trick 1)";
        }
        if (ruleName.startsWith("resolveTrickMaerchenstich")) {
            return "Resolve Märchenstich! Winner: " + actor;
        }
        if (ruleName.startsWith("resolveTrickWin")) {
            return "Resolve Trick! Winner: " + actor;
        }
        if (ruleName.equals("advanceToNextTrick")) {
            return "Advance to Next Trick";
        }
        if (ruleName.equals("transitionToScoringPhase")) {
            return "Transition to Scoring Phase";
        }
        if (ruleName.equals("checkMandatoryZeroTarocks")) {
            return "Check Hand: Mandatory Redeal (0 Tarocks)";
        }
        if (ruleName.equals("checkOptionalSingleHonor")) {
            return "Check Hand: Optional Redeal (Single Honor)";
        }
        if (ruleName.equals("declareOptionalRedeal")) {
            return "Declare Optional Redeal (" + actor + ")";
        }
        if (ruleName.equals("startBiddingPhase")) {
            return "Start Bidding Phase";
        }
        if (ruleName.equals("initPlayerResult")) {
            return "Initialize Result for " + actor;
        }
        if (ruleName.equals("tallyPlayedCardPoints")) {
            return "Tally Card Points: " + cardDesc + " (" + actor + ")";
        }
        if (ruleName.equals("evaluateFourKings")) {
            return "Evaluate Bonus: Four Kings (+2 game pts)";
        }
        if (ruleName.equals("evaluateTrull")) {
            return "Evaluate Bonus: Trull (+1 game pt)";
        }
        if (ruleName.equals("evaluateMondfang")) {
            return "Evaluate Bonus: Mondfang (+1 game pt)";
        }
        if (ruleName.equals("settleResults2v2Win")) {
            return "Settle 2v2: Declarers Win (45+ pts, +4 deltas)";
        }
        if (ruleName.equals("settleResults2v2Loss")) {
            return "Settle 2v2: Declarers Lost (<45 pts, -4 deltas)";
        }
        if (ruleName.equals("settleResults1v3Win")) {
            return "Settle 1v3: Soloist Win (45+ pts, +12 / -4 deltas)";
        }
        if (ruleName.equals("settleResults1v3Loss")) {
            return "Settle 1v3: Soloist Lost (<45 pts, -12 / +4 deltas)";
        }
        if (ruleName.equals("settleScoreBoardFromResults")) {
            return "Apply Settlement Deltas to Scoreboard";
        }

        return ruleName + " (" + actor + ")";
    }

    private static String createCompositeUnitLabel(String unitName) {
        if (unitName.equals("runScoringAndSettlementSim")) {
            return "Score & Settle Round (All Steps)";
        }
        if (unitName.matches("playTrick\\d+Sim")) {
            String num = unitName.substring("playTrick".length(), unitName.length() - "Sim".length());
            return "Simulate Trick " + num + " & Advance (" + unitName + ")";
        }
        if (unitName.equals("playOneTrickSim")) {
            return "Simulate Current Trick (4 Plays + Resolve)";
        }
        if (unitName.equals("resolveTrickSim")) {
            return "Auto-Resolve Current Trick";
        }
        if (unitName.equals("initScoreBoard")) {
            return "Initialize Match Scoreboard";
        }
        if (unitName.equals("initRoundAndDealNormal")) {
            return "Deal Cards: Normal Round (40 Cards)";
        }
        if (unitName.equals("initRoundAndDealDoubled")) {
            return "Deal Cards: Doubled Round (40 Cards)";
        }
        if (unitName.equals("initNextRoundAndDealNormal")) {
            return "Deal Cards: Next Normal Round";
        }
        if (unitName.equals("initNextRoundAndDealDoubled")) {
            return "Deal Cards: Next Doubled Round";
        }
        if (unitName.equals("returnAllCardsToDeck")) {
            return "Redeal: Return All Cards to Deck";
        }
        if (unitName.equals("redealMandatoryAndDeal")) {
            return "Redeal & Deal: Mandatory (0 Tarocks)";
        }
        if (unitName.equals("redealOptionalAndDeal")) {
            return "Redeal & Deal: Optional (Single Honor)";
        }
        if (unitName.equals("dealAllCards")) {
            return "Step 3 (Loop): Deal All Remaining Cards to Hands";
        }
        if (unitName.equals("populateDeck")) {
            return "Step 2: Instantiate 40-Card Deck (Before Dealing)";
        }
        if (unitName.equals("setupAndDealSim")) {
            return "Auto-Simulate Setup & Deal (Priority)";
        }
        if (unitName.equals("setupAndDealNextRoundSim")) {
            return "Auto-Simulate Next Round Setup & Deal (Priority)";
        }
        if (unitName.equals("biddingStepSim")) {
            return "Step: Auto-Execute Next Bidding Turn";
        }
        if (unitName.equals("loopBiddingSim")) {
            return "Step (Loop): Auto-Run Bidding Turns Until 3 Passes";
        }
        if (unitName.equals("finishAuctionSim")) {
            return "Step: Auto-Resolve Winning Bid & Teams";
        }
        if (unitName.equals("runAuctionSim")) {
            return "Auto-Simulate Entire Auction Phase";
        }
        if (unitName.equals("announceBonusDazu")) {
            return "Step (Priority): Auto-Announce Dazu Bonus";
        }
        if (unitName.equals("declarationsSim")) {
            return "Step: Auto-Advance Declarations";
        }
        if (unitName.equals("runDeclarationsSim")) {
            return "Auto-Simulate Declarations Phase";
        }
        if (unitName.equals("playCard")) {
            return "Step: Auto-Play Next Legal Card";
        }
        if (unitName.equals("playFollow1")) {
            return "Step: Auto-Play 2nd Card in Trick";
        }
        if (unitName.equals("playFollow2")) {
            return "Step: Auto-Play 3rd Card in Trick";
        }
        if (unitName.equals("playFollow3")) {
            return "Step: Auto-Play 4th Card in Trick";
        }
        if (unitName.equals("runTrickPlaySim")) {
            return "Auto-Simulate All 10 Tricks";
        }
        if (unitName.equals("loopEvalFourKings")) {
            return "Step (Loop): Evaluate Four Kings Bonus";
        }
        if (unitName.equals("loopEvalTrull")) {
            return "Step (Loop): Evaluate Trull Bonus";
        }
        if (unitName.equals("loopEvalMondfang")) {
            return "Step (Loop): Evaluate Mondfang Bonus";
        }
        if (unitName.equals("executeMandatoryRedeal")) {
            return "Execute Mandatory Redeal (0 Tarocks)";
        }
        if (unitName.equals("executeOptionalRedeal")) {
            return "Execute Optional Redeal (Single Honor)";
        }
        if (unitName.equals("loopInitPlayerResults")) {
            return "Initialize All Player Results";
        }
        if (unitName.equals("loopTallyCardPoints")) {
            return "Tally All Player Card Points";
        }
        if (unitName.equals("evaluateBonusesSim")) {
            return "Evaluate All Captured Bonuses";
        }
        if (unitName.equals("settleDeltasSim")) {
            return "Calculate Game Point Deltas";
        }

        return unitName;
    }

    public static boolean isAdvancedAction(String unitName) {
        if (unitName == null) return false;
        if (unitName.equals("runScoringAndSettlementSim") || unitName.equals("playOneTrickSim")) {
            return false;
        }
        if (unitName.endsWith("Sim")) return true;
        if (unitName.startsWith("loop")) return true;
        if (unitName.startsWith("settleResults")) return true;
        if (unitName.equals("initScoreEntry") || unitName.equals("initScoreBoard")
            || unitName.equals("initFirstRoundNormal") || unitName.equals("initFirstRoundDoubled")
            || unitName.equals("initNextRoundNormal") || unitName.equals("initNextRoundDoubled")
            || unitName.equals("populateDeckCard") || unitName.equals("populateDeck")
            || unitName.equals("dealCardRoundRobin") || unitName.equals("dealAllCards")
            || unitName.equals("returnCardToDeck") || unitName.equals("returnAllCardsToDeck")
            || unitName.equals("resetActivePlayerToForehand")
            || unitName.equals("announceBonusDazu")
            || unitName.equals("playCard") || unitName.equals("playFollow1")
            || unitName.equals("playFollow2") || unitName.equals("playFollow3")
            || unitName.equals("initPlayerResult") || unitName.equals("tallyPlayedCardPoints")
            || unitName.equals("settleScoreBoardFromResults")
            || unitName.equals("evaluateFourKings") || unitName.equals("evaluateTrull") || unitName.equals("evaluateMondfang")
            || unitName.equals("executeMandatoryRedeal") || unitName.equals("executeOptionalRedeal")
            || unitName.equals("dealSpecificCard")
            || unitName.equals("checkMandatoryZeroTarocks") || unitName.equals("checkOptionalSingleHonor")
            || unitName.equals("declareOptionalRedeal")) {
            return true;
        }
        return false;
    }

    private static String capitalize(String str) {
        if (str == null || str.isEmpty()) return "";
        return str.substring(0, 1).toUpperCase() + str.substring(1);
    }
}
