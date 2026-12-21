package com.calendarorganizer.timer;

import com.calendarorganizer.service.AppExecutors;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;

public class TimerSoundCue {

    private static final float SAMPLE_RATE = 44_100f;
    private static final int NOTE_MILLIS = 170;
    private static final int GAP_MILLIS = 35;
    private static final double FIRST_FREQ_HZ = 1046.5; // C6
    private static final double SECOND_FREQ_HZ = 1318.5; // E6
    private static final double PEAK_AMPLITUDE = 0.28;
    private static final byte[] CHIME_PCM = buildChimePcm();

    private volatile boolean muted;

    public boolean isMuted() {
        return muted;
    }

    public void setMuted(boolean muted) {
        this.muted = muted;
    }

    public void playChime() {
        if (muted) {
            return;
        }
        try {
            AppExecutors.ioExecutor().execute(this::playBlockingSafely);
        } catch (RuntimeException ignored) {
            // Skip chime if executors are shutting down.
        }
    }

    private void playBlockingSafely() {
        AudioFormat format = new AudioFormat(SAMPLE_RATE, 16, 1, true, false);
        try (SourceDataLine line = AudioSystem.getSourceDataLine(format)) {
            line.open(format, CHIME_PCM.length);
            line.start();
            line.write(CHIME_PCM, 0, CHIME_PCM.length);
            line.drain();
            line.stop();
        } catch (LineUnavailableException | SecurityException | IllegalArgumentException | IllegalStateException ignored) {
            // Headless or audio-less systems rely on the visual completion cue instead.
        }
    }

    private static byte[] buildChimePcm() {
        int noteSamples = (int) (SAMPLE_RATE * NOTE_MILLIS / 1000f);
        int gapSamples = (int) (SAMPLE_RATE * GAP_MILLIS / 1000f);
        int totalSamples = noteSamples * 2 + gapSamples;
        byte[] pcm = new byte[totalSamples * 2];

        writeTone(pcm, 0, noteSamples, FIRST_FREQ_HZ);
        writeTone(pcm, noteSamples + gapSamples, noteSamples, SECOND_FREQ_HZ);
        return pcm;
    }

    private static void writeTone(byte[] pcm, int startSample, int sampleCount, double frequencyHz) {
        int attackSamples = Math.max(1, (int) (SAMPLE_RATE * 0.012));
        for (int i = 0; i < sampleCount; i++) {
            double attack = i < attackSamples ? (double) i / attackSamples : 1.0;
            double decay = Math.exp(-3.2 * i / sampleCount);
            double wave = Math.sin(2.0 * Math.PI * frequencyHz * i / SAMPLE_RATE);
            short sample = (short) Math.round(wave * attack * decay * PEAK_AMPLITUDE * Short.MAX_VALUE);
            int byteIndex = (startSample + i) * 2;
            pcm[byteIndex] = (byte) (sample & 0xFF);
            pcm[byteIndex + 1] = (byte) ((sample >>> 8) & 0xFF);
        }
    }
}
