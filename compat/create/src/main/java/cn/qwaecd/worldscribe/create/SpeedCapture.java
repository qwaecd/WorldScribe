package cn.qwaecd.worldscribe.create;

import cn.qwaecd.worldscribe.api.Admission;

import java.util.function.BiConsumer;
import java.util.function.Supplier;

/** One frame per synchronous setter invocation. No game objects outlive the call. */
final class SpeedCapture {
    enum Field {
        TARGET("create:rotation_speed_controller"),
        MOTOR("create:creative_motor");

        final String blockId;

        Field(String blockId) {
            this.blockId = blockId;
        }

        Reading match(String block, Object owner, Object behaviour, Object registered, Object field, int rpm) {
            return blockId.equals(block) && behaviour != null && behaviour == registered && behaviour == field
                    ? new Reading(owner, this, rpm) : null;
        }
    }

    record Reading(Object owner, Field field, int rpm) {}

    @FunctionalInterface
    interface Submit {
        Admission changed(Field field, int before, int after);
    }

    private static final class Frame {
        final Object behaviour;
        final Frame parent;
        boolean ambiguous;

        Frame(Object behaviour, Frame parent) {
            this.behaviour = behaviour;
            this.parent = parent;
        }
    }

    private final ThreadLocal<Frame> active = new ThreadLocal<>();
    private final BiConsumer<String, Throwable> report;

    SpeedCapture(BiConsumer<String, Throwable> report) {
        this.report = report;
    }

    void observe(Object behaviour, Supplier<Reading> read, Runnable original, Submit submit) {
        Frame parent = active.get();
        for (Frame caller = parent; caller != null; caller = caller.parent) {
            if (caller.behaviour == behaviour) {
                caller.ambiguous = true;
                original.run();
                return;
            }
        }

        Frame frame = new Frame(behaviour, parent);
        active.set(frame);
        try {
            Reading before = null;
            try {
                before = read.get();
            } catch (RuntimeException | LinkageError failure) {
                report.accept("reading initial speed", failure);
            }

            // Never catch or retry the game action, including when audit capture failed.
            original.run();
            if (frame.ambiguous) {
                report.accept("recursive speed change", null);
            } else if (before != null) {
                finish(before, read, submit);
            }
        } finally {
            if (parent == null) active.remove();
            else active.set(parent);
        }
    }

    private void finish(Reading before, Supplier<Reading> read, Submit submit) {
        try {
            Reading after = read.get();
            if (after == null || before.owner != after.owner || before.field != after.field) {
                report.accept("speed target no longer valid", null);
            } else if (before.rpm != after.rpm) {
                var result = submit.changed(before.field, before.rpm, after.rpm);
                if (result instanceof Admission.Rejected rejection) {
                    report.accept("rejected " + before.field + " change: " + rejection.reason(), null);
                }
            }
        } catch (RuntimeException | LinkageError failure) {
            report.accept("confirming speed change", failure);
        }
    }
}
