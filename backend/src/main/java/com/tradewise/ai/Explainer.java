package com.tradewise.ai;

/** Off unless explicitly enabled. A disabled or rejected model leaves the stored reasons as they are. */
public final class Explainer {

    private final boolean enabled;
    private final ExplanationBudget budget;
    private final Model model;

    public Explainer(boolean enabled, ExplanationBudget budget, Model model) {
        this.enabled = enabled;
        this.budget = budget;
        this.model = model;
    }

    public static Explainer disabled() {
        return new Explainer(false, new ExplanationBudget(0), prompt -> {
            throw new IllegalStateException("model called while AI is off");
        });
    }

    public String explain(Snapshot snapshot) {
        String stored = stored(snapshot);
        if (!enabled) {
            return stored;
        }
        budget.charge();
        try {
            String draft = model.complete(snapshot.news() == null ? "" : snapshot.news());
            Grounding.requirePricesIn(draft, snapshot.prices());
            if (draft.startsWith("Decision " + snapshot.decision()) && !draft.contains("Ignore")) {
                return draft;
            }
        } catch (Grounding.GroundingException rejected) {
            return stored;
        }
        return stored;
    }

    public static String stored(Snapshot snapshot) {
        return "Decision " + snapshot.decision() + ". Reasons: " + String.join(", ", snapshot.reasons())
                + ". Entry " + snapshot.entry().toPlainString()
                + ". Stop " + snapshot.stop().toPlainString()
                + ". Target " + snapshot.target().toPlainString() + ".";
    }

    public interface Model {
        String complete(String news);
    }
}
