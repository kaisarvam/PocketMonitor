package com.pocketmonitor.app.moves;

/** Turns time since the start into the step shown, the letters typed and the place in the move. */
public final class Timeline {
    static final double LETTERS_PER_SECOND = 45;
    private static final double REST_SECONDS = 1.5;

    public int step;
    public int letters;
    public double progress;

    /** The moment {@code millis} into the move, which then repeats. */
    public static Timeline at(Move move, long millis) {
        double total = REST_SECONDS;
        for (Move.Step step : move.steps) {
            total += step.seconds;
        }
        double left = (millis / 1000.0) % total;
        Timeline now = new Timeline();
        for (int i = 0; i < move.steps.length; i++) {
            Move.Step step = move.steps[i];
            boolean last = i == move.steps.length - 1;
            if (left < step.seconds || last) {
                now.step = i;
                now.letters = Math.min(step.text.length(), (int) (left * LETTERS_PER_SECOND));
                now.progress = step.from + (step.to - step.from) * Math.min(1, left / step.seconds);
                break;
            }
            left -= step.seconds;
        }
        return now;
    }

    /** The moment the animation is {@code progress} (0..1) of the way through the move. */
    public static long timeAt(Move move, double progress) {
        double share = Math.max(0, Math.min(1, progress));
        int index = share < 0.5 ? 1 : 2;
        Move.Step step = move.steps[index];
        double within = Math.min(0.999, (share - step.from) / (step.to - step.from));
        return startOf(move, index) + Math.round(within * step.seconds * 1000);
    }

    /** When step {@code index} starts. */
    public static long startOf(Move move, int index) {
        double seconds = 0;
        for (int i = 0; i < index; i++) {
            seconds += move.steps[i].seconds;
        }
        return Math.round(seconds * 1000) + 1;
    }
}
