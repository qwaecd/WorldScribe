package cn.qwaecd.worldscribe.create;

import cn.qwaecd.worldscribe.api.Admission;
import cn.qwaecd.worldscribe.api.EventKey;
import cn.qwaecd.worldscribe.create.SpeedCapture.Field;
import cn.qwaecd.worldscribe.create.SpeedCapture.Reading;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

class SpeedCaptureTest {
    private record Change(Field field, int before, int after) {}

    private final List<String> problems = new ArrayList<>();
    private final List<Change> changes = new ArrayList<>();
    private final SpeedCapture capture = new SpeedCapture((message, cause) -> problems.add(message));
    private final Object behaviour = new Object();
    private Object owner = new Object();
    private int rpm = 16;
    private int calls;

    private Reading read() {
        return Field.TARGET.match("create:rotation_speed_controller", owner, behaviour, behaviour, behaviour, rpm);
    }

    private Admission submit(Field field, int before, int after) {
        changes.add(new Change(field, before, after));
        return new Admission.Accepted(new EventKey("scope", "ws_create", "e" + changes.size()));
    }

    private void set(int value) {
        capture.observe(behaviour, this::read, () -> {
            calls++;
            rpm = Math.clamp(value, -64, 64);
        }, this::submit);
    }

    @Test void readsFinalSignedValueAndRetainsIndependentCallsWithoutTickDeduplication() {
        set(128);
        set(128);
        set(-128);
        set(16);
        assertEquals(4, calls);
        assertEquals(List.of(new Change(Field.TARGET, 16, 64), new Change(Field.TARGET, 64, -64),
                new Change(Field.TARGET, -64, 16)), changes);
        assertTrue(problems.isEmpty());
    }

    @Test void motorUsesItsOwnSettingAndSameValueIsSilent() {
        Supplier<Reading> motor = () -> Field.MOTOR.match("create:creative_motor", owner,
                behaviour, behaviour, behaviour, rpm);
        capture.observe(behaviour, motor, () -> rpm = -256, this::submit);
        capture.observe(behaviour, motor, () -> rpm = -256, this::submit);
        assertEquals(List.of(new Change(Field.MOTOR, 16, -256)), changes);
    }

    @Test void blockAndBothBehaviourReferencesMustMatch() {
        Object a = new String("speed");
        Object b = new String("speed");
        assertNull(Field.TARGET.match("create:creative_motor", owner, a, a, a, 16));
        assertNull(Field.MOTOR.match("create:rotation_speed_controller", owner, a, a, a, 16));
        assertNull(Field.TARGET.match(Field.TARGET.blockId, owner, a, a, b, 16));
        assertNull(Field.MOTOR.match(Field.MOTOR.blockId, owner, a, b, a, 16));
        capture.observe(behaviour, () -> null, () -> calls++, this::submit);
        assertEquals(1, calls);
        assertTrue(changes.isEmpty());
    }

    @Test void replacingTheTargetOrLosingEligibilityInvalidatesTheResult() {
        capture.observe(behaviour, this::read, () -> {
            owner = new Object();
            rpm++;
        }, this::submit);
        capture.observe(behaviour, () -> rpm == 17 ? read() : null, () -> rpm++, this::submit);
        assertEquals(18, rpm);
        assertTrue(changes.isEmpty());
        assertEquals(2, problems.size());
    }

    @Test void recursiveWriteIsAmbiguousButTheNextIndependentWriteIsNot() {
        capture.observe(behaviour, this::read, () -> {
            calls++;
            set(40);
        }, this::submit);
        set(32);
        assertEquals(3, calls);
        assertEquals(List.of(new Change(Field.TARGET, 40, 32)), changes);
        assertEquals(1, problems.size());
    }

    @Test void nestedDifferentTargetsKeepBothChanges() {
        Object other = new Object();
        int[] otherRpm = {16};
        capture.observe(behaviour, this::read, () -> {
            rpm = 32;
            capture.observe(other, () -> new Reading(other, Field.MOTOR, otherRpm[0]),
                    () -> otherRpm[0] = -16, this::submit);
        }, this::submit);
        assertEquals(List.of(new Change(Field.MOTOR, 16, -16), new Change(Field.TARGET, 16, 32)), changes);
        assertTrue(problems.isEmpty());
    }

    @Test void originalExceptionPropagatesExactlyOnceAndClearsFrame() {
        var error = new IllegalArgumentException("from Create");
        var thrown = assertThrows(IllegalArgumentException.class, () ->
                capture.observe(behaviour, this::read, () -> {
                    calls++;
                    rpm = 23;
                    throw error;
                }, this::submit));
        assertSame(error, thrown);
        set(64);
        assertEquals(2, calls);
        assertEquals(List.of(new Change(Field.TARGET, 23, 64)), changes);
        assertTrue(problems.isEmpty());
    }

    @Test void readAndWriteFailuresCannotBlockOrReplayTheAction() {
        Runnable action = () -> { calls++; rpm++; };
        capture.observe(behaviour, () -> { throw new NoSuchFieldError(); }, action, this::submit);
        capture.observe(behaviour, () -> {
            if (calls == 2) throw new IllegalStateException();
            return read();
        }, action, this::submit);
        capture.observe(behaviour, this::read, action, (field, old, value) -> { throw new IllegalStateException(); });
        assertEquals(3, calls);
        assertEquals(19, rpm);
        assertTrue(changes.isEmpty());
        assertEquals(3, problems.size());
    }

    @Test void overloadReportsTheReasonWithoutRetrying() {
        capture.observe(behaviour, this::read, () -> { calls++; rpm = 33; }, (field, old, value) -> {
            changes.add(new Change(field, old, value));
            return new Admission.Rejected(Admission.Reason.OVERLOADED);
        });
        assertEquals(1, calls);
        assertEquals(List.of(new Change(Field.TARGET, 16, 33)), changes);
        assertEquals(1, problems.size());
        assertTrue(problems.getFirst().contains("OVERLOADED"));
    }
}
