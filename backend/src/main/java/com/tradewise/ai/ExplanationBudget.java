package com.tradewise.ai;

/** Calls are refused once the daily cap is reached. The default deployment never calls a model. */
public final class ExplanationBudget {

    private final int cap;
    private int used;

    public ExplanationBudget(int cap) {
        this.cap = cap;
    }

    public void charge() {
        if (used >= cap) {
            throw new BudgetExceeded("daily explanation cap of " + cap + " is reached");
        }
        used++;
    }

    public static final class BudgetExceeded extends RuntimeException {
        public BudgetExceeded(String message) {
            super(message);
        }
    }
}
