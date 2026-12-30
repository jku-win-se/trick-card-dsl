import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.henshin.interpreter.EGraph;
import org.eclipse.emf.henshin.interpreter.Engine;
import org.eclipse.emf.henshin.interpreter.RuleApplication;
import org.eclipse.emf.henshin.interpreter.UnitApplication;
import org.eclipse.emf.henshin.interpreter.impl.EGraphImpl;
import org.eclipse.emf.henshin.interpreter.impl.EngineImpl;
import org.eclipse.emf.henshin.interpreter.impl.RuleApplicationImpl;
import org.eclipse.emf.henshin.interpreter.impl.UnitApplicationImpl;
import org.eclipse.emf.henshin.model.Module;
import org.eclipse.emf.henshin.model.Rule;
import org.eclipse.emf.henshin.model.Unit;
import org.eclipse.emf.henshin.model.resource.HenshinResourceSet;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * GameSession encapsulates the Henshin EMF environment, holding the in-memory
 * EGraph, engine, undo snapshot stack, and public API for game state mutations.
 */
public class GameSession {

    private final File repoRoot;
    private final File seedFile;
    private final HenshinResourceSet resSet;
    private Module masterModule;
    private Resource companionResource;
    private Resource primaryResource;
    private EGraph egraph;
    private Engine engine;

    private final Deque<byte[]> undoStack = new ArrayDeque<>();
    private final List<String> historyLog = new ArrayList<>();
    private final Map<String, ActionFinder.ActionInfo> cachedActions = new LinkedHashMap<>();

    private boolean deterministic = false;

    public void setDeterministic(boolean deterministic) {
        this.deterministic = deterministic;
        if (engine != null) {
            engine.getOptions().put(Engine.OPTION_DETERMINISTIC, deterministic ? Boolean.TRUE : Boolean.FALSE);
        }
    }

    public boolean isDeterministic() {
        return deterministic;
    }

    public GameSession() {
        this(findRepoRoot());
    }

    public GameSession(File repoRoot) {
        this.repoRoot = repoRoot;
        this.seedFile = new File(repoRoot, "TrickCardDSL/seed.xmi");
        this.resSet = new HenshinResourceSet();
    }

    public static File findRepoRoot() {
        File current = new File(".").getAbsoluteFile();
        while (current != null) {
            if (new File(current, "TrickCardDSL/TrickCardDSL.ecore").exists()) {
                return current;
            }
            current = current.getParentFile();
        }
        return new File(".");
    }

    public synchronized void initialize() throws Exception {
        File ecoreFile = new File(repoRoot, "TrickCardDSL/TrickCardDSL.ecore");
        if (!ecoreFile.exists()) {
            throw new IllegalStateException("Ecore metamodel not found at: " + ecoreFile.getAbsolutePath());
        }

        File henshinFile = new File(repoRoot, "TrickCardDSL/ZwanzigerrufenExecution.henshin");
        if (!henshinFile.exists()) {
            throw new IllegalStateException("Master Henshin module not found at: " + henshinFile.getAbsolutePath());
        }

        File companionFile = new File(repoRoot, "TrickCardDSL/Tarock_20_Rufen.xmi");
        if (!companionFile.exists()) {
            throw new IllegalStateException("Game definition not found at: " + companionFile.getAbsolutePath());
        }

        // 1. Dynamic EPackage registration
        List<EPackage> pkgs = resSet.registerDynamicEPackages(ecoreFile.getAbsolutePath());
        for (EPackage pkg : pkgs) {
            EPackage.Registry.INSTANCE.put(pkg.getNsURI(), pkg);
            resSet.getPackageRegistry().put(pkg.getNsURI(), pkg);
            resSet.getPackageRegistry().put(ecoreFile.getAbsolutePath(), pkg);
            resSet.getPackageRegistry().put(URI.createFileURI(ecoreFile.getAbsolutePath()).toString(), pkg);
        }

        // 2. Load Henshin Module
        masterModule = resSet.getModule(henshinFile.getAbsolutePath(), true);
        if (masterModule == null) {
            throw new IllegalStateException("Failed to load Henshin module from: " + henshinFile.getAbsolutePath());
        }

        // 3. Load companion game definition
        URI compUri = URI.createFileURI(companionFile.getAbsolutePath());
        companionResource = resSet.getResource(compUri, true);

        // 4. Engine options
        engine = new EngineImpl();
        engine.getOptions().put(Engine.OPTION_SORT_VARIABLES, false);
        engine.getOptions().put(Engine.OPTION_DETERMINISTIC, deterministic ? Boolean.TRUE : Boolean.FALSE);

        // 5. Load default seed instance
        loadSeed();
    }

    private void loadSeed() throws IOException {
        undoStack.clear();
        historyLog.clear();
        cachedActions.clear();

        if (primaryResource != null) {
            primaryResource.unload();
            resSet.getResources().remove(primaryResource);
        }

        URI seedUri = URI.createFileURI(seedFile.getAbsolutePath());
        primaryResource = resSet.getResource(seedUri, true);
        EcoreUtil.resolveAll(resSet);

        rebuildGraph();
    }

    private void rebuildGraph() {
        List<EObject> allRoots = new ArrayList<>();
        if (primaryResource != null) {
            allRoots.addAll(primaryResource.getContents());
        }
        if (companionResource != null) {
            allRoots.addAll(companionResource.getContents());
        }
        egraph = new EGraphImpl(allRoots);
        cachedActions.clear();
    }

    public synchronized EObject getGameRoot() {
        if (primaryResource != null && !primaryResource.getContents().isEmpty()) {
            return primaryResource.getContents().get(0);
        }
        return null;
    }

    public synchronized PhaseGate.Phase getCurrentPhase() {
        return PhaseGate.determinePhase(getGameRoot());
    }

    public synchronized List<ActionFinder.ActionInfo> getAvailableActions() {
        PhaseGate.Phase phase = getCurrentPhase();
        List<ActionFinder.ActionInfo> actions = ActionFinder.findActions(masterModule, egraph, engine, phase);
        cachedActions.clear();
        for (ActionFinder.ActionInfo a : actions) {
            cachedActions.put(a.id, a);
        }
        return actions;
    }

    public synchronized boolean applyAction(String actionId) {
        return applyAction(actionId, null);
    }

    public synchronized boolean applyAction(String actionId, Map<String, String> params) {
        if (actionId == null || actionId.trim().isEmpty()) {
            return false;
        }

        ActionFinder.ActionInfo action = cachedActions.get(actionId);
        if (action == null) {
            // Re-find in case not cached yet
            getAvailableActions();
            action = cachedActions.get(actionId);
        }

        // Fallback: search by ruleName
        if (action == null) {
            for (ActionFinder.ActionInfo a : cachedActions.values()) {
                if (a.ruleName.equals(actionId)) {
                    action = a;
                    break;
                }
            }
        }

        if (action == null) {
            return false;
        }

        // Take snapshot before mutating
        byte[] snapshot;
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            primaryResource.save(baos, null);
            snapshot = baos.toByteArray();
        } catch (Exception e) {
            return false;
        }

        boolean applied = false;
        try {
            boolean isDealUnit = action.ruleName.contains("deal") || action.ruleName.contains("Deal") || action.ruleName.contains("Redeal");
            if (isDealUnit && !deterministic) {
                engine.getOptions().put(Engine.OPTION_DETERMINISTIC, Boolean.FALSE);
            } else if (deterministic) {
                engine.getOptions().put(Engine.OPTION_DETERMINISTIC, Boolean.TRUE);
            }

            if (action.isRule && action.match != null) {
                RuleApplication rapp = new RuleApplicationImpl(engine);
                rapp.setEGraph(egraph);
                rapp.setRule(action.match.getRule());
                rapp.setCompleteMatch(action.match);
                if (action.params != null) {
                    for (Map.Entry<String, String> e : action.params.entrySet()) {
                        rapp.setParameterValue(e.getKey(), parseParamValue(e.getValue()));
                    }
                }
                if (params != null) {
                    for (Map.Entry<String, String> e : params.entrySet()) {
                        rapp.setParameterValue(e.getKey(), parseParamValue(e.getValue()));
                    }
                }
                applied = rapp.execute(null);
            } else {
                Unit unit = masterModule.getUnit(action.ruleName);
                if (unit != null) {
                    UnitApplication uapp = new UnitApplicationImpl(engine);
                    uapp.setEGraph(egraph);
                    uapp.setUnit(unit);
                    if (params != null) {
                        for (Map.Entry<String, String> e : params.entrySet()) {
                            uapp.setParameterValue(e.getKey(), parseParamValue(e.getValue()));
                        }
                    }
                    applied = uapp.execute(null);
                }
            }
        } catch (Exception e) {
            applied = false;
        }

        if (applied) {
            undoStack.push(snapshot);
            // Ensure any newly created root objects are attached to primary resource
            for (EObject root : egraph.getRoots()) {
                if (root.eResource() == null) {
                    primaryResource.getContents().add(root);
                }
            }
            historyLog.add(action.label);
            cachedActions.clear();
            return true;
        } else {
            // Revert graph if mutation execution failed halfway
            try {
                primaryResource.unload();
                primaryResource.load(new ByteArrayInputStream(snapshot), null);
                EcoreUtil.resolveAll(resSet);
                rebuildGraph();
            } catch (Exception ignored) {}
            return false;
        }
    }

    private static Object parseParamValue(String value) {
        if (value == null) return null;
        if ("true".equalsIgnoreCase(value)) return true;
        if ("false".equalsIgnoreCase(value)) return false;
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ignored) {}
        return value;
    }

    public synchronized boolean undo() {
        if (undoStack.isEmpty()) {
            return false;
        }

        byte[] snapshot = undoStack.pop();
        try {
            primaryResource.unload();
            primaryResource.load(new ByteArrayInputStream(snapshot), null);
            EcoreUtil.resolveAll(resSet);
            rebuildGraph();
            if (!historyLog.isEmpty()) {
                historyLog.remove(historyLog.size() - 1);
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public synchronized void resetNew() throws IOException {
        loadSeed();
    }

    public synchronized void load(File xmiFile) throws IOException {
        if (!xmiFile.exists()) {
            throw new IOException("File does not exist: " + xmiFile.getAbsolutePath());
        }

        URI fileUri = URI.createFileURI(xmiFile.getAbsolutePath());
        Resource candidate = null;
        try {
            Resource existing = resSet.getResource(fileUri, false);
            if (existing != null && existing != primaryResource) {
                existing.unload();
                resSet.getResources().remove(existing);
            }
            candidate = resSet.getResource(fileUri, true);
            if (candidate == null || candidate.getContents().isEmpty()) {
                throw new IOException("Loaded resource is empty or contains no root object: " + xmiFile.getName());
            }
            EcoreUtil.resolveAll(candidate);
        } catch (Exception e) {
            if (candidate != null && candidate != primaryResource) {
                candidate.unload();
                resSet.getResources().remove(candidate);
            }
            throw new IOException("Failed to load scenario: " + e.getMessage(), e);
        }

        Resource oldPrimary = primaryResource;
        if (oldPrimary != null && oldPrimary != candidate) {
            oldPrimary.unload();
            resSet.getResources().remove(oldPrimary);
        }

        undoStack.clear();
        historyLog.clear();
        cachedActions.clear();
        primaryResource = candidate;

        rebuildGraph();
    }

    public synchronized void save(File targetFile) throws IOException {
        if (primaryResource == null) {
            throw new IOException("No primary resource to save");
        }
        File parent = targetFile.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }

        URI originalUri = primaryResource.getURI();
        try {
            primaryResource.setURI(URI.createFileURI(targetFile.getAbsolutePath()));
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(targetFile)) {
                primaryResource.save(fos, null);
            }
        } finally {
            primaryResource.setURI(originalUri);
        }
    }

    public synchronized String getStateJson() {
        return StateJson.serialize(getGameRoot(), getCurrentPhase(), historyLog);
    }

    public Module getMasterModule() {
        return masterModule;
    }

    public EGraph getEGraph() {
        return egraph;
    }

    public Engine getEngine() {
        return engine;
    }

    public synchronized int getUndoCount() {
        return undoStack.size();
    }

    public synchronized List<String> getHistoryLog() {
        return new ArrayList<>(historyLog);
    }
}
