package lab.m08;

import java.util.function.Supplier;

/**
 * A small circuit breaker. It watches the last 20 calls.
 * CLOSED: calls go through. OPEN: every call is refused at once. HALF_OPEN: a few test calls decide.
 */
class Breaker {
    enum State { CLOSED, OPEN, HALF_OPEN }
    static class Refused extends RuntimeException { Refused(String why) { super(why, null, false, false); } }

    private static final int WINDOW = 20, TRIALS = 3;
    private static final long OPEN_NANOS = 5_000_000_000L;

    private final boolean[] failed = new boolean[WINDOW];
    private int seen, failures, trialsLeft, trialsPassed;
    private long openedAt;
    private State state = State.CLOSED;

    <T> T call(Supplier<T> work) {
        boolean trial = enter();
        try {
            T answer = work.get();
            leave(trial, true);
            return answer;
        } catch (RuntimeException e) {
            leave(trial, false);
            throw e;
        }
    }

    private synchronized boolean enter() {
        if (state == State.OPEN && System.nanoTime() - openedAt > OPEN_NANOS) {
            state = State.HALF_OPEN; trialsLeft = TRIALS; trialsPassed = 0;
        }
        if (state == State.CLOSED) return false;
        if (state == State.OPEN || trialsLeft == 0) throw new Refused("breaker is open");
        trialsLeft--;
        return true;
    }

    private synchronized void leave(boolean trial, boolean ok) {
        if (trial) {
            if (state != State.HALF_OPEN) return;
            if (!ok) open();
            else if (++trialsPassed == TRIALS) { state = State.CLOSED; seen = failures = 0; }
        } else if (state == State.CLOSED) {
            int i = seen % WINDOW;
            if (seen >= WINDOW && failed[i]) failures--;
            failed[i] = !ok;
            if (!ok) failures++;
            seen++;
            if (seen >= WINDOW && failures * 2 >= WINDOW) open();
        }
    }

    private void open() { state = State.OPEN; openedAt = System.nanoTime(); }
    synchronized State state() { return state; }
    synchronized void reset() { state = State.CLOSED; seen = failures = 0; }
}
