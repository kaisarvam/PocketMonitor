package com.pocketmonitor.app.video;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Base64;

/** Turns a stack of grade layers into a short line of text and back, so edits can be kept. */
public final class GradeCodec {
    private static final int VERSION = 1;

    private GradeCodec() {}

    public static String encode(GradeStack stack) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(VERSION);
            out.writeByte(stack.count());
            out.writeByte(stack.activeIndex());
            for (int i = 0; i < stack.count(); i++) {
                out.writeBoolean(stack.layer(i).on);
                stack.layer(i).grade.write(out);
            }
        } catch (IOException e) {
            throw new AssertionError(e); // a memory stream does not fail
        }
        return Base64.getEncoder().encodeToString(bytes.toByteArray());
    }

    /** Replaces what {@code into} holds, as one step that can be undone. Bad text leaves it unchanged. */
    public static boolean decode(String text, GradeStack into) {
        try (DataInputStream in = new DataInputStream(
                new ByteArrayInputStream(Base64.getDecoder().decode(text)))) {
            if (in.readByte() != VERSION) {
                return false;
            }
            int count = in.readByte();
            int active = in.readByte();
            if (count < 1) {
                return false;
            }
            GradeStack.Layer[] layers = new GradeStack.Layer[count];
            for (int i = 0; i < count; i++) {
                boolean on = in.readBoolean();
                Grade grade = new Grade();
                grade.read(in);
                layers[i] = new GradeStack.Layer(grade, on);
            }
            into.replace(layers, active);
            return true;
        } catch (IOException | IllegalArgumentException e) {
            return false;
        }
    }
}
