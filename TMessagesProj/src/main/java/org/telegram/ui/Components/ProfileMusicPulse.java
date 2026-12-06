package org.telegram.ui.Components;

/** Smoothed motion values derived from the playing profile track's spectrum. */
public final class ProfileMusicPulse {
    private static final long SAMPLE_TIMEOUT_MS = 340;
    private long sampleTime = -1;
    private long frameTime = -1;
    private float sampleBass;
    private float sampleEnergy;
    private float averageBass;
    private float beat;
    private long beatTime = -1;
    private final long[] orbitBeatTimes = new long[12];
    private final float[] orbitBeatStrengths = new float[orbitBeatTimes.length];
    private int orbitBeatNext;
    private int orbitBeatCount;

    private float level;
    private float bass;
    private float energy;

    public void addSample(long now, float low, float loudness) {
        if (sampleTime < 0 || now - sampleTime > SAMPLE_TIMEOUT_MS) {
            averageBass = low;
        } else {
            final float onset = low - averageBass;
            if (onset > .035f && (beatTime < 0 || now - beatTime >= 130)) {
                final float accent = Math.min(1f, 4f * onset);
                beat = Math.max(beat, accent);
                beatTime = now;
                orbitBeatTimes[orbitBeatNext] = now;
                orbitBeatStrengths[orbitBeatNext] = accent;
                orbitBeatNext = (orbitBeatNext + 1) % orbitBeatTimes.length;
                orbitBeatCount = Math.min(orbitBeatCount + 1, orbitBeatTimes.length);
            }
            averageBass += (low - averageBass) * .18f;
        }
        sampleTime = now;
        sampleBass = low;
        sampleEnergy = loudness;
    }

    public boolean step(long now, boolean playing) {
        final boolean fresh = playing && sampleTime >= 0 && now - sampleTime <= SAMPLE_TIMEOUT_MS;
        final float dt = frameTime < 0 ? .016f : Math.max(0f, Math.min(.05f, (now - frameTime) / 1000f));
        frameTime = now;
        level = approach(level, fresh ? 1f : 0f, dt, fresh ? .18f : .22f);
        bass = approach(bass, fresh ? sampleBass : 0f, dt, .085f);
        energy = approach(energy, fresh ? sampleEnergy : 0f, dt, .20f);
        beat = approach(beat, 0f, dt, .16f);
        if (!fresh && level < .002f) {
            reset();
            return false;
        }
        return true;
    }

    public float level() {
        return level;
    }

    public float bass() {
        return bass;
    }

    public float energy() {
        return energy;
    }

    public float beat() {
        return beat;
    }

    /** The signed ripple at a point on the orbit, with the distance measured from the avatar in dp. */
    public float orbitRipple(float distance) {
        if (level <= .002f) return 0f;
        final double delay = distance / 650.0;
        double ripple = 0.0;
        for (int i = 0; i < orbitBeatCount; i++) {
            final double age = (frameTime - orbitBeatTimes[i]) / 1000.0 - delay;
            if (age > 0.0 && age < 1.8) {
                ripple += orbitBeatStrengths[i] * Math.exp(-age / .32) * Math.sin(age * 13.0);
            }
        }
        return level * (float) Math.max(-1.0, Math.min(1.0, ripple));
    }

    public void reset() {
        orbitBeatNext = orbitBeatCount = 0;
        sampleTime = frameTime = beatTime = -1;
        level = bass = energy = beat = averageBass = 0f;
    }

    private static float approach(float value, float target, float dt, float response) {
        return target + (value - target) * (float) Math.exp(-dt / response);
    }
}
