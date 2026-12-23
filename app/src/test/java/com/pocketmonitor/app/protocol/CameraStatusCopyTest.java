package com.pocketmonitor.app.protocol;

import static org.junit.Assert.assertEquals;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

import org.junit.Test;

public class CameraStatusCopyTest {
    /** The screen only ever sees copies, so a field left out of copy() never reaches it. */
    @Test public void copyKeepsEveryNumber() throws Exception {
        CameraStatus status = new CameraStatus();
        int next = 1;
        for (Field field : CameraStatus.class.getFields()) {
            if (!Modifier.isStatic(field.getModifiers()) && field.getType() == int.class) {
                field.setInt(status, next++);
            }
        }
        CameraStatus copy = status.copy();
        for (Field field : CameraStatus.class.getFields()) {
            if (!Modifier.isStatic(field.getModifiers()) && field.getType() == int.class) {
                assertEquals(field.getName(), field.getInt(status), field.getInt(copy));
            }
        }
    }
}
