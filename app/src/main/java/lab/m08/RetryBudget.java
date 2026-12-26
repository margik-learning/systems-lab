package lab.m08;

/** Retries are paid for by normal calls: ten calls earn one retry. At most ten retries can be saved up. */
class RetryBudget {
    private double saved = 10;
    synchronized void normalCall() { saved = Math.min(10, saved + 0.1); }
    synchronized boolean mayRetry() { if (saved < 1) return false; saved--; return true; }
}
