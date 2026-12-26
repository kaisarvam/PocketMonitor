package com.pocketmonitor.app.moves;

import android.content.Context;
import android.speech.tts.TextToSpeech;

/** Reads the tutorial steps aloud with the phone's own voice, so the screen need not be watched. */
final class Voice {
    private final Context context;
    private final Runnable unavailable;
    private TextToSpeech speech;
    private boolean ready;
    /** Said before the voice had started up, to be spoken once it has. */
    private String waiting;

    Voice(Context context, Runnable unavailable) {
        this.context = context;
        this.unavailable = unavailable;
    }

    void say(String words) {
        String spoken = words.replace("\u00d7", " times");
        if (speech == null) {
            waiting = spoken;
            speech = new TextToSpeech(context, status -> {
                if (status != TextToSpeech.SUCCESS || speech == null) {
                    release();
                    unavailable.run();
                    return;
                }
                speech.setLanguage(java.util.Locale.US); // the tutorials are written in English
                ready = true;
                if (waiting != null) {
                    say(waiting);
                    waiting = null;
                }
            });
        } else if (ready) {
            speech.speak(spoken, TextToSpeech.QUEUE_FLUSH, null, "step");
        } else {
            waiting = spoken;
        }
    }

    boolean busy() {
        return ready && speech.isSpeaking();
    }

    void stop() {
        waiting = null;
        if (ready) {
            speech.stop();
        }
    }

    void release() {
        if (speech != null) {
            speech.shutdown();
        }
        speech = null;
        ready = false;
    }
}
