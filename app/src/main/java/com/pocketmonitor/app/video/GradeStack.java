package com.pocketmonitor.app.video;

import java.util.ArrayList;
import java.util.List;

/**
 * Several grades stacked on top of each other ("layers"), each one applied over the result of the one below,
 * with undo and redo over every change. Layers can be hidden, reset or deleted.
 */
public final class GradeStack {
    public static final class Layer {
        public final Grade grade;
        public boolean on = true;

        Layer(Grade grade, boolean on) {
            this.grade = grade;
            this.on = on;
        }
    }

    private static final int HISTORY = 60;

    private final List<Layer> layers = new ArrayList<>();
    private int active;
    private final List<State> undo = new ArrayList<>();
    private final List<State> redo = new ArrayList<>();

    private static final class State {
        final List<Layer> layers = new ArrayList<>();
        int active;
    }

    public GradeStack() {
        layers.add(new Layer(new Grade(), true));
    }

    public int count() {
        return layers.size();
    }

    public Layer layer(int i) {
        return layers.get(i);
    }

    public int activeIndex() {
        return active;
    }

    public Grade active() {
        return layers.get(active).grade;
    }

    public void select(int i) {
        if (i >= 0 && i < layers.size()) {
            active = i;
        }
    }

    /** Adds an empty layer on top and makes it the one being edited. */
    public void addLayer() {
        checkpoint();
        layers.add(new Layer(new Grade(), true));
        active = layers.size() - 1;
    }

    public void deleteLayer(int i) {
        checkpoint();
        layers.remove(i);
        if (layers.isEmpty()) {
            layers.add(new Layer(new Grade(), true));
        }
        active = Math.min(active, layers.size() - 1);
    }

    public void toggle(int i) {
        checkpoint();
        layers.get(i).on = !layers.get(i).on;
    }

    public void resetActive() {
        checkpoint();
        active().reset();
    }

    /** Layers that actually change the picture. */
    public int appliedLayers() {
        int n = 0;
        for (Layer l : layers) {
            if (l.on && !l.grade.isNeutral()) {
                n++;
            }
        }
        return n;
    }

    public int appliedEdits() {
        int n = 0;
        for (Layer l : layers) {
            if (l.on) {
                n += l.grade.editCount();
            }
        }
        return n;
    }

    public boolean isNeutral() {
        return appliedLayers() == 0;
    }

    /** Applies every visible layer, bottom to top, over {@code base}. */
    public CubeLut bake(CubeLut base) {
        CubeLut lut = base;
        for (Layer l : layers) {
            if (l.on && !l.grade.isNeutral()) {
                lut = l.grade.bake(lut);
            }
        }
        return lut;
    }

    /** Swaps in saved layers; undo goes back to what was there. */
    void replace(Layer[] next, int nextActive) {
        checkpoint();
        layers.clear();
        layers.addAll(java.util.Arrays.asList(next));
        active = Math.max(0, Math.min(nextActive, layers.size() - 1));
    }

    /** Back to one empty layer with no history, for the next file. */
    public void clear() {
        layers.clear();
        layers.add(new Layer(new Grade(), true));
        active = 0;
        undo.clear();
        redo.clear();
    }

    /** An independent copy for a worker thread. */
    public GradeStack copy() {
        GradeStack s = new GradeStack();
        s.layers.clear();
        for (Layer l : layers) {
            s.layers.add(new Layer(l.grade.copy(), l.on));
        }
        s.active = active;
        return s;
    }

    /** Call before a change; one undo step goes back to exactly this moment. */
    public void checkpoint() {
        undo.add(snapshot());
        if (undo.size() > HISTORY) {
            undo.remove(0);
        }
        redo.clear();
    }

    public boolean canUndo() {
        return !undo.isEmpty();
    }

    public boolean canRedo() {
        return !redo.isEmpty();
    }

    public void undo() {
        if (undo.isEmpty()) {
            return;
        }
        redo.add(snapshot());
        restore(undo.remove(undo.size() - 1));
    }

    public void redo() {
        if (redo.isEmpty()) {
            return;
        }
        undo.add(snapshot());
        restore(redo.remove(redo.size() - 1));
    }

    private State snapshot() {
        State s = new State();
        for (Layer l : layers) {
            s.layers.add(new Layer(l.grade.copy(), l.on));
        }
        s.active = active;
        return s;
    }

    private void restore(State s) {
        layers.clear();
        layers.addAll(s.layers);
        active = Math.min(s.active, layers.size() - 1);
    }
}
