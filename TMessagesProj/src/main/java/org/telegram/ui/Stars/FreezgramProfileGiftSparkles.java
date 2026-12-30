package org.telegram.ui.Stars;

import java.util.Random;

/** Particle positions and velocities in units of the bubble radius. */
final class FreezgramProfileGiftSparkles {
    static final class Particle {
        final float phase, size, flickerRate;
        float x, y, vx, vy;

        Particle(Random random) {
            phase = random.nextFloat() * (float) (Math.PI * 2);
            final float radius = .28f + random.nextFloat() * .46f;
            x = radius * (float) Math.cos(phase);
            y = radius * (float) Math.sin(phase);
            size = .034f + random.nextFloat() * .036f;
            flickerRate = 1.05f + random.nextFloat() * .9f;
        }
    }

    private static final float WALL = .80f;
    final Particle[] particles = new Particle[12];
    private float flow, stir;

    FreezgramProfileGiftSparkles(long seed) {
        final Random random = new Random(seed);
        for (int i = 0; i < particles.length; i++) {
            particles[i] = new Particle(random);
        }
    }

    void step(float dt, float accelerationX, float accelerationY, float beat) {
        final float force = Math.max(1f, (float) Math.hypot(accelerationX, accelerationY) / 18f);
        final float inertiaX = -.7f * accelerationX / force, inertiaY = -.7f * accelerationY / force;
        stir = Math.max(.22f * beat, Math.min(1f, stir + (force - 1f) * .85f * dt));
        stir *= (float) Math.exp(-dt / 1.35f);
        flow = (flow + dt * (.29f + 1.6f * stir)) % (float) (Math.PI * 2);
        final float damping = 3.4f - 1.75f * stir;
        for (Particle p : particles) {
            final float eddy = .11f + 1.04f * stir;
            final float currentX = -p.y * (.12f + stir) + (float) Math.cos(p.phase + p.y * 4f + flow) * eddy;
            final float currentY = p.x * (.12f + stir) + (float) Math.sin(p.phase - p.x * 4f + flow) * eddy;
            final float distance = (float) Math.hypot(p.x, p.y);
            final float nx = p.x / Math.max(distance, .001f), ny = p.y / Math.max(distance, .001f);
            final float pressure = 5f * Math.max(0f, .29f - distance) - 48f * Math.max(0f, distance - .71f);
            p.vx += ((currentX - p.vx) * damping + inertiaX + nx * pressure) * dt;
            p.vy += ((currentY - p.vy) * damping + inertiaY + ny * pressure + .035f) * dt;
            p.x += p.vx * dt;
            p.y += p.vy * dt;
            final float nextDistance = (float) Math.hypot(p.x, p.y);
            if (nextDistance > WALL) {
                final float nextX = p.x / nextDistance, nextY = p.y / nextDistance;
                final float outward = Math.max(0f, p.vx * nextX + p.vy * nextY) * 1.28f;
                p.x = nextX * WALL;
                p.y = nextY * WALL;
                p.vx -= nextX * outward;
                p.vy -= nextY * outward;
            }
        }
    }
}
